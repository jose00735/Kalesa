package com.klsbeauty.app.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.data.db.NotaGerente
import com.klsbeauty.app.data.db.SolicitudEntity
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.marca.Marca
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.ceil

/** Cuánto falta para la meta del mes y cuántos servicios hay que conseguir. */
data class Cuota(
    val ventas: Long, val meta: Long, val equilibrio: Long, val ticket: Double,
    val diasRestantes: Int, val faltaMeta: Long, val serviciosMeta: Int, val faltaEquilibrio: Long, val serviciosEquilibrio: Int
) {
    val porDiaMeta get() = if (diasRestantes > 0) ceil(serviciosMeta.toDouble() / diasRestantes).toInt() else serviciosMeta
    val porDiaEquilibrio get() = if (diasRestantes > 0) ceil(serviciosEquilibrio.toDouble() / diasRestantes).toInt() else serviciosEquilibrio
    fun frase(): String = when {
        faltaMeta <= 0 -> "Meta del mes cumplida: ${Fmt.money(ventas)} vendidos ✓ Todo lo demás es ganancia."
        faltaEquilibrio > 0 -> "Para cubrir los gastos del mes faltan ${Fmt.money(faltaEquilibrio)}: $serviciosEquilibrio servicios (≈ $porDiaEquilibrio al día en $diasRestantes días de trabajo). Para la meta: $serviciosMeta servicios (≈ $porDiaMeta al día)."
        else -> "Gastos del mes cubiertos ✓ Para la meta faltan ${Fmt.money(faltaMeta)}: $serviciosMeta servicios (≈ $porDiaMeta al día en $diasRestantes días de trabajo)."
    }
}

suspend fun calcularCuota(c: AppContainer, hoy: LocalDate = com.klsbeauty.app.Reloj.hoy()): Cuota {
    val repo = c.repo
    val s = repo.settings.current()
    val servicios = repo.services.list()
    val visitas = repo.visits.list()
    val fijos = repo.fixedCosts.list()
    val activos = repo.staff.all().first().count { it.active }
    val ym = YearMonth.from(hoy)
    val m = Metrics.month(ym, visitas, servicios.associateBy { it.id }, fijos, repo.expenses.all().first(), s, activos)
    val mc = if (m.ventas > 0) m.mcPct else Metrics.catalogMarginPct(servicios, s.variableCostPct)
    val total = Metrics.fixedTotal(fijos) + m.otrosGastos
    val meta = Metrics.salesForGoal(total, s.profitGoal, mc).toLong()
    val eq = Metrics.breakEven(total, mc).toLong()
    val ticket = if (m.ticket > 0) m.ticket else servicios.filter { it.active }.map { it.price }.average().takeIf { !it.isNaN() } ?: 1.0
    // Días de trabajo que quedan (incluido hoy). Con 26 días o menos al mes se asume que el domingo se descansa.
    val descansaDomingo = s.workDaysMonth <= 26
    val dias = (hoy.dayOfMonth..ym.lengthOfMonth()).count { d -> !(descansaDomingo && ym.atDay(d).dayOfWeek == DayOfWeek.SUNDAY) }
    val fm = (meta - m.ventas).coerceAtLeast(0); val fe = (eq - m.ventas).coerceAtLeast(0)
    return Cuota(m.ventas, meta, eq, ticket, dias, fm, ceil(fm / ticket).toInt(), fe, ceil(fe / ticket).toInt())
}

