package com.klsbeauty.app.marca

import android.content.Context
import android.graphics.*
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.klsbeauty.app.R

/** Plantillas del kit gráfico de Kalesa (07_Redes_sociales), dibujadas con los mismos recursos y medidas. */
enum class Plantilla(val titulo: String, val detalle: String) {
    PROMO("Promoción · azul", "Logo dorado, etiqueta, título grande y llamado a agendar"),
    AVISO("Aviso · crema", "Corona, título azul y mensaje, como la de referidas"),
    FOTO("Foto del trabajo", "Tu foto en el marco y el servicio abajo"),
    LEMA("Frase de marca", "Corona y frase con la letra de la firma")
}

enum class Formato(val titulo: String, val w: Int, val h: Int) {
    POST("Publicación Instagram (1080×1350)", 1080, 1350),
    HISTORIA("Historia / Estado de WhatsApp (1080×1920)", 1080, 1920),
    AFICHE("Afiche para imprimir (A5)", 1240, 1754)
}

data class Pieza(
    val plantilla: Plantilla = Plantilla.PROMO,
    val etiqueta: String = "Solo hoy",
    val titulo: String = "",
    val subtitulo: String = "",
    val detalle: String = "",
    val cta: String = "",
    val foto: Bitmap? = null
)

object Colores {
    const val AZUL = 0xFF133551.toInt(); const val ORO = 0xFF8A6324.toInt(); const val ORO_CLARO = 0xFFBC8743.toInt()
    const val ORO_BRILLO = 0xFFF2D68F.toInt(); const val BEIGE = 0xFFE3D0BF.toInt(); const val TINTA = 0xFF1E2A3C.toInt()
    const val MARFIL = 0xFFFBF3E4.toInt()
}

class Lienzo(private val ctx: Context) {
    private val cache = HashMap<String, Bitmap>()
    private fun img(n: String) = cache.getOrPut(n) { ctx.assets.open("marca/$n").use { BitmapFactory.decodeStream(it) } }
    private val cormorant = ResourcesCompat.getFont(ctx, R.font.cormorant_bold) ?: Typeface.SERIF
    private val cormorantSemi = ResourcesCompat.getFont(ctx, R.font.cormorant_semibold) ?: Typeface.SERIF
    private val jost = ResourcesCompat.getFont(ctx, R.font.jost_regular) ?: Typeface.SANS_SERIF
    private val jostMedia = ResourcesCompat.getFont(ctx, R.font.jost_medium) ?: Typeface.SANS_SERIF
    private val pinyon = ResourcesCompat.getFont(ctx, R.font.pinyon_script) ?: Typeface.SERIF

    fun dibujar(p: Pieza, f: Formato, escala: Float = 1f): Bitmap {
        val w = (f.w * escala).toInt(); val h = (f.h * escala).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(escala, escala)
        Dibujo(c, f.w.toFloat(), f.h.toFloat()).run {
            when (p.plantilla) {
                Plantilla.PROMO -> promo(p)
                Plantilla.AVISO -> aviso(p)
                Plantilla.FOTO -> foto(p)
                Plantilla.LEMA -> lema(p)
            }
        }
        return b
    }

