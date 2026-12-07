package com.klsbeauty.app

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.klsbeauty.app.beta.Simulador
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
        abrirChatSiLoPide(intent)
        // Para avisar como una app de mensajes cuando responde el gerente (Android 13+ pide permiso).
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContent {
            KlsTheme {
                AppRoot(container)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        abrirChatSiLoPide(intent)
    }

    private fun abrirChatSiLoPide(i: android.content.Intent?) {
        if (i?.getBooleanExtra(com.klsbeauty.app.notify.NotificacionChat.EXTRA_ABRIR, false) == true) {
            i.removeExtra(com.klsbeauty.app.notify.NotificacionChat.EXTRA_ABRIR)
            com.klsbeauty.app.ai.ChatEnCurso.pedirAbrir.value = true
        }
    }

    override fun onStart() { super.onStart(); com.klsbeauty.app.ai.ChatEnCurso.appAlFrente.value = true }
    override fun onStop() { com.klsbeauty.app.ai.ChatEnCurso.appAlFrente.value = false; super.onStop() }

    /** Prueba beta: en la demostración, volumen arriba, abajo, arriba en menos de 2 segundos. */
    private val teclas = ArrayDeque<Pair<Int, Long>>()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            val ahora = android.os.SystemClock.uptimeMillis()
            teclas.addLast(event.keyCode to ahora)
            while (teclas.size > 3) teclas.removeFirst()
            if (teclas.size == 3 && ahora - teclas.first().second <= 2000 &&
                teclas.map { it.first } == listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP)) {
                teclas.clear()
                val c = (application as KlsApp).container
                lifecycleScope.launch { if (c.settings.demo.first()) Simulador.pedirPantalla.value = true }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
