package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonParser
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.EstadoMembresia
import com.klsbeauty.app.data.Membresias
import com.klsbeauty.app.data.Motivo
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.*
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val YO_DUENA = "Yo (dueña)"

/** Lo que la pantalla necesita de las membresías, siempre al día. */
private data class DatosMembresia(val planes: List<PlanEntity>, val items: List<PlanItemEntity>, val membresias: List<MembresiaEntity>, val pagos: List<MembresiaPagoEntity>)

/** Plan sugerido por el gerente, listo para que la dueña lo revise y lo guarde. */
private data class Propuesta(val nombre: String, val precio: Long, val dias: Int, val beneficio: String, val incluidos: Map<Long, Int>, val solicitudId: Long)

@Composable
fun MembresiasScreen(c: AppContainer, propuestaId: Long? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val planes by rememberFlow(emptyList<PlanEntity>()) { c.repo.planes.all() }
    val items by rememberFlow(emptyList<PlanItemEntity>()) { c.repo.planes.items() }
    val membresias by rememberFlow(emptyList<MembresiaEntity>()) { c.repo.membresias.all() }
    val pagos by rememberFlow(emptyList<MembresiaPagoEntity>()) { c.repo.membresias.pagos() }
    val hoy = com.klsbeauty.app.Reloj.hoy().toEpochDay()
    val porPlan = planes.associateBy { it.id }
    val estados = remember(membresias, planes, items, b.visits) { membresias.map { Membresias.estado(it, porPlan, items, b.visits.filter { v -> v.membresiaId != null }, hoy) } }
    var tab by remember { mutableIntStateOf(0) }
    var planAbierto by remember { mutableStateOf<PlanEntity?>(null) }
    var planNuevo by remember { mutableStateOf(false) }
    var propuesta by remember { mutableStateOf<Propuesta?>(null) }
    var inscribir by remember { mutableStateOf(false) }
    var usar by remember { mutableStateOf<EstadoMembresia?>(null) }
    var renovar by remember { mutableStateOf<EstadoMembresia?>(null) }
    var cancelar by remember { mutableStateOf<EstadoMembresia?>(null) }

    // Plan propuesto por el gerente desde el chat: se abre con los campos llenos para revisarlo
    LaunchedEffect(propuestaId, b.services.size) {
        val id = propuestaId ?: return@LaunchedEffect
        if (b.services.isEmpty()) return@LaunchedEffect
        val sol = c.repo.solicitudes.get(id) ?: return@LaunchedEffect
        val j = runCatching { JsonParser.parseString(sol.datos).asJsonObject }.getOrNull() ?: return@LaunchedEffect
        val inc = j.getAsJsonArray("incluye")?.mapNotNull { e -> e.asJsonObject.let { o -> o.get("serviceId")?.asLong?.let { it to (o.get("cantidad")?.asInt ?: 1) } } }?.toMap().orEmpty()
        propuesta = Propuesta(j.get("nombre")?.asString.orEmpty(), j.get("precio")?.asLong ?: 0L, j.get("dias")?.asInt ?: 30, j.get("beneficio")?.asString.orEmpty(), inc, id)
        tab = 1
    }

    val activas = estados.filter { it.activa }
    val mesIni = com.klsbeauty.app.Reloj.hoy().withDayOfMonth(1).toEpochDay()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Ingreso fijo cada mes", "Membresías") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Inscritas", activas.count { !it.vencida }.toString(), Modifier.weight(1f), sub = "activas")
                    StatCard("Ingreso fijo", Fmt.money(Membresias.ingresoMensual(estados)), Modifier.weight(1.3f), sub = "al mes")
                    StatCard("Cobrado", Fmt.money(pagos.filter { it.day >= mesIni }.sumOf { it.monto }), Modifier.weight(1.2f), sub = "este mes")
                }
            }
            item {
                val usadas = activas.sumOf { it.totalUsadas }; val incl = activas.sumOf { it.totalIncluidas }
                val porVencer = activas.count { !it.vencida && it.diasParaVencer in 0..7 }; val vencidas = activas.count { it.vencida }
                Text("Sesiones usadas en el periodo: $usadas de $incl · por renovar esta semana: $porVencer" + if (vencidas > 0) " · vencidas: $vencidas" else "",
                    color = Kls.Gris, fontSize = 12.sp)
            }
            item {
                TabRow(selectedTabIndex = tab, containerColor = Kls.Fondo, contentColor = Kls.Azul) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Clientas inscritas") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Planes (${planes.size})") })
                }
            }
            if (tab == 0) {
                if (planes.isEmpty()) item { InfoBox(BoxKind.IDEA, "Primero crea un plan", "Un plan es un pago fijo por periodo que incluye servicios (por ejemplo 2 manicures semipermanentes al mes con diseño incluido). Puedes armarlo tú en «Planes» o escribirle al gerente «Quiero crear una membresía» y él te va preguntando.") }
                else if (estados.isEmpty()) item { EmptyState("Aún no hay clientas inscritas") }
                items(estados.sortedWith(compareBy<EstadoMembresia>({ !it.activa }, { it.m.vence })), key = { it.m.id }) { e ->
                    TarjetaMembresia(e, b.clients.firstOrNull { it.id == e.m.clientId }, b.serviceMap,
                        onUsar = { usar = e }, onRenovar = { renovar = e }, onCancelar = { cancelar = e })
                }
            } else {
                if (planes.isEmpty()) item { EmptyState("Sin planes todavía") }
                items(planes, key = { it.id }) { p ->
                    val its = items.filter { it.planId == p.id }
                    val mg = Membresias.margen(p, its, b.serviceMap, b.s)
                    KlsCard(onClick = { planAbierto = p }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.nombre, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (p.activo) Kls.Azul else Kls.Gris)
                            if (!p.activo) Tag("No se vende", TagKind.NEUTRA)
                        }
                        Text("${Fmt.money(p.precio)} ${if (p.vigenciaDias == 30) "al mes" else "cada ${p.vigenciaDias} días"} · ${estados.count { it.m.planId == p.id && it.activa && !it.vencida }} inscritas",
                            color = Kls.Texto, fontSize = 14.sp)
                        Text(its.joinToString(" · ") { "${it.cantidad} × ${b.serviceMap[it.serviceId]?.name ?: "?"}" }.ifBlank { "Sin servicios" }, color = Kls.Gris, fontSize = 13.sp)
                        if (p.beneficio.isNotBlank()) Text(p.beneficio, color = Kls.Oro, fontSize = 13.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Tag(when (mg.nivel) { 0 -> "Margen sano"; 1 -> "Margen justo"; else -> "Pierde plata" }, when (mg.nivel) { 0 -> TagKind.OK; 1 -> TagKind.ALERTA; else -> TagKind.NO })
                            if (mg.valorLista > p.precio) Text("La clienta ahorra ${Fmt.money(mg.valorLista - p.precio)}", color = Kls.Gris, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            if (tab == 0 && planes.any { it.activo }) AddFab("Inscribir clienta") { inscribir = true }
            if (tab == 1) AddFab("Nuevo plan") { planNuevo = true }
        }
    }

    if (planNuevo || planAbierto != null || propuesta != null) {
        val p = planAbierto
        PlanDialog(c, b, p, if (p != null) items.filter { it.planId == p.id }.associate { it.serviceId to it.cantidad } else propuesta?.incluidos.orEmpty(), propuesta,
            onDismiss = { planNuevo = false; planAbierto = null; propuesta = null })
    }

    if (inscribir) {
        val vendibles = planes.filter { it.activo }
        FormDialog("Inscribir clienta", listOf(
            FieldSpec("cliente", "Clienta", b.clients.firstOrNull()?.name.orEmpty(), FieldType.SELECT, b.clients.map { it.name }),
            FieldSpec("plan", "Plan", vendibles.firstOrNull()?.nombre.orEmpty(), FieldType.SELECT, vendibles.map { it.nombre }),
            FieldSpec("desde", "Empieza", Fmt.day(hoy), FieldType.DATE),
            FieldSpec("monto", "Cobrado hoy (vacío = precio del plan)", "", FieldType.MONEY),
            FieldSpec("nota", "Nota (forma de pago, acuerdos)", "", FieldType.TEXT)
        ), { inscribir = false }, saveText = "Inscribir") { f ->
            val cl = b.clients.firstOrNull { it.name == f["cliente"] } ?: run { toast(ctx, "Elige la clienta (si es nueva, créala en Clientas)"); return@FormDialog }
            val pl = vendibles.firstOrNull { it.nombre == f["plan"] } ?: run { toast(ctx, "Elige un plan"); return@FormDialog }
            val desde = Fmt.parseDay(f["desde"].orEmpty()) ?: run { toast(ctx, "Fecha no válida"); return@FormDialog }
            if (estados.any { it.m.clientId == cl.id && it.m.planId == pl.id && it.activa }) { toast(ctx, "${firstName(cl.name)} ya está en ${pl.nombre}: usa Renovar"); return@FormDialog }
            val monto = f["monto"]?.takeIf { it.isNotBlank() }?.let { Fmt.parseLong(it) } ?: pl.precio
            scope.launch { Membresias.inscribir(c.repo, cl.id, pl, desde, monto, f["nota"].orEmpty()); toast(ctx, "${firstName(cl.name)} quedó inscrita ✓") }
        }
    }

    usar?.let { e ->
        val disponibles = e.items.filter { e.quedan(it.serviceId) > 0 }.mapNotNull { b.serviceMap[it.serviceId] }
        val cl = b.clients.firstOrNull { it.id == e.m.clientId }
        FormDialog("Registrar uso · ${cl?.name?.let(::firstName) ?: ""}", listOf(
            FieldSpec("servicio", "Servicio", disponibles.firstOrNull()?.name.orEmpty(), FieldType.SELECT, disponibles.map { "${it.name}" }),
            FieldSpec("fecha", "Fecha", Fmt.day(hoy), FieldType.DATE),
            FieldSpec("propina", "Propina", "0", FieldType.MONEY),
            FieldSpec("staff", "Atendió", YO_DUENA, FieldType.SELECT, listOf(YO_DUENA) + b.staff.filter { it.active }.map { it.name }),
            FieldSpec("notas", "Notas (diseño, extras)", "", FieldType.MULTILINE)
        ), { usar = null }, saveText = "Registrar") { f ->
            val sv = disponibles.firstOrNull { it.name == f["servicio"] } ?: run { toast(ctx, "No le quedan sesiones de ese servicio en este periodo"); return@FormDialog }
            val dia = Fmt.parseDay(f["fecha"].orEmpty()) ?: run { toast(ctx, "Fecha no válida"); return@FormDialog }
            if (dia !in e.m.periodoInicio..e.m.vence) { toast(ctx, "Esa fecha está fuera del periodo pagado (${Fmt.day(e.m.periodoInicio)} a ${Fmt.day(e.m.vence)}). Renueva primero."); return@FormDialog }
            val pl = e.plan ?: return@FormDialog
            scope.launch {
                c.repo.guardar(Tablas.ventas, VisitEntity(clientId = e.m.clientId, serviceId = sv.id, day = dia,
                    price = Membresias.valorSesion(pl, e.items, b.serviceMap, sv.id), tip = Fmt.parseLong(f["propina"].orEmpty()),
                    staffId = b.staff.firstOrNull { it.name == f["staff"] }?.id, notes = f["notas"].orEmpty(), membresiaId = e.m.id))
                toast(ctx, "Uso registrado: le quedan ${e.quedan(sv.id) - 1} de ${sv.name}")
            }
        }
    }

    renovar?.let { e ->
        val pl = e.plan
        if (pl == null) renovar = null else FormDialog("Renovar ${pl.nombre}", listOf(
            FieldSpec("monto", "Cobrado", pl.precio.toString(), FieldType.MONEY,
                help = if (e.vencida) "Venció el ${Fmt.day(e.m.vence)}: el nuevo periodo empieza hoy." else "El nuevo periodo empieza el ${Fmt.day(e.m.vence + 1)}.")
        ), { renovar = null }, saveText = "Renovar") { f ->
            scope.launch { Membresias.renovar(c.repo, e.m, pl, Fmt.parseLong(f["monto"].orEmpty()).takeIf { it > 0 } ?: pl.precio); toast(ctx, "Renovada ✓") }
        }
    }

    cancelar?.let { e ->
        MotivoDialog("¿Cancelar la membresía?", "Cancelar membresía", { cancelar = null }) { mo ->
            scope.launch { c.repo.guardar(Tablas.membresias, e.m.copy(estado = MembresiaEntity.CANCELADA), mo); cancelar = null }
        }
    }
}

