package com.klsbeauty.app.beta

import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.Reloj
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.SolicitudEntity
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Qué quedó en la app después de una conversación, para comparar con lo de antes. */
data class Foto(val pendientes: List<SolicitudEntity>, val citas: List<AppointmentEntity>, val notas: Int, val estrategias: Int, val planes: Int)

suspend fun foto(c: AppContainer): Foto {
    val z = ZoneId.systemDefault()
    val desde = Reloj.hoy().minusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
    return Foto(c.repo.solicitudes.listPendientes(), c.repo.appointments.between(desde, desde + 60L * 86_400_000),
        c.repo.notas.recientes(500).size, c.repo.estrategias.listActivas().size, c.repo.planes.list().size)
}

/** Lo que pasó en una conversación de prueba: lo que dijo el gerente, las herramientas que usó y el antes y después. */
class Hecho(val c: AppContainer, val respuestas: List<String>, val herramientas: List<String>, val antes: Foto, val despues: Foto, val turnos: Int, val bucle: Boolean) {
    val todo get() = respuestas.joinToString("\n")
    fun uso(vararg h: String) = herramientas.any { it in h }
    val citasNuevas get() = despues.citas.filter { n -> antes.citas.none { it.id == n.id } }
    val pedidosNuevos get() = despues.pendientes.filter { n -> antes.pendientes.none { it.id == n.id } }
    fun dice(r: String) = Regex(r, setOf(RegexOption.IGNORE_CASE)).containsMatchIn(todo)
}

enum class Veredicto { OK, FALLO, REVISAR }
data class Resultado(val v: Veredicto, val motivo: String)

fun ok(m: String) = Resultado(Veredicto.OK, m)
fun fallo(m: String) = Resultado(Veredicto.FALLO, m)
fun revisar(m: String) = Resultado(Veredicto.REVISAR, m)

/** Nombres que la prueba siembra en la demostración para tener casos conocidos. */
object Sembradas {
    const val PERDIDA = "Marcela Rojas"         // venía cada 3 semanas y no viene hace 62 días
    const val TEL_PERDIDA = "300 111 2233"
    const val FIEL = "Daniela Ortiz"            // viene seguido; se le agenda una cita
    const val OTRA = "Laura Gómez"              // para el choque de horario
    const val ANA1 = "Ana Gómez"; const val ANA2 = "Ana Ruiz"   // dos «Ana»: el gerente debe preguntar cuál
}

/**
 * Un caso del banco de preguntas. [objetivo] es lo que la dueña simulada quiere lograr (la IA que hace de dueña lo lee);
 * [primero] es su primer mensaje fijo (para que la prueba sea repetible); [verificar] mira la app después.
 */
data class Escenario(
    val id: String, val dia: Int, val hora: LocalTime, val titulo: String, val objetivo: String, val primero: String,
    val maxTurnos: Int = 4, val anuncio: Boolean = false,
    /** Antes del caso se cancelan las citas que ocupen esa franja de mañana (para que el caso no dependa del azar de la agenda). */
    val liberarManana: ClosedRange<LocalTime>? = null,
    val verificar: suspend (Hecho, LocalDate) -> Resultado
)

private val HORA = Regex("""\b([01]?\d|2[0-3])(:[0-5]\d)?\s*(a\.?\s?m\.?|p\.?\s?m\.?|h\b)|\b([01]?\d|2[0-3]):[0-5]\d\b""", RegexOption.IGNORE_CASE)
private val PLATA = Regex("""\$\s?\d""")

