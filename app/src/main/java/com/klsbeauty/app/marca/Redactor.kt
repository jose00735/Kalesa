package com.klsbeauty.app.marca

import android.content.Context
import com.klsbeauty.app.ai.*
import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import java.text.Normalizer

/** Lo que pidió la dueña convertido en una pieza, más el texto para acompañar la publicación. */
data class Borrador(val pieza: Pieza, val caption: String, val servicio: ServiceEntity?, val descuento: Int?, val ajustes: List<String>, val motor: String)

/** Cómo queda un descuento frente al margen del servicio. */
data class Revision(val nivel: Int, val texto: String) // 0 bien · 1 cuidado · 2 pierdes plata

object Marca {
    const val LIM_ETIQUETA = 30; const val LIM_TITULO = 32; const val LIM_SUB = 70; const val LIM_DETALLE = 90
    val HASHTAGS = "#Kalesa #KalesaBellezaIntegral #SantaMarta #UñasSantaMarta"

    private val emoji = Regex("[\\p{So}\\p{Cn}\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")
    private val reemplazos = listOf(
        Regex("\\bbarat[oa]s?\\b", RegexOption.IGNORE_CASE) to "a precio especial",
        Regex("\\bganga\\b", RegexOption.IGNORE_CASE) to "oportunidad",
        Regex("\\bremate\\b", RegexOption.IGNORE_CASE) to "promoción",
        Regex("\\blow ?cost\\b", RegexOption.IGNORE_CASE) to "precio especial"
    )

    /** Aplica las reglas de la marca a cada campo y cuenta qué se cambió. */
    fun ajustar(p: Pieza, tel: String, ig: String): Pair<Pieza, List<String>> {
        val notas = mutableListOf<String>()
        fun limpiar(t: String, lim: Int, nombre: String, mayusOk: Boolean = false): String {
            var x = t.trim().replace(Regex("\\s+"), " ")
            val sinEmoji = emoji.replace(x, "").trim()
            if (sinEmoji != x) { notas += "Quité los emojis del $nombre (en el diseño no van; sí en el texto de la publicación)"; x = sinEmoji }
            reemplazos.forEach { (r, v) -> if (r.containsMatchIn(x)) { notas += "Cambié «${r.find(x)!!.value}» por «$v» en el $nombre"; x = r.replace(x, v) } }
            if (Regex("!{2,}").containsMatchIn(x)) { x = x.replace(Regex("!{2,}"), "!"); notas += "Dejé un solo signo de admiración en el $nombre" }
            if (!mayusOk && x.length > 5 && x == x.uppercase() && x.any { it.isLetter() }) {
                x = x.lowercase().replaceFirstChar { it.uppercase() }; notas += "Pasé el $nombre a minúsculas (las mayúsculas sostenidas no son de la marca)"
            }
            if (x.length > lim) { x = x.take(lim).substringBeforeLast(' ').trimEnd(',', '.', ';', ' '); notas += "Acorté el $nombre a $lim caracteres" }
            return x
        }
        var q = p.copy(
            etiqueta = limpiar(p.etiqueta, LIM_ETIQUETA, "rótulo", mayusOk = true),
            titulo = limpiar(p.titulo, LIM_TITULO, "título"),
            subtitulo = limpiar(p.subtitulo, LIM_SUB, "subtítulo"),
            detalle = limpiar(p.detalle, LIM_DETALLE, "detalle")
        )
        val contacto = buildList { if (tel.isNotBlank()) add("Agenda por WhatsApp $tel"); if (ig.isNotBlank()) add(ig) }.joinToString(" · ")
        q = q.copy(cta = contacto.ifBlank { "Agenda tu cita por WhatsApp" })
        if (tel.isBlank()) notas += "Falta tu número de WhatsApp: agrégalo abajo para que salga en todos los anuncios"
        return q to notas.distinct()
    }

