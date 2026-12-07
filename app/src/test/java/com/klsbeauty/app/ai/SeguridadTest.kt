package com.klsbeauty.app.ai

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.auth.Huella
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.ServiceEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Lo que vio la dueña en 1.14/1.15 (7 dic): el gerente sobrescribió una cita ocupada, borró sin pedir
 * huella y dijo «se ajusta a $44.200» sin cambiar el precio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SeguridadTest {
    private lateinit var c: AppContainer
    private val ef = Efectos()
    private val z = ZoneId.systemDefault()
    // Un día que el salón trabaja (los domingos puede cerrar), para que la prueba no dependa de la fecha.
    private val martes = LocalDate.now().plusDays(4).let { if (it.dayOfWeek == java.time.DayOfWeek.SUNDAY) it.plusDays(1) else it }
    private fun ms(h: Int) = martes.atTime(h, 0).atZone(z).toInstant().toEpochMilli()

    @Before fun datos() = runBlocking {
        c = AppContainer(ApplicationProvider.getApplicationContext())
        c.repo.services.upsert(ServiceEntity(1, "U02", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 5_000, durationMin = 60))
        c.repo.services.upsert(ServiceEntity(2, "U05", "Uñas", "Press on / soft gel", 70_000, supplyCost = 10_000, durationMin = 90))
        Unit
    }

    @After fun limpiar() { Huella.respuestaDePrueba = null; proveedorDePrueba = null }

    private fun llamar(n: String, vararg a: Pair<String, String>): String = runBlocking {
        val l = Llamada("x", n, JsonObject().apply { a.forEach { (k, v) -> addProperty(k, v) } })
        ejecutarBorrado(c, l, ef) ?: ejecutarEdicion(c, l, ef) ?: ejecutarHerramienta(c, l)
    }

    @Test fun unEspacioOcupadoNoSeSobrescribe() = runBlocking {
        val paola = c.repo.appointments.upsert(AppointmentEntity(clientName = "Paola", serviceId = 2, startMillis = ms(14), durationMin = 90,
            status = AppointmentEntity.Estado.CONFIRMADA))
        // Agendar encima: no hay espacio.
        val r = llamar("agendar_cita", "clienta" to "Karolin López", "servicio" to "manicure", "fecha" to "$martes", "hora" to "14:30")
        assertTrue(r, r.startsWith("NO SE AGENDÓ") && "No hay espacio" in r && "Paola" in r)
        // Cambiarle la clienta a la cita de Paola (lo que pasó): no se guarda.
        val e = llamar("editar_dato", "tabla" to "citas", "id" to "$paola", "cambios" to """{"clientName":"Karolin López"}""")
        assertTrue(e, e.startsWith("NO SE GUARDÓ"))
        assertEquals("Paola", c.repo.appointments.get(paola)!!.clientName)
        // En una hora libre sí, y queda en el Historial.
        val ok = llamar("agendar_cita", "clienta" to "Karolin López", "servicio" to "manicure", "fecha" to "$martes", "hora" to "10:00")
        assertTrue(ok, ok.startsWith("Cita #"))
        assertTrue(c.repo.changes.since(0).any { it.tabla == "citas" && it.accion == "CREAR" && it.nota == "Gerente (chat)" })
        // Y la función que usa la pantalla de Agenda también lo detecta.
        assertNotNull(Agenda.ocupada(c, AppointmentEntity(clientName = "Otra", startMillis = ms(15), durationMin = 30)))
        assertNull(Agenda.ocupada(c, AppointmentEntity(clientName = "Otra", startMillis = ms(16), durationMin = 30)))
    }

    @Test fun sinHuellaNoSeBorraNada() = runBlocking {
        val id = c.repo.appointments.upsert(AppointmentEntity(clientName = "Mónica", startMillis = ms(9)))
        Huella.respuestaDePrueba = false
        val r = llamar("borrar", "que" to "CITA", "id" to "$id", "motivo" to "no viene")
        assertTrue(r, r.startsWith("NO SE BORRÓ"))
        assertNotNull(c.repo.appointments.get(id))
        assertTrue(llamar("borrar", "que" to "CANCELAR_CITA", "id" to "$id", "motivo" to "x").startsWith("NO SE CANCELÓ"))
        assertTrue(llamar("borrar_dato", "tabla" to "servicios", "id" to "2", "motivo" to "x").startsWith("NO SE BORRÓ"))
        assertNotNull(c.repo.services.get(2))
        assertFalse(ef.borro)
        Huella.respuestaDePrueba = true
        assertTrue(llamar("borrar", "que" to "CITA", "id" to "$id", "motivo" to "no viene").contains("Borrado"))
        assertNull(c.repo.appointments.get(id))
    }

    @Test fun laHuellaEsperaLaRespuestaDeLaDueña() = runBlocking {
        val espera = async { Huella.confirmar("Borrar cita", "prueba") }
        val p = withTimeout(2_000) { while (Huella.pedido.value == null) delay(10); Huella.pedido.value!! }
        assertEquals("Borrar cita", p.titulo)
        p.responder(true)
        assertTrue(espera.await())
        assertNull(Huella.pedido.value)
        // Si nadie responde a tiempo, no se borra.
        assertFalse(Huella.confirmar("Borrar", "nadie responde", esperaMs = 50))
    }

    /** Primero pide la autorización y solo después dice que borró (antes alcanzaba a verse «la borré»). */
    @Test fun pideAutorizacionAntesDeDecirQueBorro() = runBlocking {
        val id = c.repo.clients.upsert(com.klsbeauty.app.data.db.ClientEntity(name = "Karolin López"))
        ChatEnCurso.enVivo.value = "Listo, ya borré a Karolin López." // lo que el modelo escribió antes de llamar la herramienta
        val r = async(kotlinx.coroutines.Dispatchers.Default) { llamar("borrar", "que" to "CLIENTA", "id" to "$id", "motivo" to "se fue a vivir lejos") }
        val p = withTimeout(5_000) { while (Huella.pedido.value == null) delay(10); Huella.pedido.value!! }
        assertTrue(ChatEnCurso.enVivo.value, ChatEnCurso.enVivo.value.startsWith("🔒 Para borrar a Karolin López necesito tu autorización"))
        assertNotNull("todavía no se borra", c.repo.clients.get(id))
        p.responder(true)
        assertTrue(r.await().contains("Borrado"))
        assertTrue(ChatEnCurso.enVivo.value.startsWith("✅ Autorizado"))
        assertNull(c.repo.clients.get(id))
        ChatEnCurso.enVivo.value = ""
    }

    @Test fun detectaQueDiceQueCambioSinHacerlo() {
        val falso = "El precio del Manicure semipermanente se ajusta a $44.200."
        assertTrue(diceQueCambioUnValor(falso))
        assertTrue(conAvisoDeFacultades(falso, emptyList()).contains("no se cambió ningún dato"))
        assertTrue(diceQueCambioUnValor("Listo, ahora cuesta $48.000"))
        assertFalse(diceQueCambioUnValor("El precio del Manicure semipermanente es de $34.200"))
        assertTrue(pideUnCambio("Súbele 10k a ese precio"))
        assertFalse(pideUnCambio("La presa on cuánto cuesta ?"))
    }

    /** Si dice que cambió algo sin la herramienta, la app le avisa y le da otra oportunidad de hacerlo de verdad. */
    @Test fun reintentaCuandoDiceQueCambioSinHerramienta() = runBlocking {
        c.ia.motorGerente(Motor.NANO)
        Huella.respuestaDePrueba = true
        proveedorDePrueba = { _ ->
            object : Proveedor {
                override val motor = Motor.LOCAL
                override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
                    val ultimo = mensajes.last()
                    return when {
                        ultimo.rol == "tool" -> Respuesta("Listo: el Press on / soft gel queda en $80.000.", emptyList())
                        "[Aviso de la app" in ultimo.texto -> Respuesta("", listOf(Llamada("e1", "editar_dato", JsonObject().apply {
                            addProperty("tabla", "servicios"); addProperty("id", "2"); addProperty("cambios", """{"price":"80000"}"""); addProperty("motivo", "la dueña lo pidió")
                        })))
                        else -> Respuesta("El precio del Press on se ajusta a $80.000.", emptyList())
                    }
                }
            }
        }
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val (texto, _) = atenderMensaje(ctx, c, listOf(Msg("user", "Súbele 10k al press on")))
        assertEquals(80_000L, c.repo.services.get(2)!!.price)
        assertTrue(texto, texto.contains("✏") && !texto.contains("⚠"))
    }
}
