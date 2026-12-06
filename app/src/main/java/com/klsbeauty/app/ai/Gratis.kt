package com.klsbeauty.app.ai

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Servicios de IA con plan gratis y API compatible con OpenAI. Cada uno tiene límites por minuto y por día:
 * cuando uno se llena, ese modelo (o esa cuenta) queda en pausa hasta que se renueve y se sigue con el siguiente.
 */
enum class Servicio(
    val titulo: String, val url: String, val consola: String, val detalle: String,
    /** En el plan gratis el servicio puede usar lo que se le manda para mejorar sus productos. */
    val entrena: Boolean
) {
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey",
        "El más capaz de los gratis: buen español y buen manejo de herramientas. La cuota diaria se renueva a medianoche de California.", true),
    GROQ("Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys",
        "Muy rápido, con modelos abiertos. Ideal para anuncios; para el gerente alcanza para unas pocas conversaciones al día.", false),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys",
        "Muchos modelos gratis (terminan en «:free»). Sin saldo da 50 pedidos al día; con una recarga única de USD 10, 1.000.", true);

    /** Modelos recomendados por tarea, en orden. Los de OpenRouter se reemplazan por los gratis que haya al conectar. */
    fun defecto(t: Tarea): List<String> = when (this) {
        GEMINI -> when (t) {
            Tarea.GERENTE -> listOf("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite")
            Tarea.ANUNCIOS -> listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.8-flash")
            Tarea.ESTRATEGIA -> listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.6-flash")
        }
        GROQ -> when (t) {
            Tarea.GERENTE -> listOf("openai/gpt-oss-120b", "llama-3.3-70b-versatile", "qwen/qwen3.8-27b")
            Tarea.ANUNCIOS -> listOf("llama-3.3-70b-versatile", "openai/gpt-oss-20b", "llama-3.1-8b-instant")
            Tarea.ESTRATEGIA -> listOf("openai/gpt-oss-120b", "minimaxai/minimax-m2.7", "llama-3.3-70b-versatile")
        }
        OPENROUTER -> when (t) {
            Tarea.GERENTE -> listOf("google/gemma-4-31b-it:free", "nvidia/nemotron-3.5-super-vl:free", "google/gemma-4-26b-a4b-it:free")
            Tarea.ANUNCIOS -> listOf("google/gemma-4-26b-a4b-it:free", "google/gemma-4-31b-it:free")
            Tarea.ESTRATEGIA -> listOf("nvidia/nemotron-3-ultra-550b-a55b:free", "google/gemma-4-31b-it:free")
        }
    }

    /** Ajustes propios de cada servicio: el razonamiento se deja bajo (sale más rápido y gasta menos cuota). */
    internal fun ajustar(cuerpo: JsonObject, modelo: String, maxTokens: Int) {
        when {
            this == GEMINI -> {
                // En Gemini 3 y 4 el razonamiento no se puede apagar y cuenta dentro de max_tokens: se deja margen.
                cuerpo.addProperty("reasoning_effort", "low"); cuerpo.addProperty("max_tokens", maxTokens + 2048)
                firmarLlamadas(cuerpo)
            }
            modelo.startsWith("openai/gpt-oss") -> { cuerpo.addProperty("reasoning_effort", "low"); cuerpo.addProperty("max_tokens", maxTokens + 1024) }
            this == GROQ && modelo.startsWith("qwen/") -> cuerpo.addProperty("reasoning_effort", "none")
        }
        if (this == OPENROUTER) cuerpo.addProperty("user", "kalesa")
        // La firma es solo de Gemini; a los demás no se les manda un campo que no conocen.
        if (this != GEMINI) cuerpo.getAsJsonArray("messages")?.forEach { m -> m.asJsonObject.getAsJsonArray("tool_calls")?.forEach { it.asJsonObject.remove("extra_content") } }
    }

    /**
     * Gemini 3 pide la «thought signature» de cada llamada a herramienta anterior. Las que respondió Gemini ya la traen;
     * las que hizo otro servicio (o un turno antiguo) llevan el valor que Google documenta para saltarse la validación.
     */
    private fun firmarLlamadas(cuerpo: JsonObject) {
        cuerpo.getAsJsonArray("messages")?.forEach { m ->
            m.asJsonObject.getAsJsonArray("tool_calls")?.forEach { t ->
                val o = t.asJsonObject
                if (o.getAsJsonObject("extra_content")?.getAsJsonObject("google")?.has("thought_signature") != true)
                    o.add("extra_content", JsonObject().apply { add("google", JsonObject().apply { addProperty("thought_signature", FIRMA_SIN_VALIDAR) }) })
            }
        }
    }

    /** Cuándo se renueva la cuota diaria de este servicio (Groq va por ventana móvil: se reintenta en una hora). */
    fun renovacion(ahora: Long): Long = when (this) {
        GEMINI -> LocalDate.now(ZoneId.of("America/Los_Angeles")).plusDays(1).atStartOfDay(ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli() + 60_000
        OPENROUTER -> LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 60_000
        GROQ -> ahora + 3_600_000
    }
}

