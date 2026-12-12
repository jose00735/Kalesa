package com.klsbeauty.app.ai

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.After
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

    @After fun sinHuella() { com.klsbeauty.app.auth.Huella.respuestaDePrueba = null }

    @Before fun datos() = runBlocking {
        com.klsbeauty.app.auth.Huella.respuestaDePrueba = true // la dueña confirma con su huella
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

    /** «Mañana» en huecos: dias=1 incluye mañana y fecha pide un día concreto. */
    @Test fun huecosIncluyeMananaYFecha() {
        com.klsbeauty.app.Reloj.ir(java.time.LocalDateTime.of(2026, 12, 7, 9, 0)) // lunes
        try {
            val uno = com.google.gson.JsonParser.parseString(llamar("huecos_agenda", "dias" to "1")).asJsonArray
            assertEquals(listOf("2026-12-07", "2026-12-08"), uno.map { it.asJsonObject["dia"].asString })
            val dia = com.google.gson.JsonParser.parseString(llamar("huecos_agenda", "fecha" to "2026-12-08")).asJsonArray
            assertEquals(listOf("2026-12-08"), dia.map { it.asJsonObject["dia"].asString })
            assertTrue(dia[0].asJsonObject["horas_libres_para_1h"].asString.startsWith("09:00"))
        } finally { com.klsbeauty.app.Reloj.real() }
    }

    /** Lo que se le manda a la IA empieza igual de un mensaje a otro: así la PC reutiliza lo leído. */
    @Test fun elPedidoNuevoEmpiezaIgualQueElAnterior() = runBlocking {
        val cfg = c.ia.actual()
        com.klsbeauty.app.Reloj.ir(java.time.LocalDateTime.of(2026, 12, 7, 9, 0))
        try {
            val fijo1 = sistemaFijo(c, cfg)
            val primero = conDatos(c, listOf(Msg("user", "Hola")))
            assertTrue(primero[0].texto.startsWith("<datos_de_hoy>") && primero[0].texto.endsWith("\n\nHola"))
            assertTrue(primero[0].texto.contains("son las 09:00"))
            // Una hora después: las instrucciones fijas no cambian y el mensaje viejo conserva sus datos.
            com.klsbeauty.app.Reloj.ir(java.time.LocalDateTime.of(2026, 12, 7, 10, 0))
            assertEquals(fijo1, sistemaFijo(c, cfg))
            assertFalse(fijo1.contains("son las"))
            val segundo = conDatos(c, listOf(Msg("user", "Hola"), Msg("assistant", "¡Hola!"), Msg("user", "¿Cómo vamos?")))
            assertEquals(primero[0], segundo[0])
            assertTrue(segundo[2].texto.contains("son las 10:00") && segundo[2].texto.endsWith("¿Cómo vamos?"))
            // Un «Hola» repetido más tarde lleva sus propios datos.
            val tercero = conDatos(c, segundo.map { it.copy(texto = it.texto.substringAfterLast("\n\n")) } + Msg("assistant", "x") + Msg("user", "Hola"))
            assertEquals(primero[0], tercero[0])
            assertTrue(tercero.last().texto.contains("son las 10:00"))
        } finally { com.klsbeauty.app.Reloj.real() }
    }

    /** Si dice que borró o editó algo (no tiene cómo), la app lo aclara; lo normal pasa igual. */
    @Test fun avisaCuandoDiceQueHizoAlgoQueNoPuede() {
        val aviso = "⚠ Aviso de la app"
        listOf("Listo, borré la cita de Ana.", "Ya la cancelo.", "Voy a eliminar ese gasto.", "La venta quedó eliminada.", "Listo, borrado.", "Le cambié el precio.")
            .forEach { assertTrue(it, conAvisoDeFacultades(it, emptyList()).contains(aviso)) }
        listOf("Eso no lo puedo hacer yo: bórrala en Agenda.", "Puedes cancelar la cita desde Agenda.", "El cambio de precio lo apruebas tú.", "Vamos 5 * 3 servicios.")
            .forEach { assertEquals(it, conAvisoDeFacultades(it, emptyList())) }
        assertTrue(conAvisoDeFacultades("Te agendé a Ana el viernes.", emptyList()).contains("no llegó a agendar"))
        assertEquals("Te agendé a Ana el viernes.", conAvisoDeFacultades("Te agendé a Ana el viernes.", listOf("agendar_cita")))
        // Si de verdad borró, no hay advertencia, pero sí la lista de lo que se borró.
        val e = Efectos().apply { lineas += "${Efectos.BORRADO} cita de Ana" }
        val r = conAvisoDeFacultades("Listo, borré la cita de Ana.", listOf("borrar"), e)
        assertFalse(r, r.contains(aviso))
        assertTrue(r, r.contains("Cambios hechos por el gerente:\n🗑 Borrado: cita de Ana") && r.contains("restaure"))
    }

    /** Promesas sin herramienta («le envío un WhatsApp», «la llamo», «te aviso en la tarde»): aviso salvo que deje pedido o nota. */
    @Test fun avisaCuandoPrometeContactarSinPedido() = runBlocking {
        val aviso = "no puede enviar mensajes"
        listOf("Listo, le envío un WhatsApp a Ana.", "Yo la llamo mañana.", "Te aviso en la tarde.", "Voy a escribirle a Marta.", "Me comunico con ella.")
            .forEach { assertTrue(it, conAvisoDeFacultades(it, emptyList()).contains(aviso)) }
        listOf("Escríbele tú a Ana por WhatsApp.", "Te aviso que la cuota va bien.", "Llámala hoy antes de las 5.", "Te recuerdo que mañana hay 3 citas.")
            .forEach { assertEquals(it, conAvisoDeFacultades(it, emptyList())) }
        assertEquals("Le escribo a Ana mañana.", conAvisoDeFacultades("Le escribo a Ana mañana.", listOf("crear_solicitud")))
        assertEquals("Te aviso en la tarde.", conAvisoDeFacultades("Te aviso en la tarde.", listOf("recordar")))
        val p = sistemaFijo(c, c.ia.actual())
        assertTrue(p.contains("No prometas acciones que no puedes hacer tú") && p.contains("crear_solicitud (tipo CONTACTO"))
    }

    /** Crear clientas sin duplicarlas y completar sus fichas desde el chat, con constancia en el historial. */
    @Test fun creaYAnotaClientas() = runBlocking {
        val ef = Efectos()
        fun h(n: String, vararg a: Pair<String, String>) = runBlocking { ejecutarClientas(c, Llamada("x", n, JsonObject().apply { a.forEach { (k, v) -> addProperty(k, v) } }), ef)!! }
        assertTrue(h("crear_clienta", "nombre" to "Valentina  Ríos", "bebida" to "tinto").startsWith("Clienta #"))
        val v = c.repo.clients.list().single { it.name == "Valentina Ríos" }
        assertEquals("tinto", v.drink)
        // Con nombre parecido pregunta antes de duplicar.
        assertTrue(h("crear_clienta", "nombre" to "valentina rios").startsWith("Ya hay clientas"))
        assertTrue(h("crear_clienta", "nombre" to "Valentina Ríos", "aunque_exista" to "si").startsWith("Clienta #"))
        // Con dos Valentinas, anotar pide cuál; con el id, anota y los cuidados se suman.
        assertTrue(h("anotar_clienta", "clienta" to "Valentina", "cuidados" to "x").startsWith("Hay varias"))
        h("anotar_clienta", "clienta" to "#${v.id}", "cuidados" to "Alérgica al acrílico")
        val r = h("anotar_clienta", "clienta" to "#${v.id}", "cumpleanos" to "14 de marzo", "cuidados" to "Piel sensible")
        assertTrue(r, r.contains("Cumpleaños: 14 de marzo"))
        assertEquals("Alérgica al acrílico; Piel sensible", c.repo.clients.get(v.id)!!.careNotes)
        assertTrue(h("anotar_clienta", "clienta" to "#${v.id}", "bebida" to "tinto").startsWith("No había nada nuevo"))
        assertTrue(ef.tocoClientas && ef.lineas.any { it.contains("nueva clienta Valentina Ríos (Bebida: tinto)") })
        assertTrue(c.repo.changes.since(0).any { it.tabla == "clientes" && it.entityId == v.id && it.accion == "EDITAR" })
        // Anotó de verdad: decir «le actualicé la ficha» no lleva advertencia.
        assertFalse(conAvisoDeFacultades("Le actualicé la ficha.", listOf("anotar_clienta"), ef).contains("⚠"))
    }

    /** Borrar desde el chat queda en el historial: se lista y se restaura, con la clienta y sus ventas. */
    @Test fun borraListaYRestaura() = runBlocking {
        val r = c.repo
        val hoy = LocalDate.now()
        val ana = r.clients.upsert(ClientEntity(name = "Ana María Gómez"))
        r.visits.upsert(VisitEntity(clientId = ana, serviceId = 1, day = hoy.toEpochDay(), price = 38_000))
        val manana = hoy.plusDays(1).atTime(15, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        r.appointments.upsert(AppointmentEntity(clientId = ana, serviceId = 1, startMillis = manana))
        r.appointments.upsert(AppointmentEntity(clientName = "Luisa", serviceId = 2, startMillis = manana + 3_600_000))
        val ef = Efectos()
        fun b(vararg a: Pair<String, String>) = runBlocking { ejecutarBorrado(c, Llamada("x", "borrar", JsonObject().apply { a.forEach { (k, v) -> addProperty(k, v) } }), ef)!! }

        // Dos citas ese día: sin nombre pregunta cuál; con el nombre (sin tildes) la encuentra.
        assertTrue(b("que" to "CITA", "fecha" to hoy.plusDays(1).toString(), "motivo" to "x").startsWith("Hay 2"))
        assertTrue(b("que" to "CITA", "fecha" to hoy.plusDays(1).toString(), "clienta" to "ana maria", "motivo" to "se mudó").startsWith(Efectos.BORRADO))
        assertEquals(1, r.appointments.all().first().size)
        // La clienta se va con su venta, y vuelve completa.
        assertTrue(b("que" to "CLIENTA", "clienta" to "Gómez", "motivo" to "duplicada").contains("con sus 1 ventas"))
        assertNull(r.clients.get(ana))
        assertTrue(ef.borro)
        val lista = ejecutarBorrado(c, Llamada("x", "borrados_recientes", JsonObject()), ef)!!
        assertTrue(lista, lista.contains("Ana María Gómez (con 1 registros suyos)") && lista.contains("motivo: Gerente (chat): duplicada"))
        val num = Regex("#(\\d+)[^\\n]*Ana María Gómez \\(").find(lista)!!.groupValues[1]
        val rest = ejecutarBorrado(c, Llamada("x", "restaurar", JsonObject().apply { addProperty("id", num) }), ef)!!
        assertTrue(rest, rest.startsWith(Efectos.RESTAURADO))
        assertNotNull(r.clients.get(ana))
        assertEquals(1, r.visits.listByClient(ana).size)
        assertTrue(ef.restauro)
        // No se restaura dos veces, ni se borra lo que no está permitido.
        assertTrue(ejecutarBorrado(c, Llamada("x", "restaurar", JsonObject().apply { addProperty("id", num) }), ef)!!.contains("ya no se puede"))
        assertTrue(b("que" to "PRODUCTO", "motivo" to "x").startsWith("Solo puedo"))
    }

    @Test fun elRecorteSoloSeMueveCadaDiezMensajes() {
        assertEquals(0, ventana(29))
        assertEquals(10, ventana(30))
        assertEquals(10, ventana(39))
        assertEquals(20, ventana(40))
        assertTrue((30..200).all { n -> n - ventana(n) in 20..29 })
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

    /** Android (ICU) no acepta (?U) y el gerente fallaba en el teléfono aunque las pruebas en la PC pasaran (1.13.3). */
    @Test fun sinBanderasDeRegexQueAndroidRechaza() {
        val fuentes = java.io.File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("no encontré las fuentes", fuentes.isNotEmpty())
        val malas = fuentes.flatMap { f -> f.readLines().withIndex()
            .filter { (_, l) -> Regex("""\(\?[a-zA-Z]*U[a-zA-Z]*\)""").containsMatchIn(l.substringBefore("//")) }
            .map { (i, _) -> "${f.name}:${i + 1}" } }
        assertTrue("(?U) no funciona en Android: $malas", malas.isEmpty())
    }

    /** Ronda del día 2 en beta: repetía `memoria` y agotaba los pasos sin responder. */
    @Test fun bucleNoRepiteConsultasYCierraSinHerramientas() = runBlocking {
        var ejecutadas = 0
        val terco = object : Proveedor {
            override val motor = Motor.CLAUDE
            override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int) =
                if (herramientas.isEmpty()) Respuesta("Hoy faltan 3 servicios.", emptyList())
                else Respuesta("", listOf(Llamada("l${mensajes.size}", "memoria", JsonObject())))
        }
        val (texto, msgs) = conversar(terco, "s", listOf(Msg("user", "ronda")), HERRAMIENTAS_GERENTE, { ejecutadas++; "bitácora" }, maxPasos = 3)
        assertEquals("memoria se ejecuta una sola vez", 1, ejecutadas)
        assertTrue(msgs.any { it.rol == "tool" && it.texto.startsWith("Ya consultaste") })
        assertEquals("Hoy faltan 3 servicios.", texto)
    }

    @Test fun rondaPideSoloLasSolicitudesMasUrgentes() {
        assertTrue(RONDA_SOLICITUDES.contains("2 o 3 más urgentes"))
        assertTrue(RONDA_SOLICITUDES.contains("no le pidas a la dueña aprobarlas"))
    }
}
