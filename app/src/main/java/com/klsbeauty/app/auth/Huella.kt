package com.klsbeauty.app.auth

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Antes de borrar cualquier cosa (a mano o desde el chat del gerente) se pide la huella.
 * Sin huella registrada sirve el PIN o patrón del teléfono; si el teléfono no tiene ningún
 * bloqueo, se pide confirmar en un diálogo.
 */
object Huella {
    class Pedido(val titulo: String, val detalle: String, private val alResponder: ((Boolean) -> Unit)? = null) {
        internal val respuesta = CompletableDeferred<Boolean>()
        /** Solo cuenta la primera respuesta. */
        fun responder(ok: Boolean) { if (respuesta.complete(ok)) alResponder?.invoke(ok) }
    }

    /** Lo que espera confirmación; la pantalla principal lo muestra cuando la app está al frente. */
    val pedido = MutableStateFlow<Pedido?>(null)

    /** Solo pruebas: responde sin mostrar nada. */
    @Volatile var respuestaDePrueba: Boolean? = null

    /** Espera la huella hasta [esperaMs]; false si la cancela, falla o no llega a tiempo. */
    suspend fun confirmar(titulo: String, detalle: String, esperaMs: Long = 120_000): Boolean {
        respuestaDePrueba?.let { return it }
        val p = Pedido(titulo, detalle)
        pedido.value = p
        return try {
            withTimeoutOrNull(esperaMs) { p.respuesta.await() } ?: false
        } finally {
            pedido.compareAndSet(p, null)
        }
    }

    /** Para los botones «Borrar» de las pantallas: sigue solo si confirmó. */
    fun pedir(titulo: String, detalle: String, alConfirmar: () -> Unit) {
        respuestaDePrueba?.let { if (it) alConfirmar(); return }
        pedido.value = Pedido(titulo, detalle) { ok -> if (ok) alConfirmar() }
    }

    /** Hay huella, rostro, PIN o patrón con qué confirmar. */
    fun haySeguridad(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS ||
            ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Muestra el diálogo del sistema. [alTerminar] recibe true si confirmó. */
    fun mostrar(activity: FragmentActivity, p: Pedido, alTerminar: (Boolean) -> Unit) {
        val bio = BiometricManager.from(activity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(p.titulo)
            .setSubtitle(p.detalle.take(120))
            .setConfirmationRequired(true)
            .apply {
                if (Build.VERSION.SDK_INT >= 30) {
                    // Huella o, si no hay, el PIN/patrón del teléfono.
                    setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                } else if (bio) {
                    setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK); setNegativeButtonText("Cancelar")
                } else {
                    @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
                }
            }
            .build()
        val cb = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = alTerminar(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = alTerminar(false)
            // Un dedo no reconocido no cancela: el sistema deja intentar otra vez.
        }
        runCatching { BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), cb).authenticate(info) }
            .onFailure { alTerminar(false) }
    }
}
