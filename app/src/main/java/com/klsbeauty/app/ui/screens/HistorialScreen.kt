package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Accion
import com.klsbeauty.app.data.VENTANA_DESHACER_MS
import com.klsbeauty.app.data.db.ChangeEntity
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale("es", "CO")

@Composable
fun HistorialScreen(c: AppContainer, nav: NavHostController) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PageHeader("Todo queda registrado", "Historial de cambios")
        TabRow(selectedTabIndex = tab, containerColor = Kls.Fondo, contentColor = Kls.Azul) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Cambios") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Volver atrás") })
        }
        if (tab == 0) CambiosTab(c) else VolverAtrasScreen(c)
    }
}

@Composable
private fun CambiosTab(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cambios by rememberFlow(emptyList<ChangeEntity>()) { c.repo.changes.recent(300) }
    var filtro by remember { mutableStateOf("Todo") }
    var porDeshacer by remember { mutableStateOf<ChangeEntity?>(null) }
    var posteriores by remember { mutableIntStateOf(0) }
    var lote by remember { mutableStateOf<List<ChangeEntity>?>(null) }
    val lista = cambios.filter { filtro == "Todo" || !it.factura.isNullOrBlank() }
    val hoy = com.klsbeauty.app.Reloj.hoy()
    val ahora = com.klsbeauty.app.Reloj.ms()

    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Todo cambio en los datos del negocio queda aquí: qué cambió, cuándo, la nota y la foto de la factura.", color = Kls.Gris, fontSize = 13.sp) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Todo", "Con factura").forEach { f ->
                    FilterChip(selected = filtro == f, onClick = { filtro = f }, label = { Text(f) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo))
                }
            }
        }
        if (cambios.isEmpty()) item { EmptyState("Todavía no hay cambios registrados. Desde la versión 1.3 cada cambio que hagas aparecerá aquí.") }
        else if (lista.isEmpty()) item { EmptyState("No hay cambios con ese filtro.") }
        lista.groupBy { millisToDate(it.at) }.forEach { (dia, delDia) ->
            item { SectionTitle(when (dia) { hoy -> "Hoy"; hoy.minusDays(1) -> "Ayer"; else -> dia.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)).replaceFirstChar { it.uppercase() } }) }
            items(delDia, key = { it.id }) { ch ->
                val hora = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ch.at), java.time.ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("h:mm a", ES))
                KlsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ch.titulo, Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Tag(if (ch.deshechoPor != null) "Deshecho" else Accion.etiqueta(ch.accion),
                            when { ch.deshechoPor != null -> TagKind.NEUTRA; ch.accion == Accion.BORRAR -> TagKind.NO; ch.accion == Accion.CREAR -> TagKind.OK; else -> TagKind.NUEVA })
                    }
                    Text(hora, color = Kls.Gris, fontSize = 12.sp)
                    if (ch.detalle.isNotBlank()) Text(ch.detalle, fontSize = 13.sp)
                    if (ch.nota.isNotBlank()) Text("Nota: ${ch.nota}", color = Kls.Gris, fontSize = 12.sp)
                    if (!ch.factura.isNullOrBlank()) Tag("Factura", TagKind.ALERTA)
                    if (c.repo.sePuedeDeshacer(ch, ahora)) Row {
                        TextButton(onClick = { scope.launch { posteriores = c.repo.posterioresDe(ch).size; porDeshacer = ch } }) { Text("Deshacer", color = Kls.Azul) }
                        scope.let {
                            val grupo = cambios.filter { it.lote == ch.lote && it.deshechoPor == null }
                            if (grupo.size > 1) TextButton(onClick = { lote = grupo }) { Text("Deshacer el grupo (${grupo.size})", color = Kls.Oro) }
                        }
                    }
                }
            }
        }
    }
    porDeshacer?.let { ch ->
        val efecto = when (ch.accion) {
            Accion.CREAR -> "Como era nuevo, se va a borrar."
            Accion.BORRAR -> "Como se había borrado, se va a recuperar."
            else -> ""
        }
        AlertDialog(onDismissRequest = { porDeshacer = null }, containerColor = Kls.Tarjeta,
            title = { Text("Deshacer") },
            text = {
                Text("${ch.titulo} vuelve a como estaba antes de este cambio (${millisToText(ch.at)}). $efecto" +
                    if (posteriores > 0) "\nOjo: este registro tuvo $posteriores ${if (posteriores == 1) "cambio posterior" else "cambios posteriores"}." else "")
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { c.repo.deshacer(ch); toast(ctx, "Cambio deshecho ✓ También quedó en el historial.") }
                    porDeshacer = null
                }) { Text("Deshacer", color = Kls.Azul) }
            },
            dismissButton = { TextButton(onClick = { porDeshacer = null }) { Text("Otro momento", color = Kls.Gris) } })
    }
    lote?.let { grupo ->
        AlertDialog(onDismissRequest = { lote = null }, containerColor = Kls.Tarjeta,
            title = { Text("Deshacer el grupo (${grupo.size})") },
            text = { Text("Se deshacen juntos los ${grupo.size} cambios que se hicieron a la vez (por ejemplo, una cita completada y su venta, o una clienta borrada con sus ventas y fotos).") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { val n = c.repo.deshacerLote(grupo.first().lote); toast(ctx, "Se deshicieron $n cambios ✓") }
                    lote = null
                }) { Text("Deshacer", color = Kls.Azul) }
            },
            dismissButton = { TextButton(onClick = { lote = null }) { Text("Otro momento", color = Kls.Gris) } })
    }
}

