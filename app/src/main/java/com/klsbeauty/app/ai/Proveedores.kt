package com.klsbeauty.app.ai

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import java.net.HttpURLConnection
import java.net.URL

/** Un mensaje de la conversación, en un formato propio que cada motor traduce al suyo. */
data class Msg(
    val rol: String,                       // "user", "assistant" o "tool"
    val texto: String = "",
    val llamadas: List<Llamada> = emptyList(),
    val idLlamada: String? = null
)

/** [firma]: la «thought signature» de Gemini 3, que hay que devolverle tal cual en el siguiente pedido. */
data class Llamada(val id: String, val nombre: String, val args: JsonObject, val firma: String? = null)
data class Herramienta(val nombre: String, val descripcion: String, val parametros: JsonObject)
data class Respuesta(val texto: String, val llamadas: List<Llamada>, val tokens: Long = 0)

open class IaError(msg: String) : Exception(msg)
/** El motor no tiene más cuota gratis para esta tarea. */
class CuotaAgotada(msg: String) : IaError(msg)

interface Proveedor {
    val motor: Motor
    val usaHerramientas: Boolean get() = true
    suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta> = emptyList(), maxTokens: Int = 1024): Respuesta
}

fun proveedor(ctx: Context, cfg: IaConfig, motor: Motor, modeloClaude: String = cfg.claudeModelo, tarea: Tarea = Tarea.GERENTE): Proveedor {
    val p = proveedorDePrueba?.invoke(tarea) ?: proveedorSolo(ctx, cfg, motor, modeloClaude, tarea)
    return if (com.klsbeauty.app.Sonda.activa) ConSonda(p, tarea, (ctx.applicationContext as? com.klsbeauty.app.KlsApp)?.container?.ia) else p
}

/** Solo para pruebas automáticas: un motor de mentira en lugar del real. */
@Volatile var proveedorDePrueba: ((Tarea) -> Proveedor)? = null

/** Prueba beta: anota cada pedido a la IA (motor, modelo, tiempo, tokens, error). */
class ConSonda(private val p: Proveedor, private val tarea: Tarea, private val store: IaStore?) : Proveedor {
    override val motor = p.motor
    override val usaHerramientas = p.usaHerramientas
    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        val t0 = System.currentTimeMillis()
        val r = runCatching { p.chat(sistema, mensajes, herramientas, maxTokens) }
        val ms = System.currentTimeMillis() - t0
        val modelo = if (motor == Motor.GRATIS && store != null) store.gratisActual().ultimo[tarea].orEmpty() else motor.titulo
        r.onSuccess { com.klsbeauty.app.Sonda.avisar("ia", "${tarea.name} · $modelo · ${ms} ms · ${it.tokens} tokens · ${it.llamadas.size} herramientas · ${mensajes.size} mensajes") }
         .onFailure { com.klsbeauty.app.Sonda.avisar("ia_error", "${tarea.name} · ${motor.titulo} · ${ms} ms · ${it.javaClass.simpleName}: ${it.message}") }
        return r.getOrThrow()
    }
}

private fun proveedorSolo(ctx: Context, cfg: IaConfig, motor: Motor, modeloClaude: String, tarea: Tarea): Proveedor {
    val store = (ctx.applicationContext as com.klsbeauty.app.KlsApp).container.ia
    return when (motor) {
        Motor.LOCAL -> LocalProveedor(cfg.localUrl, cfg.localToken)
        Motor.CLAUDE -> ConTope(ClaudeProveedor(cfg.claudeKey, modeloClaude), store, cfg.topeSemanal)
        Motor.NANO -> NanoProveedor(ctx)
        // Cuando todos los servicios gratis llegan a su límite para la tarea, sigue la PC (si está emparejada): gratis igual.
        Motor.GRATIS -> GratisProveedor(ctx, store, tarea).let { g -> if (cfg.localListo) ConRespaldo(g, LocalProveedor(cfg.localUrl, cfg.localToken)) else g }
    }
}

/** Usa el respaldo solo cuando el principal se quedó sin cuota (no por errores de red o de llave). */
class ConRespaldo(private val p: Proveedor, private val respaldo: Proveedor) : Proveedor {
    override val motor = p.motor
    override val usaHerramientas = p.usaHerramientas
    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta =
        try { p.chat(sistema, mensajes, herramientas, maxTokens) }
        catch (e: CuotaAgotada) { respaldo.chat(sistema, mensajes, herramientas, maxTokens) }
}

