package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.google.gson.JsonParser
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.*
import com.klsbeauty.app.data.db.SolicitudEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

@Composable
fun GerenteScreen(c: AppContainer, nav: NavHostController) {
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PageHeader(if (cfg.modo == ModoIa.APAGADO) "Apagado" else "${cfg.modo.titulo} · ${cfg.gerente.titulo}", "Gerente IA")
        if (cfg.modo == ModoIa.APAGADO) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoBox(BoxKind.NOTA, "La IA está apagada", "Enciéndela como Asistente (solo responde cuando preguntas) o como Gerente automático (te pide reportes, compras y tareas varias veces al día).")
                Button(onClick = { nav.navigate("ajustes/ia") }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Configurar inteligencia artificial") }
            }
            return
        }
        if (!cfg.listo(cfg.gerente)) Box(Modifier.padding(horizontal = 16.dp)) {
            InfoBox(BoxKind.ALERTA, "Falta configurar ${cfg.gerente.titulo}", "Las reglas fijas siguen funcionando, pero el chat necesita que conectes el motor en Ajustes → Inteligencia artificial.")
        }
        TabRow(selectedTabIndex = tab, containerColor = Kls.Fondo, contentColor = Kls.Azul) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Pedidos") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Conversación") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Bitácora") })
        }
        when (tab) { 0 -> Solicitudes(c, cfg, nav); 1 -> Chat(c, cfg); else -> Bitacora(c) }
    }
}

@Composable
private fun Solicitudes(c: AppContainer, cfg: IaConfig, nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lista by rememberFlow(emptyList<SolicitudEntity>()) { c.repo.solicitudes.all() }
    var abierta by remember { mutableStateOf<SolicitudEntity?>(null) }
    var revisando by remember { mutableStateOf(false) }
    val cuota by produceState<Cuota?>(null, lista.size) { value = runCatching { calcularCuota(c) }.getOrNull() }
    var area by remember { mutableStateOf<String?>(null) }
    val visibles = lista.filter { area == null || it.area == area }
    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cuota?.let { q -> item {
            KlsCard {
                Text("CUOTA DEL MES", color = Kls.Gris, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text(if (q.faltaMeta <= 0) "Meta cumplida ✓" else "${q.serviciosMeta} servicios para la meta", style = MaterialTheme.typography.headlineSmall, color = Kls.Azul)
                LinearProgressIndicator(progress = { if (q.meta > 0) (q.ventas.toFloat() / q.meta).coerceIn(0f, 1f) else 0f }, color = Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                Text(q.frase(), color = Kls.Gris, fontSize = 13.sp)
            }
        } }
        item {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = area == null, onClick = { area = null }, label = { Text("Todo") }) }
                items(Area.entries.filter { it in cfg.areas }) { a -> FilterChip(selected = area == a.name, onClick = { area = a.name }, label = { Text(a.titulo) }) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !revisando, onClick = {
                revisando = true
                scope.launch {
                    val r = runCatching { rondaGerente(ctx, c, semanal = true) }
                    revisando = false
                    r.onSuccess { t -> toast(ctx, if (t == null) "No hay IA lista; solo funcionan las reglas" else "Plan semanal listo: mira Pedidos y Bitácora") }
                        .onFailure { toast(ctx, it.message ?: "No se pudo") }
                }
            }) { Text(if (revisando) "Pensando…" else "Plan de la semana", color = Kls.Azul) }
            OutlinedButton(enabled = !revisando, onClick = {
                revisando = true
                scope.launch {
                    val m = Reglas.momento() ?: Reglas.Momento.MEDIODIA
                    val n = Reglas.generar(c, m).size
                    revisando = false
                    toast(ctx, if (n == 0) "Nada nuevo por ahora ✨" else "$n pedidos nuevos")
                }
            }) { Text(if (revisando) "Revisando…" else "Revisar ahora", color = Kls.Azul) }
            }
        }
        if (lista.isEmpty()) item { EmptyState("Sin pedidos todavía. En modo Gerente llegan en la mañana, al mediodía y al cierre.") }
        items(visibles, key = { it.id }) { s ->
            val pendiente = s.estado == SolicitudEntity.PENDIENTE
            KlsCard(onClick = { abierta = s }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.titulo, Modifier.weight(1f), color = if (pendiente) Kls.Azul else Kls.Gris, style = MaterialTheme.typography.titleMedium)
                    Tag(when (s.estado) { SolicitudEntity.HECHA -> "Hecho"; SolicitudEntity.DESCARTADA -> "Descartado"; else -> tipoTexto(s.tipo) },
                        when (s.estado) { SolicitudEntity.HECHA -> TagKind.OK; SolicitudEntity.DESCARTADA -> TagKind.NEUTRA; else -> TagKind.ALERTA })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Area.entries.firstOrNull { it.name == s.area }?.let { Tag(it.titulo, TagKind.NUEVA) }
                    if (s.prioridad == 1 && pendiente) Tag("Urgente", TagKind.NO)
                }
                if (s.detalle.isNotBlank()) Text(s.detalle, color = Kls.Gris, fontSize = 13.sp, maxLines = 3)
                Row {
                    Text(millisToText(s.creada) + if (s.origen == "IA") " · pedido por la IA" else "", color = Kls.Gris, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    s.vence?.takeIf { pendiente && it < System.currentTimeMillis() }?.let { Text("Vencido", color = Kls.NoTexto, fontSize = 11.sp) }
                }
                if (s.respuesta.isNotBlank()) Text("↳ ${s.respuesta}", color = Kls.Texto, fontSize = 12.sp)
            }
        }
    }
    abierta?.let { s -> ResponderDialog(c, cfg, s, nav) { abierta = null } }
}

