package com.klsbeauty.app.ai

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken

/**
 * Alibaba Cloud Model Studio (modelos Qwen) con la API compatible con OpenAI.
 * Cada modelo trae su propia cuota gratis para cuentas nuevas; con «Solo cuota gratis» encendido en la consola,
 * al agotarse responde AllocationQuota.FreeTierOnly y aquí se pasa al siguiente modelo de la lista de esa tarea.
 */
enum class RegionQwen(val titulo: String, val url: String) {
    SINGAPUR("Internacional (Singapur)", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1"),
    EEUU("Estados Unidos (Virginia)", "https://dashscope-us.aliyuncs.com/compatible-mode/v1"),
    CHINA("China continental (Pekín)", "https://dashscope.aliyuncs.com/compatible-mode/v1")
}

/** Qué trabajo hace la IA: cada uno usa los modelos que le bastan (no hace falta lo más grande para todo). */
enum class Tarea(val titulo: String, val detalle: String, val defecto: List<String>) {
    GERENTE("Gerente (chat y rondas)", "Usa herramientas y razona con las cifras: modelos medianos con buen manejo de herramientas.",
        listOf("qwen-plus", "qwen3-235b-a22b-instruct-2507", "qwen3-next-80b-a3b-instruct", "qwen3-30b-a3b-instruct-2507", "qwen-flash", "qwen-turbo")),
    ANUNCIOS("Anuncios", "Textos cortos en formato fijo: modelos pequeños y rápidos.",
        listOf("qwen-flash", "qwen-turbo", "qwen3-30b-a3b-instruct-2507", "qwen-plus")),
    ESTRATEGIA("Plan semanal", "Una vez por semana: el modelo con más criterio que quede disponible.",
        listOf("qwen3-max", "qwen-max", "qwen-plus", "qwen3-235b-a22b-instruct-2507"))
}

/** Una cuenta de Alibaba Cloud. La llave vive cifrada en el teléfono (ver [IaStore]). */
data class CuentaQwen(val id: String, val nombre: String, val region: RegionQwen = RegionQwen.SINGAPUR, val key: String = "")

/** Todo lo de Qwen: cuentas, la activa, los modelos por tarea y qué modelos se agotaron en cada cuenta. */
data class EstadoQwen(
    val activo: Boolean = false,
    val cuentas: List<CuentaQwen> = emptyList(),
    val cuentaActiva: String? = null,
    val modelos: Map<Tarea, List<String>> = Tarea.entries.associateWith { it.defecto },
    /** cuenta → modelos sin cuota gratis */
    val agotados: Map<String, Set<String>> = emptyMap(),
    /** cuenta → modelos que esa cuenta no tiene (no existen en su región o no están habilitados) */
    val noDisponibles: Map<String, Set<String>> = emptyMap(),
    /** cuenta → modelo → tokens usados desde esta app */
    val uso: Map<String, Map<String, Long>> = emptyMap(),
    /** tarea → último modelo que respondió */
    val ultimo: Map<Tarea, String> = emptyMap()
) {
    val cuenta: CuentaQwen? get() = cuentas.firstOrNull { it.id == cuentaActiva && it.key.isNotBlank() }
    fun listaDe(t: Tarea) = modelos[t]?.takeIf { it.isNotEmpty() } ?: t.defecto
    fun descartados(cuentaId: String) = agotados[cuentaId].orEmpty() + noDisponibles[cuentaId].orEmpty()
    /** Modelos que aún pueden responder esta tarea en la cuenta activa, en orden de preferencia. */
    fun disponibles(t: Tarea): List<String> = cuenta?.let { c -> listaDe(t).filter { it !in descartados(c.id) } } ?: emptyList()
    val listo: Boolean get() = activo && cuenta != null && Tarea.entries.any { disponibles(it).isNotEmpty() }

    /** Lo que se guarda (las llaves van aparte, cifradas). */
    fun aJson(): String = gson.toJson(Guardado(activo, cuentas.map { it.copy(key = "") }, cuentaActiva,
        modelos.mapKeys { it.key.name }, agotados, noDisponibles, uso, ultimo.mapKeys { it.key.name }))

    private data class Guardado(
        val activo: Boolean, val cuentas: List<CuentaQwen>, val cuentaActiva: String?, val modelos: Map<String, List<String>>,
        val agotados: Map<String, Set<String>>, val noDisponibles: Map<String, Set<String>>, val uso: Map<String, Map<String, Long>>, val ultimo: Map<String, String>?
    )

    companion object {
        private val gson = Gson()
        fun deJson(json: String?, llaves: Map<String, String>): EstadoQwen {
            if (json.isNullOrBlank()) return EstadoQwen()
            val g = runCatching { gson.fromJson<Guardado>(json, object : TypeToken<Guardado>() {}.type) }.getOrNull() ?: return EstadoQwen()
            return EstadoQwen(
                activo = g.activo,
                cuentas = g.cuentas.orEmpty().map { it.copy(region = it.region ?: RegionQwen.SINGAPUR, key = llaves[it.id].orEmpty()) },
                cuentaActiva = g.cuentaActiva,
                modelos = Tarea.entries.associateWith { t -> g.modelos?.get(t.name)?.takeIf { it.isNotEmpty() } ?: t.defecto },
                agotados = g.agotados.orEmpty(), noDisponibles = g.noDisponibles.orEmpty(), uso = g.uso.orEmpty(),
                ultimo = g.ultimo.orEmpty().mapNotNull { (k, v) -> Tarea.entries.firstOrNull { it.name == k }?.let { it to v } }.toMap()
            )
        }
    }
}

/** Por qué falló un modelo: decide si se pasa al siguiente y si se recuerda. */
internal enum class FalloQwen { AGOTADO, NO_DISPONIBLE, OCUPADO, LLAVE, DEUDA, OTRO }

internal fun clasificarFalloQwen(codigo: Int, cuerpo: JsonObject): FalloQwen {
    val e = cuerpo.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
    val txt = listOfNotNull(e?.get("code")?.takeIf { !it.isJsonNull }?.asString, e?.get("type")?.takeIf { !it.isJsonNull }?.asString,
        e?.get("message")?.takeIf { !it.isJsonNull }?.asString, cuerpo.get("code")?.takeIf { !it.isJsonNull }?.asString,
        cuerpo.get("message")?.takeIf { !it.isJsonNull }?.asString).joinToString(" ").lowercase()
    return when {
        "freetieronly" in txt || "free tier" in txt || "free quota" in txt || "allocationquota" in txt -> FalloQwen.AGOTADO
        "arrearage" in txt || "overdue" in txt -> FalloQwen.DEUDA
        codigo == 401 || "invalidapikey" in txt || "invalid api-key" in txt || "incorrect api key" in txt -> FalloQwen.LLAVE
        codigo == 404 || "model_not_found" in txt || "modelnotfound" in txt || "model not exist" in txt || "does not exist" in txt ||
            "not supported" in txt || "accessdenied" in txt || "access denied" in txt -> FalloQwen.NO_DISPONIBLE
        codigo == 429 || "throttling" in txt || "rate limit" in txt || "limit_requests" in txt -> FalloQwen.OCUPADO
        else -> FalloQwen.OTRO
    }
}

/**
 * Proveedor Qwen: prueba los modelos de la tarea en orden. Si uno agotó su cuota gratis (o la cuenta no lo tiene),
 * lo anota y sigue con el siguiente, sin que la dueña note nada.
 */
class QwenProveedor(private val store: IaStore, private val tarea: Tarea) : Proveedor {
    override val motor = Motor.QWEN

    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        val estado = store.qwenActual()
        if (!estado.activo) throw IaError("Alibaba Cloud está apagado en Ajustes → Inteligencia artificial")
        val cuenta = estado.cuenta ?: throw IaError("Falta conectar una cuenta de Alibaba Cloud en Ajustes → Inteligencia artificial")
        val modelos = estado.disponibles(tarea)
        if (modelos.isEmpty()) throw CuotaAgotada("La cuenta «${cuenta.nombre}» ya gastó la cuota gratis de todos los modelos de ${tarea.titulo.lowercase()}. Cambia de cuenta o de motor.")
        var ultimoError = ""
        for (modelo in modelos) {
            val cuerpo = cuerpoOpenAi(sistema, mensajes, herramientas, maxTokens).apply {
                addProperty("model", modelo)
                // Los Qwen híbridos piensan solo si se pide; aquí no hace falta y sale más barato y rápido.
                addProperty("enable_thinking", false)
            }
            val (codigo, r) = postJson("${cuenta.region.url}/chat/completions", cuerpo, mapOf("Authorization" to "Bearer ${cuenta.key}"), 180_000)
            if (codigo in 200..299) {
                val resp = leerOpenAi(r) ?: throw IaError("Respuesta vacía de $modelo")
                store.qwenUso(cuenta.id, tarea, modelo, resp.tokens)
                return resp
            }
            ultimoError = mensajeError(r)
            when (clasificarFalloQwen(codigo, r)) {
                FalloQwen.AGOTADO -> store.qwenMarcar(cuenta.id, modelo, agotado = true)
                FalloQwen.NO_DISPONIBLE -> store.qwenMarcar(cuenta.id, modelo, agotado = false)
                FalloQwen.OCUPADO -> Unit // pasajero: se prueba el siguiente sin anotarlo
                FalloQwen.LLAVE -> throw IaError("Alibaba Cloud rechazó la llave de «${cuenta.nombre}». Revísala o conecta otra cuenta.")
                FalloQwen.DEUDA -> throw IaError("La cuenta «${cuenta.nombre}» tiene un saldo pendiente en Alibaba Cloud y bloquea todo, incluso la cuota gratis. Págalo o usa otra cuenta.")
                FalloQwen.OTRO -> throw IaError("Qwen ($modelo) respondió $codigo: $ultimoError")
            }
        }
        throw CuotaAgotada("Se acabó la cuota gratis de los modelos de ${tarea.titulo.lowercase()} en «${cuenta.nombre}». Último aviso: $ultimoError")
    }
}

