package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.WidgetType
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(c: AppContainer, nav: NavHostController) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val activos by c.settings.widgets.collectAsState(initial = WidgetType.entries.filter { it.byDefault })
    val ultimo by c.settings.lastBackup.collectAsState(initial = 0L to "")
    var nombre by remember { mutableStateOf("") }
    var editar by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { nombre = c.auth.adminName() }
    val ym = java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())
    val m = b.month(ym)
    val mc = b.mcPct(m)
    val fijos = Metrics.fixedTotal(b.fixed)
    val metaVentas = Metrics.salesForGoal(fijos, b.s.profitGoal, mc)
    val ahora = com.klsbeauty.app.Reloj.ms()
    val ticketRef = if (m.ticket > 0) m.ticket else b.services.map { it.price }.average().takeIf { !it.isNaN() } ?: 1.0
    val dias = b.s.workDaysMonth.coerceAtLeast(1)
    val es = Locale("es", "CO")
    val aviso = rememberAviso(c)
    val recorrido by c.settings.recorridoPendiente.collectAsState(initial = false)
    val visto by c.settings.avisoVisto.collectAsState(initial = Long.MAX_VALUE)
    var verAviso by remember { mutableStateOf(false) }
    var yaSalto by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // El aviso salta solo una vez por sesión: si hay algo nuevo desde la última vez o si hoy aún no se vio.
    LaunchedEffect(aviso != null, recorrido, visto) {
        val a = aviso ?: return@LaunchedEffect
        if (recorrido || yaSalto || visto == Long.MAX_VALUE || !a.hayAlgo) return@LaunchedEffect
        val hoyIni = com.klsbeauty.app.Reloj.hoy().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (a.novedad > visto || visto < hoyIni) { yaSalto = true; verAviso = true }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader(b.s.businessName, "Hola, ${firstName(nombre)}")
        aviso?.let { a -> TarjetaGerente(a) { verAviso = true } }
        activos.forEach { w ->
            when (w) {
                WidgetType.PENDIENTES -> KlsCard(onClick = { nav.navigate("pendientes") }) {
                    Text("Pendientes", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val auto = b.appointments.count { it.status == Estado.PENDIENTE && it.startMillis in ahora..(ahora + 2 * 86_400_000L) }
                    Text(if (auto == 0) "¡Todo listo por hoy! ✨" else "Te faltan $auto por confirmar", color = Kls.Gris)
                    Text("Ver todos los pendientes", color = Kls.Oro, fontSize = 13.sp)
                }
                WidgetType.PROXIMAS_CITAS -> KlsCard(onClick = { nav.navigate("agenda") }) {
                    Text("Próximas citas", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val prox = b.appointments.filter { it.startMillis >= ahora && it.status != Estado.CANCELADA }.sortedBy { it.startMillis }.take(3)
                    if (prox.isEmpty()) Text("No hay citas próximas. Buen momento para escribir a clientas en riesgo 💌", color = Kls.Gris, fontSize = 13.sp)
                    prox.forEach { a ->
                        val (cuando, falta) = relativeLabel(a.startMillis, ahora)
                        val n = b.clients.firstOrNull { it.id == a.clientId }?.name ?: a.clientName.ifEmpty { "Sin nombre" }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("$n · ${b.serviceMap[a.serviceId]?.name ?: "Servicio"}", fontSize = 14.sp)
                                Text(cuando + if (falta.isNotEmpty()) " · $falta" else "", color = Kls.Gris, fontSize = 12.sp)
                            }
                            if (a.status == Estado.PENDIENTE) Tag("Por confirmar", TagKind.ALERTA)
                        }
                    }
                    Text("Ver agenda ›", color = Kls.Oro, fontSize = 13.sp)
                }
                WidgetType.VENTAS_META -> KlsCard(onClick = { nav.navigate("finanzas") }) {
                    Text("Ventas para la meta", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val p = if (metaVentas > 0) (m.ventas / metaVentas).toFloat() else 0f
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ProgressRing(p, "${(p * 100).toInt()} %", tam = 84)
                        Column {
                            Text("${Fmt.money(m.ventas)} de la meta de ${Fmt.money(metaVentas)}", fontSize = 13.sp)
                            Text("Meta de ventas: ${Fmt.num(metaVentas / ticketRef, 0)} servicios este mes", color = Kls.Gris, fontSize = 12.sp)
                            Text(if (m.ventas >= metaVentas) "¡Superado! Todo lo demás es ganancia ✨" else "Faltan ${Fmt.money(metaVentas - m.ventas)} este mes", color = Kls.Gris, fontSize = 12.sp)
                        }
                    }
                }
                WidgetType.UTILIDAD -> StatCard("Utilidad estimada del mes", Fmt.money(m.utilidad), Modifier.fillMaxWidth(),
                    sub = "Tu sueldo objetivo: ${Fmt.money(b.s.profitGoal)}", progress = (m.utilidad.toFloat() / b.s.profitGoal.coerceAtLeast(1)),
                    color = if (m.utilidad >= b.s.profitGoal) Kls.OkTexto else Kls.Azul, onClick = { nav.navigate("finanzas") })
                WidgetType.CITAS_HOY -> KlsCard {
                    Text("Citas de hoy", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val hoy = b.appointments.filter { millisToDate(it.startMillis) == com.klsbeauty.app.Reloj.hoy() }.sortedBy { it.startMillis }
                    if (hoy.isEmpty()) Text("Sin citas. Buen día para escribir a clientas en riesgo 💌", color = Kls.Gris, fontSize = 13.sp)
                    hoy.forEach { Text("${millisToTime(it.startMillis)} · ${b.clients.firstOrNull { c0 -> c0.id == it.clientId }?.name ?: it.clientName}", fontSize = 14.sp) }
                }
                WidgetType.PUNTO_EQUILIBRIO -> StatCard("Punto de equilibrio", Fmt.money(Metrics.breakEven(fijos, mc)), Modifier.fillMaxWidth(),
                    sub = "ventas donde no ganas ni pierdes", onClick = { nav.navigate("finanzas") })
                WidgetType.RETENCION -> KlsCard(onClick = { nav.navigate("retencion") }) {
                    Text("Retención", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val r = Metrics.retention(b.clients, b.visits, b.s.retentionMonths)
                    if (r.base <= 0) Text("Se calcula cuando tengas ${b.s.retentionMonths * 2} meses de ventas registradas.", color = Kls.Gris, fontSize = 13.sp)
                    else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column { Text("GRR (meta 75 %)", fontSize = 12.sp, color = Kls.Gris); Text(Fmt.pct(r.grr), style = MaterialTheme.typography.titleLarge, color = Kls.Azul) }
                        Column { Text("NRR (meta 100 %)", fontSize = 12.sp, color = Kls.Gris); Text(Fmt.pct(r.nrr), style = MaterialTheme.typography.titleLarge, color = Kls.Azul) }
                    }
                }
                WidgetType.CLIENTAS -> KlsCard(onClick = { nav.navigate("clientas") }) {
                    val st = Metrics.clientStats(b.clients, b.visits, b.s)
                    Text("Clientas", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    Text("${st.count { it.status == ClientStatus.ACTIVA }} activas · ${st.count { it.status == ClientStatus.RIESGO }} en riesgo · ${st.count { it.status == ClientStatus.PERDIDA }} perdidas", fontSize = 13.sp)
                    Text("Total: ${b.clients.size} · nuevas este mes: ${m.clientasNuevas}", color = Kls.Gris, fontSize = 12.sp)
                }
                WidgetType.INVENTARIO -> KlsCard(onClick = { nav.navigate("inventario") }) {
                    Text("Inventario", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val pedir = b.products.count { Metrics.stockStatus(it) != StockStatus.OK }
                    val vence = b.products.count { Metrics.expiresSoon(it, b.s.expiryAlertDays) }
                    if (pedir == 0 && vence == 0) Text("Todo en orden ✓", color = Kls.OkTexto)
                    if (pedir > 0) Text("• $pedir productos por pedir", fontSize = 13.sp)
                    if (vence > 0) Text("• $vence productos vencen pronto", fontSize = 13.sp)
                }
                WidgetType.CUMPLEANOS -> KlsCard {
                    Text("Cumpleaños próximos", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    val l = Metrics.birthdays(b.clients, 30)
                    if (l.isEmpty()) Text("Nadie cumple en los próximos 30 días", color = Kls.Gris, fontSize = 13.sp)
                    l.take(4).forEach { (d, cl) -> Text("🎂 ${cl.name} · ${d.format(DateTimeFormatter.ofPattern("d MMM", es))}", fontSize = 13.sp) }
                }
                WidgetType.TICKET_OCUPACION -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Ticket promedio", Fmt.money(m.ticket), Modifier.weight(1f), sub = "por servicio")
                    StatCard("Ocupación", Fmt.pct(m.ocupacion), Modifier.weight(1f), progress = m.ocupacion.toFloat(),
                        sub = if (m.ocupacion > 0.8) "¡Piensa en contratar!" else "${Fmt.num(m.horas, 0)} h de ${Fmt.num(m.capacidadHoras, 0)} h")
                }
                WidgetType.VENTAS_6M -> KlsCard(onClick = { nav.navigate("ventas") }) {
                    Text("Ventas últimos 6 meses", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    BarChart(Metrics.lastMonthsSales(b.visits, 6).map { (mes, v) ->
                        Bar(mes.month.getDisplayName(java.time.format.TextStyle.SHORT, es).replace(".", ""), v.toFloat(), Kls.Azul)
                    }, alto = 100)
                }
                WidgetType.RUTA -> KlsCard(onClick = { nav.navigate("ruta") }) {
                    val faltan = b.checklist.count { !it.done }
                    Text("Ruta del negocio", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    Text("Quedan $faltan tareas de las 11 etapas", color = Kls.Gris, fontSize = 13.sp)
                    LinearProgressIndicator(progress = { if (b.checklist.isEmpty()) 0f else 1f - faltan.toFloat() / b.checklist.size },
                        color = Kls.OroClaro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                WidgetType.BACKUP -> KlsCard(onClick = { nav.navigate("ajustes") }) {
                    Text("Último backup", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    Text(if (ultimo.first == 0L) "Aún no hay backups" else "Backup creado: ${millisToText(ultimo.first)}", color = Kls.Gris, fontSize = 13.sp)
                }
            }
        }
        TextButton(onClick = { editar = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Personalizar el panel", color = Kls.Oro) }
    }
    if (recorrido) RecorridoDialog(c, nav) {}
    else if (verAviso) aviso?.let { a ->
        AvisoGerenteDialog(c, a, nav) { verAviso = false; scope.launch { c.settings.setAvisoVisto(com.klsbeauty.app.Reloj.ms()) } }
    }
    if (editar) {
        val sel = remember { mutableStateListOf<WidgetType>().apply { addAll(activos) } }
        AlertDialog(onDismissRequest = { editar = false }, containerColor = Kls.Tarjeta,
            title = { Text("Personalizar el panel", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WidgetType.entries.forEach { w ->
                        ChecklistRow(w.title, w in sel) { on -> if (on) sel.add(w) else sel.remove(w) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { c.settings.saveWidgets(WidgetType.entries.filter { it in sel }) }; editar = false }) { Text("Guardar", color = Kls.Azul) } },
            dismissButton = { TextButton(onClick = { editar = false }) { Text("Cancelar", color = Kls.Gris) } })
    }
}
