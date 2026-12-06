package com.klsbeauty.app.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Apagado: la app funciona como siempre. Asistente: responde cuando le preguntas. Gerente: además pide trabajo solo. */
enum class ModoIa(val titulo: String, val detalle: String) {
    APAGADO("Apagado", "La app funciona como siempre, sin inteligencia artificial."),
    ASISTENTE("Asistente", "Solo responde cuando le preguntas en el chat del Gerente."),
    GERENTE("Gerente automático", "Revisa el negocio varias veces al día y te pide reportes, compras y tareas.")
}

/** Cuánto encima está el gerente: cuántos pedidos al día y de qué tipo. */
enum class Intensidad(val titulo: String, val detalle: String, val maxDia: Int, val rutina: Boolean) {
    LIGERO("Ligero", "Solo lo importante: la cuota, compras urgentes y oportunidades claras. Máximo 3 pedidos al día.", 3, false),
    EQUILIBRADO("Equilibrado", "Lo importante más el seguimiento de clientas y la agenda. Máximo 6 pedidos al día.", 6, true),
    DETALLISTA("Detallista", "Revisa todo y pide reportes y rutinas. Máximo 12 pedidos al día.", 12, true)
}

/** Departamentos que maneja el gerente. */
enum class Area(val titulo: String) {
    FINANZAS("Finanzas y cuota"), MARKETING("Mercadeo y promociones"), CLIENTAS("Clientas y fidelidad"),
    OPERACION("Agenda y operación"), INVENTARIO("Inventario y compras"), EQUIPO("Equipo"), GENERAL("General")
}

enum class Motor(val titulo: String) { LOCAL("IA local (tu PC)"), CLAUDE("Claude (en la nube)"), NANO("Gemini Nano (en el teléfono)"), GRATIS("Gratis en la nube (Gemini, Groq, OpenRouter)") }

data class IaConfig(
    val modo: ModoIa = ModoIa.APAGADO,
    val gerente: Motor = Motor.LOCAL,
    val anuncios: Motor = Motor.NANO,
    val localUrl: String = "",
    val localToken: String = "",
    val localNombre: String = "",
    val claudeModelo: String = MODELOS_CLAUDE.first().first,
    val claudeKey: String = "",
    val intensidad: Intensidad = Intensidad.EQUILIBRADO,
    val areas: Set<Area> = Area.entries.toSet(),
    val topeSemanal: Int = 500_000,
    val estrategiaSonnet: Boolean = false,
    val gratis: EstadoGratis = EstadoGratis()
) {
    val localListo get() = localUrl.isNotBlank() && localToken.isNotBlank()
    val claudeListo get() = claudeKey.isNotBlank()
    fun listo(m: Motor) = when (m) { Motor.LOCAL -> localListo; Motor.CLAUDE -> claudeListo; Motor.NANO -> true; Motor.GRATIS -> gratis.listo }
}

/** (id del modelo en la API, nombre para mostrar) */
val MODELOS_CLAUDE = listOf(
    "claude-haiku-5-5" to "Claude Haiku · rápido y económico (recomendado)",
    "claude-sonnet-5-5" to "Claude Sonnet · más capaz, cuesta más"
)

private val Context.iaStore: DataStore<Preferences> by preferencesDataStore(name = "kls_ia")

/** Ajustes de IA. No van en el backup: la llave de Claude y el token de la PC se quedan en este teléfono. */
class IaStore(private val ctx: Context) {
    private object K {
        val modo = stringPreferencesKey("modo")
        val gerente = stringPreferencesKey("motor_gerente")
        val anuncios = stringPreferencesKey("motor_anuncios")
        val url = stringPreferencesKey("local_url")
        val token = stringPreferencesKey("local_token")
        val nombre = stringPreferencesKey("local_nombre")
        val modelo = stringPreferencesKey("claude_modelo")
        val key = stringPreferencesKey("claude_key_cifrada")
        val tel = stringPreferencesKey("marca_whatsapp")
        val intensidad = stringPreferencesKey("intensidad")
        val areas = stringPreferencesKey("areas")
        val tope = androidx.datastore.preferences.core.intPreferencesKey("tope_semanal")
        val sonnet = androidx.datastore.preferences.core.booleanPreferencesKey("estrategia_sonnet")
        val usoSemana = stringPreferencesKey("uso_semana")
        val usoTokens = androidx.datastore.preferences.core.longPreferencesKey("uso_tokens")
        val ig = stringPreferencesKey("marca_instagram")
        val pexels = stringPreferencesKey("pexels_key_cifrada")
        val qwen = stringPreferencesKey("qwen_estado")
        val qwenLlaves = stringPreferencesKey("qwen_llaves_cifradas")
        val gratis = stringPreferencesKey("gratis_estado")
        val gratisLlaves = stringPreferencesKey("gratis_llaves_cifradas")
    }