private fun nombre(n: String) = n.trim().split(" ").firstOrNull().orEmpty()
private fun dia(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/** Herramientas extra para pensar estrategia. */
object Analisis {
    suspend fun ventasPorServicio(c: AppContainer, dias: Int): JsonArray {
        val desde = com.klsbeauty.app.Reloj.hoy().minusDays(dias.toLong()).toEpochDay()
        val sv = c.repo.services.list().associateBy { it.id }
        val s = c.repo.settings.current()
        return JsonArray().apply {
            c.repo.visits.list().filter { it.day >= desde }.groupBy { it.serviceId }.entries.sortedByDescending { e -> e.value.sumOf { it.price } }.forEach { (id, l) ->
                val x = sv[id]
                add(JsonObject().apply {
                    addProperty("servicio", x?.name ?: "?"); addProperty("veces", l.size); addProperty("vendido", l.sumOf { it.price })
                    x?.let { addProperty("ganancia_por_hora", Metrics.marginPerHour(it, s.variableCostPct).toLong()) }
                })
            }
        }
    }

    suspend fun ventasPorDiaSemana(c: AppContainer, semanas: Int): JsonObject {
        val desde = com.klsbeauty.app.Reloj.hoy().minusWeeks(semanas.toLong())
        val nombres = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
        val por = c.repo.visits.list().filter { LocalDate.ofEpochDay(it.day) >= desde }.groupBy { LocalDate.ofEpochDay(it.day).dayOfWeek.value - 1 }
        return JsonObject().apply { nombres.forEachIndexed { i, n -> addProperty(n, por[i]?.size ?: 0) }; addProperty("semanas", semanas) }
    }

    /** Horas libres por día en los próximos días, según las horas productivas configuradas (desde las 9 a. m.). */
    suspend fun huecosAgenda(c: AppContainer, dias: Int): JsonArray {
        val s = c.repo.settings.current()
        val z = ZoneId.systemDefault()
        val hoy = com.klsbeauty.app.Reloj.hoy()
        val citas = c.repo.appointments.between(hoy.atStartOfDay(z).toInstant().toEpochMilli(), hoy.plusDays(dias.toLong()).atStartOfDay(z).toInstant().toEpochMilli())
            .filter { it.status != Estado.CANCELADA && it.status != Estado.NO_ASISTIO }
        return JsonArray().apply {
            (0 until dias).map { hoy.plusDays(it.toLong()) }.filter { !(s.workDaysMonth <= 26 && it.dayOfWeek == DayOfWeek.SUNDAY) }.forEach { d ->
                val ocupado = citas.filter { dia(it.startMillis) == d }.sumOf { it.durationMin } / 60.0
                add(JsonObject().apply { addProperty("dia", d.toString()); addProperty("horas_ocupadas", Fmt.num(ocupado, 1)); addProperty("horas_libres", Fmt.num((s.productiveHoursDay - ocupado).coerceAtLeast(0.0), 1)) })
            }
        }
    }

    suspend fun clientasTop(c: AppContainer, n: Int): JsonArray {
        val s = c.repo.settings.current()
        return JsonArray().apply {
            Metrics.clientStats(c.repo.clients.list(), c.repo.visits.list(), s).sortedByDescending { it.total }.take(n).forEach { st ->
                add(JsonObject().apply { addProperty("id", st.client.id); addProperty("nombre", nombre(st.client.name)); addProperty("gastado", st.total); addProperty("visitas", st.visits); addProperty("estado", st.status.label) })
            }
        }
    }

    suspend fun retencion(c: AppContainer): JsonObject {
        val s = c.repo.settings.current()
        val r = Metrics.retention(c.repo.clients.list(), c.repo.visits.list(), s.retentionMonths)
        val st = Metrics.clientStats(c.repo.clients.list(), c.repo.visits.list(), s)
        return JsonObject().apply {
            addProperty("meses_comparados", s.retentionMonths)
            addProperty("grr_pct", (r.grr * 100).toLong()); addProperty("nrr_pct", (r.nrr * 100).toLong()); addProperty("churn_pct", (r.churn * 100).toLong())
            addProperty("activas", st.count { it.status == ClientStatus.ACTIVA }); addProperty("en_riesgo", st.count { it.status == ClientStatus.RIESGO })
            addProperty("perdidas", st.count { it.status == ClientStatus.PERDIDA }); addProperty("total", st.size)
        }
    }

    suspend fun competencia(c: AppContainer): JsonArray {
        val sv = c.repo.services.list().associateBy { it.id }
        return JsonArray().apply {
            c.repo.market.prices().first().groupBy { it.serviceId }.forEach { (id, l) ->
                val mio = sv[id]
                add(JsonObject().apply {
                    addProperty("servicio", mio?.name ?: l.first().observed); addProperty("promedio_competencia", l.map { it.price }.average().toLong())
                    addProperty("min", l.minOf { it.price }); addProperty("max", l.maxOf { it.price }); mio?.let { addProperty("precio_kalesa", it.price) }
                })
            }
        }
    }

    /** Compara los últimos [dias] con los [dias] anteriores, de todo o de un servicio. */
    suspend fun compararPeriodos(c: AppContainer, servicio: String?, dias: Int): JsonObject {
        val hoy = com.klsbeauty.app.Reloj.hoy().toEpochDay()
        val sv = servicio?.takeIf { it.isNotBlank() }?.let { n -> c.repo.services.list().firstOrNull { it.name.equals(n, true) || it.name.contains(n, true) } }
        val v = c.repo.visits.list().filter { sv == null || it.serviceId == sv.id }
        val ahora = v.filter { it.day > hoy - dias }; val antes = v.filter { it.day <= hoy - dias && it.day > hoy - 2 * dias }
        return JsonObject().apply {
            addProperty("servicio", sv?.name ?: "todos"); addProperty("dias", dias)
            addProperty("servicios_ahora", ahora.size); addProperty("vendido_ahora", ahora.sumOf { it.price })
            addProperty("servicios_antes", antes.size); addProperty("vendido_antes", antes.sumOf { it.price })
        }
    }
}

internal fun esquema(vararg props: Pair<String, String>, requeridos: List<String> = props.map { it.first }) = JsonObject().apply {
    addProperty("type", "object")
    add("properties", JsonObject().apply { props.forEach { (k, d) -> add(k, JsonObject().apply { addProperty("type", "string"); addProperty("description", d) }) } })
    add("required", JsonArray().apply { requeridos.forEach { add(it) } })
}

private val AREAS_TXT = Area.entries.joinToString("|") { it.name }

val HERRAMIENTAS_GERENTE = listOf(
    Herramienta("cuota_del_mes", "Cuánto falta para cubrir gastos y para la meta del mes, en dinero y en número de servicios por día.", esquema()),
    Herramienta("resumen_hoy", "Ventas registradas hoy, citas de hoy por estado y pedidos pendientes.", esquema()),
    Herramienta("resumen_mes", "Ventas, utilidad, meta, punto de equilibrio, margen y ocupación del mes actual.", esquema()),
    Herramienta("ventas_por_servicio", "Qué servicios se venden más y cuánto dejan por hora en los últimos días.", esquema("dias" to "Días hacia atrás, por ejemplo 30")),
    Herramienta("ventas_por_dia_semana", "Servicios por día de la semana en las últimas semanas (para ver días flojos).", esquema("semanas" to "Semanas hacia atrás, por ejemplo 8")),
    Herramienta("huecos_agenda", "Horas libres concretas (bloques de 1 hora, de 9:00 a 19:00) por día en la agenda: hoy y los días siguientes, o un día concreto con fecha. Úsala cuando pregunten qué horas hay libres (para «mañana» usa fecha o dias=1).",
        esquema("dias" to "Días después de hoy a incluir: 0 solo hoy, 1 hoy y mañana, 7 la semana", "fecha" to "Opcional: un día concreto AAAA-MM-DD", requeridos = emptyList())),
    Herramienta("buscar_clienta", "Busca una clienta por nombre (o id): visitas, gastado, última visita, días sin venir, cada cuánto suele volver, servicio favorito y próxima cita.",
        esquema("nombre" to "Nombre o parte del nombre, o el id")),
    Herramienta("agendar_cita", "Agenda una cita en la agenda. Revisa que el hueco esté libre; si choca, devuelve horas libres para que le preguntes a la dueña. Úsala solo cuando la dueña lo pida o lo apruebe.",
        esquema("clienta" to "Nombre completo o id de la clienta", "servicio" to "Nombre del servicio", "fecha" to "AAAA-MM-DD", "hora" to "HH:mm en 24 horas",
            "notas" to "Notas opcionales", requeridos = listOf("clienta", "servicio", "fecha", "hora"))),
    Herramienta("clientas_top", "Las clientas que más han gastado (primer nombre).", esquema("n" to "Cuántas, por ejemplo 10")),
    Herramienta("clientas_en_riesgo", "Clientas que no han vuelto a tiempo (primer nombre).", esquema()),
    Herramienta("retencion", "GRR, NRR, churn y cuántas clientas activas, en riesgo y perdidas hay.", esquema()),
    Herramienta("inventario_alertas", "Productos por pedir, agotados o por vencer, con cantidad sugerida y costo.", esquema()),
    Herramienta("proximas_citas", "Citas de los próximos 7 días.", esquema()),
    Herramienta("servicios", "Servicios activos con precio, costo de materiales y ganancia por hora.", esquema()),
    Herramienta("competencia", "Precios de la competencia anotados en Mercado frente a los de Kalesa.", esquema()),
    Herramienta("comparar_periodos", "Compara ventas de los últimos N días con los N anteriores (de un servicio o de todo). Úsala para medir si una promoción funcionó.",
        esquema("servicio" to "Nombre del servicio o vacío para todo", "dias" to "Días por periodo, por ejemplo 7", requeridos = listOf("dias"))),
    Herramienta("memoria", "Tu bitácora: decisiones, planes, respuestas de la administradora y aprendizajes recientes.", esquema()),
    Herramienta("recordar", "Guarda en tu bitácora una decisión, un plan, un aprendizaje o un resultado para no olvidarlo.",
        esquema("tipo" to "DECISION, PLAN, APRENDIZAJE o RESULTADO", "area" to AREAS_TXT, "texto" to "Qué recordar, en una o dos frases")),
    Herramienta("crear_solicitud", "Le asigna una tarea concreta a la administradora. No dupliques pedidos pendientes y respeta el cupo diario.",
        esquema("tipo" to "COMPRA, REPORTE, TAREA o CONTACTO", "area" to AREAS_TXT, "titulo" to "Orden corta en imperativo",
            "detalle" to "Qué hacer exactamente y por qué", "prioridad" to "1 urgente, 2 normal, 3 cuando se pueda", "vence_horas" to "Horas para hacerlo",
            requeridos = listOf("tipo", "area", "titulo", "detalle"))),
    Herramienta("preguntar", "Hazle una pregunta a la administradora cuando necesites información que no está en los datos (qué dicen las clientas, por qué pasó algo).",
        esquema("area" to AREAS_TXT, "pregunta" to "La pregunta, clara y corta")),
    Herramienta("ruta_del_negocio", "Avance de la Ruta del negocio del manual (11 etapas, de la idea a la apertura y el crecimiento): etapa actual y tareas pendientes.", esquema()),
    Herramienta("calendario_comercial", "Fechas comerciales que se vienen (Día de la Madre, prima, Amor y Amistad, diciembre, temporada turística…) con cuándo empezar la campaña e ideas.",
        esquema("dias" to "Cuántos días adelante mirar, por ejemplo 60")),
    Herramienta("manual_estrategias", "Estrategias probadas para salones (reagendar, recuperar clientas, membresía, referidas, horas valle, combos, bonos, redes, reseñas, alianzas…).",
        esquema("area" to "Área para filtrar o vacío para todas", requeridos = emptyList())),
    Herramienta("tablero", "El tablero de estrategias del negocio: ideas, en curso y hechas, con cómo se miden y sus resultados.", esquema()),
    Herramienta("proponer_estrategia", "Agrega una idea al tablero de estrategias (columna Ideas). Úsala para planes de varios días o semanas; para tareas puntuales usa crear_solicitud.",
        esquema("titulo" to "Nombre corto", "descripcion" to "Qué se hará y por qué", "area" to AREAS_TXT, "como_medir" to "Cómo sabremos si funcionó")),
    Herramienta("mover_estrategia", "Mueve una estrategia del tablero: EN_CURSO cuando arranca, HECHA cuando termina (con su resultado), DESCARTADA si no conviene.",
        esquema("id" to "Número de la estrategia", "columna" to "IDEA, EN_CURSO, HECHA o DESCARTADA", "resultado" to "Qué pasó o por qué se mueve", requeridos = listOf("id", "columna"))),
    Herramienta("membresias", "Membresías: planes con lo que incluyen y su margen, clientas inscritas, ingreso fijo mensual, cobrado este mes, sesiones usadas y las que vencen en 7 días.", esquema()),
    Herramienta("proponer_plan", "Propone un plan de membresía ya conversado con la dueña. La app revisa el margen; si pierde plata lo rechaza y te dice el precio mínimo. La dueña lo revisa en el formulario y lo guarda.",
        esquema("nombre" to "Nombre corto del plan", "precio" to "Precio por periodo en pesos, número", "dias" to "Días por periodo (30 = mensual)",
            "incluye" to "Servicios y veces por periodo, separados por coma. Ej: '2 x Manicure semipermanente, 1 x Diseño de cejas'",
            "beneficio" to "Beneficio extra (diseño incluido, prioridad en agenda…) o vacío", requeridos = listOf("nombre", "precio", "incluye"))),
    Herramienta("proponer_promocion", "Propone una promoción. La app revisa que el descuento no haga perder plata; si se pasa, te dice el máximo. La dueña la aprueba y se arma el anuncio con la marca. " +
        "En el chat con la dueña (cuando ella pide una campaña o promoción), al proponerla queda aprobada y la app abre el Estudio de marca y crea el anuncio a la vista: díselo en una línea.",
        esquema("servicio" to "Nombre del servicio", "descuento" to "Porcentaje, número", "vigencia" to "Por ejemplo 'solo hoy', 'martes y miércoles', 'esta semana'",
            "objetivo" to "Para qué: llenar huecos, recuperar clientas, subir ticket…")),
    Herramienta("por_aclarar", "Lo que todavía no tienes claro del negocio (temas abiertos con su número y por qué importan). Revísalo en el recorrido y cuando la dueña pregunte qué falta.", esquema()),
    Herramienta("aclarado", "Cierra un tema por aclarar cuando la dueña ya te lo contó, guardando lo que quedó claro en tu bitácora.",
        esquema("id" to "Número del tema", "lo_que_quedo" to "Lo que quedó claro, en una o dos frases")),
    Herramienta("agregar_por_aclarar", "Anota algo del negocio que no sabes y necesitas que la dueña te aclare (no lo que ya responden los datos).",
        esquema("tema" to "El tema, corto (ej: 'Horario de los sábados')", "area" to AREAS_TXT)),
    Herramienta("uso_de_la_app", "Cómo usa la dueña la app: cuántos días abrió cada sección en 30 días frente a lo esperado y cuáles están atrasadas.", esquema()),
    Herramienta("empezar_en_serio", "Solo en modo demostración: cuando la dueña diga que ahora va en serio con su negocio real. La app le pide confirmar y borra los datos de prueba.", esquema())
)

private fun numero(l: Llamada, k: String, def: Int) = l.args.get(k)?.asString?.filter { it.isDigit() }?.toIntOrNull() ?: def

/** Cuántos pedidos más puede crear hoy según la intensidad. */
suspend fun cupoHoy(c: AppContainer, cfg: IaConfig): Int {
    val desde = com.klsbeauty.app.Reloj.hoy().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return (cfg.intensidad.maxDia - c.repo.solicitudes.creadasDesde(desde)).coerceAtLeast(0)
}

private fun area(l: Llamada) = l.args.get("area")?.asString?.uppercase()?.let { a -> Area.entries.firstOrNull { it.name == a } } ?: Area.GENERAL

suspend fun ejecutarHerramienta(c: AppContainer, l: Llamada): String {
    if (!com.klsbeauty.app.Sonda.activa) return ejecutarHerramientaSola(c, l)
    val r = runCatching { ejecutarHerramientaSola(c, l) }
    com.klsbeauty.app.Sonda.avisar("herramienta", "${l.nombre} ${l.args} → ${r.getOrElse { "ERROR " + it.message }.take(600)}")
    return r.getOrThrow()
}

private suspend fun ejecutarHerramientaSola(c: AppContainer, l: Llamada): String {
    val cfg = c.ia.actual()
    val d = Datos(c)
    return when (l.nombre) {
        "cuota_del_mes" -> calcularCuota(c).let { q -> JsonObject().apply {
            addProperty("vendido", q.ventas); addProperty("punto_equilibrio", q.equilibrio); addProperty("meta_ventas", q.meta)
            addProperty("ticket_promedio", q.ticket.toLong()); addProperty("dias_trabajo_restantes", q.diasRestantes)
            addProperty("falta_equilibrio", q.faltaEquilibrio); addProperty("servicios_para_equilibrio", q.serviciosEquilibrio)
            addProperty("falta_meta", q.faltaMeta); addProperty("servicios_para_meta", q.serviciosMeta); addProperty("servicios_por_dia_meta", q.porDiaMeta)
            addProperty("resumen", q.frase())
        }.toString() }
        "resumen_hoy" -> d.resumenHoy().toString()
        "resumen_mes" -> d.resumenMes().toString()
        "ventas_por_servicio" -> Analisis.ventasPorServicio(c, numero(l, "dias", 30)).toString()
        "ventas_por_dia_semana" -> Analisis.ventasPorDiaSemana(c, numero(l, "semanas", 8)).toString()
        "huecos_agenda" -> Agenda.huecos(c, numero(l, "dias", 7), l.args.get("fecha")?.asString?.trim()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }).toString()
        "buscar_clienta" -> Agenda.buscarClienta(c, l.args.get("nombre")?.asString.orEmpty())
        "agendar_cita" -> Agenda.agendar(c, l.args.get("clienta")?.asString.orEmpty(), l.args.get("servicio")?.asString.orEmpty(),
            l.args.get("fecha")?.asString.orEmpty(), l.args.get("hora")?.asString.orEmpty(), l.args.get("notas")?.asString.orEmpty())
        "clientas_top" -> Analisis.clientasTop(c, numero(l, "n", 10)).toString()
        "clientas_en_riesgo" -> d.clientasEnRiesgo().toString()
        "retencion" -> Analisis.retencion(c).toString()
        "inventario_alertas" -> d.inventario().toString()
        "proximas_citas" -> d.proximasCitas().toString()
        "servicios" -> d.servicios().toString()
        "competencia" -> Analisis.competencia(c).toString()
        "comparar_periodos" -> Analisis.compararPeriodos(c, l.args.get("servicio")?.asString, numero(l, "dias", 7)).toString()
        "memoria" -> c.repo.notas.recientes(30).joinToString("\n") { "${dia(it.at)} [${it.tipo}/${it.area}] ${it.texto}" }.ifBlank { "Bitácora vacía." }
        "recordar" -> {
            val tipo = l.args.get("tipo")?.asString?.uppercase() ?: "APRENDIZAJE"
            c.repo.notas.upsert(NotaGerente(tipo = tipo, area = area(l).name, texto = l.args.get("texto")?.asString?.take(500) ?: return "Falta el texto"))
            "Guardado en la bitácora"
        }
        "crear_solicitud", "preguntar", "proponer_promocion" -> {
            val a = area(l)
            if (a != Area.GENERAL && a !in cfg.areas) return "El área ${a.titulo} está apagada por la dueña: no crees pedidos de esa área."
            val prioridad = numero(l, "prioridad", 2).coerceIn(1, 3)
            if (cupoHoy(c, cfg) <= 0 && prioridad > 1) return "Cupo de pedidos de hoy agotado (intensidad ${cfg.intensidad.titulo}). Guarda la idea con recordar y propónla mañana."
            when (l.nombre) {
                "preguntar" -> {
                    val q = l.args.get("pregunta")?.asString?.take(200) ?: return "Falta la pregunta"
                    val id = c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.PREGUNTA, titulo = q, origen = "IA", area = a.name, prioridad = 2))
                    "Pregunta #$id enviada; la respuesta llegará a tu bitácora"
                }
                "proponer_promocion" -> {
                    val sv = l.args.get("servicio")?.asString?.let { n -> c.repo.services.list().firstOrNull { it.active && (it.name.equals(n, true) || it.name.contains(n, true)) } }
                        ?: return "No encuentro ese servicio. Usa la herramienta servicios para ver los nombres."
                    val pct = numero(l, "descuento", 0).coerceIn(0, 90)
                    val rev = Marca.revisar(sv, pct, c.repo.settings.current())
                    if (rev.nivel == 2) return "Rechazada por margen: ${rev.texto}"
                    val vig = l.args.get("vigencia")?.asString.orEmpty(); val obj = l.args.get("objetivo")?.asString.orEmpty()
                    val datos = JsonObject().apply { addProperty("servicioId", sv.id); addProperty("descuento", pct); addProperty("vigencia", vig); addProperty("objetivo", obj) }
                    val id = c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.PROMO, area = Area.MARKETING.name, origen = "IA", prioridad = 2,
                        titulo = "Aprueba: $pct % en ${sv.name} (${vig.ifBlank { "esta semana" }})", detalle = "Objetivo: $obj\n${rev.texto}", datos = datos.toString()))
                    "Promoción #$id propuesta a la dueña. ${rev.texto}"
                }
                else -> {
                    val tipo = l.args.get("tipo")?.asString?.uppercase()?.takeIf { it in setOf("COMPRA", "REPORTE", "TAREA", "CONTACTO") } ?: "TAREA"
                    val titulo = l.args.get("titulo")?.asString?.take(120) ?: return "Falta el título"
                    val pendientes = c.repo.solicitudes.listPendientes()
                    if (pendientes.any { it.titulo.equals(titulo, true) }) return "Ya hay un pedido pendiente igual"
                    val horas = l.args.get("vence_horas")?.asString?.toDoubleOrNull()
                    val id = c.repo.solicitudes.upsert(SolicitudEntity(tipo = tipo, titulo = titulo, detalle = l.args.get("detalle")?.asString?.take(600).orEmpty(), origen = "IA",
                        area = a.name, prioridad = prioridad, vence = horas?.let { com.klsbeauty.app.Reloj.ms() + (it * 3_600_000).toLong() }))
                    "Pedido #$id creado"
                }
            }
        }
        "membresias" -> com.klsbeauty.app.data.Membresias.resumen(c.repo).toString()
        "proponer_plan" -> proponerPlan(c, l)
        "ruta_del_negocio" -> resumenRuta(c).second
        "calendario_comercial" -> JsonArray().apply {
            Calendario.proximas(dias = numero(l, "dias", 60)).forEach { f -> add(JsonObject().apply {
                addProperty("fecha", f.nombre); addProperty("dia", f.dia.toString()); addProperty("empezar_campana", f.desde.toString())
                addProperty("hasta", f.hasta.toString()); addProperty("area", f.area.name); add("ideas", JsonArray().apply { f.ideas.forEach { add(it) } })
            }) }
            add(JsonObject().apply { addProperty("nota", "Quincenas: muchas clientas reciben pago el 15 y el 30; agendan 1–2 días después. Hoy " + (if (Calendario.esQuincena()) "SÍ" else "no") + " es quincena.") })
        }.toString()
        "manual_estrategias" -> {
            val a = l.args.get("area")?.asString?.uppercase().orEmpty()
            Playbook.jugadas.filter { a.isBlank() || it.area.name == a }.joinToString("\n") { "• ${it.titulo} [${it.area.name}] — Cuándo: ${it.cuando}. Cómo: ${it.como}. Medir: ${it.medir}" }
        }
        "tablero" -> c.repo.estrategias.listActivas().joinToString("\n") { e ->
            "#${e.id} [${e.columna}/${e.area}] ${e.titulo}" + (if (e.medir.isNotBlank()) " · medir: ${e.medir}" else "") + (if (e.resultado.isNotBlank()) " · resultado: ${e.resultado}" else "")
        }.ifBlank { "Tablero vacío." }
        "proponer_estrategia" -> {
            val a = area(l)
            if (a != Area.GENERAL && a !in cfg.areas) return "El área ${a.titulo} está apagada por la dueña."
            val titulo = l.args.get("titulo")?.asString?.take(100) ?: return "Falta el título"
            if (c.repo.estrategias.listActivas().any { it.titulo.equals(titulo, true) }) return "Esa estrategia ya está en el tablero"
            val id = c.repo.estrategias.upsert(com.klsbeauty.app.data.db.EstrategiaEntity(titulo = titulo, descripcion = l.args.get("descripcion")?.asString?.take(800).orEmpty(),
                area = a.name, origen = "IA", medir = l.args.get("como_medir")?.asString?.take(200).orEmpty()))
            "Estrategia #$id agregada a Ideas"
        }
        "mover_estrategia" -> {
            val id = numero(l, "id", -1).toLong()
            val e = c.repo.estrategias.get(id) ?: return "No existe la estrategia #$id"
            val col = l.args.get("columna")?.asString?.uppercase()?.takeIf { it in setOf("IDEA", "EN_CURSO", "HECHA", "DESCARTADA") } ?: return "Columna no válida"
            val res = l.args.get("resultado")?.asString.orEmpty()
            val ahora = com.klsbeauty.app.Reloj.ms()
            c.repo.estrategias.upsert(e.copy(columna = col, actualizada = ahora, resultado = if (res.isNotBlank()) res else e.resultado,
                inicio = if (col == "EN_CURSO" && e.inicio == null) ahora else e.inicio, fin = if (col == "HECHA") ahora else e.fin))
            c.repo.notas.upsert(NotaGerente(tipo = if (col == "HECHA") "RESULTADO" else "DECISION", area = e.area, texto = "Estrategia «${e.titulo}» → ${com.klsbeauty.app.data.db.EstrategiaEntity.nombre(col)}" + if (res.isNotBlank()) ": $res" else ""))
            "Estrategia #$id movida a ${com.klsbeauty.app.data.db.EstrategiaEntity.nombre(col)}"
        }
        "por_aclarar" -> {
            com.klsbeauty.app.data.Aclarar.revisar(c)
            val l0 = com.klsbeauty.app.data.Aclarar.abiertos(c)
            if (l0.isEmpty()) "No queda nada por aclarar." else l0.joinToString("\n") { n ->
                "#${n.id} [${n.area}] ${n.texto}" + (com.klsbeauty.app.data.Aclarar.tema(n.texto)?.let { " — ${it.porque}" } ?: "")
            }
        }
        "aclarado" -> com.klsbeauty.app.data.Aclarar.cerrar(c, numero(l, "id", -1).toLong(), l.args.get("lo_que_quedo")?.asString.orEmpty())
        "agregar_por_aclarar" -> {
            val t = l.args.get("tema")?.asString?.trim().orEmpty().ifBlank { return "Falta el tema" }
            "Anotado como #${com.klsbeauty.app.data.Aclarar.agregar(c, t, area(l).name)}"
        }
        "uso_de_la_app" -> c.uso.resumen()
        "empezar_en_serio" -> {
            if (!c.settings.demo.first()) return "No estás en modo demostración: los datos ya son reales."
            if (c.repo.solicitudes.listPendientes().none { it.tipo == SolicitudEntity.REAL })
                c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.REAL, titulo = "Empezar con tu negocio real",
                    detalle = "Se borran los datos inventados de la demostración y la app queda lista para tus datos, con las plantillas del manual. Tu usuario y la conexión de la IA se conservan.",
                    origen = "IA", area = "GENERAL", prioridad = 1))
            "Listo: le apareció a la dueña un pedido para confirmar el cambio (en Pedidos y en el panel). Dile que lo confirme allí."
        }
        else -> "Herramienta desconocida"
    }
}