    /** Revisa un descuento contra el costo real del servicio. */
    fun revisar(sv: ServiceEntity, pct: Int, s: BusinessSettings): Revision {
        val nuevo = sv.price * (100 - pct) / 100.0
        val ganancia = nuevo - sv.supplyCost - nuevo * s.variableCostPct / 100.0
        val minimo = sv.supplyCost / (0.70 - s.variableCostPct / 100.0)
        val maxPct = ((1 - minimo / sv.price) * 100).toInt().coerceIn(0, 90)
        return when {
            ganancia <= 0 -> Revision(2, "Con $pct % el ${sv.name} queda en ${Fmt.money(nuevo)} y pierdes ${Fmt.money(-ganancia)} por servicio. Para no perder, el descuento máximo es $maxPct %.")
            ganancia / nuevo < 0.30 -> Revision(1, "Con $pct % te quedan ${Fmt.money(ganancia)} por ${sv.name} (${(ganancia / nuevo * 100).toInt()} % del precio). Sirve para atraer clientas un día, no para siempre. Lo sano: hasta $maxPct %.")
            else -> Revision(0, "Con $pct % el ${sv.name} queda en ${Fmt.money(nuevo)} y aún te deja ${Fmt.money(ganancia)} ✓")
        }
    }

    private fun sinTildes(t: String) = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    /** Busca el servicio que menciona el pedido (por nombre, categoría o palabras comunes). */
    fun servicioDe(pedido: String, servicios: List<ServiceEntity>): ServiceEntity? {
        val p = sinTildes(pedido)
        servicios.filter { it.active }.sortedByDescending { it.name.length }.firstOrNull { p.contains(sinTildes(it.name)) }?.let { return it }
        val pistas = mapOf("pedicure" to "pedicure", "manicure" to "manicure", "semipermanente" to "semipermanente", "polygel" to "polygel",
            "acrilic" to "acril", "ceja" to "ceja", "pestan" to "pesta", "tinte" to "tinte", "color" to "color", "una" to "manicure")
        for ((k, v) in pistas) if (p.contains(k)) servicios.firstOrNull { it.active && sinTildes(it.name).contains(v) }?.let { return it }
        return null
    }

    /** Sin IA: arma el anuncio con reglas a partir del pedido escrito. */
    fun plantillaFija(pedido: String, servicios: List<ServiceEntity>): Borrador {
        val pct = Regex("(\\d{1,2})\\s*%").find(pedido)?.groupValues?.get(1)?.toIntOrNull()
        val sv = servicioDe(pedido, servicios)
        val p = sinTildes(pedido)
        val cuando = when { p.contains("hoy") -> "Solo hoy"; p.contains("manana") -> "Solo mañana"; p.contains("semana") -> "Esta semana"; p.contains("fin de semana") -> "Este fin de semana"; else -> "Promoción" }
        val que = sv?.category?.lowercase()?.let { if (it.startsWith("uñ")) "uñas" else it } ?: Regex("en ([a-záéíóúñ ]{3,25})").find(pedido.lowercase())?.groupValues?.get(1)?.trim() ?: "tu servicio favorito"
        val titulo = if (pct != null) "$pct % en $que" else "Consiéntete con $que"
        val sub = sv?.let { if (pct != null) "${it.name}: antes ${Fmt.money(it.price)}, ahora ${Fmt.money(it.price * (100 - pct) / 100)}" else it.name } ?: "Te esperamos en Kalesa"
        val pieza = Pieza(Plantilla.PROMO, cuando, titulo, sub, "Cupos limitados · aparta tu cita")
        val caption = "✨ ${cuando}: ${titulo.replaceFirstChar { it.lowercase() }} en Kalesa Belleza Integral. Escríbenos y aparta tu cita 💛\n\n$HASHTAGS"
        return Borrador(pieza, caption, sv, pct, emptyList(), "Plantilla fija")
    }

    private fun sistema(servicios: List<ServiceEntity>) = """
Eres la redactora de Kalesa Belleza Integral, salón de uñas, color y belleza integral en Santa Marta.
Voz de la marca: cálida, elegante y cercana; español de Colombia; sin groserías, sin mayúsculas sostenidas, sin la palabra "barato".
Devuelve SOLO un objeto JSON, sin explicaciones, con estas claves:
{"plantilla":"PROMO|AVISO|LEMA|SERVICIO|CARTA","etiqueta":"rótulo corto (máx 28)","titulo":"máx 30 caracteres","subtitulo":"máx 60","detalle":"máx 80","servicio":"nombre exacto de un servicio o vacío","descuento":número o null,"caption":"texto para la publicación, 2 a 4 líneas, máx 2 emojis"}
Usa PROMO para descuentos y promociones, AVISO para noticias (horarios, cierres, novedades), LEMA para frases inspiradoras, SERVICIO para mostrar un servicio con su foto y precio (pon su nombre exacto en "servicio") y CARTA para una lista de precios con varios servicios (en CARTA el título es corto, por ejemplo "Nuestros servicios").
Servicios: ${servicios.filter { it.active }.joinToString(", ") { "${it.name} (${Fmt.money(it.price)})" }}
""".trimIndent()