/** Cuenta los tokens de Claude y se niega a seguir cuando se llega al tope semanal. */
class ConTope(private val p: Proveedor, private val store: IaStore, private val tope: Int) : Proveedor {
    override val motor = p.motor
    override val usaHerramientas = p.usaHerramientas
    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        if (tope > 0 && store.usoSemanal.first() >= tope) throw IaError("Se alcanzó el tope semanal de Claude (${tope / 1000} mil tokens). Sigo con la IA local o con las reglas.")
        val r = p.chat(sistema, mensajes, herramientas, maxTokens)
        store.sumarUso(r.tokens)
        return r
    }
}

/** Elige el motor que de verdad puede responder: el preferido o, si no está listo o llegó al tope, la IA local. */
suspend fun motorUtil(cfg: IaConfig, preferido: Motor, store: IaStore): Motor? {
    val tope = preferido == Motor.CLAUDE && cfg.topeSemanal > 0 && store.usoSemanal.first() >= cfg.topeSemanal
    if (cfg.listo(preferido) && !tope) return preferido
    return listOf(Motor.GRATIS, Motor.LOCAL, Motor.CLAUDE).firstOrNull { it != preferido && cfg.listo(it) &&
        !(it == Motor.CLAUDE && cfg.topeSemanal > 0 && store.usoSemanal.first() >= cfg.topeSemanal) }
}