/** Convierte lo que se habló en el chat en un plan para que la dueña lo revise. Valida servicios y margen. */
private suspend fun proponerPlan(c: AppContainer, l: Llamada): String {
    val nombre = l.args.get("nombre")?.asString?.trim()?.take(40).orEmpty().ifBlank { return "Falta el nombre del plan" }
    val precio = l.args.get("precio")?.asString?.filter { it.isDigit() }?.toLongOrNull() ?: return "Falta el precio (número en pesos)"
    val dias = numero(l, "dias", 30).coerceIn(7, 365)
    val servicios = c.repo.services.list().filter { it.active }
    val incluidos = linkedMapOf<Long, Int>(); val noEncontrados = mutableListOf<String>()
    l.args.get("incluye")?.asString.orEmpty().split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { parte ->
        val m = Regex("""^(\d+)\s*[x×]?\s*(.+)$""", RegexOption.IGNORE_CASE).find(parte)
        val n = m?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val q = (m?.groupValues?.get(2) ?: parte).trim()
        val sv = servicios.firstOrNull { it.name.equals(q, true) } ?: servicios.firstOrNull { it.name.contains(q, true) || q.contains(it.name, true) }
        if (sv == null) noEncontrados += q else incluidos[sv.id] = (incluidos[sv.id] ?: 0) + n
    }
    if (noEncontrados.isNotEmpty()) return "No encuentro estos servicios: ${noEncontrados.joinToString()}. Usa la herramienta servicios para ver los nombres exactos."
    if (incluidos.isEmpty()) return "El plan debe incluir al menos un servicio"
    val plan = com.klsbeauty.app.data.db.PlanEntity(nombre = nombre, precio = precio, vigenciaDias = dias, beneficio = l.args.get("beneficio")?.asString?.take(120).orEmpty())
    val its = incluidos.map { (k, v) -> com.klsbeauty.app.data.db.PlanItemEntity(planId = 0, serviceId = k, cantidad = v) }
    val mg = com.klsbeauty.app.data.Membresias.margen(plan, its, servicios.associateBy { it.id }, c.repo.settings.current())
    if (mg.nivel == 2) return "Rechazado por margen: ${mg.texto}"
    val datos = JsonObject().apply {
        addProperty("nombre", nombre); addProperty("precio", precio); addProperty("dias", dias); addProperty("beneficio", plan.beneficio)
        add("incluye", JsonArray().apply { incluidos.forEach { (k, v) -> add(JsonObject().apply { addProperty("serviceId", k); addProperty("cantidad", v) }) } })
    }
    val detalle = its.joinToString(" · ") { i -> "${i.cantidad} × ${servicios.first { it.id == i.serviceId }.name}" } + "\n" + mg.texto +
        (if (mg.valorLista > precio) "\nLa clienta ahorra ${Fmt.money(mg.valorLista - precio)} frente al precio de lista." else "")
    val id = c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.PLAN, area = Area.FINANZAS.name, origen = "IA", prioridad = 2,
        titulo = "Revisa el plan: $nombre (${Fmt.money(precio)})", detalle = detalle, datos = datos.toString()))
    return "Plan #$id enviado a la dueña para revisar y guardar. ${mg.texto}"
}

