package com.klsbeauty.app.ai

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Todo lo que la dueña edita a mano, el gerente lo puede editar desde el chat, con nota, historial y deshacer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class EditarTest {
    private lateinit var c: AppContainer
    private val ef = Efectos()

    @After fun sinHuella() { com.klsbeauty.app.auth.Huella.respuestaDePrueba = null }

    @Before fun datos() = runBlocking {
        com.klsbeauty.app.auth.Huella.respuestaDePrueba = true // la dueña confirma con su huella
        c = AppContainer(ApplicationProvider.getApplicationContext())
        c.repo.services.upsert(ServiceEntity(1, "U02", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 6_000, durationMin = 60))
        c.repo.services.upsert(ServiceEntity(2, "C01", "Color", "Retoque de tinte", 70_000, supplyCost = 25_000, durationMin = 90))
        c.repo.products.upsert(ProductEntity(code = "P1", name = "Acetona", category = "Insumos", stock = 2.0))
        Unit
    }

    private fun h(n: String, vararg a: Pair<String, String>): String = runBlocking {
        ejecutarEdicion(c, Llamada("x", n, JsonObject().apply { a.forEach { (k, v) -> addProperty(k, v) } }), ef)!!
    }

    @Test fun cambiaPrecioYCostoDeUnServicio() = runBlocking {
        val v = h("ver_datos", "tabla" to "servicios", "buscar" to "manicure")
        assertTrue(v, v.startsWith("#1 Servicio · Manicure semipermanente") && "price (Precio Kalesa)" in v)
        // El precio exige nota, igual que en la pantalla.
        val sinNota = h("editar_dato", "tabla" to "servicios", "id" to "1", "cambios" to """{"price":"45 mil"}""")
        assertTrue(sinNota, sinNota.contains("pide una nota"))
        assertEquals(38_000L, c.repo.services.get(1)!!.price)
        val r = h("editar_dato", "tabla" to "servicio", "id" to "1", "cambios" to """{"Precio Kalesa":"$45.000","Costo de materiales":"8000"}""", "motivo" to "subieron los insumos")
        assertTrue(r, r.startsWith("Guardado") && "Precio Kalesa" in r)
        c.repo.services.get(1)!!.let { assertEquals(45_000L, it.price); assertEquals(8_000L, it.supplyCost) }
        assertTrue(ef.edito)
        val ch = c.repo.changes.since(0).last { it.tabla == "servicios" }
        assertTrue(ch.nota, ch.nota.contains("Gerente (chat)") && ch.nota.contains("subieron los insumos"))
        // Ya no aparece la advertencia de «no puede editar» y sí la lista de cambios.
        val dicho = conAvisoDeFacultades("Listo, le cambié el precio.", listOf("editar_dato"), ef)
        assertFalse(dicho, dicho.contains("⚠") ); assertTrue(dicho, dicho.contains("✏"))
        // Y se deshace.
        val lista = h("cambios_recientes", "tabla" to "servicios")
        assertTrue(lista, lista.contains("#${ch.id}"))
        h("deshacer_cambio", "id" to "${ch.id}")
        assertEquals(38_000L, c.repo.services.get(1)!!.price)
    }

    @Test fun erroresClarosSinCambiarNada() {
        assertTrue(h("editar_dato", "tabla" to "servicios", "id" to "1", "cambios" to """{"color":"rojo"}""").contains("no es un campo"))
        assertTrue(h("editar_dato", "tabla" to "servicios", "id" to "1", "cambios" to """{"price":"caro"}""", "motivo" to "x").contains("no es un valor en pesos"))
        assertTrue(h("editar_dato", "tabla" to "servicios", "id" to "99", "cambios" to """{"price":"1"}""").contains("No hay ningún registro"))
        assertTrue(h("editar_dato", "tabla" to "naves", "id" to "1", "cambios" to "{}").contains("No conozco la tabla"))
        assertEquals(38_000L, runBlocking { c.repo.services.get(1)!!.price })
    }

    @Test fun inventarioAjustesYDesactivar() = runBlocking {
        h("editar_dato", "tabla" to "inventario", "id" to "1", "cambios" to "Stock: 5,5; Proveedor: Dental Caribe", "motivo" to "llegó pedido")
        c.repo.products.get(1)!!.let { assertEquals(5.5, it.stock, 0.001); assertEquals("Dental Caribe", it.supplier) }
        h("editar_dato", "tabla" to "ajustes", "id" to "1", "cambios" to """{"profitGoal":"2 millones"}""", "motivo" to "nueva meta")
        assertEquals(2_000_000L, c.repo.settings.current().profitGoal)
        h("editar_dato", "tabla" to "servicios", "id" to "2", "cambios" to """{"active":"no"}""", "motivo" to "ya no lo hacemos")
        assertFalse(c.repo.services.get(2)!!.active)
    }

    @Test fun creaYBorraUnServicio() = runBlocking {
        assertTrue(h("crear_dato", "tabla" to "servicios", "campos" to """{"name":"Pedicure spa"}""").startsWith("Falta"))
        val r = h("crear_dato", "tabla" to "servicios", "campos" to """{"name":"Pedicure spa","price":"55000","category":"Uñas","durationMin":"75"}""")
        assertTrue(r, r.startsWith("Creado #"))
        val s = c.repo.services.list().single { it.name == "Pedicure spa" }
        assertEquals(55_000L, s.price); assertEquals(75, s.durationMin); assertEquals(21, s.rebuyDays) // lo demás queda como en la pantalla
        assertTrue(h("borrar_dato", "tabla" to "servicios", "id" to "${s.id}").contains("motivo"))
        h("borrar_dato", "tabla" to "servicios", "id" to "${s.id}", "motivo" to "lo creé por error")
        assertNull(c.repo.services.get(s.id))
        assertTrue(ef.borro)
        // Una venta sin precio toma el del servicio.
        h("crear_dato", "tabla" to "ventas", "campos" to """{"serviceId":"manicure","day":"hoy"}""")
        assertEquals(38_000L, c.repo.visits.list().last().price)
        assertTrue(h("crear_dato", "tabla" to "clientes", "campos" to "{}").contains("crear_clienta"))
    }

    @Test fun moverUnaCitaEncimaDeOtraNoSeGuarda() = runBlocking {
        val z = ZoneId.systemDefault()
        val dia = LocalDate.now().plusDays(3)
        fun ms(h: Int) = dia.atTime(h, 0).atZone(z).toInstant().toEpochMilli()
        c.repo.appointments.upsert(AppointmentEntity(clientName = "Ana", startMillis = ms(10)))
        val b = c.repo.appointments.upsert(AppointmentEntity(clientName = "Laura", startMillis = ms(14)))
        val r = h("editar_dato", "tabla" to "citas", "id" to "$b", "cambios" to """{"startMillis":"$dia 10:30"}""")
        assertTrue(r, r.startsWith("NO SE GUARDÓ"))
        assertEquals(ms(14), c.repo.appointments.get(b)!!.startMillis)
        h("editar_dato", "tabla" to "citas", "id" to "$b", "cambios" to """{"startMillis":"$dia 16:00","status":"confirmada"}""")
        c.repo.appointments.get(b)!!.let { assertEquals(ms(16), it.startMillis); assertEquals(AppointmentEntity.Estado.CONFIRMADA, it.status) }
    }

    @Test fun dinero() {
        assertEquals(45_000L, dineroDe("45.000")); assertEquals(45_000L, dineroDe("$45,000")); assertEquals(45_000L, dineroDe("45 mil"))
        assertEquals(1_500_000L, dineroDe("1,5 millones")); assertEquals(45_000L, dineroDe("45k")); assertEquals(38_000L, dineroDe("38000"))
        assertNull(dineroDe("caro"))
    }
}
