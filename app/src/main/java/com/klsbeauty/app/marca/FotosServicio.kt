package com.klsbeauty.app.marca

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Una foto por servicio para la carta y el servicio destacado.
 * Vive dentro de photos/ para que entre en los backups junto a las fotos de las clientas.
 */
object FotosServicio {
    private const val LADO = 900

    private fun dir(ctx: Context) = File(ctx.filesDir, "photos/servicios").apply { mkdirs() }
    fun archivo(ctx: Context, serviceId: Long) = File(dir(ctx), "servicio_$serviceId.jpg")
    fun tiene(ctx: Context, serviceId: Long) = archivo(ctx, serviceId).exists()

    suspend fun cargar(ctx: Context, serviceId: Long): Bitmap? = withContext(Dispatchers.IO) {
        archivo(ctx, serviceId).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }

    /** Copia la foto elegida, reducida a 900 px de lado mayor. */
    suspend fun guardar(ctx: Context, serviceId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var muestra = 1
            while (maxOf(o.outWidth, o.outHeight) / (muestra * 2) >= LADO) muestra *= 2
            val bm = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = muestra }) } ?: return@runCatching false
            val esc = LADO.toFloat() / maxOf(bm.width, bm.height)
            val final = if (esc < 1f) Bitmap.createScaledBitmap(bm, (bm.width * esc).toInt(), (bm.height * esc).toInt(), true) else bm
            archivo(ctx, serviceId).outputStream().use { final.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            true
        }.getOrDefault(false)
    }

    fun borrar(ctx: Context, serviceId: Long) { archivo(ctx, serviceId).delete() }
}