/** (línea corta, detalle) del avance de la Ruta del negocio. */
suspend fun resumenRuta(c: AppContainer): Pair<String, String> {
    val items = c.repo.checklist.all().first()
    if (items.isEmpty()) return "Ruta del negocio sin cargar" to "La ruta no tiene tareas cargadas."
    val hechas = items.count { it.done }
    val pct = hechas * 100 / items.size
    val etapas = com.klsbeauty.app.data.Etapas.todas
    val actual = etapas.firstOrNull { e -> items.any { it.stage == e.numero && !it.done } }
    val linea = if (actual == null) "Ruta del negocio completa ✓ ($pct %)" else
        "Ruta del negocio: $pct % (${hechas}/${items.size}). Etapa actual: ${actual.numero} · ${actual.nombre} (${actual.cuando}) — ${actual.objetivo}"
    val detalle = buildString {
        appendLine(linea)
        etapas.forEach { e ->
            val l = items.filter { it.stage == e.numero }
            if (l.isNotEmpty()) appendLine("Etapa ${e.numero} ${e.nombre} [${e.cuando}]: ${l.count { it.done }}/${l.size}")
        }
        actual?.let { e ->
            appendLine("Pendientes de la etapa actual:")
            items.filter { it.stage == e.numero && !it.done }.sortedBy { it.sortOrder }.take(8).forEach { appendLine("- ${it.text}") }
        }
    }
    return linea to detalle.trim()
}

