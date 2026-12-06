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
    LEMA("Frase de marca", "Corona y frase con la letra de la firma"),
    CARTA("Carta de servicios", "Hasta 8 servicios, cada uno con su foto o ilustración y su precio"),
    SERVICIO("Servicio destacado", "Un servicio en el arco del kit, con precio y beneficios"),
    MEMBRESIA("Membresía", "El plan, lo que incluye y el precio por periodo")
}

/** Ilustraciones de línea dorada para cuando un servicio no tiene foto. Sugieren el servicio sin inventar resultados. */
enum class Icono(val titulo: String) {
    UNAS("Uñas"), CEJAS("Cejas"), PESTANAS("Pestañas"), CABELLO("Cabello"), COLOR("Color"),
    DEPILACION("Depilación"), MAQUILLAJE("Maquillaje"), TRATAMIENTO("Tratamiento"), CORONA("Corona");

    companion object {
        private fun sin(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        /** Elige la ilustración por el nombre del servicio y, si no dice nada, por su categoría. */
        fun para(categoria: String, nombre: String): Icono {
            val n = sin(nombre); val c = sin(categoria)
            return when {
                Regex("ceja|henna|laminad").containsMatchIn(n) -> CEJAS
                Regex("pesta|lifting|lash").containsMatchIn(n) -> PESTANAS
                Regex("depil|cera|wax").containsMatchIn(n) -> DEPILACION
                Regex("maquill|makeup").containsMatchIn(n) -> MAQUILLAJE
                Regex("tinte|color|mecha|balayage|matiz|rayito").containsMatchIn(n) -> COLOR
                Regex("hidrat|tratamiento|bomba|reconstru|botox|parafina|spa").containsMatchIn(n) -> TRATAMIENTO
                Regex("keratin|blower|cepillado|cabello|capilar|aminoac|alisad|corte|peinado|ondas").containsMatchIn(n) -> CABELLO
                Regex("una|manicure|pedicure|polygel|acril|press|gel|semiperm|retiro|nail").containsMatchIn(n) -> UNAS
                c.startsWith("una") -> UNAS
                c.contains("color") -> COLOR
                c.contains("cabello") || c.contains("pelu") -> CABELLO
                else -> CORONA
            }
        }
    }
}

/** Un servicio dentro de una carta o un plan. [precio] 0 = no se muestra. */
data class ItemCarta(val nombre: String, val precio: Long = 0L, val desde: Boolean = false, val foto: Bitmap? = null, val icono: Icono = Icono.CORONA)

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
    val foto: Bitmap? = null,
    val items: List<ItemCarta> = emptyList(),
    /** Precio grande del servicio destacado o del plan, ya con formato. */
    val precio: String = "",
    /** Texto pequeño junto al precio: «desde», «al mes»… */
    val precioNota: String = "",
    /** Crédito de la foto cuando su licencia lo pide (CC BY). */
    val credito: String = ""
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
                Plantilla.CARTA -> carta(p)
                Plantilla.SERVICIO -> servicio(p)
                Plantilla.MEMBRESIA -> membresia(p)
            }
            if (p.credito.isNotBlank()) creditoFoto(p.credito, p.plantilla in setOf(Plantilla.AVISO, Plantilla.CARTA, Plantilla.MEMBRESIA))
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
                  izquierda: Float? = null, maxLineas: Int = 3, mayus: Boolean = false, degradado: Boolean = false, interlineado: Float = 1.05f, dibujar: Boolean = true): Float {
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
                // Nunca partir una palabra a la mitad: si pasa, se baja la letra como si no cupiera.
                val partePalabra = (0 until lay.lineCount - 1).any { i -> val e = lay.getLineEnd(i); e in 1 until txt.length && txt[e - 1].isLetterOrDigit() && txt[e].isLetterOrDigit() }
                if ((lay.lineCount <= maxLineas && !partePalabra) || size < s(tam) * .55f) break
                size *= .9f
            }
            if (degradado) lay.paint.shader = LinearGradient(0f, 0f, anchoPx.toFloat(), lay.height.toFloat(),
                intArrayOf(0xFF8A5F22.toInt(), 0xFFC9963F.toInt(), 0xFFF2D68F.toInt(), 0xFFBC8743.toInt(), 0xFF7A531B.toInt()),
                floatArrayOf(0f, .32f, .52f, .7f, 1f), Shader.TileMode.CLAMP)
            if (dibujar) { c.save(); c.translate(izquierda?.let { s(it) } ?: ((W - anchoPx) / 2), top); lay.draw(c); c.restore() }
            return top + lay.height
        }

        /** Crédito pequeño abajo, discreto pero legible. */
        fun creditoFoto(t: String, claro: Boolean) {
            // En vertical junto al borde derecho, dentro del marco: no compite con el texto ni con el llamado a la acción.
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = jost; textSize = s(17f); color = if (claro) Colores.TINTA else Colores.BEIGE; alpha = 200 }
            c.save(); c.translate(W - s(70f), H / 2 + tp.measureText(t) / 2); c.rotate(-90f)
            c.drawText(t, 0f, 0f, tp); c.restore()
        }

        /** Foto en el arco del kit con su filete dorado. */
        fun fotoEnArco(b: Bitmap, r: RectF) {
            val forma = arco(r)
            c.save(); c.clipPath(forma); fotoEn(b, r); c.restore()
            c.drawPath(forma, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s(5f)
                shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(0xFF8A5F22.toInt(), 0xFFC9963F.toInt(), 0xFFF2D68F.toInt(), 0xFFBC8743.toInt(), 0xFF7A531B.toInt()), null, Shader.TileMode.CLAMP) })
        }

        fun promo(p: Pieza) {
            val fb = p.foto
            if (fb != null) {
                // Promoción con foto: el arco del kit arriba muestra el servicio; el texto va debajo.
                fondo("gamuza"); marco()
                val logoTop = y(60f)
                imagen("logo_dorado.png", 250f, logoTop)
                val ancho = if (H / W > 1.5f) s(700f) else s(540f)
                val r = RectF(W / 2 - ancho / 2, logoTop + alto("logo_dorado.png", 250f) + s(26f), W / 2 + ancho / 2, y(720f))
                fotoEnArco(fb, r)
                var t = r.bottom + s(34f)
                t = texto(p.etiqueta, t, jostMedia, 24f, Colores.ORO_BRILLO, espaciado = .32f, mayus = true, maxLineas = 1) + s(12f)
                t = texto(p.titulo, t, cormorant, 92f, Colores.MARFIL, maxLineas = 2) + s(12f)
                t = texto(p.subtitulo, t, cormorantSemi, 44f, Colores.BEIGE, maxLineas = 1) + s(12f)
                t = texto(p.detalle, t, jost, 27f, Colores.BEIGE, maxLineas = 2, interlineado = 1.2f)
                texto(p.cta, maxOf(t + s(26f), y(1185f)), jost, 26f, Colores.ORO_BRILLO, maxLineas = 2)
                return
            }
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
            val fb = p.foto
            var t = if (fb != null) {
                // Aviso con foto: círculo con aro dorado en lugar de la corona.
                val rr = s(150f); val cy = y(250f)
                circulo(ItemCarta("", foto = fb), W / 2, cy, rr)
                cy + rr + s(40f)
            } else { imagen("corona_dorado.png", 130f, y(200f)); y(350f) }
            t = texto(p.etiqueta, t, jostMedia, 26f, Colores.ORO, espaciado = .32f, mayus = true, maxLineas = 1) + s(30f)
            t = texto(p.titulo, t, cormorant, 104f, Colores.AZUL, maxLineas = 2) + s(36f)
            t = texto(p.subtitulo, t, jost, 44f, Colores.TINTA, ancho = 800f, maxLineas = 3, interlineado = 1.3f) + s(12f)
            t = texto(p.detalle, t, jost, 32f, Colores.TINTA, ancho = 800f, maxLineas = 2, interlineado = 1.25f)
            if (fb != null) { texto(p.cta, maxOf(t + s(50f), y(1150f)), jost, 28f, Colores.ORO, maxLineas = 2); return }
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
            val fb = p.foto
            if (fb != null) {
                // Frase sobre la foto a sangre, con un velo azul que sube desde abajo para que se lea.
                fotoEn(fb, RectF(0f, 0f, W, H))
                c.drawRect(0f, 0f, W, H, Paint().apply { shader = LinearGradient(0f, H * .25f, 0f, H, intArrayOf(0x00133551, 0xCC133551.toInt(), 0xF20B1F33.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP) })
                marco()
                imagen("corona_dorado.png", 120f, y(640f))
                var t = texto(p.titulo.ifBlank { "Tu belleza, nuestra pasión" }, y(760f), pinyon, 112f, Colores.ORO_BRILLO, maxLineas = 2, degradado = true, interlineado = 1.1f) + s(30f)
                t = texto(p.etiqueta.ifBlank { "Belleza · Bienestar · Confianza" }, t, jostMedia, 22f, Colores.MARFIL, espaciado = .32f, mayus = true, maxLineas = 1) + s(20f)
                t = texto(p.subtitulo, t, jost, 28f, Colores.BEIGE, maxLineas = 2, interlineado = 1.25f)
                texto(p.cta, maxOf(t + s(30f), y(1190f)), jost, 24f, Colores.ORO_BRILLO, espaciado = .12f, maxLineas = 1)
                return
            }
            fondo("gamuza"); marco()
            imagen("corona_dorado.png", 150f, y(300f))
            var t = texto(p.titulo.ifBlank { "Tu belleza, nuestra pasión" }, y(470f), pinyon, 130f, Colores.ORO_BRILLO, maxLineas = 3, degradado = true, interlineado = 1.15f) + s(60f)
            t = texto(p.etiqueta.ifBlank { "Belleza · Bienestar · Confianza" }, maxOf(t, y(930f)), jostMedia, 24f, Colores.BEIGE, espaciado = .32f, mayus = true, maxLineas = 2) + s(40f)
            t = texto(p.subtitulo, t, jost, 32f, Colores.BEIGE, maxLineas = 3, interlineado = 1.3f)
            texto(p.cta, maxOf(t + s(60f), y(1150f)), jost, 26f, Colores.ORO_BRILLO, espaciado = .12f, maxLineas = 2)
        }
    
        // ───────── Fotos e ilustraciones en círculo y en arco ─────────

        /** Foto recortada a lo que cabe (center-crop) dentro del recorte actual. */
        fun fotoEn(b: Bitmap, r: RectF) {
            val esc = maxOf(r.width() / b.width, r.height() / b.height)
            val fw = b.width * esc; val fh = b.height * esc
            c.drawBitmap(b, null, RectF(r.centerX() - fw / 2, r.centerY() - fh / 2, r.centerX() + fw / 2, r.centerY() + fh / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }

        /** Fondo crema con brillo, para las ilustraciones. */
        fun fondoIlustracion(r: RectF) {
            c.drawRect(r, Paint().apply { shader = RadialGradient(r.left + r.width() * .35f, r.top + r.height() * .3f, maxOf(r.width(), r.height()) * .9f,
                intArrayOf(0xFFFFFBF2.toInt(), Colores.MARFIL, Colores.BEIGE), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP) })
        }

        fun circulo(item: ItemCarta, cx: Float, cy: Float, r: Float) {
            val zona = RectF(cx - r, cy - r, cx + r, cy + r)
            c.save(); c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
            if (item.foto != null) fotoEn(item.foto, zona) else { fondoIlustracion(zona); icono(item.icono, cx, cy, r * .62f, Colores.ORO) }
            c.restore()
            val aro = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = r * .07f
                shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, intArrayOf(0xFF8A5F22.toInt(), 0xFFC9963F.toInt(), 0xFFF2D68F.toInt(), 0xFFBC8743.toInt(), 0xFF7A531B.toInt()), null, Shader.TileMode.CLAMP) }
            c.drawCircle(cx, cy, r, aro)
        }

        /** Arco del kit (04_Adornos · marco de foto en arco): rectángulo con la parte de arriba en medio círculo. */
        fun arco(r: RectF): Path = Path().apply {
            val rad = r.width() / 2
            moveTo(r.left, r.bottom); lineTo(r.left, r.top + rad)
            arcTo(RectF(r.left, r.top, r.right, r.top + 2 * rad), 180f, 180f, false)
            lineTo(r.right, r.bottom); close()
        }

        /** Dibuja la ilustración de línea en un cuadro de lado 2·[t] centrado en (cx, cy). */
        fun icono(i: Icono, cx: Float, cy: Float, t: Float, color: Int) {
            if (i == Icono.CORONA) { val bm = img("corona_dorado.png"); val w = t * 1.7f; val h = w * bm.height / bm.width
                c.drawBitmap(bm, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), Paint(Paint.FILTER_BITMAP_FLAG)); return }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = t * .075f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color }
            val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
            fun X(u: Float) = cx + u * t
            fun Y(v: Float) = cy + v * t
            fun linea(a: Float, b: Float, c2: Float, d: Float) = c.drawLine(X(a), Y(b), X(c2), Y(d), p)
            fun rr(l: Float, tp: Float, r: Float, b: Float, rad: Float) = c.drawRoundRect(RectF(X(l), Y(tp), X(r), Y(b)), rad * t, rad * t, p)
            when (i) {
                Icono.UNAS -> { // frasco de esmalte con su pincel
                    rr(-.2f, -.98f, .2f, -.5f, .06f)
                    rr(-.3f, -.5f, .3f, -.36f, .03f)
                    rr(-.55f, -.36f, .55f, .9f, .22f)
                    c.drawPath(Path().apply { moveTo(X(-.3f), Y(.6f)); quadTo(X(-.38f), Y(.1f), X(-.18f), Y(-.12f)) }, p)
                    p.strokeWidth = t * .04f; linea(.28f, -.1f, .28f, .05f)
                }
                Icono.CEJAS -> { // ceja y ojo cerrado con pestañas
                    c.drawPath(Path().apply { moveTo(X(-.9f), Y(-.12f)); cubicTo(X(-.6f), Y(-.62f), X(.05f), Y(-.78f), X(.88f), Y(-.38f)) }, p.apply { strokeWidth = t * .11f })
                    p.strokeWidth = t * .075f
                    c.drawPath(Path().apply { moveTo(X(-.75f), Y(.22f)); quadTo(X(0f), Y(.7f), X(.75f), Y(.22f)) }, p)
                    for (k in 0..4) { val u = -.5f + k * .25f; val v = .22f + (1 - (u / .75f) * (u / .75f)) * .24f; linea(u, v, u * 1.12f, v + .22f) }
                }
                Icono.PESTANAS -> { // ojo abierto con pestañas largas
                    c.drawPath(Path().apply { moveTo(X(-.9f), Y(.12f)); quadTo(X(0f), Y(-.5f), X(.9f), Y(.12f)); quadTo(X(0f), Y(.62f), X(-.9f), Y(.12f)) }, p)
                    c.drawCircle(X(0f), Y(.1f), .24f * t, p); c.drawCircle(X(0f), Y(.1f), .09f * t, f)
                    for (k in 0..6) { val u = -.6f + k * .2f; val v = .12f - (1 - (u / .9f) * (u / .9f)) * .31f; linea(u, v, u * 1.25f, v - .3f) }
                }
                Icono.CABELLO -> { // mechón ondulado
                    for (k in 0..2) { val d = (k - 1) * .3f
                        c.drawPath(Path().apply { moveTo(X(d - .05f), Y(-.95f)); cubicTo(X(d + .55f), Y(-.45f), X(d - .55f), Y(.05f), X(d), Y(.45f)); cubicTo(X(d + .3f), Y(.7f), X(d + .05f), Y(.9f), X(d - .12f), Y(.98f)) }, p) }
                }
                Icono.COLOR -> { // pincel de tinte y tazón
                    c.drawPath(Path().apply { moveTo(X(-.85f), Y(.2f)); lineTo(X(.15f), Y(.2f)); quadTo(X(.1f), Y(.92f), X(-.35f), Y(.92f)); quadTo(X(-.8f), Y(.92f), X(-.85f), Y(.2f)); close() }, p)
                    linea(-.2f, .05f, .55f, -.85f)
                    c.drawPath(Path().apply { moveTo(X(-.32f), Y(.2f)); lineTo(X(-.42f), Y(-.06f)); lineTo(X(-.12f), Y(-.3f)); lineTo(X(.02f), Y(-.12f)); close() }, f)
                    c.drawPath(Path().apply { moveTo(X(.55f), Y(.1f)); quadTo(X(.85f), Y(.45f), X(.7f), Y(.6f)); quadTo(X(.5f), Y(.7f), X(.45f), Y(.45f)); close() }, f)
                }
                Icono.DEPILACION -> { // pluma: piel suave
                    c.drawPath(Path().apply { moveTo(X(-.7f), Y(.95f)); cubicTo(X(-.2f), Y(.2f), X(.2f), Y(-.4f), X(.72f), Y(-.95f)) }, p)
                    c.drawPath(Path().apply { moveTo(X(-.42f), Y(.48f)); cubicTo(X(-.85f), Y(-.1f), X(-.2f), Y(-.75f), X(.72f), Y(-.95f)); cubicTo(X(.62f), Y(-.2f), X(.2f), Y(.35f), X(-.42f), Y(.48f)) }, p)
                    p.strokeWidth = t * .04f
                    for (k in 1..4) { val a = k * .2f; linea(-.45f + a * .9f, .4f - a * 1.1f, -.62f + a * .8f, .05f - a * .9f) }
                }
                Icono.MAQUILLAJE -> { // labial
                    rr(-.36f, .12f, .36f, .95f, .06f)
                    rr(-.27f, -.14f, .27f, .12f, .03f)
                    c.drawPath(Path().apply { moveTo(X(-.2f), Y(-.14f)); lineTo(X(-.2f), Y(-.58f)); quadTo(X(-.1f), Y(-.9f), X(.2f), Y(-.95f)); lineTo(X(.2f), Y(-.14f)) }, p)
                    p.strokeWidth = t * .04f; linea(-.36f, .45f, .36f, .45f)
                }
                Icono.TRATAMIENTO -> { // gota con brillo
                    c.drawPath(Path().apply { moveTo(X(-.15f), Y(-.95f)); cubicTo(X(.25f), Y(-.4f), X(.5f), Y(-.05f), X(.5f), Y(.3f)); cubicTo(X(.5f), Y(.7f), X(.2f), Y(.95f), X(-.15f), Y(.95f))
                        cubicTo(X(-.5f), Y(.95f), X(-.8f), Y(.7f), X(-.8f), Y(.3f)); cubicTo(X(-.8f), Y(-.05f), X(-.55f), Y(-.4f), X(-.15f), Y(-.95f)) }, p)
                    c.drawPath(Path().apply { moveTo(X(-.5f), Y(.3f)); quadTo(X(-.48f), Y(.62f), X(-.18f), Y(.7f)) }, p.apply { strokeWidth = t * .05f })
                    fun destello(x: Float, y: Float, r: Float) = c.drawPath(Path().apply { moveTo(X(x), Y(y - r)); quadTo(X(x), Y(y), X(x + r), Y(y)); quadTo(X(x), Y(y), X(x), Y(y + r)); quadTo(X(x), Y(y), X(x - r), Y(y)); quadTo(X(x), Y(y), X(x), Y(y - r)) }, f)
                    destello(.62f, -.62f, .26f); destello(.85f, -.15f, .12f)
                }
                Icono.CORONA -> Unit
            }
        }

        // ───────── Plantillas nuevas ─────────

        /** Contacto al pie: píldora marfil con el llamado y la línea de Instagram debajo. */
        fun pie(cta: String, base: Float) {
            if (cta.isBlank()) return
            val partes = cta.split(" · ")
            val principal = partes.first(); val resto = partes.drop(1).joinToString(" · ")
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = jostMedia; textSize = s(32f); color = Colores.AZUL }
            val anchoTxt = minOf(tp.measureText(principal), s(860f))
            val alto = s(76f); val ancho = anchoTxt + s(84f)
            val r = RectF(W / 2 - ancho / 2, base - alto, W / 2 + ancho / 2, base)
            c.drawRoundRect(r, alto / 2, alto / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colores.MARFIL; setShadowLayer(s(14f), 0f, s(5f), 0x55000000) })
            c.drawRoundRect(r, alto / 2, alto / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(2.5f) })
            texto(principal, r.top + (alto - s(32f) * 1.25f) / 2, jostMedia, 32f, Colores.AZUL, ancho = 860f, maxLineas = 1)
            if (resto.isNotBlank()) texto(resto, r.bottom + s(16f), jost, 26f, Colores.ORO_BRILLO, maxLineas = 1, espaciado = .06f)
        }

        fun carta(p: Pieza) {
            fondo("gamuza"); marco()
            val historia = H / W > 1.5f
            val muchos = p.items.size > 6 && !historia
            val logo = if (historia) 420f else if (muchos) 240f else 300f
            var t = s(if (historia) 120f else 72f)
            imagen("logo_dorado.png", logo, t)
            t += alto("logo_dorado.png", logo) + s(6f)
            t = texto(p.titulo.ifBlank { "Nuestros servicios" }, t, pinyon, if (historia) 100f else if (muchos) 66f else 76f, Colores.ORO_BRILLO, maxLineas = 1, degradado = true, interlineado = 1.1f) + s(2f)
            t = texto(p.etiqueta, t, jostMedia, 22f, Colores.BEIGE, espaciado = .32f, mayus = true, maxLineas = 1) + s(if (historia) 50f else 26f)
            val items = p.items.take(8)
            val conPie = p.cta.isNotBlank()
            val fin = H - s(if (conPie) (if (historia) 260f else 190f) else 90f)
            if (items.isEmpty()) { texto("Elige los servicios de la carta", (t + fin) / 2, jost, 34f, Colores.BEIGE, maxLineas = 1); pie(p.cta, H - s(if (historia) 150f else 118f)); return }
            val filas = (items.size + 1) / 2
            val gap = s(if (muchos) 16f else 22f)
            val margen = 92f; val anchoCol = (1080f - 2 * margen - 22f) / 2
            val altoFila = ((fin - t) - gap * (filas - 1)) / filas
            val altoTile = minOf(altoFila, s(if (historia) 300f else 250f))
            val inicioY = t + ((fin - t) - (altoTile * filas + gap * (filas - 1))) / 2
            items.forEachIndexed { i, it ->
                val fila = i / 2; val col = i % 2
                val solo = items.size % 2 == 1 && i == items.size - 1
                val x0 = if (solo) (1080f - anchoCol) / 2 else margen + col * (anchoCol + 22f)
                val top = inicioY + fila * (altoTile + gap)
                val r = RectF(s(x0), top, s(x0 + anchoCol), top + altoTile)
                c.drawRoundRect(r, s(28f), s(28f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33081A2C; setShadowLayer(s(12f), 0f, s(4f), 0x44000000) })
                c.drawRoundRect(r, s(28f), s(28f), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(2f); alpha = 190 })
                val rad = minOf(altoTile * .4f, s(78f))
                val cx = r.left + s(22f) + rad
                circulo(it, cx, r.centerY(), rad)
                val txtIzq = (cx + rad + s(20f)) / sx
                val txtAncho = (r.right / sx) - txtIzq - 18f
                // Nombre arriba y precio abajo («desde» en la misma línea); se mide el bloque para centrarlo en la tarjeta.
                val tamNom = if (historia) 38f else 34f; val tamPre = if (historia) 46f else 42f
                val altoNom = texto(it.nombre, 0f, cormorant, tamNom, Colores.MARFIL, ancho = txtAncho, izquierda = txtIzq, maxLineas = 2, dibujar = false)
                val altoPre = if (it.precio > 0) s(6f) + s(tamPre) * 1.1f else 0f
                val ty = texto(it.nombre, r.centerY() - (altoNom + altoPre) / 2, cormorant, tamNom, Colores.MARFIL, ancho = txtAncho, izquierda = txtIzq, maxLineas = 2)
                if (it.precio > 0) {
                    val base = ty + s(6f) + s(tamPre) * .92f
                    var x = s(txtIzq)
                    if (it.desde) {
                        val tpD = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = jost; textSize = s(22f); color = Colores.BEIGE }
                        c.drawText("desde", x, base, tpD); x += tpD.measureText("desde") + s(10f)
                    }
                    val tpP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cormorant; textSize = s(tamPre); color = Colores.ORO_BRILLO }
                    val precio = com.klsbeauty.app.domain.Fmt.money(it.precio)
                    while (x + tpP.measureText(precio) > r.right - s(16f) && tpP.textSize > s(28f)) tpP.textSize *= .92f
                    c.drawText(precio, x, base, tpP)
                }
            }
            pie(p.cta, H - s(if (historia) 150f else 118f))
        }

        fun servicio(p: Pieza) {
            fondo("gamuza"); marco()
            val historia = H / W > 1.5f
            val item = p.items.firstOrNull()
            val ancho = if (historia) 700f else 560f
            val altoArco = if (historia) s(860f) else s(640f)
            val r = RectF((W - s(ancho)) / 2, s(if (historia) 170f else 96f), (W + s(ancho)) / 2, s(if (historia) 170f else 96f) + altoArco)
            val forma = arco(r)
            c.drawPath(forma, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A1D31.toInt(); setShadowLayer(s(24f), 0f, s(10f), 0x66000000) })
            c.save(); c.clipPath(forma)
            val foto = item?.foto ?: p.foto
            if (foto != null) fotoEn(foto, r) else { fondoIlustracion(r); icono(item?.icono ?: Icono.CORONA, r.centerX(), r.top + r.height() * .56f, r.width() * .3f, Colores.ORO) }
            c.restore()
            c.drawPath(forma, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(5f) })
            val fuera = RectF(r.left - s(16f), r.top - s(16f), r.right + s(16f), r.bottom + s(16f))
            c.drawPath(arco(fuera), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(1.5f); alpha = 140 })
            imagen("corona_dorado.png", 96f, r.top - s(16f) - alto("corona_dorado.png", 96f) * .55f)
            var t = fuera.bottom + s(if (historia) 56f else 34f)
            t = texto(p.etiqueta, t, jostMedia, 24f, Colores.ORO_BRILLO, espaciado = .32f, mayus = true, maxLineas = 1) + s(10f)
            t = texto(p.titulo.ifBlank { item?.nombre.orEmpty() }, t, cormorant, if (historia) 96f else 80f, Colores.MARFIL, maxLineas = 2) + s(6f)
            if (p.precio.isNotBlank()) {
                val tpN = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = jost; textSize = s(28f) }
                val tpP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cormorant; textSize = s(76f) }
                val wn = if (p.precioNota.isNotBlank()) tpN.measureText(p.precioNota) + s(14f) else 0f
                val wp = tpP.measureText(p.precio)
                val x0 = (W - wn - wp) / 2
                val base = t + s(70f)
                if (wn > 0) c.drawText(p.precioNota, x0, base, tpN.apply { color = Colores.BEIGE })
                c.drawText(p.precio, x0 + wn, base, tpP.apply { color = Colores.ORO_BRILLO })
                t = base + s(26f)
            }
            t = texto(listOf(p.subtitulo, p.detalle).filter { it.isNotBlank() }.joinToString("  ·  "), t, jost, 30f, Colores.BEIGE, ancho = 860f, maxLineas = 2, interlineado = 1.25f)
            pie(p.cta, maxOf(t + s(130f), H - s(if (historia) 150f else 118f)).coerceAtMost(H - s(80f)))
        }

        fun membresia(p: Pieza) {
            fondo("crema")
            val m = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(3f) }
            val i0 = W * .035f; c.drawRoundRect(RectF(i0, i0, W - i0, H - i0), s(26f), s(26f), m)
            val historia = H / W > 1.5f
            var t = s(if (historia) 150f else 84f)
            imagen("corona_dorado.png", 110f, t); t += alto("corona_dorado.png", 110f) + s(20f)
            t = texto(p.etiqueta.ifBlank { "Membresía Kalesa" }, t, jostMedia, 24f, Colores.ORO, espaciado = .32f, mayus = true, maxLineas = 1) + s(12f)
            t = texto(p.titulo, t, cormorant, if (historia) 104f else 88f, Colores.AZUL, maxLineas = 2) + s(8f)
            if (p.precio.isNotBlank()) {
                val tpP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cormorant; textSize = s(84f); color = Colores.ORO }
                val tpN = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = jost; textSize = s(30f); color = Colores.TINTA }
                val wp = tpP.measureText(p.precio); val wn = if (p.precioNota.isNotBlank()) tpN.measureText(p.precioNota) + s(14f) else 0f
                val x0 = (W - wp - wn) / 2; val base = t + s(76f)
                c.drawText(p.precio, x0, base, tpP); if (wn > 0) c.drawText(p.precioNota, x0 + wp + s(14f), base, tpN)
                t = base + s(if (historia) 70f else 44f)
            }
            // Lo que incluye: panel con una fila por servicio y su ilustración; el bloque se centra en el espacio libre
            val filas = p.items.take(5)
            val altoFila = s(if (historia) 140f else 116f)
            val cab = s(64f); val pad = s(26f)
            val altoPanel = if (filas.isEmpty()) 0f else cab + filas.size * altoFila + pad
            val altoBen = texto(p.subtitulo, 0f, jost, 32f, Colores.TINTA, ancho = 820f, maxLineas = 2, interlineado = 1.25f, dibujar = false)
            val altoAho = texto(p.detalle, 0f, jost, 26f, Colores.ORO, ancho = 820f, maxLineas = 2, interlineado = 1.2f, dibujar = false)
            val bloque = altoPanel + s(34f) + altoBen + s(10f) + altoAho
            val finZona = H - s(if (historia) 210f else 150f)
            t += ((finZona - t) - bloque).coerceAtLeast(0f) / 2
            if (filas.isNotEmpty()) {
                val panel = RectF(s(120f), t, W - s(120f), t + altoPanel)
                c.drawRoundRect(panel, s(30f), s(30f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDF8.toInt(); setShadowLayer(s(18f), 0f, s(6f), 0x22133551) })
                c.drawRoundRect(panel, s(30f), s(30f), Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Colores.ORO_CLARO; strokeWidth = s(2f) })
                texto("Incluye", t + s(24f), jostMedia, 22f, Colores.ORO, espaciado = .32f, mayus = true, maxLineas = 1)
                var fy = t + cab
                filas.forEach { it ->
                    val rad = altoFila * .36f
                    circulo(it, s(170f) + rad, fy + altoFila / 2, rad)
                    val izq = 170f + 2 * rad / sx + 28f
                    texto(it.nombre, fy + altoFila / 2 - s(40f) * .6f, cormorant, 40f, Colores.TINTA, ancho = 1080f - 120f - 30f - izq, izquierda = izq, maxLineas = 1)
                    fy += altoFila
                }
                t = panel.bottom
            }
            t += s(34f)
            t = texto(p.subtitulo, t, jost, 32f, Colores.TINTA, ancho = 820f, maxLineas = 2, interlineado = 1.25f) + s(10f)
            texto(p.detalle, t, jost, 26f, Colores.ORO, ancho = 820f, maxLineas = 2, interlineado = 1.2f)
            texto(p.cta, H - s(if (historia) 150f else 104f), jost, 28f, Colores.ORO, maxLineas = 2)
        }
    }
}
