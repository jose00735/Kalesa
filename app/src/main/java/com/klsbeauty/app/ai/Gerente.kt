package com.klsbeauty.app.ai

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.KlsApp
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.data.db.SolicitudEntity
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import com.klsbeauty.app.notify.Notifications
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Datos del negocio para el gerente: solo cifras y primeros nombres, nunca teléfonos ni fichas completas. */
class Datos(val c: AppContainer) {
    private val repo = c.repo
    private fun nombre(n: String) = n.trim().split(" ").firstOrNull().orEmpty()
    private fun rango(d: LocalDate): Pair<Long, Long> {
        val z = ZoneId.systemDefault()
        return d.atStartOfDay(z).toInstant().toEpochMilli() to d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli() - 1
    }

    suspend fun resumenHoy(): JsonObject {
        val hoy = com.klsbeauty.app.Reloj.hoy()
        val ventas = repo.visits.list().filter { it.day == hoy.toEpochDay() }
        val (a, b) = rango(hoy)
        val citas = repo.appointments.between(a, b)
        return JsonObject().apply {
            addProperty("fecha", hoy.toString())
            addProperty("ventas_registradas", ventas.size); addProperty("total_vendido", ventas.sumOf { it.price })
            addProperty("propinas", ventas.sumOf { it.tip })
            addProperty("citas", citas.size)
            add("citas_por_estado", JsonObject().apply { citas.groupBy { it.status }.forEach { (k, v) -> addProperty(k, v.size) } })
            addProperty("solicitudes_pendientes", repo.solicitudes.listPendientes().size)
        }
    }

    suspend fun resumenMes(): JsonObject {
        val s = repo.settings.current()
        val servicios = repo.services.list()
        val visitas = repo.visits.list()
        val fijos = repo.fixedCosts.list()
        val activos = repo.staff.all().first().count { it.active }
        val m = Metrics.month(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy()), visitas, servicios.associateBy { it.id }, fijos, repo.expenses.all().first(), s, activos)
        val mc = if (m.ventas > 0) m.mcPct else Metrics.catalogMarginPct(servicios, s.variableCostPct)
        val total = Metrics.fixedTotal(fijos)
        return JsonObject().apply {
            addProperty("mes", java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy()).toString())
            addProperty("ventas", m.ventas); addProperty("servicios", m.servicios); addProperty("ticket_promedio", m.ticket.toLong())
            addProperty("utilidad", m.utilidad); addProperty("meta_utilidad", s.profitGoal)
            addProperty("ventas_para_meta", Metrics.salesForGoal(total, s.profitGoal, mc).toLong())
            addProperty("punto_equilibrio", Metrics.breakEven(total, mc).toLong())
            addProperty("margen_contribucion_pct", (mc * 100).toLong())
            addProperty("ocupacion_pct", (m.ocupacion * 100).toLong())
            addProperty("clientas_nuevas", m.clientasNuevas)
        }
    }

    suspend fun inventario(): JsonArray {
        val s = repo.settings.current()
        return JsonArray().apply {
            repo.products.list().filter { Metrics.stockStatus(it) != StockStatus.OK || Metrics.expiresSoon(it, s.expiryAlertDays) }.forEach { p ->
                add(JsonObject().apply {
                    addProperty("id", p.id); addProperty("producto", p.name); addProperty("estado", Metrics.stockStatus(p).label)
                    addProperty("stock", p.stock); addProperty("minimo", p.minStock); addProperty("unidad", p.unit)
                    addProperty("pedir", Metrics.suggestedOrder(p)); addProperty("costo_unitario", p.unitCost)
                    p.expiryDay?.let { addProperty("vence", LocalDate.ofEpochDay(it).toString()) }
                })
            }
        }
    }

    suspend fun clientasEnRiesgo(): JsonArray {
        val s = repo.settings.current()
        val servicios = repo.services.list().associateBy { it.id }
        return JsonArray().apply {
            Metrics.clientStats(repo.clients.list(), repo.visits.list(), s).filter { it.status == ClientStatus.RIESGO }
                .sortedByDescending { it.total }.take(10).forEach { st ->
                    add(JsonObject().apply {
                        addProperty("id", st.client.id); addProperty("nombre", nombre(st.client.name))
                        addProperty("dias_sin_venir", st.daysSince); addProperty("suele_volver_cada", st.frequencyDays.toLong())
                        addProperty("servicio_favorito", servicios[st.favoriteServiceId]?.name ?: "")
                    })
                }
        }
    }

    suspend fun proximasCitas(): JsonArray {
        val (a, _) = rango(com.klsbeauty.app.Reloj.hoy())
        val clientes = repo.clients.list().associateBy { it.id }
        val servicios = repo.services.list().associateBy { it.id }
        return JsonArray().apply {
            repo.appointments.between(a, a + 7 * 86_400_000L).filter { it.status != Estado.CANCELADA }.sortedBy { it.startMillis }.forEach { ap ->
                add(JsonObject().apply {
                    addProperty("cuando", java.time.Instant.ofEpochMilli(ap.startMillis).atZone(ZoneId.systemDefault()).toLocalDateTime().toString())
                    addProperty("clienta", nombre(clientes[ap.clientId]?.name ?: ap.clientName))
                    addProperty("servicio", servicios[ap.serviceId]?.name ?: ""); addProperty("estado", ap.status)
                })
            }
        }
    }

    suspend fun servicios(): JsonArray {
        val s = repo.settings.current()
        return JsonArray().apply {
            repo.services.list().filter { it.active }.forEach { sv ->
                add(JsonObject().apply {
                    addProperty("servicio", sv.name); addProperty("categoria", sv.category); addProperty("precio", sv.price)
                    addProperty("materiales", sv.supplyCost); addProperty("minutos", sv.durationMin)
                    addProperty("ganancia", Metrics.margin(sv, s.variableCostPct).toLong())
                    addProperty("ganancia_por_hora", Metrics.marginPerHour(sv, s.variableCostPct).toLong())
                })
            }
        }
    }
}