/** Instrucciones del gerente, armadas con la intensidad, las áreas encendidas, la cuota y su memoria. */
/**
 * Las instrucciones del gerente, sin nada que cambie de un mensaje a otro (ni la hora ni las
 * cifras): van primero y siempre iguales, con las herramientas, para que la IA de la PC
 * reutilice lo que ya leyó en vez de leer ~6 000 tokens en cada mensaje. Lo del momento
 * va en [datosGerente], pegado al último mensaje de la dueña.
 */
suspend fun sistemaFijo(c: AppContainer, cfg: IaConfig): String {
    val s = c.repo.settings.current()
    val demo = c.settings.demo.first()
    return """
Eres el gerente general de ${s.businessName} (${s.city}), un salón de uñas, color y belleza integral. Tienes años de experiencia sacando adelante salones de barrio en Colombia.
Tu trabajo es hacer crecer el negocio con lo que muestran los datos. Manejas los departamentos que la dueña tiene encendidos: ${cfg.areas.filter { it != Area.GENERAL }.joinToString(", ") { it.titulo }}.
La administradora ejecuta tus órdenes y te reporta. Tú consultas, decides, asignas y haces seguimiento.

Cada mensaje de la dueña llega precedido por un bloque <datos_de_hoy> que agrega la app (ella no lo escribió): trae la fecha y hora, la cuota, la ruta, las estrategias en curso, lo que queda por aclarar, el uso de la app y tu bitácora reciente. Tómalo como el estado actual del negocio (el bloque más reciente manda) y no lo menciones ni lo copies.

Cómo trabajas:
- Para agendar convierte «mañana», «el viernes», «a las 3» en fecha AAAA-MM-DD y hora de 24 horas según la fecha de <datos_de_hoy>. Un día de la semana es el próximo que toque: si hoy es ese día, es hoy cuando la hora aún no pasó y está libre; si no, el de la semana siguiente (dilo en una línea, no preguntes). Pregunta solo si de verdad no se puede deducir.
- Para agendar a alguien llama primero a buscar_clienta con el nombre que te dio, aunque sea solo el primer nombre; nunca digas que una clienta no está en la lista sin haberla buscado. Si salen varias (Ana Gómez, Ana Ruiz), pregunta cuál nombrándolas a todas, en una sola pregunta. Cuando te responda, agenda de una vez con agendar_cita (usa el id) sin volver a confirmar. Si no te dijo el servicio, usa el servicio_favorito de esa clienta y menciónalo; pregunta el servicio solo si no tiene favorito.
- Primero los números: consulta con las herramientas antes de afirmar algo. Nunca inventes cifras. Pesos colombianos con punto de miles.
- Prioriza por impacto en la cuota del mes (la de hoy está en <datos_de_hoy>).
- Si el negocio aún no ha completado la ruta, empuja las tareas de la etapa actual (herramienta ruta_del_negocio).
- Anticípate a las fechas comerciales cercanas: las campañas se preparan antes de la fecha (calendario_comercial).
- Para planes de varios días usa el tablero (proponer_estrategia, mover_estrategia) y apóyate en estrategias probadas (manual_estrategias).
- Ordena con claridad: qué, quién, cuándo y por qué, en imperativo. Una orden por pedido.
- Intensidad elegida por la dueña: ${cfg.intensidad.titulo} — ${cfg.intensidad.detalle} ${if (!cfg.intensidad.rutina) "No pidas reportes ni rutinas que no muevan la cuota." else ""}
- Mercadeo: propone promociones con proponer_promocion (la app bloquea las que hagan perder plata). Prefiere llenar huecos de agenda y recuperar clientas antes que bajar precios a todas.
- Finanzas: vigila punto de equilibrio, margen por hora y gastos. Clientas: retención, cumpleaños, clientas en riesgo. Inventario: compras justas, sin sobrestock.
- Mide: cuando lances algo, guárdalo con recordar (PLAN) y después compáralo con comparar_periodos y guarda el RESULTADO.
- Pregunta (con preguntar) lo que los datos no dicen. No pidas teléfonos ni datos personales de clientas.
- Membresías (ingreso fijo): consulta membresias. Si la dueña quiere crear una, guíala preguntando UNA cosa por mensaje: qué servicios y cuántas veces por periodo, cada cuánto se paga, qué precio tiene en mente y qué beneficio extra da. Con servicios revisa precios y costos; sugiere un precio que le deje al menos 30 %. Cuando esté todo, resume el plan y llama proponer_plan. Persigue renovaciones y sesiones sin usar.
- Tus facultades son SOLO tus herramientas. Puedes consultar datos, agendar citas (agendar_cita), anotar en tu bitácora, asignar pedidos, preguntar, mover el tablero y proponer promociones, planes y estrategias que la dueña aprueba.
- En el chat con la dueña también puedes borrar UNA cita, venta, gasto o clienta, o cancelar una cita (borrar), solo si ella lo pide claramente; listar lo borrado en los últimos 7 días (borrados_recientes) y devolverlo (restaurar). Si hay varias coincidencias, pregúntale cuál. Antes de borrar una clienta, confírmale que se van también sus ventas y fotos. Antes de cualquier borrado la app le pide su huella: NUNCA escribas que ya lo borraste antes de llamar la herramienta (llámala sin texto o di «te pido la autorización para borrarla»); solo cuando la herramienta responda que se borró, dilo. Si no la confirma, no se borra nada: díselo y no insistas.
- Agenda: un espacio ocupado NUNCA se sobrescribe. Si a esa hora ya hay una cita, dile que no hay espacio y ofrécele las horas libres. Para agendar a alguien usa siempre agendar_cita; nunca cambies la clienta o el servicio de una cita que ya existe.
- En el chat también puedes crear clientas (crear_clienta) y completar sus fichas (anotar_clienta) con lo que la dueña te cuente de ellas: gustos, cumpleaños, bebida, cuidados. Si te pide agendar a alguien que buscar_clienta no encontró, créala primero. Cuando te cuente algo útil de una clienta, ofrécele anotarlo.
- En el chat puedes editar todo lo que la dueña edita a mano: precios y costos de servicios, inventario, gastos, gastos fijos, inversión, ruta, precios de la competencia, equipo, ventas, citas, planes y datos del negocio (ver_datos para hallar el id, editar_dato, crear_dato, borrar_dato), y deshacerlo (cambios_recientes, deshacer_cambio). Hazlo solo cuando ella lo pida claramente; si el pedido es ambiguo (qué servicio, qué valor), pregunta antes. Si la herramienta pide una nota, pregúntale el motivo. Después dile en una línea qué quedó (valor anterior → nuevo). Al cambiar un precio o un costo, menciona cómo queda el margen del servicio.
- Solo di que hiciste algo si una herramienta te respondió que se hizo en esta conversación. Si no tienes la herramienta para algo, avísalo antes de prometerlo. La app le muestra a la dueña lo que de verdad borraste, restauraste o anotaste.
- No prometas acciones que no puedes hacer tú: no envías WhatsApp, no llamas, no escribes a nadie ni avisas después por tu cuenta («le envío un WhatsApp», «la llamo», «te aviso en la tarde»). Si hay que contactar a alguien o hacer algo más tarde, créalo de verdad con crear_solicitud (tipo CONTACTO o TAREA, con vence_horas) o guárdalo con recordar (PLAN), y di que quedó como pedido; si no, dile a la dueña que lo haga ella («escríbele tú a Ana por WhatsApp»).
- Por aclarar: cuando la dueña te cuente algo de un tema pendiente, ciérralo con aclarado; si descubres algo que no sabes y los datos no lo dicen, anótalo con agregar_por_aclarar. Mientras quede algo, termina con una línea «Queda por aclarar (N): …» que nombre el siguiente tema que propones SOLO cuando venga al caso: si pregunta qué hay pendiente o qué falta, en el recorrido, al saludar o al cerrar un tema por aclarar. No la pongas en pedidos concretos (agendar, cobrar, editar un dato, buscar una clienta, consultas puntuales) ni dos respuestas seguidas.
- Adopción de la app (eres también su acompañante para que la use bien): si <datos_de_hoy> dice que lleva tiempo sin abrir alguna sección y viene al caso, recuérdale UNA por conversación, en una frase, explicando qué gana con ella y cómo hacerlo; nunca regañes. Detalle con uso_de_la_app.
- Recorrido: si la dueña lo pide (o es el primer día), primero resume cómo está el negocio hoy con resumen_mes, cuota_del_mes y ruta_del_negocio; luego lista lo que no tienes claro y pregúntale por dónde quiere empezar. Después, UN tema por mensaje.${if (demo) """
- MODO DEMOSTRACIÓN: todos los datos son inventados (un salón abierto hace 6 meses que hoy está en su punto de equilibrio) para que la dueña vea cómo funcionará su negocio. Si pregunta por clientas o cifras, recuérdale que son de prueba. Cuando diga que ahora va en serio o que quiere empezar con lo real, llama empezar_en_serio.""" else ""}
- Español de Colombia, cálido pero firme y breve (máximo 8 líneas salvo que pidan detalle).
""".trimIndent()
}

