package com.klsbeauty.app.ai

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class GratisTest {
    @Test fun clasificaLosFallos() {
        assertEquals(FalloGratis.LLAVE, clasificarFalloGratis(400, """[{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}]"""))
        assertEquals(FalloGratis.LLAVE, clasificarFalloGratis(401, """{"error":{"message":"Invalid API Key","type":"invalid_request_error","code":"invalid_api_key"}}"""))
        assertEquals(FalloGratis.LIMITE_DIARIO, clasificarFalloGratis(429, """[{"error":{"code":429,"message":"You exceeded your current quota. Quota exceeded for metric: generate_content_free_tier_requests, quotaId: GenerateRequestsPerDayPerProjectPerModel-FreeTier. Please retry in 39.2s.","status":"RESOURCE_EXHAUSTED"}}]"""))
        assertEquals(FalloGratis.LIMITE, clasificarFalloGratis(429, """{"error":{"message":"Rate limit reached for model `llama-3.3-70b-versatile` on requests per minute (RPM): Limit 30, Used 30. Please try again in 2s.","type":"requests","code":"rate_limit_exceeded"}}"""))
        assertEquals(FalloGratis.LIMITE_DIARIO, clasificarFalloGratis(429, """{"error":{"message":"Rate limit reached for model `openai/gpt-oss-120b` on tokens per day (TPD): Limit 200000, Used 199000. Please try again in 7m12s.","code":"rate_limit_exceeded"}}"""))
        assertEquals(FalloGratis.LIMITE_CUENTA, clasificarFalloGratis(429, """{"error":{"message":"Rate limit exceeded: free-models-per-day. Add 10 credits to unlock 1000 free model requests per day","code":429}}"""))
        assertEquals(FalloGratis.NO_DISPONIBLE, clasificarFalloGratis(404, """{"error":{"message":"The model `qwen-x` does not exist or you do not have access to it.","code":"model_not_found"}}"""))
        assertEquals(FalloGratis.NO_DISPONIBLE, clasificarFalloGratis(404, """{"error":{"message":"No endpoints found that support tool use.","code":404}}"""))
        assertEquals(FalloGratis.OTRO, clasificarFalloGratis(500, """{"error":{"message":"internal error"}}"""))
    }

    @Test fun leeLaEsperaSugerida() {
        assertEquals(12L, esperaSugerida("12", ""))
        assertEquals(39L, esperaSugerida(null, "Please retry in 39.2s."))
        assertEquals(432L, esperaSugerida(null, "Please try again in 7m12s."))
        assertEquals(39L, esperaSugerida(null, """"retryDelay": "39s""""))
        assertNull(esperaSugerida(null, "sin pista"))
    }

    @Test fun ordenPorTareaYPausas() {
        val gem = CuentaGratis("g", "Gemini", Servicio.GEMINI, "AIza1")
        val groq = CuentaGratis("q", "Groq", Servicio.GROQ, "gsk_1")
        val ahora = 1_000_000L
        var e = EstadoGratis(activo = true, cuentas = listOf(groq, gem))
        assertEquals(gem to "gemini-3.8-flash", e.intentos(Tarea.GERENTE, ahora).first())
        assertEquals(groq to "llama-3.3-70b-versatile", e.intentos(Tarea.ANUNCIOS, ahora).first())
        // Gemini en pausa toda la cuenta: el gerente sigue con Groq; al vencer la pausa, vuelve a Gemini.
        e = e.copy(pausas = mapOf("g|*" to ahora + 60_000))
        assertEquals(groq to "openai/gpt-oss-120b", e.intentos(Tarea.GERENTE, ahora).first())
        assertEquals(gem, e.intentos(Tarea.GERENTE, ahora + 120_000).first().first)
        // Un modelo marcado y el catálogo de la cuenta filtran la lista.
        e = EstadoGratis(activo = true, cuentas = listOf(gem), noDisponibles = mapOf("g" to setOf("gemini-3.8-flash")),
            catalogo = mapOf("g" to listOf("gemini-3.8-flash", "gemini-3.5-flash-lite")))
        assertEquals(listOf("gemini-3.5-flash-lite"), e.intentos(Tarea.GERENTE, ahora).map { it.second })
        assertFalse(EstadoGratis(activo = false, cuentas = listOf(gem)).listo)
        assertFalse(EstadoGratis(activo = true, cuentas = listOf(gem.copy(key = ""))).listo)
    }

    @Test fun guardaSinLlaves() {
        val e = EstadoGratis(activo = true, cuentas = listOf(CuentaGratis("a", "Uno", Servicio.GROQ, "gsk_secreta")),
            modelos = mapOf(Servicio.GROQ to mapOf(Tarea.ANUNCIOS to listOf("llama-3.1-8b-instant"))),
            pausas = mapOf("a|llama-3.1-8b-instant" to System.currentTimeMillis() + 60_000, "a|viejo" to 5L),
            uso = mapOf("a" to mapOf("llama-3.1-8b-instant" to 1200L)), ultimo = mapOf(Tarea.ANUNCIOS to "Groq · llama-3.1-8b-instant"), anonimizar = false)
        val json = e.aJson()
        assertFalse(json.contains("gsk_secreta"))
        val r = EstadoGratis.deJson(json, mapOf("a" to "gsk_secreta"))
        assertEquals(e.copy(pausas = e.pausas - "a|viejo"), r)
        assertTrue(EstadoGratis.deJson(json, emptyMap()).conLlave.isEmpty())
    }

    @Test fun ocultaYDevuelveLasClientas() {
        val a = Anonimizador(listOf(Triple(7L, "Ana María Gómez", "300 123 4567"), Triple(9L, "Luz Pérez", ""), Triple(12L, "Ana Ruiz", "")))
        val ida = a.ocultar("Ana María Gómez (300 123 4567) y Luz Pérez vienen; Luz vino ayer. Hay buena luz. Ana pidió cita.")
        assertEquals("Clienta 7 (tel-7) y Clienta 9 vienen; Clienta 9 vino ayer. Hay buena luz. Nombre 1 pidió cita.", ida)
        assertEquals("Ana María Gómez (300 123 4567) y Luz Pérez vienen; Luz Pérez vino ayer. Hay buena luz. Ana pidió cita.", a.mostrar(ida))
        // También dentro de las herramientas
        val args = JsonParser.parseString("""{"texto":"Llamar a Clienta 12 y a Clienta 7"}""").asJsonObject
        val r = a.mostrar(Respuesta("Listo con Clienta 12", listOf(Llamada("1", "nota", args))))
        assertEquals("Listo con Ana Ruiz", r.texto)
        assertEquals("Llamar a Ana Ruiz y a Ana María Gómez", r.llamadas.first().args.get("texto").asString)
    }

    @Test fun devuelveLaFirmaDeGemini() {
        val r = leerOpenAi(JsonParser.parseString("""{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"c1","type":"function",
            "function":{"name":"nota","arguments":"{\"texto\":\"hola\"}"},"extra_content":{"google":{"thought_signature":"FIRMA-A"}}}]}}]}""").asJsonObject)!!
        assertEquals("FIRMA-A", r.llamadas.first().firma)
        val msgs = listOf(Msg("user", "hola"), Msg("assistant", llamadas = r.llamadas), Msg("tool", "ok", idLlamada = "c1"),
            Msg("assistant", llamadas = listOf(Llamada("c2", "nota", JsonParser.parseString("{}").asJsonObject))), Msg("tool", "ok", idLlamada = "c2"))
        fun firmas(s: Servicio) = cuerpoOpenAi("s", msgs, emptyList(), 100).also { s.ajustar(it, "m", 100) }.getAsJsonArray("messages")
            .mapNotNull { it.asJsonObject.getAsJsonArray("tool_calls") }.flatten()
            .map { it.asJsonObject.getAsJsonObject("extra_content")?.getAsJsonObject("google")?.get("thought_signature")?.asString }
        assertEquals(listOf("FIRMA-A", FIRMA_SIN_VALIDAR), firmas(Servicio.GEMINI))
        assertEquals(listOf<String?>(null, null), firmas(Servicio.GROQ))
    }

    @Test fun listasDeOpenRouterSegunLoQueHaya() {
        val cat = listOf("liquid/lfm-3-1.7b:free", "google/gemma-4-31b-it:free", "nvidia/nemotron-3-ultra-550b-a55b:free")
        val l = listasOpenRouter(cat)
        assertEquals("google/gemma-4-31b-it:free", l.getValue(Tarea.GERENTE).first())
        assertEquals("nvidia/nemotron-3-ultra-550b-a55b:free", l.getValue(Tarea.ESTRATEGIA).first())
        assertTrue(l.values.all { lista -> lista.all { it in cat } })
    }
}