internal suspend fun postJson(url: String, cuerpo: JsonObject, cabeceras: Map<String, String>, tiempo: Int = 180_000): Pair<Int, JsonObject> =
    withContext(Dispatchers.IO) {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = tiempo
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            cabeceras.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
            val codigo = c.responseCode
            val txt = (if (codigo in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
            codigo to (runCatching { JsonParser.parseString(txt).asJsonObject }.getOrElse { JsonObject().apply { addProperty("error", txt.take(300)) } })
        } catch (e: java.io.IOException) {
            throw IaError("Sin conexión: ${e.message ?: "no se pudo conectar"}")
        } finally { c.disconnect() }
    }

internal fun mensajeError(j: JsonObject): String =
    j.get("error")?.let { if (it.isJsonObject) it.asJsonObject.get("message")?.asString else it.asString } ?: j.toString().take(200)

/** Claude (API de Anthropic). */
class ClaudeProveedor(private val key: String, private val modelo: String) : Proveedor {
    override val motor = Motor.CLAUDE

    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        if (key.isBlank()) throw IaError("Falta conectar Claude en Ajustes → Inteligencia artificial")
        val msgs = JsonArray()
        var resultados: JsonArray? = null
        fun cerrarResultados() { resultados?.let { r -> msgs.add(JsonObject().apply { addProperty("role", "user"); add("content", r) }) }; resultados = null }
        for (m in mensajes) {
            when (m.rol) {
                "tool" -> {
                    if (resultados == null) resultados = JsonArray()
                    resultados!!.add(JsonObject().apply { addProperty("type", "tool_result"); addProperty("tool_use_id", m.idLlamada); addProperty("content", m.texto) })
                }
                "assistant" -> {
                    cerrarResultados()
                    val contenido = JsonArray()
                    if (m.texto.isNotBlank()) contenido.add(JsonObject().apply { addProperty("type", "text"); addProperty("text", m.texto) })
                    m.llamadas.forEach { l -> contenido.add(JsonObject().apply { addProperty("type", "tool_use"); addProperty("id", l.id); addProperty("name", l.nombre); add("input", l.args) }) }
                    msgs.add(JsonObject().apply { addProperty("role", "assistant"); add("content", contenido) })
                }
                else -> { cerrarResultados(); msgs.add(JsonObject().apply { addProperty("role", "user"); addProperty("content", m.texto) }) }
            }
        }
        cerrarResultados()
        val cuerpo = JsonObject().apply {
            addProperty("model", modelo); addProperty("max_tokens", maxTokens); addProperty("system", sistema); add("messages", msgs)
            if (herramientas.isNotEmpty()) add("tools", JsonArray().apply {
                herramientas.forEach { h -> add(JsonObject().apply { addProperty("name", h.nombre); addProperty("description", h.descripcion); add("input_schema", h.parametros) }) }
            })
        }
        val (codigo, r) = postJson("https://api.anthropic.com/v1/messages", cuerpo,
            mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"))
        if (codigo == 401) throw IaError("Claude rechazó la llave. Revísala en Ajustes → Inteligencia artificial.")
        if (codigo == 402 || (codigo == 400 && mensajeError(r).contains("credit", true))) throw IaError("Tu cuenta de Claude no tiene saldo. Recárgala en la consola de Claude.")
        if (codigo !in 200..299) throw IaError("Claude respondió $codigo: ${mensajeError(r)}")
        val texto = StringBuilder(); val llamadas = mutableListOf<Llamada>()
        r.getAsJsonArray("content")?.forEach { b ->
            val o = b.asJsonObject
            when (o.get("type")?.asString) {
                "text" -> texto.append(o.get("text").asString)
                "tool_use" -> llamadas += Llamada(o.get("id").asString, o.get("name").asString, o.getAsJsonObject("input") ?: JsonObject())
            }
        }
        val u = r.getAsJsonObject("usage")
        val tokens = (u?.get("input_tokens")?.asLong ?: 0) + (u?.get("output_tokens")?.asLong ?: 0) +
            (u?.get("cache_read_input_tokens")?.asLong ?: 0) + (u?.get("cache_creation_input_tokens")?.asLong ?: 0)
        return Respuesta(texto.toString().trim(), llamadas, tokens)
    }
}

/** Estación de IA en la PC (llama.cpp, formato compatible con OpenAI). */
class LocalProveedor(private val url: String, private val token: String) : Proveedor {
    override val motor = Motor.LOCAL

    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        if (url.isBlank() || token.isBlank()) throw IaError("Falta emparejar la PC en Ajustes → Inteligencia artificial")
        val cuerpo = cuerpoOpenAi(sistema, mensajes, herramientas, maxTokens).apply {
            add("chat_template_kwargs", JsonObject().apply { addProperty("enable_thinking", false) })
        }
        // En el chat: la respuesta por partes, para ir mostrándola mientras se escribe.
        kotlin.coroutines.coroutineContext[EnVivo]?.let { vivo -> return porPartes(cuerpo, vivo) }
        val (codigo, r) = postJson("${url.trimEnd('/')}/v1/chat/completions", cuerpo, mapOf("Authorization" to "Bearer $token"), 300_000)
        if (codigo == 401) throw IaError("La PC no reconoce este teléfono. Empareja otra vez en Ajustes → Inteligencia artificial.")
        if (codigo == 503) throw IaError("El modelo de la PC todavía está cargando. Intenta en un momento.")
        if (codigo !in 200..299) throw IaError("La PC respondió $codigo: ${mensajeError(r)}")
        return leerOpenAi(r) ?: throw IaError("Respuesta vacía de la PC")
    }

    /**
     * Pide la respuesta en partes (SSE) y va avisando el texto acumulado. La espera es por
     * parte y no por la respuesta entera: un modelo lento ya no corta por tiempo mientras escriba.
     */
    private suspend fun porPartes(cuerpo: JsonObject, vivo: EnVivo): Respuesta = withContext(Dispatchers.IO) {
        cuerpo.addProperty("stream", true)
        val c = (URL("${url.trimEnd('/')}/v1/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 600_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
            val codigo = c.responseCode
            if (codigo !in 200..299) {
                val txt = c.errorStream?.bufferedReader()?.use { it.readText() } ?: "{}"
                val r = runCatching { JsonParser.parseString(txt).asJsonObject }.getOrElse { JsonObject().apply { addProperty("error", txt.take(300)) } }
                if (codigo == 401) throw IaError("La PC no reconoce este teléfono. Empareja otra vez en Ajustes → Inteligencia artificial.")
                if (codigo == 503) throw IaError("El modelo de la PC todavía está cargando o se detuvo desde la estación. Intenta en un momento.")
                throw IaError("La PC respondió $codigo: ${mensajeError(r)}")
            }
            val partes = LectorPartes()
            c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lineas ->
                for (l in lineas) {
                    ensureActive()
                    if (partes.linea(l)) vivo.alEscribir(partes.visible())
                }
            }
            partes.respuesta() ?: throw IaError("Respuesta vacía de la PC")
        } catch (e: java.io.IOException) {
            throw IaError("Se cortó la conexión con la PC: ${e.message ?: "sin detalles"}")
        } finally { c.disconnect() }
    }
}

/** Arma una respuesta OpenAI a partir de sus partes (`data: {...}`), con texto y herramientas. */
internal class LectorPartes {
    private val texto = StringBuilder()
    private class Parcial(var id: String = "", val nombre: StringBuilder = StringBuilder(), val args: StringBuilder = StringBuilder())
    private val llamadas = sortedMapOf<Int, Parcial>()
    private var tokens = 0L
    private var algo = false