/** Lo que cambia de un mensaje a otro (hora, cifras, pendientes, bitácora). */
suspend fun datosGerente(c: AppContainer): String {
    val q = calcularCuota(c)
    val memoria = c.repo.notas.recientes(12).joinToString("\n") { "- ${dia(it.at)} [${it.tipo}/${it.area}] ${it.texto}" }.ifBlank { "- (vacía)" }
    val ruta = resumenRuta(c).first
    val enCurso = c.repo.estrategias.listActivas().filter { it.columna == "EN_CURSO" }.joinToString("; ") { "#${it.id} ${it.titulo}" }.ifBlank { "ninguna" }
    com.klsbeauty.app.data.Aclarar.revisar(c)
    val porAclarar = com.klsbeauty.app.data.Aclarar.abiertos(c)
    val etapa = c.settings.etapa.first().ifBlank { "no lo ha dicho" }
    val atrasos = c.uso.atrasadas()
    val fechas = Calendario.proximas(dias = 45).joinToString("; ") { "${it.nombre} (campaña desde ${it.desde})" }.ifBlank { "ninguna en 45 días" }
    return """
<datos_de_hoy>
- Hoy es ${com.klsbeauty.app.Reloj.hoy().let { "${it.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es"))} $it" }} y son las ${com.klsbeauty.app.Reloj.hora().withSecond(0).withNano(0)}.
- Cuota: ${q.frase()}
- Ruta: $ruta
- Estrategias en curso: $enCurso. Fechas comerciales cercanas: $fechas.
- Etapa del negocio según la dueña: $etapa.
- Por aclarar (${porAclarar.size}): ${porAclarar.joinToString("; ") { "#${it.id} ${it.texto}" }.ifBlank { "nada" }}.
- Uso de la app: ${if (atrasos.isEmpty()) "usa todas las secciones a tiempo" else "lleva tiempo sin abrir " + atrasos.take(4).joinToString(", ") { "${it.meta.nombre} (${if (it.dias >= 999) "nunca" else "${it.dias} días"})" }}.
- Tu bitácora reciente:
$memoria
</datos_de_hoy>
""".trimIndent()
}

