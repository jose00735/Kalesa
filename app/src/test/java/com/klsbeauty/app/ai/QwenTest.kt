package com.klsbeauty.app.ai

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class QwenTest {
    private fun j(s: String) = JsonParser.parseString(s).asJsonObject

    @Test fun clasificaLosErroresDeAlibaba() {
        assertEquals(FalloQwen.AGOTADO, clasificarFalloQwen(403, j("""{"error":{"code":"AllocationQuota.FreeTierOnly","message":"The free tier of the model has been exhausted."}}""")))
        assertEquals(FalloQwen.LLAVE, clasificarFalloQwen(401, j("""{"error":{"code":"invalid_api_key","message":"Incorrect API key provided."}}""")))
        assertEquals(FalloQwen.NO_DISPONIBLE, clasificarFalloQwen(404, j("""{"error":{"code":"model_not_found","message":"The model `qwen-x` does not exist"}}""")))
        assertEquals(FalloQwen.OCUPADO, clasificarFalloQwen(429, j("""{"error":{"code":"Throttling.RateQuota","message":"Requests rate limit exceeded"}}""")))
        assertEquals(FalloQwen.DEUDA, clasificarFalloQwen(400, j("""{"error":{"code":"Arrearage","message":"Access denied, please make sure your account is in good standing."}}""")))
        assertEquals(FalloQwen.OTRO, clasificarFalloQwen(500, j("""{"error":{"message":"internal error"}}""")))
    }

    @Test fun cadaTareaSaltaLosModelosAgotadosDeSuCuenta() {
        val a = CuentaQwen("a", "Uno", key = "sk-1"); val b = CuentaQwen("b", "Dos", key = "sk-2")
        var e = EstadoQwen(activo = true, cuentas = listOf(a, b), cuentaActiva = "a",
            agotados = mapOf("a" to setOf("qwen-flash")), noDisponibles = mapOf("a" to setOf("qwen-turbo")))
        assertEquals("qwen3-30b-a3b-instruct-2507", e.disponibles(Tarea.ANUNCIOS).first())
        assertFalse("qwen-flash" in e.disponibles(Tarea.ANUNCIOS))
        assertEquals("qwen-plus", e.disponibles(Tarea.GERENTE).first())
        e = e.copy(cuentaActiva = "b")   // otra cuenta: su cuota está intacta
        assertEquals("qwen-flash", e.disponibles(Tarea.ANUNCIOS).first())
        assertFalse(e.copy(activo = false).listo)
        assertTrue(e.listo)
    }

    @Test fun guardaSinLlavesYLasRecuperaAparte() {
        val e = EstadoQwen(activo = true, cuentas = listOf(CuentaQwen("a", "Uno", RegionQwen.EEUU, "sk-secreta")), cuentaActiva = "a",
            modelos = Tarea.entries.associateWith { it.defecto } + (Tarea.ANUNCIOS to listOf("qwen-turbo")),
            agotados = mapOf("a" to setOf("qwen-plus")), uso = mapOf("a" to mapOf("qwen-turbo" to 1200L)), ultimo = mapOf(Tarea.ANUNCIOS to "qwen-turbo"))
        val json = e.aJson()
        assertFalse(json.contains("sk-secreta"))
        val r = EstadoQwen.deJson(json, mapOf("a" to "sk-secreta"))
        assertEquals(e, r)
        assertNull(EstadoQwen.deJson(json, emptyMap()).cuenta)   // sin llave no hay cuenta usable
    }
}
