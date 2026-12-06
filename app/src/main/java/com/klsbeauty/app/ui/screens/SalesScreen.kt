package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Membresias
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.VisitEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

private const val YO = "Yo (dueña)"

@Composable
fun SalesScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var ym by remember { mutableStateOf(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())) }
    var nueva by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<VisitEntity?>(null) }
    var borrar by remember { mutableStateOf<VisitEntity?>(null) }
    val guardar = rememberGuardar(c, Tablas.ventas)
    val m = b.month(ym)
    val delMes = b.visits.filter { YearMonth.from(LocalDate.ofEpochDay(it.day)) == ym }.sortedByDescending { it.day }
    val top = delMes.groupBy { it.serviceId }.map { (id, l) -> (b.serviceMap[id]?.name ?: "Servicio") to l.sumOf { it.price } }
        .sortedByDescending { it.second }.take(5)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Lo que facturas", "Ventas") }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { ym = ym.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, "Mes anterior") }
                    Text(Fmt.month(ym), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    IconButton(onClick = { ym = ym.plusMonths(1) }) { Icon(Icons.Filled.ChevronRight, "Mes siguiente") }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Ventas", Fmt.money(m.ventas), Modifier.weight(1.3f))
                    StatCard("Servicios", m.servicios.toString(), Modifier.weight(1f), sub = "servicios")
                    StatCard("Ticket promedio", Fmt.money(m.ticket), Modifier.weight(1.2f))
                }
            }
            item { Text("Propinas: ${Fmt.money(m.propinas)} · Clientas atendidas: ${m.clientasAtendidas} · nuevas: ${m.clientasNuevas}", color = Kls.Gris, fontSize = 12.sp) }
            item { ResumenBox(listOf("Registra cada servicio el mismo día: alimenta la ficha de la clienta, las finanzas y el GRR/NRR.")) }
            if (top.isNotEmpty()) {
                item { SectionTitle("Lo que más vendiste") }
                item {
                    val max = top.first().second.toFloat().coerceAtLeast(1f)
                    HBarChart(top.map { Bar(it.first, it.second.toFloat(), Kls.OroClaro, Fmt.money(it.second)) }, max)
                }
            }
            item { SectionTitle("Detalle") }
            if (delMes.isEmpty()) item { EmptyState("Aún no hay ventas este mes") }
            items(delMes, key = { it.id }) { v ->
                KlsCard {
                    Row {
                        Text(b.clients.firstOrNull { it.id == v.clientId }?.name ?: "Sin registrar", Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.money(v.price), color = Kls.Texto, style = MaterialTheme.typography.titleMedium)
                    }
                    Text("${b.serviceMap[v.serviceId]?.name ?: "Servicio"} · ${Fmt.day(v.day)}" + (if (v.tip > 0) " · propina ${Fmt.money(v.tip)}" else "") + (if (v.membresiaId != null) " · de membresía" else ""), color = Kls.Gris, fontSize = 13.sp)
                    Row {
                        TextButton(onClick = { editando = v }) { Text("Editar", color = Kls.Azul) }
                        TextButton(onClick = { borrar = v }) { Text("Borrar", color = Kls.NoTexto) }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Registrar venta") { nueva = true } }
    }

    if (nueva || editando != null) {
        val v = editando
        val servicios = b.services.filter { it.active }.map { it.name }
        FormDialog(if (v == null) "Registrar venta" else "Editar venta", listOf(
            FieldSpec("cliente", "Clienta", b.clients.firstOrNull { it.id == v?.clientId }?.name ?: "— Sin registrar —", FieldType.SELECT, listOf("— Sin registrar —") + b.clients.map { it.name }),
            FieldSpec("servicio", "Servicio", b.serviceMap[v?.serviceId]?.name ?: servicios.firstOrNull().orEmpty(), FieldType.SELECT, servicios),
            FieldSpec("precio", "Precio cobrado (vacío = precio de lista)", v?.price?.toString().orEmpty(), FieldType.MONEY),
            FieldSpec("propina", "Propina", (v?.tip ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("fecha", "Fecha", Fmt.day(v?.day ?: com.klsbeauty.app.Reloj.hoy().toEpochDay()), FieldType.DATE),
            FieldSpec("calif", "Calificación de la clienta (1 a 5)", (v?.rating ?: 5).toString(), FieldType.INT),
            FieldSpec("staff", "Atendió", b.staff.firstOrNull { it.id == v?.staffId }?.name ?: YO, FieldType.SELECT, listOf(YO) + b.staff.filter { it.active }.map { it.name }),
            FieldSpec("notas", "Notas (diseño, extras, gustos nuevos)", v?.notes.orEmpty(), FieldType.MULTILINE),
            FieldSpec("membresia", "Lo tomó de su membresía", (v?.membresiaId != null).toString(), FieldType.SWITCH)
        ), { nueva = false; editando = null }) { f ->
            val sv = b.services.firstOrNull { it.name == f["servicio"] } ?: run { toast(ctx, "Elige un servicio"); return@FormDialog }
            val dia = Fmt.parseDay(f["fecha"].orEmpty()) ?: run { toast(ctx, "Fecha no válida"); return@FormDialog }
            val clienteId = b.clients.firstOrNull { it.name == f["cliente"] }?.id
            if (f["membresia"] == "true") {
                // De membresía: no se cobra aparte; la venta vale la parte del plan que corresponde a esa sesión.
                scope.launch {
                    val mismo = v?.membresiaId != null && v.serviceId == sv.id && v.clientId == clienteId
                    val m = if (mismo) c.repo.membresias.get(v!!.membresiaId!!)?.let { mm -> Membresias.estados(c.repo).firstOrNull { it.m.id == mm.id } }
                        else Membresias.cubre(c.repo, clienteId, sv.id, dia)
                    val pl = m?.plan
                    if (m == null || pl == null) { toast(ctx, "Esa clienta no tiene una membresía vigente con ${sv.name} disponible ese día"); return@launch }
                    guardar(v, (v ?: VisitEntity(serviceId = sv.id, day = dia, price = 0L)).copy(
                        clientId = clienteId, serviceId = sv.id, day = dia, price = Membresias.valorSesion(pl, m.items, b.serviceMap, sv.id),
                        tip = Fmt.parseLong(f["propina"].orEmpty()), rating = (f["calif"]?.toIntOrNull() ?: 5).coerceIn(1, 5),
                        staffId = b.staff.firstOrNull { it.name == f["staff"] }?.id, notes = f["notas"].orEmpty(), membresiaId = m.m.id))
                    toast(ctx, "Tomado de ${pl.nombre} ✓")
                }
                return@FormDialog
            }
            guardar(v, (v ?: VisitEntity(serviceId = sv.id, day = dia, price = sv.price)).copy(membresiaId = null,
                clientId = b.clients.firstOrNull { it.name == f["cliente"] }?.id, serviceId = sv.id, day = dia,
                price = f["precio"]?.takeIf { it.isNotBlank() }?.let { Fmt.parseLong(it) } ?: sv.price,
                tip = Fmt.parseLong(f["propina"].orEmpty()), rating = (f["calif"]?.toIntOrNull() ?: 5).coerceIn(1, 5),
                staffId = b.staff.firstOrNull { it.name == f["staff"] }?.id, notes = f["notas"].orEmpty()
            ))
        }
    }
    borrar?.let { v -> BorrarDialog("esta venta", { borrar = null }) { mo -> scope.launch { c.repo.borrar(Tablas.ventas, v, mo) } } }
}
