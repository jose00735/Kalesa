package com.klsbeauty.app.notify

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.klsbeauty.app.ai.ChatEnCurso
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Al cambiar de app mientras el gerente responde, el proceso no debe quedarse sin conexión (1.13.5). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ServicioGerenteTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test fun arrancaEnPrimerPlanoYSeApagaAlResponder() {
        ServicioGerente.crearCanal(app)
        ServicioGerente.iniciar(app)
        val pedido = shadowOf(app).nextStartedService
        assertEquals(ServicioGerente::class.java.name, pedido?.component?.className)

        ChatEnCurso.pensando.value = true
        val ctrl = Robolectric.buildService(ServicioGerente::class.java, Intent(app, ServicioGerente::class.java)).create().startCommand(0, 1)
        val s = shadowOf(ctrl.get())
        assertTrue("debe mostrarse en primer plano", s.isLastForegroundNotificationAttached)
        assertFalse(s.isStoppedBySelf)

        ChatEnCurso.pensando.value = false // llegó la respuesta
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("debe apagarse solo al terminar", s.isStoppedBySelf)
        ctrl.destroy()
    }
}