private fun tipoTexto(t: String) = when (t) { SolicitudEntity.COMPRA -> "Comprar"; SolicitudEntity.REPORTE -> "Reportar"; SolicitudEntity.CONTACTO -> "Escribir"
    SolicitudEntity.PREGUNTA -> "Responder"; SolicitudEntity.PROMO -> "Aprobar"; else -> "Tarea" }

@Composable
private fun ResponderDialog(c: AppContainer, cfg: IaConfig, s: SolicitudEntity, nav: NavHostController, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendiente = s.estado == SolicitudEntity.PENDIENTE
    var nota by remember { mutableStateOf("") }
    var servicios by remember { mutableStateOf("") }
    var caja by remember { mutableStateOf("") }
    val items = remember(s) { itemsCompra(s) }
    val cantidades = remember(s) { mutableStateMapOf<Long, String>().apply { items.forEach { put(it.get("productId").asLong, Fmt.num(it.get("cantidad").asDouble, 1)) } } }
    fun cerrar(estado: String, respuesta: String) = scope.launch {
        c.repo.solicitudes.upsert(s.copy(estado = estado, respuesta = respuesta)); onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(s.titulo, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.detalle.isNotBlank()) Text(s.detalle, color = Kls.Texto, fontSize = 14.sp)
                if (!pendiente) { Text("Respuesta: ${s.respuesta.ifBlank { "—" }}", color = Kls.Gris); return@Column }
                when (s.tipo) {
                    SolicitudEntity.COMPRA -> {
                        Text("¿Cuánto compraste de cada uno? Se suma al inventario y queda en el Historial.", color = Kls.Gris, fontSize = 12.sp)
                        items.forEach { it0 ->
                            val id = it0.get("productId").asLong
                            OutlinedTextField(cantidades[id].orEmpty(), { v -> cantidades[id] = v }, label = { Text("${it0.get("nombre").asString} (${it0.get("unidad").asString})") },
                                singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    SolicitudEntity.REPORTE -> {
                        OutlinedTextField(servicios, { servicios = it.filter(Char::isDigit) }, label = { Text("¿Cuántos servicios hiciste hoy?") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(caja, { caja = it.filter(Char::isDigit) }, label = { Text("¿Cuánto dinero entró hoy (con propinas)?") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    }
                    SolicitudEntity.PREGUNTA -> Text("Tu respuesta queda en la bitácora del gerente.", color = Kls.Gris, fontSize = 12.sp)
                    SolicitudEntity.PROMO -> Text("Si la apruebas, se abre el Estudio de marca con el anuncio listo. La medirá la próxima semana.", color = Kls.Gris, fontSize = 12.sp)
                    SolicitudEntity.CONTACTO -> {
                        val id = runCatching { JsonParser.parseString(s.datos).asJsonObject.get("clientId").asLong }.getOrNull()
                        if (id != null) OutlinedButton(onClick = { onDismiss(); nav.navigate("clienta/$id") }) { Text("Abrir su ficha (WhatsApp)", color = Kls.Azul) }
                    }
                }
                OutlinedTextField(nota, { nota = it }, label = { Text(if (s.tipo == SolicitudEntity.PREGUNTA) "Tu respuesta" else "Nota (opcional)") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (pendiente) TextButton(onClick = {
                scope.launch {
                    when (s.tipo) {
                        SolicitudEntity.COMPRA -> {
                            val partes = mutableListOf<String>()
                            items.forEach { it0 ->
                                val id = it0.get("productId").asLong
                                val q = Fmt.parseDouble(cantidades[id].orEmpty())
                                val p = c.repo.products.get(id)
                                if (p != null && q > 0) { c.repo.ajustarStock(p, q); partes += "${p.name} +${Fmt.num(q, 1)}" }
                            }
                            cerrar(SolicitudEntity.HECHA, (if (partes.isEmpty()) "Sin compras" else "Comprado: " + partes.joinToString(", ")) + nota.let { if (it.isBlank()) "" else " · $it" })
                        }
                        SolicitudEntity.REPORTE -> {
                            if (servicios.isBlank() || caja.isBlank()) { toast(ctx, "Completa los dos datos"); return@launch }
                            val r = revisarReporte(c, servicios.toInt(), caja.toLong())
                            toast(ctx, r)
                            cerrar(SolicitudEntity.HECHA, "$servicios servicios · ${Fmt.money(caja.toLong())} · $r" + nota.let { if (it.isBlank()) "" else " · $it" })
                        }
                        SolicitudEntity.PREGUNTA -> {
                            if (nota.isBlank()) { toast(ctx, "Escribe tu respuesta"); return@launch }
                            c.repo.notas.upsert(com.klsbeauty.app.data.db.NotaGerente(tipo = "RESPUESTA", area = s.area, texto = "P: ${s.titulo} · R: $nota", solicitudId = s.id))
                            cerrar(SolicitudEntity.HECHA, nota)
                        }
                        SolicitudEntity.PROMO -> {
                            c.repo.notas.upsert(com.klsbeauty.app.data.db.NotaGerente(tipo = "PLAN", area = "MARKETING", texto = "Promoción aprobada: ${s.titulo.removePrefix("Aprueba: ")}. Medir en 7 días.", solicitudId = s.id))
                            c.repo.solicitudes.upsert(s.copy(estado = SolicitudEntity.HECHA, respuesta = "Aprobada" + nota.let { if (it.isBlank()) "" else " · $it" }))
                            onDismiss(); nav.navigate("estudio?promo=${s.id}")
                        }
                        else -> cerrar(SolicitudEntity.HECHA, nota.ifBlank { "Hecho" })
                    }
                }
            }) { Text(when (s.tipo) { SolicitudEntity.REPORTE -> "Enviar reporte"; SolicitudEntity.PREGUNTA -> "Responder"; SolicitudEntity.PROMO -> "Aprobar y crear anuncio"; else -> "Hecho" }, color = Kls.Azul) }
            else TextButton(onClick = onDismiss) { Text("Cerrar", color = Kls.Azul) }
        },
        dismissButton = {
            if (pendiente) TextButton(onClick = {
                if (s.tipo == SolicitudEntity.PROMO) scope.launch {
                    c.repo.notas.upsert(com.klsbeauty.app.data.db.NotaGerente(tipo = "DECISION", area = "MARKETING", texto = "La dueña rechazó: ${s.titulo.removePrefix("Aprueba: ")}" + nota.let { if (it.isBlank()) "" else " ($it)" }, solicitudId = s.id))
                }
                cerrar(SolicitudEntity.DESCARTADA, nota.ifBlank { if (s.tipo == SolicitudEntity.PROMO) "Rechazada" else "No aplica" })
            }) { Text(if (s.tipo == SolicitudEntity.PROMO) "Rechazar" else "No aplica", color = Kls.Gris) }
        }
    )
}


@Composable
private fun Chat(c: AppContainer, cfg: IaConfig) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val historial = remember { mutableStateListOf<Msg>() }
    var texto by remember { mutableStateOf("") }
    var pensando by remember { mutableStateOf(false) }
    val estado = rememberLazyListState()
    val visibles = historial.filter { (it.rol == "user" || it.rol == "assistant") && it.texto.isNotBlank() }
    LaunchedEffect(visibles.size, pensando) { if (visibles.isNotEmpty()) estado.animateScrollToItem(visibles.size - 1 + if (pensando) 1 else 0) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), state = estado, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (visibles.isEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pregúntale al gerente:", color = Kls.Gris, fontSize = 13.sp)
                    listOf("¿Cómo vamos este mes frente a la meta?", "¿Qué tengo que comprar esta semana?", "¿A quién debería escribirle hoy?", "¿Qué servicio me conviene promocionar?").forEach { s ->
                        AssistChip(onClick = { texto = s }, label = { Text(s) })
                    }
                }
            }
            items(visibles) { m ->
                val mia = m.rol == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mia) Arrangement.End else Arrangement.Start) {
                    Text(m.texto, color = if (mia) Kls.Blanco else Kls.Texto, fontSize = 14.sp,
                        modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (mia) Kls.Azul else Kls.Arena).padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
            if (pensando) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Kls.Oro); Spacer(Modifier.width(8.dp)); Text("Revisando los números…", color = Kls.Gris, fontSize = 13.sp) } }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(texto, { texto = it }, placeholder = { Text("Escribe al gerente") }, colors = klsFieldColors(),
                shape = RoundedCornerShape(20.dp), modifier = Modifier.weight(1f), maxLines = 4)
            IconButton(enabled = texto.isNotBlank() && !pensando, onClick = {
                val pregunta = texto.trim(); texto = ""
                historial += Msg("user", pregunta)
                pensando = true
                scope.launch {
                    runCatching {
                        val (_, msgs) = atenderMensaje(ctx, c, historial.toList())
                        historial.clear(); historial.addAll(msgs)
                    }.onFailure { historial += Msg("assistant", "⚠️ ${it.message}") }
                    pensando = false
                }
            }) { Icon(Icons.AutoMirrored.Filled.Send, "Enviar", tint = Kls.Azul) }
        }
    }
}


@Composable
private fun Bitacora(c: AppContainer) {
    val notas by rememberFlow(emptyList<com.klsbeauty.app.data.db.NotaGerente>()) { c.repo.notas.all() }
    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("La memoria del gerente: lo que decidió, planeó, aprendió y lo que le respondiste. Así no repite ni olvida.", color = Kls.Gris, fontSize = 13.sp) }
        if (notas.isEmpty()) item { EmptyState("Todavía no hay notas") }
        items(notas, key = { it.id }) { n ->
            KlsCard {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tag(when (n.tipo) { "PLAN" -> "Plan"; "DECISION" -> "Decisión"; "RESULTADO" -> "Resultado"; "RESPUESTA" -> "Respuesta"; else -> "Aprendizaje" },
                        when (n.tipo) { "RESULTADO" -> TagKind.OK; "PLAN" -> TagKind.NUEVA; else -> TagKind.NEUTRA })
                    Area.entries.firstOrNull { it.name == n.area && it != Area.GENERAL }?.let { Tag(it.titulo) }
                }
                Text(n.texto, fontSize = 14.sp, color = Kls.Texto)
                Text(millisToText(n.at), color = Kls.Gris, fontSize = 11.sp)
            }
        }
    }
}