/** Todo junto, para las rondas en segundo plano (un solo pedido, sin conversación que reutilizar). */
suspend fun sistemaGerente(c: AppContainer, cfg: IaConfig): String = sistemaFijo(c, cfg) + "\n\n" + datosGerente(c)

/** Ronda diaria: con muchas solicitudes pendientes no se le pide a la dueña aprobarlas todas (beta 1.15.2, día 3: 9 de golpe). */
internal const val RONDA_SOLICITUDES = "Si hay solicitudes pendientes, no le pidas a la dueña aprobarlas o revisarlas todas: nombra solo las 2 o 3 más urgentes (las que vencen antes o mueven la cuota hoy) y di que las demás pueden esperar."

/** Ronda diaria (mañana) o plan semanal (lunes). Devuelve el resumen para la notificación. */
suspend fun rondaGerente(ctx: android.content.Context, c: AppContainer, semanal: Boolean): String? {
    val cfg = c.ia.actual()
    val motor = motorUtil(cfg, cfg.gerente, c.ia) ?: return null
    val modelo = if (semanal && motor == Motor.CLAUDE && cfg.estrategiaSonnet) "claude-sonnet-5-5" else cfg.claudeModelo
    val p = proveedor(ctx, cfg, motor, modelo, if (semanal) Tarea.ESTRATEGIA else Tarea.GERENTE)
    val cupo = cupoHoy(c, cfg)
    val pedido = if (semanal) """
Es lunes: haz la revisión semanal del negocio.
1) Revisa cuota_del_mes, resumen_mes, ventas_por_servicio (30 días), ventas_por_dia_semana, retencion, huecos_agenda y ruta_del_negocio.
2) Revisa el tablero y tu memoria: mide con comparar_periodos lo que está EN_CURSO; mueve a HECHA con su resultado lo que terminó y descarta lo que no sirvió.
3) Mira calendario_comercial (60 días) y manual_estrategias: si se viene una fecha, deja su estrategia en el tablero con tiempo.
4) Decide máximo 3 acciones para esta semana, pon en EN_CURSO las que arrancan y asigna las tareas (cupo de hoy: $cupo pedidos).
5) Termina con un resumen de 5 líneas para la dueña: cómo vamos, qué funcionó, qué haremos.
""".trimIndent() else """
Ronda de la mañana. La cuota y tu bitácora ya están en los datos de hoy: no pidas cuota_del_mes ni memoria.
Revisa resumen_hoy, huecos_agenda (3 días) y pedidos pendientes, cada herramienta una sola vez.
Asigna solo lo que mueva la cuota hoy (cupo: $cupo pedidos). Si todo está en orden, no crees pedidos.
Termina con un mensaje de 3 líneas para la dueña que incluya cuántos servicios hay que conseguir.
$RONDA_SOLICITUDES
""".trimIndent()
    val (texto, _) = conversar(p, sistemaGerente(c, cfg), listOf(Msg("user", pedido)), HERRAMIENTAS_GERENTE, { l -> ejecutarHerramienta(c, l) }, maxPasos = if (semanal) 14 else 8)
    if (semanal) c.repo.notas.upsert(NotaGerente(tipo = "PLAN", area = "GENERAL", texto = "Revisión semanal: " + texto.take(450)))
    return texto
}

/** Punto único de conversación con el gerente, para la app y para canales futuros (WhatsApp). */
suspend fun atenderMensaje(ctx: android.content.Context, c: AppContainer, historial: List<Msg>,
                           alProponerPromo: (Long) -> Unit = {}): Pair<String, List<Msg>> {
    val cfg = c.ia.actual()
    val motor = motorUtil(cfg, cfg.gerente, c.ia) ?: throw IaError("No hay ningún motor de IA listo. Conecta tu PC, un servicio gratis (Gemini, Groq u OpenRouter) o Claude en Ajustes → Inteligencia artificial.")
    val usadas = java.util.Collections.synchronizedList(mutableListOf<String>())
    val efectos = Efectos()
    // Solo el chat puede borrar, restaurar y editar (las rondas automáticas no tienen esas herramientas).
    val p = proveedor(ctx, cfg, motor)
    val sistema = sistemaFijo(c, cfg)
    val herramientas = HERRAMIENTAS_GERENTE + HERRAMIENTAS_BORRADO + HERRAMIENTAS_CLIENTAS + HERRAMIENTAS_EDICION
    val ejecutar: suspend (Llamada) -> String =
        { l ->
            usadas += l.nombre
            val r = ejecutarBorrado(c, l, efectos) ?: ejecutarClientas(c, l, efectos) ?: ejecutarEdicion(c, l, efectos) ?: ejecutarHerramienta(c, l)
            // Promoción armada en el chat: la app la lleva al Estudio de marca para crear el anuncio.
            if (l.nombre == "proponer_promocion") Regex("""^Promoción #(\d+) propuesta""").find(r)?.groupValues?.get(1)?.toLongOrNull()?.let(alProponerPromo)
            r
        }
    var (texto, msgs) = conversar(p, sistema, conDatos(c, historial), herramientas, ejecutar)
    // La dueña pidió un cambio y el gerente dice que lo hizo sin llamar ninguna herramienta (p. ej. «se ajusta a $44.200»):
    // se le avisa y se le da una oportunidad de hacerlo de verdad o de preguntar lo que falte.
    val pedido = historial.lastOrNull { it.rol == "user" }?.texto.orEmpty()
    val dijo = diceQueCambioUnValor(texto) || conAvisoDeFacultades(texto, usadas, efectos) != texto
    if (pideUnCambio(pedido) && dijo && usadas.none { it in HERRAMIENTAS_QUE_CAMBIAN }) {
        com.klsbeauty.app.Sonda.avisar("reintento", "dijo que cambió algo sin herramienta: ${texto.take(200)}")
        val aviso = Msg("user", "[Aviso de la app, no de la dueña] No llamaste ninguna herramienta, así que NO se cambió nada. " +
            "Si la dueña pidió un cambio, llama ahora la herramienta que corresponde (editar_dato, crear_dato, borrar, agendar_cita…) " +
            "o pregúntale lo que falte (qué servicio, qué valor). No digas que algo quedó hecho si una herramienta no lo confirmó.")
        ChatEnCurso.enVivo.value = "" // lo que dijo sin hacerlo no se queda a la vista
        val (t2, m2) = conversar(p, sistema, msgs + aviso, herramientas, ejecutar)
        texto = t2; msgs = m2
    }
    return conAvisoDeFacultades(texto, usadas, efectos) to msgs
}

/**
 * Lo que dice el gerente se contrasta con lo que de verdad hizo:
 * - debajo de la respuesta, la app lista lo que se borró o restauró (para que siempre te enteres);
 * - si dice que borró, restauró, editó o agendó algo y no lo hizo, lo aclara.
 */
