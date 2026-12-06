package com.klsbeauty.app.auth

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Huella o rostro como alternativa a la contraseña. */
object Biometric {
    private const val AUTH = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun status(ctx: Context): Int = BiometricManager.from(ctx).canAuthenticate(AUTH)

    fun isAvailable(ctx: Context): Boolean = status(ctx) == BiometricManager.BIOMETRIC_SUCCESS

    fun unavailableReason(ctx: Context): String = when (status(ctx)) {
        BiometricManager.BIOMETRIC_SUCCESS -> ""
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "El lector biométrico no está disponible en este momento."
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Primero registra tu huella o rostro en los Ajustes de seguridad del teléfono."
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "Este teléfono no tiene lector de huella ni reconocimiento facial compatible."
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "El teléfono necesita una actualización de seguridad para usar la biometría."
        else -> "La biometría no está disponible en este teléfono."
    }

    fun findActivity(ctx: Context): FragmentActivity? {
        var c = ctx
        while (c is ContextWrapper) {
            if (c is FragmentActivity) return c
            c = c.baseContext
        }
        return null
    }

    /** [onError] recibe null si la persona cancela o prefiere la contraseña. */
    fun prompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String?) -> Unit
    ) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val silencioso = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                onError(if (silencioso) null else errString.toString())
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(AUTH)
            .setNegativeButtonText("Usar contraseña")
            .build()
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
    }
}
