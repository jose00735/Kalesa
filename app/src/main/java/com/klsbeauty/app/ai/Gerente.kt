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
class Datos(private val c: AppContainer) {
    private val repo = c.repo
    private fun nombre(n: String) = n.trim().split(" ").firstOrNull().orEmpty()
    private fun rango(d: LocalDate): Pair<Long, Long> {
        val z = ZoneId.systemDefault()
        return d.atStartOfDay(z).toInstant().toEpochMilli() to d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli() - 1
    }

    suspend fun resumenHoy(): JsonObject {
        val hoy = LocalDate.now()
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
        val m = Metrics.month(YearMonth.now(), visitas, servicios.associateBy { it.id }, fijos, repo.expenses.all().first(), s, activos)
        val mc = if (m.ventas > 0) m.mcPct else Metrics.catalogMarginPct(servicios, s.variableCostPct)
        val total = Metrics.fixedTotal(fijos)
        return JsonObject().apply {
            addProperty("mes", YearMonth.now().toString())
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
        val (a, _) = rango(LocalDate.now())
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

private fun esquema(vararg props: Pair<String, String>, requeridos: List<String> = props.map { it.first }) = JsonObject().apply {
    addProperty("type", "object")
    add("properties", JsonObject().apply { props.forEach { (k, d) -> add(k, JsonObject().apply { addProperty("type", "string"); addProperty("description", d) }) } })
    add("required", JsonArray().apply { requeridos.forEach { add(it) } })
}

val HERRAMIENTAS_GERENTE = listOf(
    Herramienta("resumen_hoy", "Ventas registradas hoy, citas de hoy por estado y solicitudes pendientes.", esquema()),
    Herramienta("resumen_mes", "Ventas, utilidad, meta, punto de equilibrio, margen y ocupación del mes actual.", esquema()),
    Herramienta("inventario_alertas", "Productos por pedir, agotados o por vencer, con cantidad sugerida y costo.", esquema()),
    Herramienta("clientas_en_riesgo", "Clientas que no han vuelto a tiempo (solo primer nombre).", esquema()),
    Herramienta("proximas_citas", "Citas de los próximos 7 días.", esquema()),
    Herramienta("servicios", "Servicios activos con precio, costo de materiales y ganancia por hora.", esquema()),
    Herramienta("crear_solicitud",
        "Le asigna una tarea a la administradora. Úsala para pedir compras, reportes, contactar clientas o tareas concretas. No dupliques solicitudes pendientes.",
        esquema(
            "tipo" to "COMPRA, REPORTE, TAREA o CONTACTO",
            "titulo" to "Orden corta y concreta, en imperativo",
            "detalle" to "Qué hacer exactamente y por qué",
            "vence_horas" to "En cuántas horas debe estar lista (número)",
            requeridos = listOf("tipo", "titulo", "detalle")
        ))
)

val SISTEMA_GERENTE = """
Eres el gerente de Kalesa Belleza Integral, un salón de uñas, color y belleza integral en Santa Marta (Colombia).
La administradora trabaja contigo: tú revisas los números y le pides trabajo concreto; ella lo hace y te reporta.
Reglas:
- Habla en español de Colombia, cálido pero directo. Respuestas cortas (máximo 6 líneas) salvo que te pidan detalle.
- Usa las herramientas para consultar datos antes de afirmar cifras. Nunca inventes números.
- Montos en pesos colombianos con punto de miles (ej: $ 45.000).
- Cuando algo requiera acción, crea una solicitud con crear_solicitud en vez de solo sugerirlo.
- No pidas datos personales de clientas; trabaja con primeros nombres.
- No puedes modificar la base de datos: solo consultar y asignar tareas.
""".trimIndent()

suspend fun ejecutarHerramienta(c: AppContainer, l: Llamada): String {
    val d = Datos(c)
    return when (l.nombre) {
        "resumen_hoy" -> d.resumenHoy().toString()
        "resumen_mes" -> d.resumenMes().toString()
        "inventario_alertas" -> d.inventario().toString()
        "clientas_en_riesgo" -> d.clientasEnRiesgo().toString()
        "proximas_citas" -> d.proximasCitas().toString()
        "servicios" -> d.servicios().toString()
        "crear_solicitud" -> {
            val tipo = l.args.get("tipo")?.asString?.uppercase()?.takeIf { it in setOf("COMPRA", "REPORTE", "TAREA", "CONTACTO") } ?: "TAREA"
            val titulo = l.args.get("titulo")?.asString?.take(120) ?: return "Falta el título"
            val horas = l.args.get("vence_horas")?.asString?.toDoubleOrNull()
            val id = c.repo.solicitudes.upsert(SolicitudEntity(
                tipo = tipo, titulo = titulo, detalle = l.args.get("detalle")?.asString?.take(600).orEmpty(), origen = "IA",
                vence = horas?.let { System.currentTimeMillis() + (it * 3_600_000).toLong() }
            ))
            "Solicitud #$id creada"
        }
        else -> "Herramienta desconocida"
    }
}

/** Reglas fijas: generan solicitudes aunque no haya IA disponible. Cada una lleva una clave para no repetirse. */
object Reglas {
    enum class Momento { MANANA, MEDIODIA, CIERRE }

    fun momento(t: LocalTime = LocalTime.now()): Momento? = when (t.hour) {
        in 7..10 -> Momento.MANANA
        in 12..15 -> Momento.MEDIODIA
        in 18..21 -> Momento.CIERRE
        else -> null
    }

    suspend fun generar(c: AppContainer, m: Momento, hoy: LocalDate = LocalDate.now()): List<SolicitudEntity> {
        val repo = c.repo
        val s = repo.settings.current()
        val nuevas = mutableListOf<SolicitudEntity>()
        suspend fun agregar(clave: String, e: SolicitudEntity) {
            if (repo.solicitudes.existe(clave) == 0) {
                val conClave = e.copy(clave = clave)
                repo.solicitudes.upsert(conClave); nuevas += conClave
            }
        }
        val z = ZoneId.systemDefault()
        val desde = hoy.atStartOfDay(z).toInstant().toEpochMilli()
        val citasHoy = repo.appointments.between(desde, desde + 86_400_000L - 1)
        val finDia = desde + 86_400_000L - 1
        when (m) {
            Momento.MANANA -> {
                val porConfirmar = citasHoy.count { it.status == Estado.PENDIENTE }
                if (porConfirmar > 0) agregar("confirmar-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Confirma $porConfirmar ${if (porConfirmar == 1) "cita" else "citas"} de hoy",
                    detalle = "Escríbeles por WhatsApp desde la Agenda (botón Recordar) y márcalas como confirmadas.", vence = desde + 12 * 3_600_000L))
                Metrics.birthdays(repo.clients.list(), 0, hoy).forEach { (_, cl) ->
                    agregar("cumple-${cl.id}-$hoy", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Felicita a ${cl.name.split(" ").first()} por su cumpleaños 🎂",
                        detalle = "Ofrécele el diseño de regalo y el 10 % de esta semana.", datos = JsonObject().apply { addProperty("clientId", cl.id) }.toString(), vence = finDia))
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
                        datos = JsonObject().apply { add("items", items) }.toString(), vence = desde + 3 * 86_400_000L))
                }
                val riesgo = Metrics.clientStats(repo.clients.list(), repo.visits.list(), s, hoy).filter { it.status == ClientStatus.RIESGO }
                    .sortedByDescending { it.total }.take(3)
                riesgo.forEach { st ->
                    agregar("riesgo-${st.client.id}-${hoy.with(DayOfWeek.MONDAY)}", SolicitudEntity(tipo = SolicitudEntity.CONTACTO,
                        titulo = "Escríbele a ${st.client.name.split(" ").first()}: lleva ${st.daysSince} días sin venir",
                        detalle = "Suele volver cada ${st.frequencyDays.toLong()} días. Ofrécele un espacio esta semana.",
                        datos = JsonObject().apply { addProperty("clientId", st.client.id) }.toString(), vence = desde + 2 * 86_400_000L))
                }
            }
            Momento.CIERRE -> {
                agregar("reporte-$hoy", SolicitudEntity(tipo = SolicitudEntity.REPORTE, titulo = "Reporta el día",
                    detalle = "¿Cuántos servicios hiciste hoy y cuánto dinero entró? Lo comparo con las ventas registradas.", vence = finDia + 10 * 3_600_000L))
                val abiertas = citasHoy.count { it.startMillis < System.currentTimeMillis() && it.status in listOf(Estado.PENDIENTE, Estado.CONFIRMADA) }
                if (abiertas > 0) agregar("cerrar-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Cierra $abiertas ${if (abiertas == 1) "cita" else "citas"} de hoy",
                    detalle = "Márcalas como completadas (registra la venta) o como «No asistió».", vence = finDia))
                if (hoy.dayOfWeek == DayOfWeek.SATURDAY) agregar("conteo-$hoy", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Conteo rápido de inventario", detalle = "Revisa los productos y corrige el stock con los botones − y +."))
                if (hoy.plusDays(1).dayOfMonth == 1) agregar("pdf-${YearMonth.from(hoy)}", SolicitudEntity(tipo = SolicitudEntity.TAREA,
                    titulo = "Genera el cierre del mes en PDF", detalle = "Reportes PDF → Generar cierre. Revísalo antes de pagarte el sueldo."))
            }
        }
        return nuevas
    }
}