@Composable
fun VolverAtrasScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hoy = com.klsbeauty.app.Reloj.hoy()
    val puntos = (0..6).map { hoy.minusDays(it.toLong()) }
    var elegido by remember { mutableStateOf<LocalDate?>(null) }
    var preview by remember { mutableStateOf<Map<String, Int>?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    fun etiqueta(d: LocalDate) = if (d == hoy) "inicio del hoy" else "inicio del " + d.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Deja todo el negocio como estaba en un momento de los últimos 7 días: inventario, agenda, clientas, ventas, gastos y ajustes.", color = Kls.Gris, fontSize = 13.sp)
        InfoBox(BoxKind.NOTA, "Seguridad", "Antes de volver se hace un backup de seguridad automático. La vuelta queda en el historial como un solo grupo: si te equivocas, la deshaces completa desde Cambios.")
        Text("Para un solo error es mejor deshacer ese cambio en la pestaña Cambios: no toca lo demás.", color = Kls.Gris, fontSize = 12.sp)
        SectionTitle("Puntos de los últimos 7 días")
        puntos.forEach { d ->
            OutlinedButton(onClick = {
                elegido = d; preview = null
                scope.launch { preview = c.repo.previewVolverA(startMillis(d)) }
            }, modifier = Modifier.fillMaxWidth()) { Text("Como estaba al empezar ${if (d == hoy) "hoy" else "el " + d.format(DateTimeFormatter.ofPattern("EEEE d", ES))}", color = Kls.Azul) }
        }
    }
    elegido?.let { d ->
        AlertDialog(onDismissRequest = { if (!trabajando) elegido = null }, containerColor = Kls.Tarjeta,
            title = { Text("Como estaba el ${d.format(DateTimeFormatter.ofPattern("d/MM", ES))}") },
            text = {
                val p = preview
                Column {
                    when {
                        trabajando -> Text("Volviendo…")
                        p == null -> Text("Calculando…")
                        p.isEmpty() -> Text("No cambió nada desde ese momento.")
                        else -> {
                            Text("Registros que vuelven a como estaban:")
                            p.forEach { (t, n) -> Text("• $t: $n") }
                            Text("Primero se hace un backup de seguridad. Después puedes deshacer la vuelta completa desde Cambios.", color = Kls.Gris, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !trabajando && !preview.isNullOrEmpty(), onClick = {
                    trabajando = true
                    scope.launch {
                        runCatching {
                            c.backup.createBackup(informe = false)
                            val n = c.repo.volverA(startMillis(d), etiqueta(d))
                            toast(ctx, "Listo: $n registros volvieron al ${d.format(DateTimeFormatter.ofPattern("d/MM", ES))} ✓")
                        }.onFailure { toast(ctx, "No se pudo") }
                        trabajando = false; elegido = null
                    }
                }) { Text("Sí, volver", color = Kls.Azul) }
            },
            dismissButton = { TextButton(enabled = !trabajando, onClick = { elegido = null }) { Text("Otro momento", color = Kls.Gris) } })
    }
}
