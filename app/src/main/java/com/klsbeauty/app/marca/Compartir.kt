package com.klsbeauty.app.marca

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

object Compartir {
    private fun carpeta(ctx: Context) = File(ctx.cacheDir, "reports").also { it.mkdirs() }
    private fun uri(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)

    fun png(ctx: Context, b: Bitmap): File = File(carpeta(ctx), "Kalesa_anuncio_${com.klsbeauty.app.Reloj.ms()}.png").also { f ->
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Afiche A5 (148 × 210 mm) en PDF, con la imagen a página completa. */
    fun pdfA5(ctx: Context, b: Bitmap): File {
        val doc = PdfDocument()
        val pg = doc.startPage(PdfDocument.PageInfo.Builder(420, 595, 1).create())
        pg.canvas.drawBitmap(b, null, RectF(0f, 0f, 420f, 595f), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        doc.finishPage(pg)
        val f = File(carpeta(ctx), "Kalesa_afiche_A5_${com.klsbeauty.app.Reloj.ms()}.pdf")
        f.outputStream().use { doc.writeTo(it) }; doc.close()
        return f
    }

    fun copiar(ctx: Context, texto: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Texto del anuncio", texto))
    }

    private fun instalada(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** Envía el archivo a una app concreta (Instagram o WhatsApp) o al selector de Android. Devuelve false si la app no está. */
    fun enviar(ctx: Context, f: File, tipo: String, texto: String, paquetes: List<String> = emptyList()): Boolean {
        val base = Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, uri(ctx, f)).putExtra(Intent.EXTRA_TEXT, texto)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (paquetes.isEmpty()) { ctx.startActivity(Intent.createChooser(base, "Compartir anuncio").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true }
        val pkg = paquetes.firstOrNull { instalada(ctx, it) } ?: return false
        ctx.startActivity(base.setPackage(pkg)); return true
    }

    /** Guarda en la galería, álbum Pictures/Kalesa (Android 10 o superior). */
    fun aGaleria(ctx: Context, b: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Kalesa_${com.klsbeauty.app.Reloj.ms()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Kalesa")
        }
        val u = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        ctx.contentResolver.openOutputStream(u)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
        return true
    }
}
