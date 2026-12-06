package com.klsbeauty.app.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.MainActivity
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.VENTANA_DESHACER_MS
import com.klsbeauty.app.data.db.KlsDatabase
import com.klsbeauty.app.report.ReportData
import com.klsbeauty.app.report.ReportPdf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backups en un .zip: base de datos, ajustes, fotos y, si se pide, el informe en PDF.
 * Se guardan en la carpeta interna de la app y se conservan los últimos [KEEP].
 */
class BackupManager(private val ctx: Context, private val container: AppContainer) {

    val dir: File get() = File(ctx.filesDir, "backups").also { it.mkdirs() }
    val photosDir: File get() = File(ctx.filesDir, "photos")
    val prefsFile: File get() = File(ctx.filesDir, "datastore/kls_settings.preferences_pb")

    /** Backups guardados, del más nuevo al más viejo. */
    fun list(): List<File> =
        dir.listFiles { f -> f.name.endsWith(".zip") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** El PDF que acompaña a un backup, si existe. */
    fun informeDe(zip: File): File? {
        val pdf = File(zip.parentFile, zip.name.replace("_backup_", "_informe_").replace(".zip", ".pdf"))
        return if (pdf.exists()) pdf else null
    }

    suspend fun datosInforme(backup: String): ReportPdf.InformeData {
        val repo = container.repo
        val staff = repo.staff.all().first()
        val settings = repo.settings.current()
        val services = repo.services.list()
        val visits = repo.visits.list()
        val clients = repo.clients.list()
        val fixed = repo.fixedCosts.list()
        val expenses = repo.expenses.all().first()
        val products = repo.products.list()
        val checklist = repo.checklist.all().first()
        val activos = staff.count { it.active }
        val base = ReportData(settings, services, visits, clients, fixed, expenses, products, checklist, activos)
        val citas = repo.appointments.all().first()
        val inversion = repo.investment.all().first()
        val cambios = repo.changes.since(System.currentTimeMillis() - VENTANA_DESHACER_MS)
        return ReportPdf.InformeData(
            base, citas, inversion, staff, cambios,
            { clave -> Tablas.de(clave)?.area ?: clave },
            backup, System.currentTimeMillis()
        )
    }

    suspend fun createBackup(informe: Boolean = true): File = withContext(Dispatchers.IO) {
        // Pasa el contenido del WAL al archivo principal antes de copiar.
        container.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
        val sello = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val zip = File(dir, "Kalesa_backup_$sello.zip")
        val pdf: File? = if (informe) {
            runCatching {
                ReportPdf.informePdf(ctx, datosInforme(zip.name), File(dir, "Kalesa_informe_$sello.pdf"))
            }.getOrNull()
        } else null
        ZipOutputStream(FileOutputStream(zip)).use { out ->
            out.putNextEntry(ZipEntry(MARK))
            out.write("Kalesa backup $sello".toByteArray(Charsets.UTF_8))
            out.closeEntry()
            val db = ctx.getDatabasePath(KlsDatabase.NAME)
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).filter { it.exists() }
                .forEach { addFile(out, it, "db/${it.name}") }
            if (prefsFile.exists()) addFile(out, prefsFile, "prefs/${prefsFile.name}")
            photosDir.walkTopDown().filter { it.isFile }.forEach {
                addFile(out, it, "photos/${it.relativeTo(photosDir).path}")
            }
            if (pdf != null) addFile(out, pdf, "informe/${pdf.name}")
        }
        list().drop(KEEP).forEach { viejo ->
            informeDe(viejo)?.delete()
            viejo.delete()
        }
        container.settings.setLastBackup(System.currentTimeMillis(), zip.name)
        zip
    }

    private fun addFile(zip: ZipOutputStream, f: File, name: String) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(f).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    /** Copia un backup nuevo a la ubicación que la persona eligió (Drive, descargas…). */
    suspend fun exportTo(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val archivo = createBackup()
            ctx.contentResolver.openOutputStream(uri)?.use { salida ->
                FileInputStream(archivo).use { it.copyTo(salida) }
            }
            true
        }.getOrDefault(false)
    }

    /** Restaura un backup. Devuelve null si salió bien o el mensaje de error. */
    suspend fun importFrom(uri: Uri): String? = withContext(Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "restore")
        tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            val entrada = ctx.contentResolver.openInputStream(uri) ?: return@withContext "No se pudo abrir el archivo"
            entrada.use { raw ->
                ZipInputStream(raw).use { zin ->
                    var e = zin.nextEntry
                    while (e != null) {
                        val destino = File(tmp, e.name)
                        if (!destino.canonicalPath.startsWith(tmp.canonicalPath)) return@withContext "Archivo no válido"
                        if (e.isDirectory) destino.mkdirs() else {
                            destino.parentFile?.mkdirs()
                            FileOutputStream(destino).use { zin.copyTo(it) }
                        }
                        e = zin.nextEntry
                    }
                }
            }
            if (!File(tmp, MARK).exists() || !File(tmp, "db/kls_beauty.db").exists()) {
                return@withContext "Este archivo no es un backup de Kalesa (ni de KLS Beauty)"
            }
            // Antes de pisar nada, deja una copia de seguridad de lo que hay ahora.
            runCatching { createBackup(false) }
            container.db.close()
            val db = ctx.getDatabasePath(KlsDatabase.NAME)
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).forEach { it.delete() }
            File(tmp, "db").listFiles()?.forEach { it.copyTo(File(db.parentFile, it.name), true) }
            File(tmp, "prefs/${prefsFile.name}").takeIf { it.exists() }?.let {
                prefsFile.parentFile?.mkdirs()
                it.copyTo(prefsFile, true)
            }
            photosDir.deleteRecursively()
            File(tmp, "photos").takeIf { it.exists() }?.copyRecursively(photosDir, true)
            null
        } catch (t: Throwable) {
            "Error al restaurar: ${t.message}"
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Reinicia la app para que abra la base restaurada. */
    fun restartApp(): Nothing {
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        System.exit(0)
        throw RuntimeException("System.exit returned normally, while it was supposed to halt JVM.")
    }

    fun uriFor(file: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)

    /** Intent para enviar el backup (y su informe) a Drive; si Drive no está, abre el selector. */
    fun driveIntent(file: File): Intent {
        val uri = uriFor(file)
        val informe = informeDe(file)?.let { uriFor(it) }
        val intent = if (informe == null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                putExtra(Intent.EXTRA_TITLE, file.name)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri, informe))
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                clipData = ClipData.newRawUri(file.name, uri).also { it.addItem(ClipData.Item(informe)) }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val hayDrive = runCatching { ctx.packageManager.getPackageInfo(DRIVE_PACKAGE, 0); true }.getOrDefault(false)
        return if (hayDrive) intent.setPackage(DRIVE_PACKAGE)
        else Intent.createChooser(intent, "Guardar backup en…").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    companion object {
        const val DRIVE_PACKAGE = "com.google.android.apps.docs"
        const val KEEP = 14
        private const val MARK = "kls_backup.txt"
    }
}
