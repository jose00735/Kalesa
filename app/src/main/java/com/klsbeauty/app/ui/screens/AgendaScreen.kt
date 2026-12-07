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
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.data.db.VisitEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val SIN_REGISTRAR = "— Sin registrar —"

@Composable
fun AgendaScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var lunes by remember { mutableStateOf(com.klsbeauty.app.Reloj.hoy().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) }
    var editando by remember { mutableStateOf<AppointmentEntity?>(null) }
    var nueva by remember { mutableStateOf(false) }
    var borrar by remember { mutableStateOf<AppointmentEntity?>(null) }
    val guardar = rememberGuardar(c, Tablas.citas)
    val es = Locale("es", "CO")
    val domingo = lunes.plusDays(6)
    val dias = (0..6).map { lunes.plusDays(it.toLong()) }
    val enSemana = b.appointments.filter { millisToDate(it.startMillis) in lunes..domingo }.sortedBy { it.startMillis }
    val validas = enSemana.filter { it.status != Estado.CANCELADA && it.status != Estado.NO_ASISTIO }
    val horas = validas.sumOf { it.durationMin } / 60.0
    val esperado = validas.sumOf { b.serviceMap[it.serviceId]?.price ?: 0L }
    val ahora = com.klsbeauty.app.Reloj.ms()
    val proximos = b.appointments.filter { it.startMillis in ahora..(ahora + 7 * 86_400_000L) && it.status != Estado.CANCELADA }
    val faltas = b.appointments.count { it.status == Estado.NO_ASISTIO }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Tu semana", "Agenda") }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { lunes = lunes.minusWeeks(1) }) { Icon(Icons.Filled.ChevronLeft, "Anterior") }
                    Text(
                        "Semana del ${lunes.dayOfMonth} al ${domingo.dayOfMonth} de ${domingo.format(DateTimeFormatter.ofPattern("MMMM", es))}",
                        Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = Kls.Azul
                    )
                    IconButton(onClick = { lunes = lunes.plusWeeks(1) }) { Icon(Icons.Filled.ChevronRight, "Siguiente") }
                }
            }
            item {
                TextButton(onClick = { lunes = com.klsbeauty.app.Reloj.hoy().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }) {
                    Text("Ir a esta semana", color = Kls.Oro)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Citas", validas.size.toString(), Modifier.weight(1f))
                    StatCard("Horas", Fmt.num(horas, 1), Modifier.weight(1f), sub = "de ${b.s.productiveHoursDay * 6}")
                    StatCard("Ingreso esperado", Fmt.money(esperado), Modifier.weight(1.3f))
                }
            }
            item { Text("Próximos 7 días: ${proximos.size} citas · inasistencias registradas: $faltas", color = Kls.Gris, fontSize = 12.sp) }
            dias.forEach { d ->
                val delDia = enSemana.filter { millisToDate(it.startMillis) == d }
                item { SectionTitle(dayTitle(d)) }
                if (delDia.isEmpty()) item { Text("Libre", color = Kls.Gris, modifier = Modifier.padding(horizontal = 14.dp)) }
                items(delDia, key = { it.id }) { a ->
                    val servicio = b.serviceMap[a.serviceId]
                    val nombre = b.clients.firstOrNull { it.id == a.clientId }?.name ?: a.clientName.ifEmpty { "Sin nombre" }
                    KlsCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${millisToTime(a.startMillis)} · $nombre", Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                            Tag(a.status, when (a.status) {
                                Estado.CONFIRMADA, Estado.COMPLETADA -> TagKind.OK
                                Estado.CANCELADA, Estado.NO_ASISTIO -> TagKind.NO
                                else -> TagKind.ALERTA
                            })
                        }
                        Text("${servicio?.name ?: "Servicio"} · ${a.durationMin} min", color = Kls.Gris, fontSize = 13.sp)
                        if (a.notes.isNotBlank()) Text(a.notes, color = Kls.Gris, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                val tel = b.clients.firstOrNull { it.id == a.clientId }?.phone.orEmpty()
                                openWhatsApp(ctx, tel, "Hola ${firstName(nombre)} 💗 te recordamos tu cita en ${b.s.businessName} el ${dayTitle(millisToDate(a.startMillis))} a las ${millisToTime(a.startMillis)} para ${servicio?.name ?: "tu servicio"}. ¿Nos confirmas? ✨")
                                toast(ctx, "Recordatorio enviado por WhatsApp")
                            }) { Text("Recordar", color = Kls.Azul) }
                            if (a.status != Estado.COMPLETADA && servicio != null) TextButton(onClick = {
                                scope.launch {
                                    c.repo.guardar(Tablas.ventas, VisitEntity(clientId = a.clientId, serviceId = servicio.id,
                                        day = millisToDate(a.startMillis).toEpochDay(), price = servicio.price))
                                    c.repo.guardar(Tablas.citas, a.copy(status = Estado.COMPLETADA))
                                    toast(ctx, "Venta registrada. ¡Agenda su próxima cita antes de que se vaya! ✨")
                                }
                            }) { Text("Completar", color = Kls.OkTexto) }
                            TextButton(onClick = { editando = a }) { Text("Editar", color = Kls.Azul) }
                            TextButton(onClick = { borrar = a }) { Text("Borrar", color = Kls.NoTexto) }
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Cita") { nueva = true } }
    }

    if (nueva || editando != null) {
        val a = editando
        val nombres = listOf(SIN_REGISTRAR) + b.clients.map { it.name }
        val servicios = b.services.filter { it.active }.map { it.name }
        FormDialog(if (a == null) "Nueva cita" else "Editar cita", listOf(
            FieldSpec("cliente", "Clienta registrada", b.clients.firstOrNull { it.id == a?.clientId }?.name ?: SIN_REGISTRAR, FieldType.SELECT, nombres),
            FieldSpec("nombre", "Nombre (si no está registrada)", a?.clientName.orEmpty()),
            FieldSpec("servicio", "Servicio", b.serviceMap[a?.serviceId]?.name ?: servicios.firstOrNull().orEmpty(), FieldType.SELECT, servicios),
            FieldSpec("inicio", "Fecha y hora", millisToText(a?.startMillis ?: com.klsbeauty.app.Reloj.ms()), FieldType.DATETIME, required = true),
            FieldSpec("dur", "Duración (minutos, vacío = la del servicio)", a?.durationMin?.toString().orEmpty(), FieldType.INT),
            FieldSpec("estado", "Estado", a?.status ?: Estado.PENDIENTE, FieldType.SELECT, Estado.todos),
            FieldSpec("notas", "Notas (abono, diseño pedido…)", a?.notes.orEmpty(), FieldType.MULTILINE)
        ), { nueva = false; editando = null }) { v ->
            val cl = b.clients.firstOrNull { it.name == v["cliente"] }
            val sv = b.services.firstOrNull { it.name == v["servicio"] }
            val inicio = textToMillis(v["inicio"].orEmpty())
            if (inicio == null) { toast(ctx, "Fecha no válida"); return@FormDialog }
            val cita = (a ?: AppointmentEntity(startMillis = inicio)).copy(
                clientId = cl?.id, clientName = if (cl == null) v["nombre"].orEmpty().trim() else "",
                serviceId = sv?.id, startMillis = inicio,
                durationMin = v["dur"]?.toIntOrNull() ?: sv?.durationMin ?: 60,
                status = v["estado"] ?: Estado.PENDIENTE, notes = v["notas"].orEmpty()
            )
            // Un espacio ocupado no se sobrescribe: se avisa que no hay espacio.
            scope.launch {
                val otra = com.klsbeauty.app.ai.Agenda.ocupada(c, cita)
                if (otra != null) android.widget.Toast.makeText(ctx, com.klsbeauty.app.ai.Agenda.sinEspacio(c, cita, otra), android.widget.Toast.LENGTH_LONG).show()
                else guardar(a, cita)
            }
        }
    }
    borrar?.let { a -> BorrarDialog("esta cita", { borrar = null }) { m -> scope.launch { c.repo.borrar(Tablas.citas, a, m) } } }
}