internal const val FIRMA_SIN_VALIDAR = "skip_thought_signature_validator"

/** Qué trabajo hace la IA y en qué orden se prueban los servicios para ese trabajo. */
enum class Tarea(val titulo: String, val detalle: String, val orden: List<Servicio>) {
    GERENTE("Gerente (chat y rondas)", "Usa herramientas y razona con las cifras: primero el más capaz.",
        listOf(Servicio.GEMINI, Servicio.GROQ, Servicio.OPENROUTER)),
    ANUNCIOS("Anuncios", "Textos cortos: primero el más rápido, para no gastar la cuota del gerente.",
        listOf(Servicio.GROQ, Servicio.GEMINI, Servicio.OPENROUTER)),
    ESTRATEGIA("Plan semanal", "Una vez por semana: el modelo con más criterio que esté libre.",
        listOf(Servicio.GEMINI, Servicio.OPENROUTER, Servicio.GROQ))
}

/** Una cuenta de un servicio. La llave vive cifrada en el teléfono (ver [IaStore]). */
data class CuentaGratis(val id: String, val nombre: String, val servicio: Servicio, val key: String = "")

data class EstadoGratis(
    val activo: Boolean = false,
    val cuentas: List<CuentaGratis> = emptyList(),
    /** servicio → tarea → modelos elegidos a mano (si no hay, los recomendados) */
    val modelos: Map<Servicio, Map<Tarea, List<String>>> = emptyMap(),
    /** cuenta → modelos que esa cuenta puede usar, leídos del servicio al conectar */
    val catalogo: Map<String, List<String>> = emptyMap(),
    /** "cuenta|modelo" (o "cuenta|*" para toda la cuenta) → hasta cuándo está en pausa */
    val pausas: Map<String, Long> = emptyMap(),
    /** cuenta → modelos que no existen o no responden con herramientas */
    val noDisponibles: Map<String, Set<String>> = emptyMap(),
    /** cuenta → modelo → tokens usados desde esta app */
    val uso: Map<String, Map<String, Long>> = emptyMap(),
    /** tarea → «Servicio · modelo» que respondió la última vez */
    val ultimo: Map<Tarea, String> = emptyMap(),
    /** Cambia nombres y teléfonos de clientas por «Clienta 1», «tel-1»… antes de enviar. */
    val anonimizar: Boolean = true
) {
    val conLlave get() = cuentas.filter { it.key.isNotBlank() }
    val listo: Boolean get() = activo && conLlave.isNotEmpty()

    fun listaDe(s: Servicio, t: Tarea): List<String> = modelos[s]?.get(t)?.takeIf { it.isNotEmpty() } ?: s.defecto(t)
    fun pausaHasta(cuenta: String, modelo: String): Long = maxOf(pausas["$cuenta|$modelo"] ?: 0L, pausas["$cuenta|*"] ?: 0L)

    /** Cuenta y modelo a probar para la tarea, en orden: servicio preferido, cuentas en el orden en que se agregaron, modelos de la lista. */
    fun intentos(t: Tarea, ahora: Long = System.currentTimeMillis()): List<Pair<CuentaGratis, String>> =
        t.orden.flatMap { s ->
            conLlave.filter { it.servicio == s }.flatMap { c ->
                val cat = catalogo[c.id]?.takeIf { it.isNotEmpty() }
                listaDe(s, t).filter { m -> m !in noDisponibles[c.id].orEmpty() && (cat == null || m in cat) && pausaHasta(c.id, m) <= ahora }
                    .map { c to it }
            }
        }

    /** La próxima vez que algo vuelve a estar libre para la tarea (para decirle a la dueña cuándo). */
    fun proximaLibre(t: Tarea): Long? = t.orden.flatMap { s -> conLlave.filter { it.servicio == s }.flatMap { c -> listaDe(s, t).map { pausaHasta(c.id, it) } } }
        .filter { it > System.currentTimeMillis() }.minOrNull()

    fun aJson(): String = gson.toJson(Guardado(activo, cuentas.map { Guardada(it.id, it.nombre, it.servicio.name) },
        modelos.entries.associate { (s, m) -> s.name to m.entries.associate { (t, l) -> t.name to l } },
        catalogo, pausas.filterValues { it > System.currentTimeMillis() }, noDisponibles, uso, ultimo.mapKeys { it.key.name }, anonimizar))

    private data class Guardada(val id: String, val nombre: String, val servicio: String)
    private data class Guardado(
        val activo: Boolean, val cuentas: List<Guardada>?, val modelos: Map<String, Map<String, List<String>>>?,
        val catalogo: Map<String, List<String>>?, val pausas: Map<String, Long>?, val noDisponibles: Map<String, Set<String>>?,
        val uso: Map<String, Map<String, Long>>?, val ultimo: Map<String, String>?, val anonimizar: Boolean?
    )

    companion object {
        private val gson = Gson()
        fun deJson(json: String?, llaves: Map<String, String>): EstadoGratis {
            if (json.isNullOrBlank()) return EstadoGratis()
            val g = runCatching { gson.fromJson<Guardado>(json, object : TypeToken<Guardado>() {}.type) }.getOrNull() ?: return EstadoGratis()
            return EstadoGratis(
                activo = g.activo,
                cuentas = g.cuentas.orEmpty().mapNotNull { c -> Servicio.entries.firstOrNull { it.name == c.servicio }?.let { CuentaGratis(c.id, c.nombre, it, llaves[c.id].orEmpty()) } },
                modelos = g.modelos.orEmpty().mapNotNull { (s, m) ->
                    Servicio.entries.firstOrNull { it.name == s }?.let { sv -> sv to m.mapNotNull { (t, l) -> Tarea.entries.firstOrNull { it.name == t }?.let { it to l } }.toMap() }
                }.toMap(),
                catalogo = g.catalogo.orEmpty(), pausas = g.pausas.orEmpty(), noDisponibles = g.noDisponibles.orEmpty(), uso = g.uso.orEmpty(),
                ultimo = g.ultimo.orEmpty().mapNotNull { (k, v) -> Tarea.entries.firstOrNull { it.name == k }?.let { it to v } }.toMap(),
                anonimizar = g.anonimizar ?: true
            )
        }
    }
}