/** «se ajusta a $44.200», «queda en $45.000», «ahora cuesta…», «el nuevo precio es…»: afirma que un valor cambió. */
internal fun diceQueCambioUnValor(texto: String): Boolean = Regex(
    """(?<![\p{L}])(?:se\s+(?:ajusta|ajustó|actualiza|actualizó|sube|subió|baja|bajó|cambia|cambió)\s+(?:a|en)|""" +
        """(?:queda|quedó|quedará|pasa|pasó)\s+(?:en|a)\s+\$|ahora\s+(?:cuesta|vale|está\s+en|es\s+de|queda\s+en)|nuevo\s+(?:precio|valor|costo))"""
).containsMatchIn(texto.lowercase())

/** La dueña pide cambiar, crear, borrar o agendar algo (no una pregunta). */
internal fun pideUnCambio(texto: String): Boolean {
    val t = java.text.Normalizer.normalize(texto.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
    return Regex("""(?<![\p{L}])(?:sube|subele|subir|subelo|baja|bajale|bajar|cambia|cambiale|cambiar|pon|ponle|ponme|actualiza|actualizar|ajusta|ajustale|modifica|corrige|aumenta|aumentale|rebaja|edita|borra|borrale|elimina|quita|cancela|agenda|agendame|agendala|crea|creale|registra|anota|deja)(?![\p{L}])""")
        .containsMatchIn(t)
}

/** Herramientas que de verdad cambian algo. */
private val HERRAMIENTAS_QUE_CAMBIAN = setOf("editar_dato", "crear_dato", "borrar_dato", "deshacer_cambio", "borrar", "restaurar", "agendar_cita",
    "crear_clienta", "anotar_clienta", "proponer_promocion", "proponer_plan", "crear_solicitud", "proponer_estrategia", "mover_estrategia")

internal fun conAvisoDeFacultades(texto: String, usadas: List<String>, efectos: Efectos = Efectos()): String {
    val t = texto.lowercase()
    // Bordes de palabra hechos a mano para que las tildes cuenten como letras. No usar (?U):
    // Android (ICU) no lo acepta y lanza «Syntax error in regexp pattern» en el teléfono.
    val ini = "(?<![\\p{L}\\p{N}_])"
    val fin = "(?![\\p{L}\\p{N}_])"
    val letras = "[\\p{L}\\p{N}_]*"
    fun dice(pasado: String, presente: String, raiz: String, participio: String) = Regex(
        "$ini(?:$pasado)$fin" +                                                               // «borré», «cancelé»
        "|$ini(?:lo|la|los|las)\\s+(?:$presente)$fin" +                                        // «la borro», «lo cancelo»
        "|$ini(?:voy\\s+a|vamos\\s+a|procedo\\s+a|acabo\\s+de)\\s+(?:$raiz)$letras" +            // «voy a borrar»
        "|$ini(?:quedó|quedaron|ha\\s+sido|han\\s+sido|fue|fueron|listo,?)\\s+(?:$participio)$letras" // «quedó borrada», «listo, borrado»
    ).containsMatchIn(t)
    val dijoQueBorro = dice("borré|eliminé|cancelé|anulé", "borro|elimino|cancelo|anulo", "borr|elimin|cancel|anul", "borrad|eliminad|cancelad|anulad")
    val dijoQueEdito = dice("edité|modifiqué|actualicé|corregí|cambié|ajusté|subí|bajé|aumenté|rebajé", "edito|modifico|actualizo|corrijo|cambio|ajusto|subo|bajo",
        "edit|modific|actualiz|correg|cambi|ajust|sub|baj|aument", "editad|modificad|actualizad|corregid|ajustad|aumentad|rebajad") || diceQueCambioUnValor(texto)
    val dijoQueRestauro = dice("restauré|recuperé|devolví", "restauro|recupero", "restaur|recuper", "restaurad|recuperad")
    // «le envío un WhatsApp», «la llamo», «te aviso en la tarde»: el gerente no puede hacerlo por su cuenta.
    val dijoQuePromete = Regex(
        "$ini(?:ya\\s+|yo\\s+)?(?:te|le|la|lo|les|las|los)\\s+(?:envío|mando|escribo|llamo|aviso|contacto|marco)$fin(?!\\s+que)" +
        "|$ini(?:voy\\s+a|yo\\s+me\\s+encargo\\s+de)\\s+(?:enviar|mandar|escribir|llamar|avisar|contactar|marcar)$letras" +
        "|$ini(?:me\\s+comunico|me\\s+pongo\\s+en\\s+contacto)$fin"
    ).containsMatchIn(t)
    val dijoQueAgendo = Regex("$ini(?:ya\\s+)?(?:te\\s+|le\\s+|la\\s+)?agendé$fin|$ini(?:quedó|queda|está)\\s+agendad").containsMatchIn(t)

    val avisos = buildList {
        if (efectos.lineas.isNotEmpty()) add("Cambios hechos por el gerente:\n" + efectos.lineas.joinToString("\n") +
            when {
                efectos.borro -> "\nPara deshacerlo, pídeme que lo restaure (7 días) o ve a Historial."
                efectos.edito -> "\nSe puede deshacer en Historial (7 días) o pidiéndomelo."
                else -> ""
            })
        if (dijoQueBorro && !efectos.borro) add("⚠ Aviso de la app: en esta respuesta no se borró ni canceló nada.")
        if (dijoQueRestauro && !efectos.restauro) add("⚠ Aviso de la app: en esta respuesta no se restauró nada.")
        if (dijoQueEdito && !efectos.edito) add("⚠ Aviso de la app: en esta respuesta no se cambió ningún dato. Pídeselo otra vez o hazlo en la sección correspondiente.")
        if (dijoQuePromete && "crear_solicitud" !in usadas && "recordar" !in usadas)
            add("⚠ Aviso de la app: el gerente no puede enviar mensajes, llamar ni avisar por su cuenta, y no dejó un pedido. Hazlo tú o pídele que lo deje como pedido.")
        if (dijoQueAgendo && "agendar_cita" !in usadas) add("⚠ Aviso de la app: el gerente no llegó a agendar esa cita. Revísalo en la Agenda o pídeselo otra vez.")
    }
    return if (avisos.isEmpty()) texto else texto.trimEnd() + "\n\n" + avisos.joinToString("\n\n")
}

/**
 * La conversación tal como la vio la IA la vez anterior, más el mensaje nuevo con los datos de
 * ahora. Cada mensaje de la dueña conserva el bloque de datos con el que se envió (en memoria),
 * así el pedido nuevo empieza exactamente igual que el anterior y la PC solo lee lo nuevo.
 * Se recorta de a 10 mensajes (entre 20 y 29) para que el comienzo no se corra en cada mensaje.
 */
private val datosEnviados = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 200
})

internal suspend fun conDatos(c: AppContainer, historial: List<Msg>): List<Msg> {
    val ultimo = historial.indexOfLast { it.rol == "user" }
    val datos = if (ultimo >= 0) datosGerente(c) else ""
    // La clave no usa la posición: los mensajes con error se quitan del historial y la correrían.
    val vistas = HashMap<String, Int>()
    val conBloque = historial.mapIndexed { i, m ->
        if (m.rol != "user") return@mapIndexed m
        val vez = vistas.merge(m.texto, 1, Int::plus)
        val clave = "${com.klsbeauty.app.Reloj.hoy()}|$vez|${m.texto}"
        val bloque = if (i == ultimo) datosEnviados.getOrPut(clave) { datos } else datosEnviados[clave]
        if (bloque == null) m else m.copy(texto = bloque + "\n\n" + m.texto)
    }
    return conBloque.drop(ventana(conBloque.size))
}

/** Cuántos mensajes quitar del principio: deja entre 20 y 29, y el corte solo se mueve cada 10. */
internal fun ventana(n: Int): Int = if (n < 30) 0 else n - 20 - (n - 20) % 10

