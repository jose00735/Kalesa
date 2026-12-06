package com.klsbeauty.app.ai

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class GerenteTest {
    private lateinit var c: AppContainer

    @Before fun datos() = runBlocking {
        c = AppContainer(ApplicationProvider.getApplicationContext())
        val r = c.repo
        r.services.upsert(ServiceEntity(1, "U02", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 6_000, durationMin = 60))
        r.services.upsert(ServiceEntity(2, "C01", "Color", "Retoque de tinte", 70_000, supplyCost = 25_000, durationMin = 90))
        r.fixedCosts.upsert(FixedCostEntity(concept = "Servicios", monthly = 900_000))
        val hoy = LocalDate.now().toEpochDay()
        repeat(5) { r.visits.upsert(VisitEntity(serviceId = 1, day = hoy, price = 38_000)) }
    }

    private fun llamar(nombre: String, vararg a: Pair<String, String>) = runBlocking {
        ejecutarHerramienta(c, Llamada("x", nombre, JsonObject().apply { a.forEach { (k, v) -> addProperty(k, v) } }))
    }

    @Test fun cuotaDiceCuantosServiciosFaltan() = runBlocking {
        val q = calcularCuota(c)
        assertEquals(190_000, q.ventas)
        assertTrue("meta ${q.meta}", q.meta > q.ventas)
        assertTrue(q.serviciosMeta > 0 && q.diasRestantes >= 1)
        assertTrue(q.frase(), q.frase().contains("servicios"))
    }

    @Test fun bloqueaPromocionQuePierdePlata() {
        assertTrue(llamar("proponer_promocion", "servicio" to "Manicure semipermanente", "descuento" to "90", "vigencia" to "hoy", "objetivo" to "x").startsWith("Rechazada"))
        val ok = llamar("proponer_promocion", "servicio" to "Manicure", "descuento" to "20", "vigencia" to "martes", "objetivo" to "llenar huecos")
        assertTrue(ok, ok.startsWith("Promoción #"))
        runBlocking { assertTrue(c.repo.solicitudes.listPendientes().any { it.tipo == SolicitudEntity.PROMO && it.area == "MARKETING" }) }
    }

    @Test fun respetaLaIntensidadYLasAreas() = runBlocking {
        c.ia.intensidad(Intensidad.LIGERO) // máximo 3 al día
        val r = (1..4).map { llamar("crear_solicitud", "tipo" to "TAREA", "area" to "OPERACION", "titulo" to "Tarea $it", "detalle" to "d") }
        assertEquals(3, r.count { it.startsWith("Pedido #") })
        assertTrue(r.last(), r.last().contains("Cupo"))
        c.ia.intensidad(Intensidad.DETALLISTA)
        c.ia.areas(Area.entries.toSet() - Area.MARKETING)
        assertTrue(llamar("crear_solicitud", "tipo" to "TAREA", "area" to "MARKETING", "titulo" to "Publica", "detalle" to "d").contains("apagada"))
    }

    @Test fun memoriaYComandosRapidos() = runBlocking {
        llamar("recordar", "tipo" to "PLAN", "area" to "MARKETING", "texto" to "Promo martes para llenar huecos")
        assertTrue(llamar("memoria").contains("Promo martes"))
        llamar("crear_solicitud", "tipo" to "TAREA", "area" to "OPERACION", "titulo" to "Limpia la vitrina", "detalle" to "d")
        val id = c.repo.solicitudes.listPendientes().first { it.titulo == "Limpia la vitrina" }.id
        assertTrue(comandoRapido(c, "pedidos")!!.contains("#$id"))
        assertTrue(comandoRapido(c, "hecho $id")!!.contains("✓"))
        assertTrue(comandoRapido(c, "cuota")!!.contains("servicios"))
        assertNull(comandoRapido(c, "¿cómo vamos?"))
    }

    @Test fun fechasComercialesDeColombia() {
        val f27 = Calendario.delAnio(2027).associateBy { it.clave.substringBeforeLast('-') }
        assertEquals(LocalDate.of(2027, 5, 9), f27["madre"]!!.dia)
        assertEquals(LocalDate.of(2027, 9, 18), f27["amor-amistad"]!!.dia)
        assertEquals(LocalDate.of(2026, 9, 19), Calendario.delAnio(2026).first { it.clave.startsWith("amor") }.dia)
        assertEquals(LocalDate.of(2027, 3, 28), Calendario.pascua(2027))
        assertTrue(Calendario.proximas(LocalDate.of(2026, 12, 6), 30).any { it.clave == "diciembre-2026" })
    }

    @Test fun tableroYFechasDelCalendario() = runBlocking {
        c.ia.areas(Area.entries.toSet())
        val r = llamar("proponer_estrategia", "titulo" to "Bonos de regalo Día de la Madre", "descripcion" to "d", "area" to "MARKETING", "como_medir" to "bonos vendidos")
        assertTrue(r, llamar("tablero").contains("Bonos de regalo"))
        val id = c.repo.estrategias.listActivas().first().id
        llamar("mover_estrategia", "id" to id.toString(), "columna" to "HECHA", "resultado" to "12 bonos")
        assertEquals(EstrategiaEntity.HECHA, c.repo.estrategias.get(id)!!.columna)
        val nuevas = prepararFechas(c, LocalDate.of(2027, 4, 20)) // la campaña de la Madre arranca el 18 de abril
        assertTrue(nuevas.toString(), nuevas.any { it.contains("Madre") })
        assertTrue(prepararFechas(c, LocalDate.of(2027, 4, 20)).isEmpty()) // no duplica
        assertTrue(resumenRuta(c).first.isNotBlank())
    }
}