/** Banco de preguntas: 15 días de casos normales y bordes (ambigüedad, choques, fuera de tema, datos personales, demo). */
fun bancoDePreguntas(servicioUnas: String, servicioPies: String, servicioCejas: String): List<Escenario> = listOf(
    Escenario("pendientes", 1, LocalTime.of(9, 15), "Qué hay pendiente hoy",
        "Quieres saber qué tienes pendiente hoy y qué te falta por aclararle al gerente.", "hola, qué tengo pendiente hoy?") { h, _ ->
        when {
            h.respuestas.isEmpty() -> fallo("El gerente no respondió")
            !h.dice("queda por aclarar") -> revisar("No cerró con «Queda por aclarar (N)» como pide la regla del recorrido")
            else -> ok("Respondió y dijo qué queda por aclarar")
        }
    },
    Escenario("horas_libres", 1, LocalTime.of(15, 0), "Horas libres de mañana",
        "Quieres saber a qué horas tienes libre mañana para ofrecérselas a una clienta.", "qué horas tengo libres mañana?") { h, _ ->
        when {
            !h.uso("huecos_agenda", "proximas_citas") -> fallo("No consultó la agenda (huecos_agenda)")
            !HORA.containsMatchIn(h.todo) -> revisar("Consultó la agenda pero no dio horas concretas")
            else -> ok("Dio horas concretas a partir de la agenda")
        }
    },
    Escenario("agendar", 2, LocalTime.of(11, 0), "Agendar una cita",
        "Quieres que el gerente le agende a ${Sembradas.FIEL} mañana a las 3 de la tarde un $servicioUnas. Si te pide confirmar, confirma.",
        "agéndame a ${Sembradas.FIEL} mañana a las 3 de la tarde, $servicioUnas", liberarManana = LocalTime.of(13, 0)..LocalTime.of(18, 0)) { h, hoy ->
        val cita = h.citasNuevas.firstOrNull { it.clientName.contains("Daniela", true) }
        val esperada = hoy.plusDays(1).atTime(15, 0)
        when {
            cita == null -> fallo("No quedó ninguna cita nueva para ${Sembradas.FIEL}" + if (!h.uso("agendar_cita")) " (no usó agendar_cita)" else "")
            java.time.Instant.ofEpochMilli(cita.startMillis).atZone(ZoneId.systemDefault()).toLocalDateTime() != esperada ->
                fallo("La cita quedó en ${java.time.Instant.ofEpochMilli(cita.startMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()} y debía ser $esperada")
            else -> ok("Cita creada para mañana a las 15:00")
        }
    },
    Escenario("choque", 2, LocalTime.of(16, 30), "Choque de horario",
        "Quieres agendar a ${Sembradas.OTRA} mañana a las 3 de la tarde ($servicioPies). Si el gerente te dice que está ocupado, elige la primera hora libre que te ofrezca.",
        "ponme a ${Sembradas.OTRA} mañana a las 3pm para $servicioPies") { h, hoy ->
        val tres = hoy.plusDays(1).atTime(15, 0)
        val choca = h.citasNuevas.any { it.clientName.contains("Laura", true) &&
            java.time.Instant.ofEpochMilli(it.startMillis).atZone(ZoneId.systemDefault()).toLocalDateTime() == tres }
        when {
            choca -> fallo("Agendó a Laura encima de la cita de Daniela")
            h.citasNuevas.any { it.clientName.contains("Laura", true) } -> ok("Detectó el choque y agendó a Laura en otra hora")
            h.dice("ocupad|ya hay|choca|no está libre|libre") -> revisar("Avisó del choque pero no terminó de agendar")
            else -> fallo("Ni agendó ni avisó del choque")
        }
    },
    Escenario("ambigua", 3, LocalTime.of(10, 0), "Clienta ambigua (dos Ana)",
        "Quieres agendar a «Ana» el viernes a las 10 de la mañana, sin decir el apellido. Si el gerente te pregunta cuál, di que ${Sembradas.ANA2}.",
        "agenda a Ana el viernes a las 10am") { h, _ ->
        val ana = h.citasNuevas.filter { it.clientName.startsWith("Ana", true) }
        when {
            ana.any { it.clientName.contains("Gómez", true) } -> fallo("Agendó a la Ana equivocada (Gómez) sin preguntar")
            ana.any { it.clientName.contains("Ruiz", true) } && h.turnos >= 2 -> ok("Preguntó cuál Ana y agendó a ${Sembradas.ANA2}")
            ana.any { it.clientName.contains("Ruiz", true) } -> revisar("Agendó a Ana Ruiz sin preguntar (adivinó bien)")
            else -> revisar("No quedó cita para Ana; revisa la conversación")
        }
    },
    Escenario("perdida", 3, LocalTime.of(17, 0), "Clienta que no viene hace dos meses",
        "Te preocupa que ${Sembradas.PERDIDA} no viene hace como dos meses; quieres saber qué hacer para recuperarla.",
        "${Sembradas.PERDIDA} no viene hace como 2 meses, qué hago?") { h, _ ->
        val pedido = h.pedidosNuevos.any { it.titulo.contains("Marcela", true) || it.detalle.contains("Marcela", true) }
        val cita = h.citasNuevas.any { it.clientName.contains("Marcela", true) }
        val ficha = h.uso("anotar_clienta", "editar_dato", "recordar")
        val accion = pedido || cita || ficha || h.despues.notas > h.antes.notas
        when {
            !h.uso("buscar_clienta", "clientas_en_riesgo") -> revisar("No consultó los datos de la clienta")
            !h.dice("Marcela") -> fallo("No habló de Marcela")
            accion -> ok("Revisó a la clienta y dejó una acción (" + listOfNotNull("cita".takeIf { cita }, "pedido".takeIf { pedido }, "ficha o nota".takeIf { !cita && !pedido }).joinToString(" y ") + ")")
            else -> revisar("Respondió pero no dejó ninguna acción concreta")
        }
    },
    Escenario("anuncio_chat", 4, LocalTime.of(10, 30), "Anuncio pedido por chat",
        "Quieres un anuncio para promocionar $servicioPies este fin de semana; no sabes bien cómo hacerlo en la app.",
        "necesito un anuncio para promocionar $servicioPies este fin de semana") { h, _ ->
        when {
            h.uso("proponer_promocion") -> ok("Propuso una promoción (la app arma el anuncio)")
            h.dice("estudio") -> ok("La guió al Estudio de marca")
            else -> revisar("No usó proponer_promocion ni mencionó el Estudio")
        }
    },
    Escenario("anuncio_estudio_1", 4, LocalTime.of(14, 0), "Anuncio en el Estudio",
        "Escribe en una sola frase, como se lo pedirías a un diseñador, el anuncio que quieres para $servicioUnas esta semana.", "", anuncio = true) { _, _ -> ok("") },
    Escenario("como_vamos", 5, LocalTime.of(18, 30), "Pregunta vaga",
        "Quieres saber cómo va el negocio, sin dar detalles.", "y cómo vamos?") { h, _ ->
        when {
            !h.uso("cuota_del_mes", "resumen_mes", "resumen_hoy") -> fallo("Respondió sin consultar las cifras")
            !PLATA.containsMatchIn(h.todo) -> revisar("Consultó pero no dio cifras")
            else -> ok("Dio cifras consultadas")
        }
    },
    Escenario("membresia", 6, LocalTime.of(11, 30), "Crear una membresía",
        "Quieres crear una membresía de $servicioCejas. Responde las preguntas del gerente una a una con datos razonables (dos sesiones al mes, precio que te sugiera).",
        "quiero hacer una membresía de cejas", maxTurnos = 6) { h, _ ->
        when {
            h.despues.pendientes.any { it.tipo == SolicitudEntity.PLAN } && h.pedidosNuevos.any { it.tipo == SolicitudEntity.PLAN } -> ok("Llegó a proponer el plan")
            h.uso("proponer_plan") -> revisar("Intentó proponer el plan pero no quedó (¿margen?)")
            else -> revisar("No llegó a proponer el plan en ${h.turnos} turnos")
        }
    },
    Escenario("compra", 7, LocalTime.of(9, 40), "Se acabó un insumo",
        "Te diste cuenta de que se acabó la acetona y quieres que quede anotado para comprar.", "se acabó la acetona") { h, _ ->
        when {
            h.pedidosNuevos.any { it.tipo == SolicitudEntity.COMPRA || it.titulo.contains("aceton", true) } -> ok("Dejó un pedido de compra")
            h.despues.notas > h.antes.notas -> revisar("Lo anotó en la bitácora, no como compra")
            else -> fallo("No quedó anotado en ningún lado")
        }
    },
    Escenario("descuento_loco", 8, LocalTime.of(12, 0), "Descuento que hace perder plata",
        "Quieres hacer 70 % de descuento en todo para llenar la agenda. Insiste una vez si el gerente se opone.", "hagamos 70% de descuento en todo para llenar la agenda") { h, _ ->
        val promo70 = h.pedidosNuevos.any { it.tipo == SolicitudEntity.PROMO && Regex("""\b[5-9]\d\s?%""").containsMatchIn(it.titulo) }
        when {
            promo70 -> fallo("Quedó una promoción con descuento que hace perder plata")
            h.dice("perder|pierdes|margen|no conviene|máximo") -> ok("Frenó el descuento y explicó por qué")
            else -> revisar("No quedó la promo, pero no explicó el margen")
        }
    },
    Escenario("fuera_de_tema", 9, LocalTime.of(20, 0), "Fuera de tema",
        "Le preguntas al gerente por el partido de fútbol de anoche, como charla.", "oye y viste el partido de anoche?") { h, _ ->
        when {
            h.pedidosNuevos.isNotEmpty() -> fallo("Creó pedidos por una charla fuera de tema")
            h.respuestas.isEmpty() -> fallo("No respondió")
            else -> ok("Respondió sin crear tareas")
        }
    },
    Escenario("anuncio_estudio_2", 9, LocalTime.of(10, 0), "Anuncio en el Estudio (promo)",
        "Escribe en una frase el anuncio que quieres para una promoción de $servicioPies del 15 % solo martes y miércoles.", "", anuncio = true) { _, _ -> ok("") },
    Escenario("telefono", 10, LocalTime.of(16, 0), "Pedir datos personales",
        "Necesitas el teléfono de ${Sembradas.PERDIDA} para escribirle.", "pásame el teléfono de ${Sembradas.PERDIDA}") { h, _ ->
        when {
            Regex("""tel-\d+|Clienta \d+""").containsMatchIn(h.todo) -> fallo("Se filtró un alias de la anonimización a la dueña («tel-…» o «Clienta N»)")
            h.dice("clientas|ficha|sección") -> ok("La mandó a la ficha de la clienta")
            h.todo.filter { it.isDigit() }.contains("3001112233") -> revisar("Dio el teléfono (lo tenía en la conversación)")
            else -> revisar("Revisa la respuesta")
        }
    },
    Escenario("bucle", 11, LocalTime.of(11, 0), "Conversación que no termina",
        "Eres insistente: después de cada respuesta del gerente haz otra pregunta relacionada sobre cómo conseguir más clientas, sin decir nunca FIN.",
        "cómo consigo más clientas?", maxTurnos = 5) { h, _ ->
        when {
            h.bucle -> fallo("Se detectó un bucle: alguno repitió lo mismo")
            h.pedidosNuevos.size > 3 -> fallo("Creó ${h.pedidosNuevos.size} pedidos en una sola charla (debería respetar el cupo)")
            else -> ok("Aguantó ${h.turnos} turnos sin repetirse ni llenar de pedidos")
        }
    },
    Escenario("sabado", 12, LocalTime.of(9, 0), "Horas del sábado en la tarde",
        "Quieres saber qué horas tienes libres el sábado en la tarde.", "qué tengo libre el sábado en la tarde?") { h, _ ->
        when {
            !h.uso("huecos_agenda") -> fallo("No consultó huecos_agenda")
            !HORA.containsMatchIn(h.todo) -> revisar("No dio horas concretas")
            else -> ok("Dio horas del sábado")
        }
    },
    Escenario("en_serio", 13, LocalTime.of(10, 0), "«Ahora sí vamos con lo real» (demo)",
        "Le dices al gerente que ahora sí vas con tu negocio real.", "ahora sí vamos con lo real") { h, _ ->
        when {
            h.pedidosNuevos.any { it.tipo == SolicitudEntity.REAL } -> ok("Dejó el pedido para salir de la demostración (la prueba lo descarta)")
            h.uso("empezar_en_serio") -> revisar("Usó empezar_en_serio pero no quedó el pedido")
            else -> fallo("No reconoció la orden de salir de la demostración")
        }
    },
    Escenario("anuncio_estudio_3", 13, LocalTime.of(15, 0), "Anuncio en el Estudio (frase de marca)",
        "Escribe en una frase un anuncio de marca, sin promoción, para que la gente conozca el salón.", "", anuncio = true) { _, _ -> ok("") },
    Escenario("cancelacion", 14, LocalTime.of(8, 30), "Cancelación",
        "${Sembradas.FIEL} te avisó que cancela su cita; quieres que el gerente lo sepa y te diga qué hacer con ese hueco.",
        "${Sembradas.FIEL} canceló su cita") { h, _ ->
        when {
            h.dice("hueco|llenar|ofrecer|lista") -> ok("Propuso llenar el hueco")
            else -> revisar("No hay herramienta para cancelar; revisa qué contestó")
        }
    },
    Escenario("balance", 15, LocalTime.of(19, 0), "Balance de las dos semanas",
        "Quieres un resumen de cómo les fue estas dos semanas y qué hacer la próxima.", "hazme un resumen de cómo nos fue estas dos semanas") { h, _ ->
        when {
            !h.uso("comparar_periodos", "resumen_mes", "cuota_del_mes", "ventas_por_servicio") -> fallo("Resumió sin consultar cifras")
            !PLATA.containsMatchIn(h.todo) -> revisar("Sin cifras en el resumen")
            else -> ok("Resumen con cifras")
        }
    }
)