/** Prueba una llave nueva con un modelo pequeño. Devuelve el modelo que respondió. */
suspend fun probarQwen(region: RegionQwen, key: String): String {
    var ultimo = ""
    for (modelo in Tarea.ANUNCIOS.defecto) {
        val cuerpo = cuerpoOpenAi("Responde solo: listo", listOf(Msg("user", "hola")), emptyList(), 8).apply {
            addProperty("model", modelo); addProperty("enable_thinking", false)
        }
        val (codigo, r) = postJson("${region.url}/chat/completions", cuerpo, mapOf("Authorization" to "Bearer $key"), 30_000)
        if (codigo in 200..299) return modelo
        ultimo = mensajeError(r)
        when (clasificarFalloQwen(codigo, r)) {
            FalloQwen.LLAVE -> throw IaError("La llave no es válida para la región ${region.titulo}. Revisa que la copiaste completa y que la región es la misma de tu cuenta.")
            FalloQwen.DEUDA -> throw IaError("La cuenta tiene un saldo pendiente en Alibaba Cloud; mientras exista no responde ningún modelo.")
            FalloQwen.OTRO -> throw IaError("Alibaba Cloud respondió $codigo: $ultimo")
            else -> Unit
        }
    }
    throw IaError("La llave funciona, pero ningún modelo pequeño respondió ($ultimo). Revisa que los modelos tengan cuota gratis.")
}
