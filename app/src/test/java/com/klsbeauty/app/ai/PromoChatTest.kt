package com.klsbeauty.app.ai

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.data.db.SolicitudEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Una campaña pedida en el chat queda aprobada y la app va al Estudio de marca a crear el anuncio (1.15.0). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PromoChatTest {
    @After fun limpiar() { proveedorDePrueba = null; ChatEnCurso.abrirEstudio.value = null }

    @Test fun promocionDelChatAbreElEstudio() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val c = AppContainer(ctx)
        runBlocking {
            c.repo.services.upsert(ServiceEntity(1, "U02", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 6_000, durationMin = 60))
            c.ia.motorGerente(Motor.NANO)
        }
        proveedorDePrueba = { _ ->
            object : Proveedor {
                override val motor = Motor.LOCAL
                override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta =
                    if (mensajes.last().rol == "tool") Respuesta("Listo, la armé. Te llevo al Estudio de marca.", emptyList())
                    else Respuesta("", listOf(Llamada("p1", "proponer_promocion", JsonObject().apply {
                        addProperty("servicio", "manicure"); addProperty("descuento", "15"); addProperty("vigencia", "martes y miércoles"); addProperty("objetivo", "llenar huecos")
                    })))
            }
        }
        ChatEnCurso.enviar(ctx, c, "Hazme una campaña para llenar los martes")
        val fin = System.currentTimeMillis() + 20_000
        while (ChatEnCurso.pensando.value && System.currentTimeMillis() < fin) { ShadowLooper.idleMainLooper(); Thread.sleep(20) }
        assertFalse("no terminó", ChatEnCurso.pensando.value)

        val id = ChatEnCurso.abrirEstudio.value
        assertNotNull("debía pedir abrir el Estudio", id)
        val s = runBlocking { c.repo.solicitudes.get(id!!) }!!
        assertEquals(SolicitudEntity.PROMO, s.tipo)
        assertEquals(SolicitudEntity.HECHA, s.estado)
        assertEquals("Aprobada desde el chat", s.respuesta)
        assertTrue(s.datos, s.datos.contains("\"descuento\":15"))
    }
}