/** Por qué falló un pedido: decide si se sigue con otro modelo y qué se recuerda. */
internal enum class FalloGratis { LIMITE, LIMITE_DIARIO, LIMITE_CUENTA, NO_DISPONIBLE, LLAVE, OTRO }

internal fun clasificarFalloGratis(codigo: Int, texto: String): FalloGratis {
    val t = texto.lowercase()
    val diario = listOf("per day", "perday", "daily", "requests per day", "tokens per day", "rpd", "tpd", "free-models-per-day").any { it in t }
    return when {
        codigo == 401 || "invalid api key" in t || "api key not valid" in t || "invalid_api_key" in t || "api_key_invalid" in t || "user not found" in t -> FalloGratis.LLAVE
        "free-models-per-day" in t -> FalloGratis.LIMITE_CUENTA
        codigo == 429 || "resource_exhausted" in t || "rate limit" in t || "rate_limit" in t || "quota" in t -> if (diario) FalloGratis.LIMITE_DIARIO else FalloGratis.LIMITE
        codigo == 404 || "model_not_found" in t || "not found" in t || "does not exist" in t || "decommissioned" in t || "no endpoints found" in t ||
            "does not support tools" in t || "tool use is not supported" in t || "not supported" in t -> FalloGratis.NO_DISPONIBLE
        codigo == 403 -> FalloGratis.LLAVE
        else -> FalloGratis.OTRO
    }
}