    /** Medidas del kit (pensadas para 1080×1350) llevadas a cualquier formato vertical. */
    private inner class Dibujo(val c: Canvas, val W: Float, val H: Float) {
        val sx = W / 1080f
        val k = minOf(H / 1350f, sx * 1.3f)
        fun y(px: Float) = H / 2 + (px - 675f) * k
        fun s(px: Float) = px * sx

        fun fondo(nombre: String) {
            val bg = img(if (H / W > 1.5f) "${nombre}_historia.jpg" else "${nombre}_post.jpg")
            c.drawBitmap(bg, null, RectF(0f, 0f, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        fun marco() {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO }
            p.strokeWidth = s(3f); p.alpha = 217
            val i1 = W * .035f; c.drawRoundRect(RectF(i1, i1, W - i1, H - i1), s(26f), s(26f), p)
            p.strokeWidth = s(1.5f); p.alpha = 115
            val i2 = W * .05f; c.drawRoundRect(RectF(i2, i2, W - i2, H - i2), s(18f), s(18f), p)
        }
        fun imagen(n: String, ancho: Float, top: Float, cx: Float = W / 2) {
            val bm = img(n); val wd = s(ancho); val hd = wd * bm.height / bm.width
            c.drawBitmap(bm, null, RectF(cx - wd / 2, top, cx + wd / 2, top + hd), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        fun alto(n: String, ancho: Float): Float { val bm = img(n); return s(ancho) * bm.height / bm.width }

        /** Escribe un bloque centrado (o a la izquierda) y devuelve dónde termina. Reduce la letra si no cabe en [maxLineas]. */
        fun texto(t: String, top: Float, tf: Typeface, tam: Float, color: Int, ancho: Float = 900f, espaciado: Float = 0f,
                  izquierda: Float? = null, maxLineas: Int = 3, mayus: Boolean = false, degradado: Boolean = false, interlineado: Float = 1.05f): Float {
            if (t.isBlank()) return top
            var size = s(tam)
            val txt = if (mayus) t.uppercase() else t
            val anchoPx = s(ancho).toInt()
            var lay: StaticLayout
            while (true) {
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color; letterSpacing = espaciado }
                lay = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, anchoPx)
                    .setAlignment(if (izquierda != null) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, interlineado).setIncludePad(false)
                    .apply { if (Build.VERSION.SDK_INT >= 29) setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED) }
                    .build()
                if (lay.lineCount <= maxLineas || size < s(tam) * .55f) break
                size *= .9f
            }
            if (degradado) lay.paint.shader = LinearGradient(0f, 0f, anchoPx.toFloat(), lay.height.toFloat(),
                intArrayOf(0xFF8A5F22.toInt(), 0xFFC9963F.toInt(), 0xFFF2D68F.toInt(), 0xFFBC8743.toInt(), 0xFF7A531B.toInt()),
                floatArrayOf(0f, .32f, .52f, .7f, 1f), Shader.TileMode.CLAMP)
            c.save(); c.translate(izquierda?.let { s(it) } ?: ((W - anchoPx) / 2), top); lay.draw(c); c.restore()
            return top + lay.height
        }

        fun promo(p: Pieza) {
            fondo("gamuza"); marco()
            imagen("logo_dorado.png", 560f, y(170f))
            var t = y(690f)
            t = texto(p.etiqueta, t, jostMedia, 26f, Colores.ORO_BRILLO, espaciado = .32f, mayus = true, maxLineas = 1) + s(18f)
            t = texto(p.titulo, t, cormorant, 118f, Colores.MARFIL, maxLineas = 2) + s(22f)
            t = texto(p.subtitulo, t, cormorantSemi, 52f, Colores.BEIGE, maxLineas = 2) + s(24f)
            t = texto(p.detalle, t, jost, 30f, Colores.BEIGE, maxLineas = 3, interlineado = 1.25f)
            texto(p.cta, maxOf(t + s(40f), y(1130f)), jost, 28f, Colores.ORO_BRILLO, maxLineas = 2)
        }

        fun aviso(p: Pieza) {
            fondo("crema")
            val m = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(3f) }
            val i = W * .035f; c.drawRoundRect(RectF(i, i, W - i, H - i), s(26f), s(26f), m)
            imagen("corona_dorado.png", 130f, y(200f))
            var t = y(350f)
            t = texto(p.etiqueta, t, jostMedia, 26f, Colores.ORO, espaciado = .32f, mayus = true, maxLineas = 1) + s(30f)
            t = texto(p.titulo, t, cormorant, 104f, Colores.AZUL, maxLineas = 2) + s(36f)
            t = texto(p.subtitulo, t, jost, 44f, Colores.TINTA, ancho = 800f, maxLineas = 3, interlineado = 1.3f) + s(12f)
            t = texto(p.detalle, t, jost, 32f, Colores.TINTA, ancho = 800f, maxLineas = 2, interlineado = 1.25f)
            val f = maxOf(t + s(60f), y(820f))
            imagen("firma_dorada.png", 330f, f)
            texto("Belleza integral", f + alto("firma_dorada.png", 330f) + s(16f), jostMedia, 20f, Colores.AZUL, espaciado = .32f, mayus = true, maxLineas = 1)
            texto(p.cta, y(1130f).coerceAtLeast(f + s(200f)), jost, 28f, Colores.ORO, maxLineas = 2)
        }

        fun foto(p: Pieza) {
            fondo("gamuza")
            val alto = if (H / W > 1.5f) H * .58f else s(860f)
            val r = RectF(s(90f), s(90f), W - s(90f), s(90f) + alto)
            val radio = s(24f)
            c.save()
            c.clipPath(Path().apply { addRoundRect(r, radio, radio, Path.Direction.CW) })
            val fb = p.foto
            if (fb != null) {
                val esc = maxOf(r.width() / fb.width, r.height() / fb.height)
                val fw = fb.width * esc; val fh = fb.height * esc
                c.drawBitmap(fb, null, RectF(r.centerX() - fw / 2, r.centerY() - fh / 2, r.centerX() + fw / 2, r.centerY() + fh / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                c.drawColor(0xFFE3D0BF.toInt())
                texto("Elige una foto", r.centerY() - s(30f), jost, 40f, Colores.AZUL, maxLineas = 1)
            }
            c.restore()
            c.drawRoundRect(r, radio, radio, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(4f) })
            var t = r.bottom + s(50f)
            t = texto(p.etiqueta, t, jostMedia, 24f, Colores.ORO_BRILLO, ancho = 760f, izquierda = 90f, espaciado = .32f, mayus = true, maxLineas = 1) + s(10f)
            t = texto(p.titulo, t, cormorant, 72f, Colores.MARFIL, ancho = 760f, izquierda = 90f, maxLineas = 2) + s(12f)
            t = texto(listOf(p.subtitulo, p.detalle).filter { it.isNotBlank() }.joinToString(" · "), t, jost, 32f, Colores.BEIGE, ancho = 760f, izquierda = 90f, maxLineas = 2) + s(10f)
            texto(p.cta, t, jost, 26f, Colores.ORO_BRILLO, ancho = 760f, izquierda = 90f, maxLineas = 2)
            imagen("corona_dorado.png", 120f, r.bottom + s(60f), cx = W - s(150f))
        }

        fun lema(p: Pieza) {
            fondo("gamuza"); marco()
            imagen("corona_dorado.png", 150f, y(300f))
            var t = texto(p.titulo.ifBlank { "Tu belleza, nuestra pasión" }, y(470f), pinyon, 130f, Colores.ORO_BRILLO, maxLineas = 3, degradado = true, interlineado = 1.15f) + s(60f)
            t = texto(p.etiqueta.ifBlank { "Belleza · Bienestar · Confianza" }, maxOf(t, y(930f)), jostMedia, 24f, Colores.BEIGE, espaciado = .32f, mayus = true, maxLineas = 2) + s(40f)
            t = texto(p.subtitulo, t, jost, 32f, Colores.BEIGE, maxLineas = 3, interlineado = 1.3f)
            texto(p.cta, maxOf(t + s(60f), y(1150f)), jost, 26f, Colores.ORO_BRILLO, espaciado = .12f, maxLineas = 2)
        }
    }
}
