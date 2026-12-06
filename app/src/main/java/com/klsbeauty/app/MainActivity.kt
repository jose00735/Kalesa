package com.klsbeauty.app

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.klsbeauty.app.ui.AppRoot
import com.klsbeauty.app.ui.theme.KlsTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // La app dibuja detrás de las barras del sistema y maneja el teclado con insets (Android 15 lo exige).
        // Arriba íconos oscuros (la barra superior es crema); abajo claros (la barra de navegación es azul).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val container = (application as KlsApp).container
        setContent {
            KlsTheme {
                AppRoot(container)
            }
        }
    }
}