/** Segundos de espera que sugiere el servicio («retry-after», «retryDelay: 39s», «try again in 1m20s»). */
internal fun esperaSugerida(cabecera: String?, texto: String): Long? {
    cabecera?.trim()?.toDoubleOrNull()?.let { return it.toLong().coerceAtLeast(1) }
    Regex("retry(?:delay)?\"?\\s*[:=]?\\s*\"?(\\d+(?:\\.\\d+)?)s", RegexOption.IGNORE_CASE).find(texto)?.let { return it.groupValues[1].toDouble().toLong().coerceAtLeast(1) }
    Regex("(?:retry in|try again in)\\s*(?:(\\d+)h)?(?:(\\d+)m(?!s))?(?:(\\d+(?:\\.\\d+)?)s)?", RegexOption.IGNORE_CASE).find(texto)?.let { m ->
        val (h, mi, s) = m.destructured
        val total = (h.toLongOrNull() ?: 0) * 3600 + (mi.toLongOrNull() ?: 0) * 60 + (s.toDoubleOrNull()?.toLong() ?: 0)
        if (total > 0) return total
    }
    return null
}

private data class RespuestaHttp(val codigo: Int, val texto: String, val reintentar: String?) {
    val json: JsonObject? get() = runCatching { JsonParser.parseString(texto).let { if (it.isJsonArray) it.asJsonArray.first().asJsonObject else it.asJsonObject } }.getOrNull()
    val error: String get() = json?.let { mensajeError(it) } ?: texto.take(300)
}

