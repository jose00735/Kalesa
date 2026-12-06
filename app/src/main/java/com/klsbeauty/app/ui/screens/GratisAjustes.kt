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

private fun abrirWeb(ctx: Context, url: String) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun miles(t: Long) = if (t >= 1_000_000) "%.1f M".format(t / 1_000_000.0) else "${t / 1000} mil"
private fun hora(ms: Long) = java.text.SimpleDateFormat("h:mm a", java.util.Locale("es", "CO")).format(java.util.Date(ms))

/** Sección «Gratis en la nube» en Ajustes → Inteligencia artificial: cuentas, orden por tarea, pausas y privacidad. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeccionGratis(c: AppContainer, g: EstadoGratis, pcLista: Boolean, onProbar: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var asistente by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf<Tarea?>(null) }
    var quitar by remember { mutableStateOf<CuentaGratis?>(null) }
    var actualizando by remember { mutableStateOf(false) }
    val ahora = System.currentTimeMillis()

    SectionTitle("Gratis en la nube")
    KlsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Usar servicios gratis", fontWeight = FontWeight.Medium)
                Text(if (g.activo) "Encendido: cada tarea prueba los servicios en su orden y salta al siguiente cuando uno llega a su límite del día."
                    else "Apagado: la app no le envía nada a estos servicios.", color = Kls.Gris, fontSize = 12.sp)
            }
            Switch(checked = g.activo, enabled = g.cuentas.isNotEmpty(), onCheckedChange = { on -> scope.launch { c.ia.gratisActivo(on) } })
        }

        if (g.cuentas.isEmpty()) {
            Text("Gemini, Groq y OpenRouter tienen planes gratis sin tarjeta. Con una cuenta basta; con las tres, el gerente casi nunca se queda sin cuota.", color = Kls.Gris, fontSize = 13.sp)
            Button(onClick = { asistente = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Conectar un servicio paso a paso") }
        } else {
            HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
            Text("Cuentas", fontWeight = FontWeight.Medium, color = Kls.Azul)
            g.cuentas.sortedBy { it.servicio.ordinal }.forEach { cu ->
                val usados = g.uso[cu.id].orEmpty().values.sum()
                val pausaCuenta = g.pausas["${cu.id}|*"]?.takeIf { it > ahora }
                val pausados = g.pausas.count { (k, v) -> k.startsWith("${cu.id}|") && !k.endsWith("|*") && v > ahora }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${cu.nombre} · ${cu.servicio.titulo}", fontWeight = FontWeight.Medium)
                        Text("Llave …${cu.key.takeLast(4).ifBlank { "perdida" }}" + (if (usados == 0L) " · sin uso todavía" else " · ${miles(usados)} tokens usados"), color = Kls.Gris, fontSize = 12.sp)
                        when {
                            pausaCuenta != null -> Text("En pausa hasta las ${hora(pausaCuenta)}", color = Kls.NoTexto, fontSize = 12.sp)
                            pausados > 0 -> Text(if (pausados == 1) "1 modelo en pausa por el límite del día" else "$pausados modelos en pausa por el límite del día", color = Kls.Gris, fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = { quitar = cu }) { Text("Quitar", color = Kls.NoTexto) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { asistente = true }) { Text("Agregar otra", color = Kls.Azul) }
                OutlinedButton(enabled = g.listo, onClick = onProbar) { Text("Probar", color = Kls.Azul) }
                OutlinedButton(enabled = !actualizando, onClick = {
                    actualizando = true
                    scope.launch {
                        val fallos = g.conLlave.mapNotNull { cu ->
                            runCatching { c.ia.gratisCatalogo(cu.id, cu.servicio, probarGratis(cu.servicio, cu.key)) }.exceptionOrNull()?.let { "${cu.nombre}: ${it.message}" }
                        }
                        actualizando = false
                        toast(ctx, fallos.firstOrNull() ?: "Modelos al día ✓")
                    }
                }) { Text(if (actualizando) "Revisando…" else "Actualizar modelos", color = Kls.Azul) }
            }

            HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
            Text("Qué usa cada tarea", fontWeight = FontWeight.Medium, color = Kls.Azul)
            Tarea.entries.forEach { t ->
                val intentos = g.intentos(t, ahora)
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.titulo, fontWeight = FontWeight.Medium)
                            Text(t.detalle + " Orden: " + t.orden.joinToString(" → ") { it.titulo } + ".", color = Kls.Gris, fontSize = 12.sp)
                        }
                        TextButton(onClick = { editar = t }) { Text("Editar", color = Kls.Oro) }
                    }
                    Text(when {
                        intentos.isEmpty() -> "Todo en pausa" + (g.proximaLibre(t)?.let { " hasta las ${hora(it)}" } ?: "") + if (pcLista) " · mientras tanto responde tu PC" else ""
                        else -> "Ahora: ${g.ultimo[t] ?: intentos.first().let { "${it.first.servicio.titulo} · ${it.second}" }} · ${intentos.size} opciones libres"
                    }, color = if (intentos.isEmpty()) Kls.NoTexto else Kls.Texto, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        intentos.take(5).forEachIndexed { i, (cu, m) -> Tag("${cu.servicio.titulo} · ${m.substringAfterLast('/')}", if (i == 0) TagKind.OK else TagKind.NEUTRA) }
                    }
                }
            }
            if (g.pausas.values.any { it > ahora } || g.noDisponibles.isNotEmpty())
                TextButton(onClick = { scope.launch { c.ia.gratisReintentar(); toast(ctx, "Se volverán a probar todos los modelos") } }) {
                    Text("Quitar las pausas y volver a probar todo", color = Kls.Azul)
                }

            HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ocultar datos de las clientas", fontWeight = FontWeight.Medium)
                    Text("Antes de enviar, los nombres y teléfonos se cambian por «Clienta 1», «tel-1»… y al volver se ponen los reales. El gerente trabaja igual.", color = Kls.Gris, fontSize = 12.sp)
                }
                Switch(checked = g.anonimizar, onCheckedChange = { on -> scope.launch { c.ia.gratisAnonimizar(on) } })
            }
        }
        InfoBox(BoxKind.ALERTA, "Privacidad en los planes gratis",
            "Google (Gemini) y algunos modelos gratis de OpenRouter pueden usar lo que se les envía para mejorar sus productos. Deja encendido «Ocultar datos de las clientas». Si nada del negocio debe salir de la casa, usa tu PC con la Estación.")
    }

    if (asistente) AsistenteGratis(onDismiss = { asistente = false }) { nombre, s, key, catalogo ->
        scope.launch { c.ia.gratisAgregar(nombre, s, key, catalogo) }
    }
    editar?.let { t -> EditarModelosGratis(t, g, onDismiss = { editar = null }) { s, l -> scope.launch { c.ia.gratisModelos(s, t, l) } } }
    quitar?.let { cu ->
        AlertDialog(onDismissRequest = { quitar = null }, containerColor = Kls.Tarjeta,
            title = { Text("¿Quitar «${cu.nombre}»?", color = Kls.Azul) },
            text = { Text("La llave se borra de este teléfono. La cuenta en ${cu.servicio.titulo} no cambia: puedes volver a conectarla cuando quieras.") },
            confirmButton = { TextButton(onClick = { scope.launch { c.ia.gratisQuitar(cu.id) }; quitar = null }) { Text("Quitar", color = Kls.NoTexto, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { quitar = null }) { Text("Cancelar", color = Kls.Gris) } })
    }
}

@Composable
private fun EditarModelosGratis(t: Tarea, g: EstadoGratis, onDismiss: () -> Unit, onGuardar: (Servicio, List<String>) -> Unit) {
    val textos = remember { mutableStateMapOf<Servicio, String>().apply { t.orden.forEach { put(it, g.listaDe(it, t).joinToString("\n")) } } }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(t.titulo, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Un modelo por línea, en el orden en que se usan. Los servicios se prueban en este orden: " + t.orden.joinToString(" → ") { it.titulo } + ".", color = Kls.Gris, fontSize = 13.sp)
                t.orden.forEach { s ->
                    OutlinedTextField(textos[s].orEmpty(), { textos[s] = it }, label = { Text(s.titulo) }, minLines = 3, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = { t.orden.forEach { s -> textos[s] = s.defecto(t).joinToString("\n") } }) { Text("Usar los recomendados", color = Kls.Oro) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                t.orden.forEach { s -> onGuardar(s, textos[s].orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
                onDismiss()
            }) { Text("Guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}

/** Conectar Gemini, Groq u OpenRouter: elegir, crear la llave, pegarla y comprobarla (sin gastar cuota). */
@Composable
internal fun AsistenteGratis(onDismiss: () -> Unit, onListo: (String, Servicio, String, List<String>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paso by remember { mutableIntStateOf(1) }
    var servicio by remember { mutableStateOf(Servicio.GEMINI) }
    var nombre by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var estado by remember { mutableStateOf<String?>(null) }
    var probando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Conectar un servicio gratis · paso $paso de 2", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { paso / 2f }, color = Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth())
                if (paso == 1) {
                    Text("¿Cuál conectas? Te recomiendo empezar por Gemini (gerente) y sumar Groq (anuncios).")
                    Servicio.entries.forEach { s -> Opcion(s.titulo + if (s == Servicio.GEMINI) " · recomendado" else "", s.detalle, servicio == s) { servicio = s; estado = null } }
                } else {
                    val instrucciones = when (servicio) {
                        Servicio.GEMINI -> "Entra con tu cuenta de Google a AI Studio, pulsa «Create API key» y cópiala (empieza por AIza)."
                        Servicio.GROQ -> "Crea la cuenta en Groq (con Google o correo), ve a «API Keys» → «Create API Key» y cópiala (empieza por gsk_)."
                        Servicio.OPENROUTER -> "Crea la cuenta en OpenRouter, ve a «Keys» → «Create Key» y cópiala (empieza por sk-or-). Sin recargar saldo da 50 pedidos al día."
                    }
                    Text(instrucciones)
                    OutlinedButton(onClick = { abrirWeb(ctx, servicio.consola) }) { Text("Abrir ${servicio.titulo}", color = Kls.Azul) }
                    OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre (ej: Gemini de Jose)") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(key, { key = it.trim(); estado = null }, label = { Text("Llave") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()?.let { key = it; estado = null }
                    }) { Text("Pegar del portapapeles", color = Kls.Oro) }
                    if (servicio.entrena) Text("En el plan gratis ${servicio.titulo} puede usar lo que se le envía para mejorar sus productos. Kalesa oculta los nombres y teléfonos de las clientas.", color = Kls.Gris, fontSize = 12.sp)
                    estado?.let { Text(it, color = if (it.startsWith("✓")) Kls.OkTexto else Kls.NoTexto, fontSize = 13.sp) }
                }
            }
        },
        confirmButton = {
            if (paso == 1) TextButton(onClick = { paso = 2 }) { Text("Siguiente", color = Kls.Azul, fontWeight = FontWeight.Bold) }
            else TextButton(enabled = key.length > 10 && !probando, onClick = {
                probando = true; estado = "Revisando la llave…"
                scope.launch {
                    val r = runCatching { probarGratis(servicio, key) }
                    probando = false
                    r.onSuccess { cat ->
                        if (servicio == Servicio.OPENROUTER && cat.isEmpty()) { estado = "La llave funciona, pero hoy OpenRouter no tiene modelos gratis con herramientas."; return@launch }
                        onListo(nombre, servicio, key, cat); toast(ctx, "${servicio.titulo} conectado ✓"); onDismiss()
                    }.onFailure { estado = it.message }
                }
            }) { Text(if (probando) "Revisando…" else "Comprobar y guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = { if (paso > 1) paso-- else onDismiss() }) { Text(if (paso > 1) "Atrás" else "Cancelar", color = Kls.Gris) }
        }
    )
}
