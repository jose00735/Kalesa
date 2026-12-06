package com.klsbeauty.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.*
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

private const val CONSOLA_QWEN = "https://modelstudio.console.alibabacloud.com/"

private fun abrirWeb(ctx: Context, url: String) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun miles(t: Long) = if (t >= 1_000_000) "%.1f M".format(t / 1_000_000.0) else "${t / 1000} mil"

/** Sección de Alibaba Cloud en Ajustes → Inteligencia artificial: cuentas, encendido y modelos por tarea. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeccionQwen(c: AppContainer, q: EstadoQwen, pcLista: Boolean, onProbar: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var asistente by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf<Tarea?>(null) }
    var quitar by remember { mutableStateOf<CuentaQwen?>(null) }

    SectionTitle("Qwen · Alibaba Cloud")
    KlsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Usar Alibaba Cloud", fontWeight = FontWeight.Medium)
                Text(if (q.activo) "Encendido: cada tarea usa su modelo y salta al siguiente cuando uno agota la cuota gratis."
                    else "Apagado: la app no le envía nada a Alibaba Cloud.", color = Kls.Gris, fontSize = 12.sp)
            }
            Switch(checked = q.activo, enabled = q.cuentas.isNotEmpty(), onCheckedChange = { on -> scope.launch { c.ia.qwenActivo(on) } })
        }

        if (q.cuentas.isEmpty()) {
            Text("Las cuentas nuevas traen cuota gratis por cada modelo durante 90 días. Te guío para crear la cuenta, proteger la cuota y pegar la llave.", color = Kls.Gris, fontSize = 13.sp)
            Button(onClick = { asistente = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Conectar Alibaba Cloud paso a paso") }
        } else {
            HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
            Text("Cuentas", fontWeight = FontWeight.Medium, color = Kls.Azul)
            q.cuentas.forEach { cu ->
                val usados = q.uso[cu.id].orEmpty().values.sum()
                val agotados = q.agotados[cu.id].orEmpty().size
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = q.cuentaActiva == cu.id, onClick = { scope.launch { c.ia.qwenUsar(cu.id) } },
                        colors = RadioButtonDefaults.colors(selectedColor = Kls.Azul))
                    Column(Modifier.weight(1f)) {
                        Text(cu.nombre, fontWeight = FontWeight.Medium)
                        Text("${cu.region.titulo} · llave …${cu.key.takeLast(4).ifBlank { "perdida" }}", color = Kls.Gris, fontSize = 12.sp)
                        Text((if (usados == 0L) "Sin uso todavía" else "${miles(usados)} tokens usados desde Kalesa") + if (agotados > 0) " · $agotados modelos sin cuota" else "", color = Kls.Gris, fontSize = 12.sp)
                    }
                    TextButton(onClick = { quitar = cu }) { Text("Quitar", color = Kls.NoTexto) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { asistente = true }) { Text("Agregar otra cuenta", color = Kls.Azul) }
                OutlinedButton(enabled = q.listo, onClick = onProbar) { Text("Probar", color = Kls.Azul) }
            }

            q.cuenta?.let { cu ->
                HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
                Text("Modelos por tarea en «${cu.nombre}»", fontWeight = FontWeight.Medium, color = Kls.Azul)
                Text("Van en orden: se usa el primero con cuota y, al agotarse, sigue el próximo.", color = Kls.Gris, fontSize = 12.sp)
                Tarea.entries.forEach { t ->
                    val lista = q.listaDe(t); val disp = q.disponibles(t)
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.titulo, fontWeight = FontWeight.Medium)
                                Text(t.detalle, color = Kls.Gris, fontSize = 12.sp)
                            }
                            TextButton(onClick = { editar = t }) { Text("Editar", color = Kls.Oro) }
                        }
                        Text(when {
                            disp.isEmpty() -> "Sin modelos con cuota" + if (pcLista) " · sigue tu PC" else ""
                            else -> "Ahora: ${q.ultimo[t]?.takeIf { it in disp } ?: disp.first()} · quedan ${disp.size} de ${lista.size}"
                        }, color = if (disp.isEmpty()) Kls.NoTexto else Kls.Texto, fontSize = 13.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            lista.forEach { m ->
                                when {
                                    m in q.agotados[cu.id].orEmpty() -> Tag("$m · agotado", TagKind.NO)
                                    m in q.noDisponibles[cu.id].orEmpty() -> Tag("$m · no está en la cuenta", TagKind.NEUTRA)
                                    else -> Tag(m, if (m == disp.firstOrNull()) TagKind.OK else TagKind.NEUTRA)
                                }
                            }
                        }
                    }
                }
                if (q.descartados(cu.id).isNotEmpty()) TextButton(onClick = { scope.launch { c.ia.qwenReintentar(cu.id); toast(ctx, "Se volverán a probar todos los modelos") } }) {
                    Text("Volver a probar los modelos marcados", color = Kls.Azul)
                }
                OutlinedButton(onClick = { abrirWeb(ctx, CONSOLA_QWEN) }) { Text("Ver cuota en la consola", color = Kls.Azul) }
            }
        }
        InfoBox(BoxKind.ALERTA, "Para que nunca te cobren",
            "En la consola de Model Studio enciende «Free quota only» (solo cuota gratis) en cada modelo de las listas. Así, al agotarse, el modelo se detiene en vez de cobrar y Kalesa pasa al siguiente. Solo se puede encender mientras al modelo le quede cuota.")
    }

    if (asistente) AsistenteQwen(onDismiss = { asistente = false }) { nombre, region, key ->
        scope.launch { c.ia.qwenAgregar(nombre, region, key) }
    }
    editar?.let { t -> EditarModelos(t, q.listaDe(t), onDismiss = { editar = null }) { l -> scope.launch { c.ia.qwenModelos(t, l) } } }
    quitar?.let { cu ->
        AlertDialog(onDismissRequest = { quitar = null }, containerColor = Kls.Tarjeta,
            title = { Text("¿Quitar «${cu.nombre}»?", color = Kls.Azul) },
            text = { Text("La llave se borra de este teléfono. La cuenta en Alibaba Cloud no cambia: puedes volver a conectarla cuando quieras.") },
            confirmButton = { TextButton(onClick = { scope.launch { c.ia.qwenQuitar(cu.id) }; quitar = null }) { Text("Quitar", color = Kls.NoTexto, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { quitar = null }) { Text("Cancelar", color = Kls.Gris) } })
    }
}

@Composable
private fun EditarModelos(t: Tarea, actual: List<String>, onDismiss: () -> Unit, onGuardar: (List<String>) -> Unit) {
    var texto by remember { mutableStateOf(actual.joinToString("\n")) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(t.titulo, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Un modelo por línea, en el orden en que se usan. Copia los nombres tal cual aparecen en la consola de Model Studio.", color = Kls.Gris, fontSize = 13.sp)
                OutlinedTextField(texto, { texto = it }, minLines = 5, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { texto = t.defecto.joinToString("\n") }) { Text("Usar los recomendados", color = Kls.Oro) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onGuardar(texto.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()); onDismiss()
            }) { Text("Guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}

@Composable
internal fun AsistenteQwen(onDismiss: () -> Unit, onListo: (String, RegionQwen, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paso by remember { mutableIntStateOf(1) }
    var nombre by remember { mutableStateOf("") }
    var region by remember { mutableStateOf(RegionQwen.SINGAPUR) }
    var key by remember { mutableStateOf("") }
    var estado by remember { mutableStateOf<String?>(null) }
    var probando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Conectar Alibaba Cloud · paso $paso de 4", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { paso / 4f }, color = Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth())
                when (paso) {
                    1 -> {
                        Text("Crea la cuenta en Alibaba Cloud y activa Model Studio. Al activarlo empieza a contar la cuota gratis de 90 días.")
                        OutlinedButton(onClick = { abrirWeb(ctx, CONSOLA_QWEN) }) { Text("Abrir Model Studio", color = Kls.Azul) }
                        Text("Elige la región Singapur (internacional) si no tienes otra razón. Pide verificar una tarjeta, pero con el paso 2 no se cobra nada.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    2 -> {
                        Text("Protege la cuota: en Model Studio entra a Modelos → uso (Model usage) → pestaña «Free quota» y enciende «Free quota only» en estos modelos:")
                        Text(Tarea.entries.flatMap { it.defecto }.distinct().joinToString(" · "), fontSize = 12.sp, color = Kls.Azul)
                        Text("Así, cuando un modelo agota su cuota, se detiene en vez de cobrar y Kalesa pasa al siguiente. Si la cuenta llega a tener deuda, Alibaba bloquea todo, incluso lo gratis.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    3 -> {
                        Text("Crea la llave (API key) en Model Studio → API Key → «Create API Key».")
                        OutlinedButton(onClick = { abrirWeb(ctx, CONSOLA_QWEN) }) { Text("Abrir la consola", color = Kls.Azul) }
                        Text("Usa una llave normal de pago por uso: las de «Coding Plan» o «Token Plan» no gastan la cuota gratis. Empieza por sk-.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    4 -> {
                        OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre de la cuenta (ej: Cuenta de Jose)") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                        Text("Región de la cuenta", fontWeight = FontWeight.Medium, color = Kls.Azul)
                        RegionQwen.entries.forEach { r -> Opcion(r.titulo, "", region == r) { region = r; estado = null } }
                        OutlinedTextField(key, { key = it.trim(); estado = null }, label = { Text("Llave (sk-…)") }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = {
                            val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()?.let { key = it; estado = null }
                        }) { Text("Pegar del portapapeles", color = Kls.Oro) }
                        estado?.let { Text(it, color = if (it.startsWith("✓")) Kls.OkTexto else Kls.NoTexto, fontSize = 13.sp) }
                    }
                }
            }
        },
        confirmButton = {
            if (paso < 4) TextButton(onClick = { paso++ }) { Text("Listo, siguiente", color = Kls.Azul, fontWeight = FontWeight.Bold) }
            else TextButton(enabled = key.length > 10 && !probando, onClick = {
                probando = true; estado = "Probando la llave…"
                scope.launch {
                    val r = runCatching { probarQwen(region, key) }
                    probando = false
                    r.onSuccess { m -> onListo(nombre, region, key); toast(ctx, "Alibaba Cloud conectado ✓ (respondió $m)"); onDismiss() }
                     .onFailure { estado = it.message }
                }
            }) { Text(if (probando) "Probando…" else "Probar y guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = { if (paso > 1) paso-- else onDismiss() }) { Text(if (paso > 1) "Atrás" else "Cancelar", color = Kls.Gris) }
        }
    )
}