/** Reglas fijas: generan solicitudes aunque no haya IA disponible. Cada una lleva una clave para no repetirse. */
object Reglas {
    enum class Momento { MANANA, MEDIODIA, CIERRE }

    fun momento(t: LocalTime = com.klsbeauty.app.Reloj.hora()): Momento? = when (t.hour) {
        in 7..10 -> Momento.MANANA
        in 12..15 -> Momento.MEDIODIA
        in 18..21 -> Momento.CIERRE
        else -> null
    }

    suspend fun generar(c: AppContainer, m: Momento, hoy: LocalDate = com.klsbeauty.app.Reloj.hoy()): List<SolicitudEntity> {
        val repo = c.repo
        val s = repo.settings.current()
        val cfg = c.ia.actual()
        val nuevas = mutableListOf<SolicitudEntity>()
        var cupo = cupoHoy(c, cfg)
        /** Respeta las áreas encendidas, la intensidad y el cupo diario (lo urgente, prioridad 1, siempre entra). */
        suspend fun agregar(clave: String, e: SolicitudEntity, area: Area, prioridad: Int = 2, rutina: Boolean = false) {
            if (area !in cfg.areas) return
            if (rutina && !cfg.intensidad.rutina) return
            if (cupo <= 0 && prioridad > 1) return
            if (repo.solicitudes.existe(clave) == 0) {
                val conClave = e.copy(clave = clave, area = area.name, prioridad = prioridad)
                repo.solicitudes.upsert(conClave); nuevas += conClave; cupo--
            }
        }
        val z = ZoneId.systemDefault()
        val desde = hoy.atStartOfDay(z).toInstant().toEpochMilli()
        val citasHoy = repo.appointments.between(desde, desde + 86_400_000L - 1)
        val finDia = desde + 86_400_000L - 1
        when (m) {
            Momento.MANANA -> {
                // Acompañamiento: una sección olvidada por día, la más importante primero.
                c.uso.atrasadas(hoy.toEpochDay()).firstOrNull()?.let { a ->
                    val semana = hoy.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                    agregar("adopcion-${a.meta.ruta}-${hoy.year}-$semana", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                        titulo = if (a.dias >= 999) "Conoce ${a.meta.nombre}" else "Abre ${a.meta.nombre}: hace ${a.dias} días no entras",
                        detalle = a.frase + " Está en el menú ☰.", datos = """{"ruta":"${a.meta.ruta}"}"""), Area.GENERAL, 3, rutina = true)
                }
                val porConfirmar = citasHoy.count { it.status == Estado.PENDIENTE }
                if (porConfirmar > 0) agregar("confirmar-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Confirma $porConfirmar ${if (porConfirmar == 1) "cita" else "citas"} de hoy",
                    detalle = "Escríbeles por WhatsApp desde la Agenda (botón Recordar) y márcalas como confirmadas.", vence = desde + 12 * 3_600_000L), Area.OPERACION, 1)
                // Membresías: renovar a tiempo (vence en 2 días o ya venció) para no perder el ingreso fijo
                val clientas = repo.clients.list().associateBy { it.id }
                com.klsbeauty.app.data.Membresias.estados(repo, hoy.toEpochDay()).filter { it.activa && it.diasParaVencer in -5..2 }.forEach { e ->
                    val cl = clientas[e.m.clientId] ?: return@forEach
                    val cuando = when { e.vencida -> "venció el ${Fmt.day(e.m.vence)}"; e.diasParaVencer == 0 -> "vence hoy"; else -> "vence el ${Fmt.day(e.m.vence)}" }
                    agregar("renovar-${e.m.id}-${e.m.vence}", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Renueva la membresía de ${cl.name.split(" ").first()} ($cuando)",
                        detalle = "Plan ${e.plan?.nombre ?: ""}. " + (if (e.totalQuedan > 0) "Aún tiene ${e.totalQuedan} servicios sin usar: ofrécele agendarlos. " else "") + "Cóbrale la renovación en Membresías.",
                        datos = JsonObject().apply { addProperty("clientId", cl.id) }.toString(), vence = finDia), Area.FINANZAS, if (e.vencida) 1 else 2)
                }
                // Sesiones sin usar con poco tiempo: la clienta que no usa su plan no lo renueva
                com.klsbeauty.app.data.Membresias.estados(repo, hoy.toEpochDay()).filter { it.activa && !it.vencida && it.diasParaVencer in 3..7 && it.totalQuedan * 2 >= it.totalIncluidas && it.totalQuedan > 0 }.forEach { e ->
                    val cl = clientas[e.m.clientId] ?: return@forEach
                    agregar("sinusar-${e.m.id}-${e.m.vence}", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Agenda a ${cl.name.split(" ").first()}: tiene ${e.totalQuedan} servicios de su membresía sin usar",
                        detalle = "Su periodo termina el ${Fmt.day(e.m.vence)}. Si no los usa, es probable que no renueve.",
                        datos = JsonObject().apply { addProperty("clientId", cl.id) }.toString(), vence = desde + 2 * 86_400_000L), Area.CLIENTAS, 2)
                }
                Metrics.birthdays(repo.clients.list(), 0, hoy).forEach { (_, cl) ->
                    agregar("cumple-${cl.id}-$hoy", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Felicita a ${cl.name.split(" ").first()} por su cumpleaños 🎂",
                        detalle = "Ofrécele el diseño de regalo y el 10 % de esta semana.", datos = JsonObject().apply { addProperty("clientId", cl.id) }.toString(), vence = finDia), Area.CLIENTAS, 2)
                }
            }
            Momento.MEDIODIA -> {
                val pedir = repo.products.list().filter { Metrics.stockStatus(it) != StockStatus.OK }
                if (pedir.isNotEmpty()) {
                    val items = JsonArray()
                    var total = 0L
                    pedir.forEach { p ->
                        val q = Metrics.suggestedOrder(p)
                        total += (q * p.unitCost).toLong()
                        items.add(JsonObject().apply { addProperty("productId", p.id); addProperty("nombre", p.name); addProperty("cantidad", q); addProperty("unidad", p.unit); addProperty("costo", p.unitCost) })
                    }
                    val semana = hoy.with(DayOfWeek.MONDAY)
                    agregar("compra-$semana-${pedir.map { it.id }.sorted().joinToString(".")}", SolicitudEntity(tipo = SolicitudEntity.COMPRA,
                        titulo = "Compra ${pedir.size} ${if (pedir.size == 1) "producto" else "productos"} (≈ ${Fmt.money(total)})",
                        detalle = pedir.joinToString("\n") { "• ${it.name}: ${Fmt.num(Metrics.suggestedOrder(it), 1)} ${it.unit}" },
                        datos = JsonObject().apply { add("items", items) }.toString(), vence = desde + 3 * 86_400_000L),
                        Area.INVENTARIO, if (pedir.any { Metrics.stockStatus(it) == StockStatus.AGOTADO }) 1 else 2)
                }
                val riesgo = Metrics.clientStats(repo.clients.list(), repo.visits.list(), s, hoy).filter { it.status == ClientStatus.RIESGO }
                    .sortedByDescending { it.total }.take(if (cfg.intensidad == Intensidad.LIGERO) 1 else 3)
                riesgo.forEach { st ->
                    agregar("riesgo-${st.client.id}-${hoy.with(DayOfWeek.MONDAY)}", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Escríbele a ${st.client.name.split(" ").first()}: lleva ${st.daysSince} días sin venir",
                        detalle = "Suele volver cada ${st.frequencyDays.toLong()} días. Ofrécele un espacio esta semana.",
                        datos = JsonObject().apply { addProperty("clientId", st.client.id) }.toString(), vence = desde + 2 * 86_400_000L), Area.CLIENTAS, 2)
                }
            }
            Momento.CIERRE -> {
                agregar("reporte-$hoy", SolicitudEntity(tipo = SolicitudEntity.REPORTE, titulo = "Reporta el día",
                    detalle = "¿Cuántos servicios hiciste hoy y cuánto dinero entró? Lo comparo con las ventas registradas.", vence = finDia + 10 * 3_600_000L),
                    Area.FINANZAS, 2, rutina = true)
                val abiertas = citasHoy.count { it.startMillis < com.klsbeauty.app.Reloj.ms() && it.status in listOf(Estado.PENDIENTE, Estado.CONFIRMADA) }
                if (abiertas > 0) agregar("cerrar-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Cierra $abiertas ${if (abiertas == 1) "cita" else "citas"} de hoy",
                    detalle = "Márcalas como completadas (registra la venta) o como «No asistió».", vence = finDia), Area.OPERACION, 1)
                if (hoy.dayOfWeek == DayOfWeek.SATURDAY) agregar("conteo-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Conteo rápido de inventario", detalle = "Revisa los productos y corrige el stock con los botones − y +."), Area.INVENTARIO, 3, rutina = true)
                if (hoy.plusDays(1).dayOfMonth == 1) agregar("pdf-${YearMonth.from(hoy)}", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Genera el cierre del mes en PDF", detalle = "Reportes PDF → Generar cierre. Revísalo antes de pagarte el sueldo."), Area.FINANZAS, 2)
            }
        }
        return nuevas
    }
}

