package com.klsbeauty.app.auth

import com.klsbeauty.app.data.SettingsStore
import kotlinx.coroutines.flow.first
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Usuario y contraseña de la dueña. La contraseña se guarda con PBKDF2 y sal propia, nunca en claro. */
class AuthManager(private val store: SettingsStore) {

    suspend fun hasAdmin(): Boolean = store.admin.first() != null

    suspend fun adminName(): String = store.admin.first()?.user ?: ""

    suspend fun createAdmin(user: String, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store.saveAdmin(SettingsStore.Admin(user.trim(), b64(salt), b64(hash(password, salt))))
    }

    suspend fun login(user: String, password: String): Boolean {
        val admin = store.admin.first() ?: return false
        if (!admin.user.equals(user.trim(), ignoreCase = true)) return false
        val salt = Base64.getDecoder().decode(admin.salt)
        return MessageDigest.isEqual(hash(password, salt), Base64.getDecoder().decode(admin.hash))
    }

    suspend fun changePassword(actual: String, nueva: String): Boolean {
        val admin = store.admin.first() ?: return false
        if (!login(admin.user, actual)) return false
        createAdmin(admin.user, nueva)
        return true
    }

    private fun hash(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded

    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
}