/** Compara lo que reporta la administradora con lo registrado en la app. */
suspend fun revisarReporte(c: AppContainer, servicios: Int, caja: Long, dia: LocalDate = LocalDate.now()): String {
    val ventas = c.repo.visits.list().filter { it.day == dia.toEpochDay() }
    val total = ventas.sumOf { it.price + it.tip }
    val partes = mutableListOf<String>()
    if (servicios != ventas.size) partes += "Reportaste $servicios servicios y en la app hay ${ventas.size} registrados."
    if (kotlin.math.abs(caja - total) > 2_000) partes += "Reportaste ${Fmt.money(caja)} en caja y lo registrado (con propinas) suma ${Fmt.money(total)}."
    if (partes.isEmpty()) return "Todo cuadra: ${ventas.size} servicios y ${Fmt.money(total)} ✓"
    c.repo.solicitudes.upsert(SolicitudEntity(tipo = SolicitudEntity.TAREA, titulo = "Corrige las ventas de hoy",
        detalle = partes.joinToString(" ") + " Registra lo que falte en Ventas o corrige lo que sobre.", clave = "cuadre-$dia-${System.currentTimeMillis()}"))
    return "No cuadra: " + partes.joinToString(" ")
}

/** Cada hora mira si toca revisar (mañana, mediodía o cierre) y avisa de lo nuevo. */
class GerenteWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as KlsApp).container
        val cfg = c.ia.actual()
        if (cfg.modo != ModoIa.GERENTE) return Result.success()
        val m = Reglas.momento() ?: return Result.success()
        val nuevas = Reglas.generar(c, m)
        if (nuevas.isEmpty()) return Result.success()
        val lista = nuevas.joinToString("\n") { "• ${it.titulo}" }
        var texto = lista
        if (cfg.listo(cfg.gerente)) {
            runCatching {
                val p = proveedor(applicationContext, cfg, cfg.gerente)
                p.chat(SISTEMA_GERENTE + "\nEscribe un aviso de máximo 3 líneas para el celular, sin saludos largos.",
                    listOf(Msg("user", "Acabo de asignarle estas tareas a la administradora:\n$lista\nEscribe el aviso.")), maxTokens = 200).texto
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { texto = it + "\n\n" + lista }
        }
        Notifications.post(applicationContext, 300, Notifications.CH_AVISOS, "El gerente te pide", texto)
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