    /**
     * La IA sugiere cómo buscar fotos que muestren el servicio (no solo que lo nombren).
     * Devuelve (etiqueta en español, consulta en inglés); si no hay IA o falla, las sugerencias fijas.
     */
    suspend fun sugerirBusquedas(ctx: Context, cfg: IaConfig, anuncio: String, categoria: String = ""): List<Pair<String, String>> {
        val fijas = FotosWeb.sugerencias(anuncio, categoria)
        if (!cfg.listo(cfg.anuncios)) return fijas
        val sistema = """
Eres directora de arte de un salón de belleza. Sugiere búsquedas para encontrar fotos libres (Openverse/Pexels) que MUESTREN el servicio del anuncio:
manos con uñas terminadas, cejas diseñadas, pestañas, cabello con color… Elegantes, luz natural, tonos cálidos; mejor detalles que rostros.
Devuelve SOLO JSON: {"busquedas":[{"etiqueta":"en español, máx 22 caracteres","consulta":"in English, 2 a 4 palabras"}]} con 5 búsquedas distintas.
""".trimIndent()
        val r = runCatching { proveedor(ctx, cfg, cfg.anuncios, tarea = Tarea.ANUNCIOS).chat(sistema, listOf(Msg("user", "Anuncio: $anuncio")), maxTokens = 300) }.getOrNull()
        val l = r?.texto?.let { extraerJson(it) }?.getAsJsonArray("busquedas")?.mapNotNull { e ->
            runCatching { val o = e.asJsonObject; o.get("etiqueta").asString.take(24) to o.get("consulta").asString.take(60) }.getOrNull()
        }.orEmpty().filter { it.second.isNotBlank() }
        return (l + fijas).distinctBy { it.second.lowercase() }.take(8)
    }

    /** Pide el anuncio a la IA elegida; si falla o no devuelve JSON, usa la plantilla fija. */
    suspend fun redactar(ctx: Context, cfg: IaConfig, pedido: String, servicios: List<ServiceEntity>): Borrador {
        val fijo = plantillaFija(pedido, servicios)
        val p = proveedor(ctx, cfg, cfg.anuncios, tarea = Tarea.ANUNCIOS)
        val r = runCatching { p.chat(sistema(servicios), listOf(Msg("user", pedido)), maxTokens = if (cfg.anuncios == Motor.NANO) 256 else 500) }
        val j = r.getOrNull()?.texto?.let { extraerJson(it) }
            ?: return fijo.copy(ajustes = listOf(r.exceptionOrNull()?.message?.let { "La IA no respondió ($it); usé la plantilla fija" } ?: "La IA no devolvió un formato válido; usé la plantilla fija"))
        fun t(k: String) = j.get(k)?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val plantilla = runCatching { Plantilla.valueOf(t("plantilla").uppercase()) }.getOrDefault(Plantilla.PROMO)
        val sv = servicios.firstOrNull { it.name.equals(t("servicio"), true) } ?: fijo.servicio
        val pct = j.get("descuento")?.takeIf { !it.isJsonNull }?.asString?.filter { it.isDigit() }?.toIntOrNull() ?: fijo.descuento
        val caption = t("caption").ifBlank { fijo.caption }.let { if (it.contains("#")) it else "$it\n\n$HASHTAGS" }
        return Borrador(
            Pieza(plantilla, t("etiqueta").ifBlank { fijo.pieza.etiqueta }, t("titulo").ifBlank { fijo.pieza.titulo }, t("subtitulo"), t("detalle")),
            caption, sv, pct, emptyList(), cfg.anuncios.titulo
        )
    }
}