    /** true si cambió el texto visible. */
    fun linea(l: String): Boolean {
        val datos = l.trim().removePrefix("data:").trim().takeIf { l.trim().startsWith("data:") } ?: return false
        if (datos.isEmpty() || datos == "[DONE]") return false
        val o = runCatching { JsonParser.parseString(datos).asJsonObject }.getOrNull() ?: return false
        o.get("error")?.let { throw IaError("La PC respondió con un error: ${mensajeError(o)}") }
        o.getAsJsonObject("usage")?.let { u -> tokens = (u.get("prompt_tokens")?.asLong ?: 0) + (u.get("completion_tokens")?.asLong ?: 0) }
        val d = o.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject?.getAsJsonObject("delta") ?: return false
        var cambio = false
        d.get("content")?.takeIf { !it.isJsonNull }?.asString?.let { if (it.isNotEmpty()) { texto.append(it); cambio = true; algo = true } }
        d.getAsJsonArray("tool_calls")?.forEach { t ->
            val x = t.asJsonObject
            val p = llamadas.getOrPut(x.get("index")?.asInt ?: 0) { Parcial() }
            x.get("id")?.takeIf { !it.isJsonNull }?.asString?.let { p.id = it }
            x.getAsJsonObject("function")?.let { f ->
                f.get("name")?.takeIf { !it.isJsonNull }?.asString?.let { p.nombre.append(it) }
                f.get("arguments")?.takeIf { !it.isJsonNull }?.asString?.let { p.args.append(it) }
            }
            algo = true
        }
        return cambio
    }

    /** El texto tal como se ve (sin el razonamiento entre <think>). */
    fun visible(): String = texto.toString().replace(Regex("(?s)<think>.*?(</think>|$)"), "").trimStart()

    fun respuesta(): Respuesta? {
        if (!algo) return null
        val ll = llamadas.entries.map { (i, p) ->
            Llamada(p.id.ifBlank { "llamada_$i" }, p.nombre.toString(),
                runCatching { JsonParser.parseString(p.args.toString().ifBlank { "{}" }).asJsonObject }.getOrElse { JsonObject() })
        }
        return Respuesta(visible().trim(), ll, tokens)
    }
}

/** Pregunta a la PC si está en línea (no hace falta token). */
suspend fun infoEstacion(url: String): JsonObject? = withContext(Dispatchers.IO) {
    runCatching {
        val c = (URL("${url.trimEnd('/')}/kalesa/info").openConnection() as HttpURLConnection).apply { connectTimeout = 4000; readTimeout = 4000 }
        c.inputStream.bufferedReader().use { JsonParser.parseString(it.readText()).asJsonObject }
    }.getOrNull()
}

/** Empareja con el código de 6 números; devuelve (token, nombre de la PC). */
suspend fun emparejar(url: String, codigo: String, dispositivo: String): Pair<String, String> {
    val (c, r) = postJson("${url.trimEnd('/')}/kalesa/emparejar",
        JsonObject().apply { addProperty("codigo", codigo.filter { it.isDigit() }); addProperty("dispositivo", dispositivo) },
        emptyMap(), 10_000)
    if (c != 200) throw IaError(mensajeError(r))
    return r.get("token").asString to (r.get("nombre")?.asString ?: "PC")
}

/** Bucle de agente: el modelo pide herramientas, la app las ejecuta y le devuelve los resultados. */
suspend fun conversar(
    p: Proveedor, sistema: String, historial: List<Msg>, herramientas: List<Herramienta>,
    ejecutar: suspend (Llamada) -> String, maxPasos: Int = 6
): Pair<String, List<Msg>> {
    val msgs = historial.toMutableList()
    // Consultas ya hechas en este pedido (nombre + argumentos): no se repiten hasta que algo cambie datos.
    val vistas = mutableMapOf<String, String>()
    repeat(maxPasos) {
        val r = p.chat(sistema, msgs, if (p.usaHerramientas) herramientas else emptyList())
        msgs += Msg("assistant", r.texto, r.llamadas)
        if (r.llamadas.isEmpty()) return r.texto to msgs
        for (l in r.llamadas) {
            val clave = l.nombre + l.args.toString()
            val previa = vistas[clave]
            val salida = if (previa != null) "Ya consultaste esto en este pedido; no lo repitas. Resultado de antes:\n$previa"
                else runCatching { ejecutar(l) }.getOrElse { "Error: ${it.message}" }.also {
                    if (l.nombre in CONSULTAS) vistas[clave] = it else vistas.clear()
                }
            msgs += Msg("tool", salida, idLlamada = l.id)
        }
    }
    // Se acabaron los pasos: una última vuelta sin herramientas para que cierre con lo que ya tiene.
    val cierre = runCatching {
        p.chat(sistema, msgs + Msg("user", "Ya no puedes usar más herramientas. Responde ahora con lo que ya averiguaste."), emptyList())
    }.getOrNull()?.texto?.trim().orEmpty()
    if (cierre.isNotBlank()) return cierre to (msgs + Msg("assistant", cierre))
    return "No terminé de procesar el pedido; intenta preguntarlo más simple." to msgs
}