    val config: Flow<IaConfig> = ctx.iaStore.data.map { p ->
        IaConfig(
            modo = p[K.modo]?.let { runCatching { ModoIa.valueOf(it) }.getOrNull() } ?: ModoIa.APAGADO,
            gerente = p[K.gerente]?.let { motorDe(it) } ?: Motor.LOCAL,
            anuncios = p[K.anuncios]?.let { motorDe(it) } ?: Motor.NANO,
            localUrl = p[K.url] ?: "", localToken = p[K.token]?.let { Boveda.abrir(it) } ?: "",
            localNombre = p[K.nombre] ?: "", claudeModelo = p[K.modelo] ?: MODELOS_CLAUDE.first().first,
            claudeKey = p[K.key]?.let { Boveda.abrir(it) } ?: "",
            intensidad = p[K.intensidad]?.let { runCatching { Intensidad.valueOf(it) }.getOrNull() } ?: Intensidad.EQUILIBRADO,
            areas = p[K.areas]?.split(",")?.mapNotNull { n -> Area.entries.firstOrNull { it.name == n } }?.toSet() ?: Area.entries.toSet(),
            topeSemanal = p[K.tope] ?: 500_000,
            estrategiaSonnet = p[K.sonnet] ?: false,
            gratis = leerGratis(p)
        )
    }

    suspend fun actual(): IaConfig = config.first()
    suspend fun modo(m: ModoIa) = ctx.iaStore.edit { it[K.modo] = m.name }
    suspend fun motorGerente(m: Motor) = ctx.iaStore.edit { it[K.gerente] = m.name }
    suspend fun motorAnuncios(m: Motor) = ctx.iaStore.edit { it[K.anuncios] = m.name }
    suspend fun local(url: String, token: String, nombre: String) = ctx.iaStore.edit {
        it[K.url] = url; it[K.token] = Boveda.cerrar(token); it[K.nombre] = nombre
    }
    suspend fun olvidarLocal() = ctx.iaStore.edit { it.remove(K.url); it.remove(K.token); it.remove(K.nombre) }
    suspend fun claude(key: String, modelo: String) = ctx.iaStore.edit { it[K.key] = Boveda.cerrar(key); it[K.modelo] = modelo }
    suspend fun claudeModelo(modelo: String) = ctx.iaStore.edit { it[K.modelo] = modelo }
    suspend fun olvidarClaude() = ctx.iaStore.edit { it.remove(K.key) }

    suspend fun intensidad(i: Intensidad) = ctx.iaStore.edit { it[K.intensidad] = i.name }
    suspend fun areas(a: Set<Area>) = ctx.iaStore.edit { it[K.areas] = a.joinToString(",") { x -> x.name } }
    suspend fun tope(t: Int) = ctx.iaStore.edit { it[K.tope] = t }
    suspend fun estrategiaSonnet(on: Boolean) = ctx.iaStore.edit { it[K.sonnet] = on }

    private fun semana() = java.time.LocalDate.now().let { "${it.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR)}-${it.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)}" }

    /** Tokens de Claude gastados esta semana (la IA local y Gemini Nano no cuentan: son gratis). */
    val usoSemanal: Flow<Long> = ctx.iaStore.data.map { if (it[K.usoSemana] == semana()) it[K.usoTokens] ?: 0L else 0L }
    suspend fun sumarUso(tokens: Long) = ctx.iaStore.edit {
        val s = semana()
        val previo = if (it[K.usoSemana] == s) it[K.usoTokens] ?: 0L else 0L
        it[K.usoSemana] = s; it[K.usoTokens] = previo + tokens
    }

    // ---------- Servicios gratis (Gemini, Groq, OpenRouter) ----------

    /** Quien tenía Alibaba Cloud (ya retirado) pasa a los servicios gratis. */
    private fun motorDe(n: String): Motor? = if (n == "QWEN") Motor.GRATIS else runCatching { Motor.valueOf(n) }.getOrNull()

    private val gson = com.google.gson.Gson()
    private val tipoLlaves = object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type

    private fun leerGratis(p: Preferences): EstadoGratis {
        val cifradas: Map<String, String> = p[K.gratisLlaves]?.let { runCatching { gson.fromJson<Map<String, String>>(it, tipoLlaves) }.getOrNull() } ?: emptyMap()
        return EstadoGratis.deJson(p[K.gratis], cifradas.mapNotNull { (id, c) -> Boveda.abrir(c)?.let { id to it } }.toMap())
    }

    val gratis: Flow<EstadoGratis> = ctx.iaStore.data.map { leerGratis(it) }
    suspend fun gratisActual(): EstadoGratis = gratis.first()