@Composable
private fun TarjetaMembresia(e: EstadoMembresia, cl: ClientEntity?, servicios: Map<Long, ServiceEntity>, onUsar: () -> Unit, onRenovar: () -> Unit, onCancelar: () -> Unit) {
    val ctx = LocalContext.current
    KlsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(cl?.name ?: "Clienta", style = MaterialTheme.typography.titleMedium, color = if (e.activa) Kls.Azul else Kls.Gris)
                Text(e.plan?.nombre ?: "Plan borrado", color = Kls.Gris, fontSize = 13.sp)
            }
            when {
                !e.activa -> Tag("Cancelada", TagKind.NEUTRA)
                e.vencida -> Tag("Venció ${Fmt.day(e.m.vence)}", TagKind.NO)
                e.diasParaVencer <= 3 -> Tag(if (e.diasParaVencer == 0) "Vence hoy" else "Vence en ${e.diasParaVencer} d", TagKind.ALERTA)
                else -> Tag("Hasta ${Fmt.day(e.m.vence)}", TagKind.OK)
            }
        }
        if (e.activa) {
            LinearProgressIndicator(progress = { if (e.totalIncluidas > 0) e.totalUsadas.toFloat() / e.totalIncluidas else 0f }, color = Kls.Oro, trackColor = Kls.Arena,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            e.items.forEach { it ->
                Text("${servicios[it.serviceId]?.name ?: "?"}: usó ${minOf(e.usos[it.serviceId] ?: 0, it.cantidad)} de ${it.cantidad}", color = Kls.Texto, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!e.vencida && e.totalQuedan > 0) TextButton(onClick = onUsar) { Text("Registrar uso", color = Kls.Azul) }
                TextButton(onClick = onRenovar) { Text("Renovar", color = Kls.Azul) }
                if (cl?.phone?.isNotBlank() == true) TextButton(onClick = {
                    val txt = if (e.vencida || e.diasParaVencer <= 3) "Hola ${firstName(cl.name)}, tu membresía ${e.plan?.nombre ?: ""} vence el ${Fmt.day(e.m.vence)}. ¿Te la renuevo para que no pierdas tu prioridad en la agenda?"
                        else "Hola ${firstName(cl.name)}, te quedan ${e.totalQuedan} servicios de tu membresía hasta el ${Fmt.day(e.m.vence)}. ¿Te aparto un espacio esta semana?"
                    openWhatsApp(ctx, cl.phone, txt)
                }) { Text("Escribirle", color = Kls.Oro) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancelar) { Text("Cancelar", color = Kls.Gris) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanDialog(c: AppContainer, b: Biz, plan: PlanEntity?, incluidosIni: Map<Long, Int>, propuesta: Propuesta?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var nombre by remember { mutableStateOf(plan?.nombre ?: propuesta?.nombre.orEmpty()) }
    var precio by remember { mutableStateOf((plan?.precio ?: propuesta?.precio)?.takeIf { it > 0 }?.toString().orEmpty()) }
    var dias by remember { mutableStateOf((plan?.vigenciaDias ?: propuesta?.dias ?: 30).toString()) }
    var beneficio by remember { mutableStateOf(plan?.beneficio ?: propuesta?.beneficio.orEmpty()) }
    var activo by remember { mutableStateOf(plan?.activo ?: true) }
    var motivo by remember { mutableStateOf("") }
    val incluidos = remember { mutableStateMapOf<Long, Int>().apply { putAll(incluidosIni) } }
    val activos = b.services.filter { it.active || it.id in incluidos }
    val borrador = PlanEntity(id = plan?.id ?: 0L, nombre = nombre.trim(), precio = Fmt.parseLong(precio), vigenciaDias = dias.toIntOrNull()?.coerceIn(7, 365) ?: 30,
        beneficio = beneficio.trim(), activo = activo, creado = plan?.creado ?: com.klsbeauty.app.Reloj.ms())
    val mg = Membresias.margen(borrador, incluidos.filter { it.value > 0 }.map { (k, v) -> PlanItemEntity(planId = 0, serviceId = k, cantidad = v) }, b.serviceMap, b.s)
    val cambiaPrecio = plan != null && plan.precio != borrador.precio

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(if (plan == null) (if (propuesta != null) "Plan sugerido por el gerente" else "Nuevo plan") else "Editar plan", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (propuesta != null) Text("Revisa cada campo: lo que guardes es lo que se le vende a las clientas.", color = Kls.Gris, fontSize = 12.sp)
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre del plan *") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(precio, { precio = it.filter(Char::isDigit) }, label = { Text("Precio *") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.weight(1.4f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    OutlinedTextField(dias, { dias = it.filter(Char::isDigit) }, label = { Text("Días") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.weight(1f),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                }
                OutlinedTextField(beneficio, { beneficio = it }, label = { Text("Beneficio (diseño incluido, prioridad en agenda…)") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                Text("Servicios incluidos por periodo", color = Kls.Azul, fontWeight = FontWeight.SemiBold)
                incluidos.filter { it.value > 0 }.keys.sorted().forEach { id ->
                    val sv = b.serviceMap[id] ?: return@forEach
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sv.name, fontSize = 14.sp, color = Kls.Texto)
                            Text("${Fmt.money(sv.price)} c/u", fontSize = 11.sp, color = Kls.Gris)
                        }
                        IconButton(onClick = { incluidos[id] = (incluidos[id] ?: 1) - 1 }) { Icon(Icons.Filled.Remove, "Menos", tint = Kls.Azul) }
                        Text("${incluidos[id]}", fontWeight = FontWeight.Bold, color = Kls.Azul)
                        IconButton(onClick = { incluidos[id] = (incluidos[id] ?: 0) + 1 }) { Icon(Icons.Filled.Add, "Más", tint = Kls.Azul) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activos.filter { (incluidos[it.id] ?: 0) <= 0 }.forEach { sv ->
                        AssistChip(onClick = { incluidos[sv.id] = 1 }, label = { Text("+ ${sv.name}", fontSize = 12.sp) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Se vende", Modifier.weight(1f)); Switch(activo, { activo = it }, colors = SwitchDefaults.colors(checkedTrackColor = Kls.Azul))
                }
                InfoBox(when (mg.nivel) { 0 -> BoxKind.IDEA; 1 -> BoxKind.NOTA; else -> BoxKind.ALERTA }, "Revisión del plan",
                    mg.texto + if (mg.valorLista > 0) "\nPor separado costaría ${Fmt.money(mg.valorLista)}; materiales ${Fmt.money(mg.materiales)}." else "")
                if (cambiaPrecio) OutlinedTextField(motivo, { motivo = it }, label = { Text("Motivo del cambio de precio *") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    borrador.nombre.isBlank() -> toast(ctx, "Ponle nombre al plan")
                    borrador.precio <= 0 -> toast(ctx, "Falta el precio")
                    incluidos.none { it.value > 0 } -> toast(ctx, "Agrega al menos un servicio")
                    mg.nivel == 2 && borrador.activo -> toast(ctx, "Con ese precio pierdes plata. Sube el precio o quita servicios (o guárdalo sin vender).")
                    cambiaPrecio && motivo.isBlank() -> toast(ctx, "Escribe por qué cambia el precio")
                    else -> scope.launch {
                        Membresias.guardarPlan(c.repo, borrador, incluidos.toMap(), Motivo(motivo))
                        propuesta?.let { pr -> c.repo.solicitudes.get(pr.solicitudId)?.let { s -> c.repo.solicitudes.upsert(s.copy(estado = SolicitudEntity.HECHA, respuesta = "Plan guardado: ${borrador.nombre}")) } }
                        toast(ctx, "Plan guardado ✓"); onDismiss()
                    }
                }
            }) { Text("Guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar", color = Kls.Gris) } }
    )
}