/** Herramientas que solo leen: repetirlas con los mismos argumentos no aporta nada. */
internal val CONSULTAS = setOf(
    "cuota_del_mes", "resumen_hoy", "resumen_mes", "ventas_por_servicio", "ventas_por_dia_semana", "huecos_agenda",
    "buscar_clienta", "clientas_top", "clientas_en_riesgo", "retencion", "inventario_alertas", "proximas_citas",
    "servicios", "competencia", "comparar_periodos", "memoria", "ruta_del_negocio", "calendario_comercial",
    "manual_estrategias", "tablero", "membresias", "por_aclarar", "uso_de_la_app", "ver_datos",
    "cambios_recientes", "borrados_recientes"
)

/** Extrae el primer objeto JSON de un texto (los modelos a veces lo rodean de explicaciones). */
fun extraerJson(texto: String): JsonObject? {
    val i = texto.indexOf('{'); val f = texto.lastIndexOf('}')
    if (i < 0 || f <= i) return null
    return runCatching { JsonParser.parseString(texto.substring(i, f + 1)).asJsonObject }.getOrNull()
}

/** Arma el pedido en formato OpenAI (la Estación y los servicios gratis lo entienden igual). */
internal fun cuerpoOpenAi(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): JsonObject {
    val msgs = JsonArray().apply { add(JsonObject().apply { addProperty("role", "system"); addProperty("content", sistema) }) }
    for (m in mensajes) msgs.add(JsonObject().apply {
        when (m.rol) {
            "tool" -> { addProperty("role", "tool"); addProperty("tool_call_id", m.idLlamada); addProperty("content", m.texto) }
            "assistant" -> {
                addProperty("role", "assistant"); addProperty("content", m.texto)
                if (m.llamadas.isNotEmpty()) add("tool_calls", JsonArray().apply {
                    m.llamadas.forEach { l -> add(JsonObject().apply {
                        addProperty("id", l.id); addProperty("type", "function")
                        add("function", JsonObject().apply { addProperty("name", l.nombre); addProperty("arguments", l.args.toString()) })
                        l.firma?.let { f -> add("extra_content", JsonObject().apply { add("google", JsonObject().apply { addProperty("thought_signature", f) }) }) }
                    }) }
                })
            }
            else -> { addProperty("role", "user"); addProperty("content", m.texto) }
        }
    })
    return JsonObject().apply {
        add("messages", msgs); addProperty("max_tokens", maxTokens); addProperty("temperature", 0.4)
        if (herramientas.isNotEmpty()) add("tools", JsonArray().apply {
            herramientas.forEach { h -> add(JsonObject().apply {
                addProperty("type", "function")
                add("function", JsonObject().apply { addProperty("name", h.nombre); addProperty("description", h.descripcion); add("parameters", h.parametros) })
            }) }
        })
    }
}

/** Lee una respuesta en formato OpenAI: texto, llamadas a herramientas y tokens. */
internal fun leerOpenAi(r: JsonObject): Respuesta? {
    val m = r.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject?.getAsJsonObject("message") ?: return null
    val llamadas = m.getAsJsonArray("tool_calls")?.mapIndexed { i, t ->
        val f = t.asJsonObject.getAsJsonObject("function")
        val firma = runCatching { t.asJsonObject.getAsJsonObject("extra_content")?.getAsJsonObject("google")?.get("thought_signature")?.asString }.getOrNull()
        Llamada(t.asJsonObject.get("id")?.asString ?: "llamada_$i", f.get("name").asString,
            runCatching { JsonParser.parseString(f.get("arguments").asString).asJsonObject }.getOrElse { JsonObject() }, firma)
    } ?: emptyList()
    val texto = m.get("content")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
    val u = r.getAsJsonObject("usage")
    val tokens = (u?.get("prompt_tokens")?.asLong ?: 0) + (u?.get("completion_tokens")?.asLong ?: 0)
    return Respuesta(texto.replace(Regex("(?s)<think>.*?</think>"), "").trim(), llamadas, tokens)
}
