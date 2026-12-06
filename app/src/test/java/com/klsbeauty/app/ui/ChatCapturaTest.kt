package com.klsbeauty.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.IaConfig
import com.klsbeauty.app.data.Conversaciones
import com.klsbeauty.app.data.db.ChatMensajeEntity
import com.klsbeauty.app.ui.screens.GerenteChat
import com.klsbeauty.app.ui.theme.KlsTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.klsbeauty.app.data.Seed
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Guarda el chat por día y lo dibuja para revisarlo a ojo (en build/chat). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ChatCapturaTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pantallaDeCrearCuenta() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        compose.setContent { KlsTheme { com.klsbeauty.app.ui.screens.LoginScreen(c, true) {} } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/chat/login_crear.png")
    }

    @Test fun seccionGratis() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        val ahora = System.currentTimeMillis()
        val g = com.klsbeauty.app.ai.EstadoGratis(activo = true,
            cuentas = listOf(com.klsbeauty.app.ai.CuentaGratis("a", "Gemini de Jose", com.klsbeauty.app.ai.Servicio.GEMINI, "AIza123456abcd"),
                com.klsbeauty.app.ai.CuentaGratis("b", "Groq del salón", com.klsbeauty.app.ai.Servicio.GROQ, "gsk_9999wxyz")),
            pausas = mapOf("a|gemini-3.8-flash" to ahora + 3_600_000), uso = mapOf("a" to mapOf("gemini-3.8-flash" to 840_000L), "b" to mapOf("llama-3.3-70b-versatile" to 52_000L)),
            ultimo = mapOf(com.klsbeauty.app.ai.Tarea.ANUNCIOS to "Groq · llama-3.3-70b-versatile"))
        compose.setContent { KlsTheme { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.background(com.klsbeauty.app.ui.theme.Kls.Fondo).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
            com.klsbeauty.app.ui.screens.SeccionGratis(c, g, true) {} } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/chat/ajustes_gratis.png")
    }

    @Test fun arranqueDemoRecorridoYAviso() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        compose.setContent { KlsTheme { com.klsbeauty.app.ui.screens.ArranqueScreen(c) {} } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/chat/arranque.png")

        runBlocking { com.klsbeauty.app.data.Demo.cargar(c) }
        val estado = runBlocking { com.klsbeauty.app.ui.screens.estadoNegocio(c) }
        println(estado.joinToString(" | "))
        org.junit.Assert.assertTrue(runBlocking { c.repo.visits.list().size } > 100)
        org.junit.Assert.assertTrue(runBlocking { c.settings.demo.first() })
        val temas = runBlocking { com.klsbeauty.app.data.Aclarar.abiertos(c) }.map { it.texto }
        println("Por aclarar en demo: $temas")
        org.junit.Assert.assertFalse("con clientas, ese tema se cierra solo", "Tus clientas de hoy" in temas)
    }

    @Test fun recorridoYAvisoDelGerente() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        runBlocking { c.repo.seedIfNeeded(); com.klsbeauty.app.data.Demo.cargar(c) }
        compose.setContent { KlsTheme { com.klsbeauty.app.ui.screens.RecorridoDialog(c, androidx.navigation.compose.rememberNavController()) {} } }
        compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.isDialog()).captureRoboImage("build/chat/recorrido.png")
    }

    @Test fun avisoDelGerente() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        runBlocking { c.repo.seedIfNeeded(); com.klsbeauty.app.data.Demo.cargar(c); c.uso.registrar("agenda", java.time.LocalDate.now().toEpochDay() - 30) }
        compose.setContent { KlsTheme {
            val a = com.klsbeauty.app.ui.screens.rememberAviso(c)
            if (a != null) com.klsbeauty.app.ui.screens.AvisoGerenteDialog(c, a, androidx.navigation.compose.rememberNavController()) {}
        } }
        compose.waitForIdle(); Thread.sleep(300); compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.isDialog()).captureRoboImage("build/chat/aviso.png")
        runBlocking { com.klsbeauty.app.data.Demo.salir(c) }
        org.junit.Assert.assertEquals(0, runBlocking { c.repo.clients.list().size })
        org.junit.Assert.assertFalse(runBlocking { c.settings.demo.first() })
        org.junit.Assert.assertEquals(Seed.services.size, runBlocking { c.repo.services.list().size })
    }

    @Test fun chatDelDiaYDiasAnteriores() {
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        val hoy = Conversaciones.hoy()
        runBlocking {
            Conversaciones.guardar(c.repo, ChatMensajeEntity.DUENA, "¿Qué tengo que comprar esta semana?", dia = hoy - 1)
            Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, "Esmalte semipermanente y acetona.", dia = hoy - 1)
            Conversaciones.guardar(c.repo, ChatMensajeEntity.DUENA, "Quiero crear una membresía")
            Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, "¡Buena idea! Es ingreso fijo cada mes. Empecemos por lo primero: ¿qué servicios incluiría y cuántas veces al mes? Por ejemplo, 2 manicures semipermanentes.")
            Conversaciones.guardar(c.repo, ChatMensajeEntity.DUENA, "2 manicures semi y un diseño de cejas")
            Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, "Perfecto. Por separado eso vale $ 91.000 y te cuesta $ 11.500 en materiales.")
            Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, "¿Qué precio tienes en mente? Para que te deje al menos el 30 % te sugiero entre $ 79.000 y $ 85.000.")
            assertEquals(5, c.repo.chat.listMensajesDe(hoy).size)
            assertEquals(1, c.repo.chat.listMensajesDe(hoy - 1).size.let { if (it == 2) 1 else 0 })
        }
        compose.setContent { KlsTheme { Box(Modifier.fillMaxSize()) { GerenteChat(c, IaConfig()) } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/chat/chat_hoy.png")
    }
}
