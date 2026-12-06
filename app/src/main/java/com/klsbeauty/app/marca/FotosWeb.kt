package com.klsbeauty.app.marca

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fotos de internet para los anuncios. Solo licencias que permiten uso comercial:
 * Openverse (sin llave; dominio público, CC0 y CC BY, esta última con crédito al autor) o Pexels (con llave gratis, sin crédito obligatorio).
 */
object FotosWeb {
    data class Foto(
        val id: String, val miniatura: String, val url: String, val autor: String,
        val licencia: String, val fuente: String, val pagina: String, val ancho: Int, val alto: Int
    ) {
        /** CC BY pide nombrar al autor: va pequeño en el anuncio y en el texto de la publicación. */
        val pideCredito get() = licencia.equals("by", true)
        val credito get() = if (pideCredito) "Foto: ${autor.ifBlank { "autor en $fuente" }} · CC BY" else ""
        val licenciaTexto get() = when (licencia.lowercase()) {
            "cc0" -> "CC0 · libre"; "pdm" -> "Dominio público"; "by" -> "CC BY · con crédito"; "pexels" -> "Licencia Pexels · libre"; else -> licencia
        }
    }

    private const val AGENTE = "Kalesa/1.10 (Android; app de salón)"

    private suspend fun getJson(url: String, cabeceras: Map<String, String> = emptyMap()): JsonObject = withContext(Dispatchers.IO) {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("User-Agent", AGENTE); cabeceras.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val codigo = c.responseCode
            if (codigo == 401 || codigo == 403) throw IllegalStateException("La llave de Pexels no es válida")
            if (codigo == 429) throw IllegalStateException("Muchas búsquedas seguidas; espera un minuto")
            if (codigo !in 200..299) throw IllegalStateException("El buscador respondió $codigo")
            c.inputStream.bufferedReader().use { JsonParser.parseString(it.readText()).asJsonObject }
        } catch (e: java.io.IOException) {
            throw IllegalStateException("Sin conexión a internet")
        } finally { c.disconnect() }
    }

    private fun JsonObject.txt(k: String) = get(k)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    /** Busca fotos. Con llave de Pexels usa Pexels (mejores fotos de belleza); si no, Openverse. */
    suspend fun buscar(consulta: String, llavePexels: String = ""): List<Foto> {
        val q = URLEncoder.encode(consulta.trim(), "UTF-8")
        return if (llavePexels.isNotBlank()) {
            val r = getJson("https://api.pexels.com/v1/search?query=$q&per_page=24", mapOf("Authorization" to llavePexels))
            r.getAsJsonArray("photos")?.map { it.asJsonObject }?.map { p ->
                val src = p.getAsJsonObject("src")
                Foto(p.txt("id"), src.txt("medium"), src.txt("large2x").ifBlank { src.txt("large") }, p.txt("photographer"), "pexels", "Pexels",
                    p.txt("url"), p.get("width")?.asInt ?: 0, p.get("height")?.asInt ?: 0)
            }.orEmpty()
        } else {
            val r = getJson("https://api.openverse.org/v1/images/?q=$q&license=cc0,pdm,by&category=photograph&mature=false&page_size=24")
            r.getAsJsonArray("results")?.map { it.asJsonObject }?.map { o ->
                Foto(o.txt("id"), o.txt("thumbnail").ifBlank { o.txt("url") }, o.txt("url"), o.txt("creator"), o.txt("license"),
                    o.txt("source").replaceFirstChar { it.uppercase() }, o.txt("foreign_landing_url"), o.get("width")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                    o.get("height")?.takeIf { !it.isJsonNull }?.asInt ?: 0)
            }.orEmpty()
        }.filter { it.url.isNotBlank() }
    }

    /** Descarga la foto elegida, reducida a [max] px de lado para el lienzo. */
    suspend fun descargar(url: String, max: Int = 1400): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = (URL(url).openConnection() as HttpURLConnection).run {
                connectTimeout = 10_000; readTimeout = 30_000; instanceFollowRedirects = true
                setRequestProperty("User-Agent", AGENTE)
                try { inputStream.use { it.readBytes() } } finally { disconnect() }
            }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var muestra = 1
            while (maxOf(o.outWidth, o.outHeight) / (muestra * 2) >= max) muestra *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = muestra })
        }.getOrNull()
    }

    /**
     * Búsquedas sugeridas sin IA, según el servicio o el texto del anuncio. En inglés porque así están
     * etiquetadas casi todas las fotos libres; la etiqueta dice en español qué se va a buscar.
     */
    fun sugerencias(texto: String, categoria: String = ""): List<Pair<String, String>> {
        val base = when (Icono.para(categoria, texto)) {
            Icono.UNAS -> listOf("Uñas semipermanentes" to "gel manicure nails", "Manicure" to "manicure hands", "Pedicure" to "pedicure spa feet", "Esmaltes" to "nail polish colors")
            Icono.CEJAS -> listOf("Diseño de cejas" to "eyebrow shaping", "Cejas" to "eyebrows closeup")
            Icono.PESTANAS -> listOf("Pestañas" to "eyelashes closeup", "Lifting de pestañas" to "lash lift")
            Icono.CABELLO, Icono.COLOR -> listOf("Color de cabello" to "hair color salon", "Balayage" to "balayage hair", "Peinado" to "hair styling salon")
            Icono.DEPILACION -> listOf("Depilación" to "waxing spa", "Piel suave" to "smooth skin spa")
            Icono.MAQUILLAJE -> listOf("Maquillaje" to "makeup artist", "Maquillaje social" to "makeup closeup woman")
            Icono.TRATAMIENTO -> listOf("Spa de manos" to "hand spa treatment", "Tratamiento" to "spa treatment")
            Icono.CORONA -> listOf("Salón de belleza" to "beauty salon", "Uñas" to "manicure nails")
        }
        return base + listOf("Ambiente de spa" to "spa flowers candles")
    }
}
