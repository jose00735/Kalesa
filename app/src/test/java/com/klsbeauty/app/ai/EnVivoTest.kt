package com.klsbeauty.app.ai

import org.junit.Assert.*
import org.junit.Test

/** La respuesta de la PC por partes: texto que crece, herramientas armadas por pedazos. */
class EnVivoTest {
    @Test
    fun armaTextoYHerramientas() {
        val p = LectorPartes()
        val vistos = mutableListOf<String>()
        listOf(
            """data: {"choices":[{"index":0,"delta":{"role":"assistant","content":null}}]}""",
            """data: {"choices":[{"index":0,"delta":{"content":"Hola, "}}]}""",
            "",
            """data: {"choices":[{"index":0,"delta":{"content":"reviso la agenda."}}]}""",
            """data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"t1","type":"function","function":{"name":"agenda","arguments":"{\"di"}}]}}]}""",
            """data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"as\":7}"}}]}}]}""",
            """data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":100,"completion_tokens":12}}""",
            "data: [DONE]",
        ).forEach { if (p.linea(it)) vistos += p.visible() }
        assertEquals(listOf("Hola, ", "Hola, reviso la agenda."), vistos)
        val r = p.respuesta()!!
        assertEquals("Hola, reviso la agenda.", r.texto)
        assertEquals(1, r.llamadas.size)
        assertEquals("agenda", r.llamadas[0].nombre)
        assertEquals("t1", r.llamadas[0].id)
        assertEquals(7, r.llamadas[0].args.get("dias").asInt)
        assertEquals(112L, r.tokens)
    }

    @Test
    fun escondeElRazonamientoMientrasPiensa() {
        val p = LectorPartes()
        p.linea("""data: {"choices":[{"index":0,"delta":{"content":"<think>a ver"}}]}""")
        assertEquals("", p.visible())
        p.linea("""data: {"choices":[{"index":0,"delta":{"content":"</think>Listo"}}]}""")
        assertEquals("Listo", p.visible())
    }

    @Test
    fun sinNadaEsRespuestaVacia() {
        val p = LectorPartes()
        p.linea("data: [DONE]")
        assertNull(p.respuesta())
    }

    @Test(expected = IaError::class)
    fun unErrorEnMedioSeAvisa() {
        LectorPartes().linea("""data: {"error":{"message":"sin memoria"}}""")
    }
}
