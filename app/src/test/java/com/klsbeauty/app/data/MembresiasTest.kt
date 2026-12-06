package com.klsbeauty.app.data

import com.klsbeauty.app.data.db.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MembresiasTest {
    private val mani = ServiceEntity(1, "U03", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 5_000)
    private val ceja = ServiceEntity(2, "B01", "Belleza integral", "Diseño de cejas", 15_000, supplyCost = 1_500)
    private val sv = listOf(mani, ceja).associateBy { it.id }
    private val plan = PlanEntity(id = 7, nombre = "Manos lindas", precio = 82_000, vigenciaDias = 30)
    private val items = listOf(PlanItemEntity(1, 7, 1, 2), PlanItemEntity(2, 7, 2, 1))

    @Test fun valorDeCadaSesionSumaElPlan() {
        val m = Membresias.valorSesion(plan, items, sv, 1); val c = Membresias.valorSesion(plan, items, sv, 2)
        assertEquals(plan.precio.toDouble(), (2 * m + c).toDouble(), 2.0)
        assertTrue(m > c)
    }

    @Test fun margenDelPlan() {
        val s = BusinessSettings()
        assertEquals(0, Membresias.margen(plan, items, sv, s).nivel)
        assertEquals(2, Membresias.margen(plan.copy(precio = 9_000), items, sv, s).nivel)
        assertEquals(91_000L, Membresias.margen(plan, items, sv, s).valorLista)
    }

    @Test fun usosYVencimientoDelPeriodo() {
        val m = MembresiaEntity(id = 3, clientId = 9, planId = 7, inicio = 100, periodoInicio = 100, vence = 129)
        val visitas = listOf(
            VisitEntity(serviceId = 1, day = 105, price = 0, membresiaId = 3),
            VisitEntity(serviceId = 1, day = 99, price = 0, membresiaId = 3),   // periodo anterior: no cuenta
            VisitEntity(serviceId = 2, day = 110, price = 0)                    // pagada aparte: no cuenta
        )
        val e = Membresias.estado(m, mapOf(7L to plan), items, visitas, hoy = 120)
        assertEquals(1, e.quedan(1)); assertEquals(1, e.quedan(2)); assertEquals(2, e.totalQuedan)
        assertTrue(e.cubre(1)); assertFalse(e.vencida)
        val tarde = Membresias.estado(m, mapOf(7L to plan), items, visitas, hoy = 131)
        assertTrue(tarde.vencida); assertFalse(tarde.cubre(1))
    }
}
