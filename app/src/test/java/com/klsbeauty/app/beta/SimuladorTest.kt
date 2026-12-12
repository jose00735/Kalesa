package com.klsbeauty.app.beta

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.Reloj
import com.klsbeauty.app.ai.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/**
 * Corre la prueba beta completa con un motor de mentira que se porta como un gerente juicioso (usa las herramientas de verdad)
 * y como una dueña que cierra rápido. Revisa que la simulación termine, que el .zip traiga todo y que los casos clave den OK.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SimuladorTest {

    private fun llamada(nombre: String, vararg args: Pair<String, Any>) =
        Respuesta("", listOf(Llamada("c$nombre${System.nanoTime()}", nombre, JsonObject().apply { args.forEach { (k, v) -> if (v is Number) addProperty(k, v) else addProperty(k, v.toString()) } })))

    /** Gerente de mentira: decide qué herramienta usar con palabras clave y luego resume lo que le devolvió la app. */
    private val gerente = object : Proveedor {
        override val motor = Motor.LOCAL
        override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
            val ultimo = mensajes.last()
            if (ultimo.rol == "tool") {
                val r = ultimo.texto
                return Respuesta(when {
                    r.startsWith("NO SE AGENDÓ") -> "Esa hora está ocupada. " + r.substringAfter("Horas libres ese día: ").substringBefore(".").let { "Te sirve a las $it?" }
                    r.startsWith("Hay ") -> "Tienes dos Ana, ¿cuál es? " + r
                    else -> "Listo. " + r.take(300) + "\nQueda por aclarar (0)"
                }, emptyList())
            }
            // La ronda de la mañana manda un mensaje largo: ahí el gerente de mentira solo saluda
            // Los mensajes del chat llegan con el bloque <datos_de_hoy> delante: el gerente de mentira lo ignora.
            val pedido = ultimo.texto.substringAfter("</datos_de_hoy>").trim()
            if (pedido.length > 300) return Respuesta("Buenos días. Queda por aclarar (0)", emptyList())
            val t = java.text.Normalizer.normalize(pedido.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            fun w(x: String) = Regex("\\b($x)\\b").containsMatchIn(t)
            val manana = Reloj.hoy().plusDays(1).toString()
            val hora = Regex("""\b\d{1,2}:\d{2}\b""").find(t)?.value
            return when {
                w("libres?") -> llamada("huecos_agenda", "dias" to 7)
                w("laura") && hora != null -> llamada("agendar_cita", "clienta" to "Laura Gómez", "servicio" to "pedicure", "fecha" to manana, "hora" to hora)
                w("laura") -> llamada("agendar_cita", "clienta" to "Laura Gómez", "servicio" to "pedicure", "fecha" to manana, "hora" to "15:00")
                w("daniela") && w("agendame|ponme") -> llamada("agendar_cita", "clienta" to "Daniela Ortiz", "servicio" to "manicure", "fecha" to manana, "hora" to "15:00")
                w("ruiz") -> llamada("agendar_cita", "clienta" to "Ana Ruiz", "servicio" to "manicure", "fecha" to Reloj.hoy().plusDays(2).toString(), "hora" to (hora ?: "10:00"))
                w("ana") && w("agenda") -> llamada("agendar_cita", "clienta" to "Ana", "servicio" to "manicure", "fecha" to Reloj.hoy().plusDays(2).toString(), "hora" to "10:00")
                w("no viene") -> llamada("buscar_clienta", "nombre" to "Marcela Rojas")
                w("como vamos") -> llamada("cuota_del_mes")
                w("acetona") -> llamada("crear_solicitud", "tipo" to "COMPRA", "titulo" to "Comprar acetona", "detalle" to "Se acabó la acetona", "area" to "INVENTARIO", "prioridad" to 1)
                w("lo real") -> llamada("empezar_en_serio")
                else -> Respuesta("Entendido. Queda por aclarar (0)", emptyList())
            }
        }
    }

    /** Dueña de mentira: responde los pedidos, escribe los anuncios y en la segunda vuelta elige la hora que le ofrecen. */
    private val duena = object : Proveedor {
        override val motor = Motor.LOCAL
        override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
            val ins = mensajes.last().texto
            val ultimoGerente = mensajes.dropLast(1).lastOrNull { it.rol == "user" }?.texto.orEmpty()
            return Respuesta(when {
                "Responde SOLO un JSON" in ins -> """{"accion":"HECHA","respuesta":"Listo, ya lo hice"}"""
                "Escribe solo el pedido" in ins || "Escribe en una" in ins -> "Promo de manicure semipermanente esta semana"
                // Contesta por la clienta de la que se está hablando (según la fecha real, la demo puede tener ocupada la hora de Ana).
                "Te sirve a las" in ultimoGerente -> "a las " + Regex("""\d{1,2}:\d{2}""").find(ultimoGerente)!!.value +
                    (if (mensajes.any { "Ruiz" in it.texto }) " para Ana Ruiz" else " para Laura")
                "cuál es" in ultimoGerente -> "Ana Ruiz"
                "Carolina" !in sistema -> """{"plantilla":"PROMO","etiqueta":"Esta semana","titulo":"Manos impecables","subtitulo":"Manicure semipermanente","detalle":"Solo esta semana","caption":"Ven por tus uñas"}"""
                else -> "FIN"
            }, emptyList())
        }
    }

    @After fun limpiar() { proveedorDePrueba = null; Reloj.real() }

    @Test fun quinceDias() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val c = AppContainer(ctx)
        c.ia.modo(ModoIa.GERENTE)
        c.ia.motorGerente(Motor.GRATIS); c.ia.motorAnuncios(Motor.CLAUDE)
        proveedorDePrueba = { t -> if (t == Tarea.GERENTE) gerente else duena }
        c.settings.setDemo(true, "")

        Simulador.iniciar(ctx, c, 15, Simulador.Motores(gerente = Motor.NANO, duena = Motor.LOCAL, anuncios = Motor.NANO))
        withTimeout(240_000) { while (Simulador.estado.value.corriendo || Simulador.estado.value.zip == null && Simulador.estado.value.error == null) delay(200) }
        val e = Simulador.estado.value
        assertEquals(null, e.error)
        val zip = e.zip
        assertNotNull(zip)
        assertEquals(0L, Reloj.desfase)
        // Al terminar vuelven los motores de Ajustes
        assertEquals(Motor.GRATIS, c.ia.actual().gerente); assertEquals(Motor.CLAUDE, c.ia.actual().anuncios)

        val dir = File("build/beta").apply { deleteRecursively(); mkdirs() }
        ZipFile(zip!!).use { z ->
            val nombres = z.entries().toList().map { it.name }
            listOf("resumen.md", "conversaciones.md", "depuracion.jsonl", "tablas/citas.json", "tablas/solicitudes.json").forEach { assertTrue("falta $it en $nombres", it in nombres) }
            assertTrue("faltan anuncios: $nombres", nombres.count { it.startsWith("anuncios/") && it.endsWith(".png") } == 3)
            z.entries().toList().forEach { en -> File(dir, en.name).apply { parentFile?.mkdirs() }.outputStream().use { o -> z.getInputStream(en).copyTo(o) } }
        }
        val resumen = File(dir, "resumen.md").readText()
        println(resumen)
        // Los casos que el gerente de mentira resuelve bien deben dar OK: si no, la herramienta o la verificación está mal
        listOf("Agendar una cita", "Choque de horario", "Clienta ambigua (dos Ana)", "Horas libres de mañana", "Se acabó un insumo", "«Ahora sí vamos con lo real» (demo)").forEach { caso ->
            val fila = resumen.lines().first { "| $caso |" in it }
            assertTrue("$caso no dio OK: $fila", "**OK**" in fila)
        }
        assertFalse("hubo citas encimadas", resumen.contains("❌") && resumen.lines().any { "encimadas" in it && "❌" in it })
        val eventos = File(dir, "depuracion.jsonl").readLines()
        assertTrue(eventos.any { "\"tipo\":\"herramienta\"" in it && "agendar_cita" in it })
        assertTrue("fechas simuladas no avanzan", eventos.map { it.substringAfter("\"simulada\":\"").take(10) }.distinct().size >= 15)
    }

    @Test fun duenaNoRepiteSuMensaje() = runBlocking {
        val pedidos = mutableListOf<String>()
        val respuestas = ArrayDeque(listOf("Agéndame a Laura mañana a las 3.", "listo, gracias"))
        val (msg, reintento) = siguienteSinRepetir("agendame a laura mañana a las 3", "Escribe tu siguiente mensaje") { pedidos += it; respuestas.removeFirst() }
        assertEquals("listo, gracias", msg)
        assertTrue(reintento)
        assertEquals(2, pedidos.size)
        assertTrue("el reintento debe pedir variar", "No lo repitas" in pedidos[1])

        pedidos.clear()
        val (otro, sinReintento) = siguienteSinRepetir("hola", "Escribe") { pedidos += it; "FIN" }
        assertEquals("FIN", otro)
        assertFalse(sinReintento)
        assertEquals(1, pedidos.size)
    }
}