private suspend fun http(url: String, key: String, cuerpo: JsonObject?, tiempo: Int): RespuestaHttp = withContext(Dispatchers.IO) {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = tiempo
        setRequestProperty("Authorization", "Bearer $key")
        // OpenRouter pide identificar la app; no se manda nada de la dueña.
        setRequestProperty("HTTP-Referer", "https://github.com/jose00735/Kalesa"); setRequestProperty("X-Title", "Kalesa")
        if (cuerpo != null) { requestMethod = "POST"; doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
    }
    try {
        if (cuerpo != null) c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
        val codigo = c.responseCode
        val txt = (if (codigo in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        RespuestaHttp(codigo, txt, c.getHeaderField("retry-after"))
    } catch (e: java.io.IOException) {
        throw IaError("Sin conexión: ${e.message ?: "no se pudo conectar"}")
    } finally { c.disconnect() }
}

/**
 * Proveedor gratis: prueba servicio por servicio, cuenta por cuenta y modelo por modelo según la tarea.
 * Si uno llega a su límite lo pone en pausa hasta que se renueve y sigue con el próximo, sin que la dueña lo note.
 */
class GratisProveedor(private val ctx: Context, private val store: IaStore, private val tarea: Tarea) : Proveedor {
    override val motor = Motor.GRATIS

    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        val estado = store.gratisActual()
        if (!estado.activo) throw IaError("Los servicios gratis están apagados en Ajustes → Inteligencia artificial")
        if (estado.conLlave.isEmpty()) throw IaError("Falta conectar Gemini, Groq u OpenRouter en Ajustes → Inteligencia artificial")
        val intentos = estado.intentos(tarea)
        if (intentos.isEmpty()) throw CuotaAgotada("Los servicios gratis llegaron a su límite para ${tarea.titulo.lowercase()}" +
            (estado.proximaLibre(tarea)?.let { " hasta las ${hora(it)}" } ?: "") + ".")

        val anon = if (estado.anonimizar) Anonimizador.desde(ctx) else null
        val sis = anon?.ocultar(sistema) ?: sistema
        val msgs = anon?.let { a -> mensajes.map { a.ocultar(it) } } ?: mensajes
        var limite = false
        val errores = mutableListOf<String>()
        val llavesMalas = mutableSetOf<String>()
        for ((cuenta, modelo) in intentos) {
            if (cuenta.id in llavesMalas) continue
            val cuerpo = cuerpoOpenAi(sis, msgs, herramientas, maxTokens).apply { addProperty("model", modelo) }
            cuenta.servicio.ajustar(cuerpo, modelo, maxTokens)
            val r = http("${cuenta.servicio.url}/chat/completions", cuenta.key, cuerpo, 180_000)
            val ahora = System.currentTimeMillis()
            if (r.codigo in 200..299) {
                val resp = r.json?.let { leerOpenAi(it) }
                if (resp == null || (resp.texto.isBlank() && resp.llamadas.isEmpty())) { errores += "${cuenta.servicio.titulo} ($modelo) respondió vacío"; continue }
                store.gratisUso(cuenta.id, tarea, "${cuenta.servicio.titulo} · $modelo", modelo, resp.tokens)
                return anon?.mostrar(resp) ?: resp
            }
            val espera = esperaSugerida(r.reintentar, r.texto)
            when (clasificarFalloGratis(r.codigo, r.texto)) {
                FalloGratis.LIMITE -> { limite = true; store.gratisPausar(cuenta.id, modelo, ahora + 1000 * (espera ?: 60).coerceIn(10, 3600)) }
                FalloGratis.LIMITE_DIARIO -> { limite = true
                    store.gratisPausar(cuenta.id, modelo, if (espera != null && espera > 120) ahora + espera * 1000 else cuenta.servicio.renovacion(ahora)) }
                FalloGratis.LIMITE_CUENTA -> { limite = true; llavesMalas += cuenta.id; store.gratisPausar(cuenta.id, "*", cuenta.servicio.renovacion(ahora)) }
                FalloGratis.NO_DISPONIBLE -> store.gratisMarcar(cuenta.id, modelo)
                FalloGratis.LLAVE -> { llavesMalas += cuenta.id; errores += "${cuenta.servicio.titulo} rechazó la llave de «${cuenta.nombre}»"
                    store.gratisPausar(cuenta.id, "*", ahora + 15 * 60_000) }
                FalloGratis.OTRO -> errores += "${cuenta.servicio.titulo} ($modelo) respondió ${r.codigo}: ${r.error.take(160)}"
            }
        }
        if (limite && errores.isEmpty()) throw CuotaAgotada("Los servicios gratis llegaron a su límite para ${tarea.titulo.lowercase()}" +
            (store.gratisActual().proximaLibre(tarea)?.let { " hasta las ${hora(it)}" } ?: "") + ".")
        if (limite) throw CuotaAgotada("Sin cuota libre por ahora. ${errores.joinToString(" · ")}")
        throw IaError(errores.joinToString(" · ").ifBlank { "Ningún servicio gratis respondió" })
    }

    private fun hora(ms: Long) = java.text.SimpleDateFormat("h:mm a", java.util.Locale("es", "CO")).format(java.util.Date(ms))
}

/**
 * Revisa la llave y devuelve los modelos que esa cuenta puede usar.
 * No gasta cuota: solo lee la lista de modelos (en OpenRouter, los gratis que aceptan herramientas).
 */
suspend fun probarGratis(s: Servicio, key: String): List<String> {
    if (s == Servicio.OPENROUTER) {
        val k = http("${s.url}/key", key, null, 30_000)
        if (k.codigo == 401 || k.codigo == 403) throw IaError("OpenRouter no reconoce la llave. Revisa que la copiaste completa (empieza por sk-or-).")
        if (k.codigo !in 200..299) throw IaError("OpenRouter respondió ${k.codigo}: ${k.error}")
    }
    val r = http("${s.url}/models", key, null, 30_000)
    if (r.codigo == 401 || r.codigo == 403 || (r.codigo == 400 && "api key" in r.texto.lowercase()))
        throw IaError("${s.titulo} no reconoce la llave. Revisa que la copiaste completa.")
    if (r.codigo !in 200..299) throw IaError("${s.titulo} respondió ${r.codigo}: ${r.error}")
    val datos = r.json?.getAsJsonArray("data") ?: throw IaError("${s.titulo} no devolvió la lista de modelos")
    return datos.mapNotNull { e ->
        val o = e.asJsonObject
        val id = o.get("id")?.asString?.removePrefix("models/") ?: return@mapNotNull null
        if (s == Servicio.OPENROUTER) {
            val gratis = id.endsWith(":free")
            val herramientas = o.getAsJsonArray("supported_parameters")?.any { it.asString == "tools" } == true
            if (!gratis || !herramientas) return@mapNotNull null
        }
        id
    }
}

/** En OpenRouter los gratis cambian seguido: con el catálogo de la cuenta arma las listas de cada tarea. */
fun listasOpenRouter(catalogo: List<String>): Map<Tarea, List<String>> {
    fun puntaje(id: String) = listOf("gemma-4-31b", "nemotron-3-ultra", "nemotron-3.5-super", "qwen3", "gpt-oss-120b", "llama-4", "deepseek", "gemma-4-26b", "mistral")
        .indexOfFirst { it in id }.let { if (it < 0) 99 else it }
    val ordenados = catalogo.sortedBy { puntaje(it) }
    return Tarea.entries.associateWith { t ->
        val preferidos = Servicio.OPENROUTER.defecto(t).filter { it in catalogo }
        (preferidos + ordenados).distinct().take(4).ifEmpty { Servicio.OPENROUTER.defecto(t) }
    }
}

/**
 * Cambia nombres y teléfonos de clientas por alias antes de mandar a la nube y los devuelve al recibir,
 * también dentro de las llamadas a herramientas. El gerente razona igual; el servicio no ve datos personales.
 */
class Anonimizador(clientas: List<Triple<Long, String, String>>) {
    private val ida = mutableListOf<Pair<Regex, String>>()
    private val vuelta = mutableListOf<Pair<Regex, String>>()
    private val aliases = mutableSetOf<String>()

    init {
        // El número del alias es el id de la clienta: el mismo que el gerente ve en las cifras y usa en las herramientas.
        val porPrimerNombre = clientas.groupBy { it.second.trim().substringBefore(' ') }
        var repetido = 0
        val aliasPrimer = porPrimerNombre.mapValues { (_, l) -> if (l.size == 1) "Clienta ${l.first().first}" else "Nombre ${++repetido}" }
        clientas.forEach { (id, nombre, tel) ->
            val n = nombre.trim()
            if (' ' in n && n.length >= 5) agregar(n, "Clienta $id")
            val primero = n.substringBefore(' ')
            // El gerente recibe solo el primer nombre; si dos clientas lo comparten, se usa un alias común.
            if (primero.length >= 3 && primero.first().isUpperCase()) agregar(primero, aliasPrimer.getValue(primero))
            val digitos = tel.filter { it.isDigit() }
            if (digitos.length >= 7) { agregar(tel.trim(), "tel-$id"); if (digitos != tel.trim()) agregar(digitos, "tel-$id") }
        }
        ida.sortByDescending { it.first.pattern.length }
        vuelta.sortByDescending { it.first.pattern.length }
    }

    private fun agregar(real: String, alias: String) {
        // Un nombre de una sola palabra («Luz», «Sol») solo se cambia con mayúscula, para no tocar palabras comunes.
        val opciones = if (' ' in real) setOf(RegexOption.IGNORE_CASE) else emptySet()
        ida += Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(real) + "(?![\\p{L}\\p{N}])", opciones) to alias
        if (aliases.add(alias)) vuelta += Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(alias) + "(?![\\p{N}])") to real
    }

    fun ocultar(s: String): String = ida.fold(s) { acc, (r, a) -> r.replace(acc, Regex.escapeReplacement(a)) }
    fun mostrar(s: String): String = vuelta.fold(s) { acc, (r, real) -> r.replace(acc, Regex.escapeReplacement(real)) }

    private fun json(o: JsonObject, f: (String) -> String): JsonObject = runCatching { JsonParser.parseString(f(o.toString())).asJsonObject }.getOrDefault(o)

    fun ocultar(m: Msg) = m.copy(texto = ocultar(m.texto), llamadas = m.llamadas.map { it.copy(args = json(it.args, ::ocultar)) })
    fun mostrar(r: Respuesta) = r.copy(texto = mostrar(r.texto), llamadas = r.llamadas.map { it.copy(args = json(it.args, ::mostrar)) })

    companion object {
        suspend fun desde(ctx: Context): Anonimizador = runCatching {
            val repo = (ctx.applicationContext as com.klsbeauty.app.KlsApp).container.repo
            Anonimizador(repo.clients.list().map { Triple(it.id, it.name, it.phone) })
        }.getOrElse { Anonimizador(emptyList()) }
    }
}