/** Deja en el tablero (columna Ideas) las campañas de fechas comerciales que empiezan en la próxima semana. */
suspend fun prepararFechas(c: AppContainer, hoy: LocalDate = com.klsbeauty.app.Reloj.hoy()): List<String> {
    val cfg = c.ia.actual()
    val nuevas = mutableListOf<String>()
    Calendario.proximas(hoy, 7).filter { it.area in cfg.areas && it.desde <= hoy.plusDays(7) }.forEach { f ->
        val clave = "cal-${f.clave}"
        if (c.repo.estrategias.existe(clave) == 0) {
            c.repo.estrategias.upsert(com.klsbeauty.app.data.db.EstrategiaEntity(titulo = "Campaña: ${f.nombre}", area = f.area.name, origen = "CALENDARIO", clave = clave,
                descripcion = "Fecha clave: ${f.dia}. Empezar desde ${f.desde}.\n" + f.ideas.joinToString("\n") { "• $it" },
                medir = "Servicios y ventas de la temporada frente a las semanas anteriores"))
            nuevas += "📅 ${f.nombre}: la campaña empieza el ${f.desde}"
        }
    }
    return nuevas
}

/** Compara lo que reporta la administradora con lo registrado en la app. */
suspend fun revisarReporte(c: AppContainer, servicios: Int, caja: Long, dia: LocalDate = com.klsbeauty.app.Reloj.hoy()): String {
    val ventas = c.repo.visits.list().filter { it.day == dia.toEpochDay() }
    val total = ventas.sumOf { it.price + it.tip }
    val partes = mutableListOf<String>()
    if (servicios != ventas.size) partes += "Reportaste $servicios servicios y en la app hay ${ventas.size} registrados."
    if (kotlin.math.abs(caja - total) > 2_000) partes += "Reportaste ${Fmt.money(caja)} en caja y lo registrado (con propinas) suma ${Fmt.money(total)}."
    if (partes.isEmpty()) return "Todo cuadra: ${ventas.size} servicios y ${Fmt.money(total)} ✓"
    c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.TAREA, titulo = "Corrige las ventas de hoy",
        detalle = partes.joinToString(" ") + " Registra lo que falte en Ventas o corrige lo que sobre.", clave = "cuadre-$dia-${com.klsbeauty.app.Reloj.ms()}"))
    return "No cuadra: " + partes.joinToString(" ")
}