    /** Cambia el estado de forma atómica (varias tareas pueden anotar uso o pausas a la vez). */
    private suspend fun editarGratis(f: (EstadoGratis) -> EstadoGratis) = ctx.iaStore.edit { p ->
        val antes = leerGratis(p)
        val nuevo = f(antes)
        p[K.gratis] = nuevo.aJson()
        if (nuevo.cuentas.map { it.id to it.key } != antes.cuentas.map { it.id to it.key })
            p[K.gratisLlaves] = gson.toJson(nuevo.cuentas.filter { it.key.isNotBlank() }.associate { it.id to Boveda.cerrar(it.key) })
        // Restos de la integración con Alibaba Cloud, que ya no se usa.
        p.remove(K.qwen); p.remove(K.qwenLlaves)
    }

    suspend fun gratisActivo(on: Boolean) = editarGratis { it.copy(activo = on) }
    suspend fun gratisAnonimizar(on: Boolean) = editarGratis { it.copy(anonimizar = on) }
    suspend fun gratisAgregar(nombre: String, s: Servicio, key: String, catalogo: List<String>) = editarGratis { e ->
        val id = java.util.UUID.randomUUID().toString().take(8)
        val cuenta = CuentaGratis(id, nombre.trim().ifBlank { "${s.titulo} ${e.cuentas.count { it.servicio == s } + 1}" }, s, key.trim())
        val modelos = if (s == Servicio.OPENROUTER && catalogo.isNotEmpty() && e.modelos[s] == null) e.modelos + (s to listasOpenRouter(catalogo)) else e.modelos
        e.copy(activo = true, cuentas = e.cuentas + cuenta, catalogo = e.catalogo + (id to catalogo), modelos = modelos)
    }
    suspend fun gratisCatalogo(cuenta: String, s: Servicio, catalogo: List<String>) = editarGratis { e ->
        e.copy(catalogo = e.catalogo + (cuenta to catalogo), noDisponibles = e.noDisponibles - cuenta,
            modelos = if (s == Servicio.OPENROUTER && catalogo.isNotEmpty()) e.modelos + (s to listasOpenRouter(catalogo)) else e.modelos)
    }
    suspend fun gratisQuitar(id: String) = editarGratis { e ->
        val resto = e.cuentas.filter { it.id != id }
        e.copy(cuentas = resto, catalogo = e.catalogo - id, noDisponibles = e.noDisponibles - id, uso = e.uso - id,
            pausas = e.pausas.filterKeys { !it.startsWith("$id|") }, activo = e.activo && resto.isNotEmpty())
    }
    suspend fun gratisModelos(s: Servicio, t: Tarea, lista: List<String>) = editarGratis { e ->
        e.copy(modelos = e.modelos + (s to (e.modelos[s].orEmpty() + (t to lista.ifEmpty { s.defecto(t) }))))
    }
    /** Olvida pausas y modelos marcados: todo se vuelve a probar. */
    suspend fun gratisReintentar() = editarGratis { it.copy(pausas = emptyMap(), noDisponibles = emptyMap()) }
    suspend fun gratisPausar(cuenta: String, modelo: String, hasta: Long) = editarGratis { e ->
        val k = "$cuenta|$modelo"; e.copy(pausas = e.pausas + (k to maxOf(hasta, e.pausas[k] ?: 0L)))
    }
    suspend fun gratisMarcar(cuenta: String, modelo: String) = editarGratis { e ->
        e.copy(noDisponibles = e.noDisponibles + (cuenta to (e.noDisponibles[cuenta].orEmpty() + modelo)))
    }
    suspend fun gratisUso(cuenta: String, t: Tarea, etiqueta: String, modelo: String, tokens: Long) = editarGratis { e ->
        val deCuenta = e.uso[cuenta].orEmpty()
        e.copy(uso = e.uso + (cuenta to (deCuenta + (modelo to (deCuenta[modelo] ?: 0L) + tokens))), ultimo = e.ultimo + (t to etiqueta))
    }

    /** Llave gratis de Pexels para buscar fotos de mejor calidad (opcional; sin ella se usa Openverse). */
    val pexels: Flow<String> = ctx.iaStore.data.map { p -> p[K.pexels]?.let { Boveda.abrir(it) } ?: "" }
    suspend fun pexels(key: String) = ctx.iaStore.edit { if (key.isBlank()) it.remove(K.pexels) else it[K.pexels] = Boveda.cerrar(key.trim()) }

    /** WhatsApp e Instagram que salen en los anuncios. */
    val contacto: Flow<Pair<String, String>> = ctx.iaStore.data.map { (it[K.tel] ?: "") to (it[K.ig] ?: "") }
    suspend fun contacto(tel: String, ig: String) = ctx.iaStore.edit { it[K.tel] = tel.trim(); it[K.ig] = ig.trim() }
}

/** Cifra secretos con una llave del Android Keystore que nunca sale del teléfono. */
object Boveda {
    private const val ALIAS = "kalesa_ia"
    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }
    fun cerrar(texto: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave()) }
        return Base64.encodeToString(c.iv + c.doFinal(texto.toByteArray()), Base64.NO_WRAP)
    }
    fun abrir(cifrado: String): String? = runCatching {
        val b = Base64.decode(cifrado, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()
}
