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

enum class Motor(val titulo: String) { LOCAL("IA local (tu PC)"), CLAUDE("Claude (en la nube)"), NANO("Gemini Nano (en el teléfono)") }

data class IaConfig(
    val modo: ModoIa = ModoIa.APAGADO,
    val gerente: Motor = Motor.LOCAL,
    val anuncios: Motor = Motor.NANO,
    val localUrl: String = "",
    val localToken: String = "",
    val localNombre: String = "",
    val claudeModelo: String = MODELOS_CLAUDE.first().first,
    val claudeKey: String = ""
) {
    val localListo get() = localUrl.isNotBlank() && localToken.isNotBlank()
    val claudeListo get() = claudeKey.isNotBlank()
    fun listo(m: Motor) = when (m) { Motor.LOCAL -> localListo; Motor.CLAUDE -> claudeListo; Motor.NANO -> true }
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
        val ig = stringPreferencesKey("marca_instagram")
    }

    val config: Flow<IaConfig> = ctx.iaStore.data.map { p ->
        IaConfig(
            modo = p[K.modo]?.let { runCatching { ModoIa.valueOf(it) }.getOrNull() } ?: ModoIa.APAGADO,
            gerente = p[K.gerente]?.let { runCatching { Motor.valueOf(it) }.getOrNull() } ?: Motor.LOCAL,
            anuncios = p[K.anuncios]?.let { runCatching { Motor.valueOf(it) }.getOrNull() } ?: Motor.NANO,
            localUrl = p[K.url] ?: "", localToken = p[K.token]?.let { Boveda.abrir(it) } ?: "",
            localNombre = p[K.nombre] ?: "", claudeModelo = p[K.modelo] ?: MODELOS_CLAUDE.first().first,
            claudeKey = p[K.key]?.let { Boveda.abrir(it) } ?: ""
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