/** Cada hora mira si toca revisar (mañana, mediodía o cierre): reglas fijas, ronda de la IA y plan semanal los lunes. */
class GerenteWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as KlsApp).container
        // Durante la prueba beta el reloj está adelantado: el gerente real no debe actuar con esa hora.
        if (com.klsbeauty.app.beta.Simulador.corriendo) return Result.success()
        val cfg = c.ia.actual()
        if (cfg.modo != ModoIa.GERENTE) return Result.success()
        val m = Reglas.momento() ?: return Result.success()
        val nuevas = Reglas.generar(c, m)
        val lineas = mutableListOf<String>()
        val prefs = applicationContext.getSharedPreferences("gerente", Context.MODE_PRIVATE)
        val hoy = com.klsbeauty.app.Reloj.hoy().toString()
        var titulo = "El gerente te pide"
        if (m == Reglas.Momento.MANANA && prefs.getString("ronda", "") != hoy) {
            prefs.edit().putString("ronda", hoy).apply()
            if (Area.FINANZAS in cfg.areas) lineas += "🎯 " + calcularCuota(c).frase()
            lineas += prepararFechas(c)
            val semanal = com.klsbeauty.app.Reloj.hoy().dayOfWeek == DayOfWeek.MONDAY
            runCatching { rondaGerente(applicationContext, c, semanal) }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                lineas += it; titulo = if (semanal) "Plan de la semana" else "Buenos días, habla el gerente"
            }
        }
        lineas += nuevas.map { "• ${it.titulo}" }
        if (lineas.isEmpty()) return Result.success()
        Notifications.post(applicationContext, 300, Notifications.CH_AVISOS, titulo, com.klsbeauty.app.ui.components.sinFormato(lineas.joinToString("\n")))
        return Result.success()
    }

    companion object {
        fun programar(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "gerente_ia", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<GerenteWorker>(1, TimeUnit.HOURS).build()
            )
        }
    }
}

fun itemsCompra(s: SolicitudEntity): List<JsonObject> =
    runCatching { JsonParser.parseString(s.datos).asJsonObject.getAsJsonArray("items").map { it.asJsonObject } }.getOrDefault(emptyList())
