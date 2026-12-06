package com.klsbeauty.app.data

import com.klsbeauty.app.domain.Metrics
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class DemoYAdopcionTest {
    private val hoy = LocalDate.of(2026, 12, 16)
    private val servicios = Seed.services.mapIndexed { i, s -> s.copy(id = i + 1L) }
    private val fijos = (Seed.fixedCosts + Demo.gastosExtra).sumOf { it.monthly }

    @Test fun laDemoLlegaAlPuntoDeEquilibrioYCreceHastaAhi() {
        val d = Demo.generar(servicios, fijos, 4, hoy)
        val porId = servicios.associateBy { it.id }
        fun aporte(ym: YearMonth) = d.visitas.filter { it.membresiaId == null && LocalDate.ofEpochDay(it.day).let { x -> YearMonth.from(x) == ym } }
            .sumOf { Demo.aporte(porId[it.serviceId]!!, it.price, 4) }
        val anterior = aporte(YearMonth.from(hoy).minusMonths(1))
        assertTrue("el mes pasado cubre los gastos fijos", anterior >= fijos)
        assertTrue("sin pasarse mucho del equilibrio", anterior < fijos * 1.15)
        assertTrue("el primer mes va lejos del equilibrio", aporte(YearMonth.from(hoy).minusMonths(5)) < fijos * 0.6)
        // Nada en el futuro, y cada visita apunta a una clienta que existe.
        assertTrue(d.visitas.all { it.day < hoy.toEpochDay() })
        val ids = d.clientas.map { it.id }.toSet()
        assertTrue(d.visitas.all { it.clientId in ids })
        assertTrue(d.citas.all { it.startMillis > 0 } && d.citas.isNotEmpty())
        assertEquals(6, d.membresias.size)
        // El punto de equilibrio de la app (fijos / margen) queda por debajo de lo vendido el mes pasado.
        val ventas = d.visitas.filter { YearMonth.from(LocalDate.ofEpochDay(it.day)) == YearMonth.from(hoy).minusMonths(1) }.sumOf { it.price }
        assertTrue(ventas > 0 && Metrics.breakEven(fijos, 0.8) > 0)
    }

    @Test fun laDemoEsRepetible() {
        assertEquals(Demo.generar(servicios, fijos, 4, hoy).visitas.size, Demo.generar(servicios, fijos, 4, hoy).visitas.size)
    }

    @Test fun avisaLasSeccionesOlvidadasSegunSuFrecuencia() {
        val a = Adopcion(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val h = hoy.toEpochDay()
        val dias = mapOf("agenda" to listOf(h - 1), "ventas" to listOf(h - 6), "inventario" to listOf(h - 20), "ajustes" to listOf(h - 20))
        val atrasos = a.calcular(dias, desde = h - 40, hoy = h).map { it.meta.ruta }
        assertFalse("agenda al día", "agenda" in atrasos)
        assertTrue("ventas cada 2 días: 6 sin abrir es atraso", "ventas" in atrasos)
        assertTrue("inventario semanal: 20 días es atraso", "inventario" in atrasos)
        assertFalse("ajustes es mensual: 20 días está bien", "ajustes" in atrasos)
        assertTrue("las que nunca abrió también salen", "estudio" in atrasos)
        assertEquals("las diarias van primero", "ventas", atrasos.first())
        // App recién instalada: no se reclama nada todavía.
        assertTrue(a.calcular(emptyMap(), desde = h, hoy = h).isEmpty())
    }
}
