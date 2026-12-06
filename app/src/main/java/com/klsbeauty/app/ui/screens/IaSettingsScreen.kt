package com.klsbeauty.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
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

@Composable
internal fun Opcion(titulo: String, detalle: String, elegida: Boolean, habilitada: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = habilitada, onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        RadioButton(selected = elegida, onClick = onClick, enabled = habilitada, colors = RadioButtonDefaults.colors(selectedColor = Kls.Azul))
        Column(Modifier.padding(top = 10.dp)) {
            Text(titulo, color = if (habilitada) Kls.Texto else Kls.Gris, fontWeight = FontWeight.Medium)
            Text(detalle, color = Kls.Gris, fontSize = 12.sp)
        }
    }
}

@Composable
fun IaSettingsScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    var nano by remember { mutableStateOf<EstadoNano?>(null) }
    var bajandoNano by remember { mutableStateOf<Long?>(null) }
    var asistenteClaude by remember { mutableStateOf(false) }
    var emparejarPc by remember { mutableStateOf(false) }
    var prueba by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { nano = Nano.estado() }

    fun probar(m: Motor) {
        prueba = "Probando ${m.titulo}…"
        scope.launch {
            prueba = runCatching {
                val r = proveedor(ctx, cfg, m, tarea = Tarea.ANUNCIOS).chat("Responde en una sola frase corta, en español.", listOf(Msg("user", "Saluda a la dueña de Kalesa.")), maxTokens = 60)
                "✓ ${m.titulo}: ${r.texto}"
            }.getOrElse { "✗ ${m.titulo}: ${it.message}" }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader("Tu gerente y tus anuncios", "Inteligencia artificial")

        SectionTitle("Modo")
        KlsCard {
            ModoIa.entries.forEach { m -> Opcion(m.titulo, m.detalle, cfg.modo == m) { scope.launch { c.ia.modo(m) } } }
        }

        SectionTitle("Cómo trabaja el gerente")
        KlsCard {
            Text("Intensidad (qué tanto te pide)", fontWeight = FontWeight.Medium, color = Kls.Azul)
            Intensidad.entries.forEach { i -> Opcion(i.titulo, i.detalle, cfg.intensidad == i) { scope.launch { c.ia.intensidad(i) } } }
            HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 6.dp))
            Text("Departamentos que maneja", fontWeight = FontWeight.Medium, color = Kls.Azul)
            Area.entries.filter { it != Area.GENERAL }.forEach { a ->
                ChecklistRow(a.titulo, a in cfg.areas) { on -> scope.launch { c.ia.areas(if (on) cfg.areas + a else cfg.areas - a) } }
            }
        }

        SectionTitle("Quién hace de gerente")
        KlsCard {
            Opcion(Motor.LOCAL.titulo, if (cfg.localListo) "Emparejada con ${cfg.localNombre}. Gratis y privado; la PC debe estar encendida." else "Usa tu PC con la Estación Kalesa. Gratis y privado.",
                cfg.gerente == Motor.LOCAL) { scope.launch { c.ia.motorGerente(Motor.LOCAL) } }
            Opcion(Motor.CLAUDE.titulo, if (cfg.claudeListo) "Conectado. Funciona en cualquier lugar con internet; se paga por uso." else "El más capaz. Necesita una cuenta de Claude con saldo.",
                cfg.gerente == Motor.CLAUDE) { scope.launch { c.ia.motorGerente(Motor.CLAUDE) } }
            Opcion(Motor.GRATIS.titulo, when {
                    cfg.gratis.listo -> "Conectado: ${cfg.gratis.conLlave.joinToString { it.servicio.titulo }}. Gratis; si se llena el límite del día salta al siguiente servicio."
                    cfg.gratis.cuentas.isNotEmpty() && !cfg.gratis.activo -> "Apagado. Enciéndelo abajo para usarlo."
                    else -> "Gemini, Groq u OpenRouter, sin tarjeta. Conecta uno abajo."
                }, cfg.gerente == Motor.GRATIS) { scope.launch { c.ia.motorGerente(Motor.GRATIS) } }
            if (!cfg.listo(cfg.gerente)) Tag("Falta configurar ${cfg.gerente.titulo}", TagKind.ALERTA)
        }

        SectionTitle("Quién escribe los anuncios")
        KlsCard {
            Opcion(Motor.NANO.titulo, "Gratis y sin internet. Estado: ${nano?.texto ?: "consultando…"}", cfg.anuncios == Motor.NANO) { scope.launch { c.ia.motorAnuncios(Motor.NANO) } }
            Opcion(Motor.LOCAL.titulo, "Mejor español que Nano; la PC debe estar encendida.", cfg.anuncios == Motor.LOCAL) { scope.launch { c.ia.motorAnuncios(Motor.LOCAL) } }
            Opcion(Motor.CLAUDE.titulo, "La mejor redacción; se paga por uso (centavos por anuncio).", cfg.anuncios == Motor.CLAUDE) { scope.launch { c.ia.motorAnuncios(Motor.CLAUDE) } }
            Opcion(Motor.GRATIS.titulo, "Buen español y muy rápido (Groq primero); gratis dentro del límite diario.", cfg.anuncios == Motor.GRATIS) { scope.launch { c.ia.motorAnuncios(Motor.GRATIS) } }
            InfoBox(BoxKind.NOTA, "Sobre Gemini Nano", "Google lo ha validado sobre todo en inglés y coreano: en español a veces escribe raro. Si pasa, cambia a la IA local o a Claude. Los textos siempre pasan por las reglas de la marca antes de entrar en la plantilla.")
            when (nano) {
                EstadoNano.DESCARGABLE -> Button(enabled = bajandoNano == null, onClick = {
                    bajandoNano = 0
                    scope.launch {
                        val e = Nano.descargar { bajandoNano = it }
                        bajandoNano = null; nano = Nano.estado()
                        toast(ctx, e?.let { "No se pudo descargar: $it" } ?: "Gemini Nano listo ✓")
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) {
                    Text(bajandoNano?.let { "Descargando… ${it / (1 shl 20)} MB" } ?: "Descargar Gemini Nano")
                }
                else -> {}
            }
        }

        SectionTitle("IA local (tu PC)")
        KlsCard {
            if (cfg.localListo) {
                KeyValue("Estación", cfg.localNombre); KeyValue("Dirección", cfg.localUrl)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { probar(Motor.LOCAL) }) { Text("Probar", color = Kls.Azul) }
                    OutlinedButton(onClick = { emparejarPc = true }) { Text("Emparejar otra", color = Kls.Azul) }
                    TextButton(onClick = { scope.launch { c.ia.olvidarLocal() } }) { Text("Olvidar", color = Kls.NoTexto) }
                }
            } else {
                Text("Instala «Kalesa IA · Estación» en tu PC con Windows, pulsa «Preparar todo» y luego empareja este teléfono.", color = Kls.Gris, fontSize = 13.sp)
                Button(onClick = { emparejarPc = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Emparejar con mi PC") }
            }
        }

        SectionTitle("Claude (en la nube)")
        KlsCard {
            if (cfg.claudeListo) {
                KeyValue("Llave", "sk-ant-…" + cfg.claudeKey.takeLast(4))
                SelectField("Modelo", MODELOS_CLAUDE.firstOrNull { it.first == cfg.claudeModelo }?.second ?: cfg.claudeModelo, MODELOS_CLAUDE.map { it.second }) { n ->
                    MODELOS_CLAUDE.firstOrNull { it.second == n }?.let { scope.launch { c.ia.claudeModelo(it.first) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { probar(Motor.CLAUDE) }) { Text("Probar", color = Kls.Azul) }
                    OutlinedButton(onClick = { abrir(ctx, "https://platform.claude.com/settings/billing") }) { Text("Ver saldo", color = Kls.Azul) }
                    TextButton(onClick = { scope.launch { c.ia.olvidarClaude() } }) { Text("Quitar llave", color = Kls.NoTexto) }
                }
            } else {
                Text("Te guío paso a paso: crear la cuenta, recargar saldo y pegar la llave. Toma unos 5 minutos.", color = Kls.Gris, fontSize = 13.sp)
                Button(onClick = { asistenteClaude = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Conectar Claude paso a paso") }
            }
        }

        SeccionGratis(c, cfg.gratis, cfg.localListo) { probar(Motor.GRATIS) }

        val uso by c.ia.usoSemanal.collectAsState(initial = 0L)
        SectionTitle("Tope de gasto en la nube")
        KlsCard {
            Text("Solo cuenta Claude: la IA de tu PC, Gemini Nano y los servicios gratis no suman aquí. Al llegar al tope, el gerente sigue con tu PC o con las reglas fijas.", color = Kls.Gris, fontSize = 13.sp)
            val opciones = listOf(250_000 to "250 mil tokens por semana", 500_000 to "500 mil tokens por semana (recomendado)", 1_000_000 to "1 millón de tokens por semana", 0 to "Sin tope")
            SelectField("Tope semanal", opciones.firstOrNull { it.first == cfg.topeSemanal }?.second ?: "${cfg.topeSemanal}", opciones.map { it.second }) { n ->
                opciones.firstOrNull { it.second == n }?.let { scope.launch { c.ia.tope(it.first) } }
            }
            KeyValue("Usado esta semana", "${uso / 1000} mil tokens" + if (cfg.topeSemanal > 0) " de ${cfg.topeSemanal / 1000} mil" else "")
            if (cfg.topeSemanal > 0) LinearProgressIndicator(progress = { (uso.toFloat() / cfg.topeSemanal).coerceIn(0f, 1f) }, color = if (uso >= cfg.topeSemanal) Kls.NoTexto else Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth())
            if (cfg.claudeListo) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Usar Claude Sonnet para el plan semanal")
                    Text("Más criterio para la estrategia del lunes; el día a día sigue con el modelo elegido.", color = Kls.Gris, fontSize = 12.sp)
                }
                Switch(checked = cfg.estrategiaSonnet, onCheckedChange = { on -> scope.launch { c.ia.estrategiaSonnet(on) } })
            }
        }

        prueba?.let { InfoBox(if (it.startsWith("✓")) BoxKind.IDEA else BoxKind.NOTA, "Prueba", it) }

        InfoBox(BoxKind.NOTA, "Qué se envía", "Al gerente solo le llegan cifras del negocio y primeros nombres de clientas; nunca teléfonos ni fichas completas. Con la IA local nada sale de tu casa; con Claude o los servicios gratis esas cifras viajan a sus servidores (con «Ocultar datos de las clientas», los nombres van cambiados por alias). Las llaves y el emparejamiento quedan cifrados en este teléfono y no van en los backups.")
    }

    if (asistenteClaude) AsistenteClaude(onDismiss = { asistenteClaude = false }) { key, modelo -> scope.launch { c.ia.claude(key, modelo); c.ia.motorGerente(Motor.CLAUDE) } }
    if (emparejarPc) EmparejarDialog(onDismiss = { emparejarPc = false }) { url, token, nombre -> scope.launch { c.ia.local(url, token, nombre) } }
}

private fun abrir(ctx: Context, url: String) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
internal fun AsistenteClaude(onDismiss: () -> Unit, onListo: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paso by remember { mutableIntStateOf(1) }
    var key by remember { mutableStateOf("") }
    var modelo by remember { mutableStateOf(MODELOS_CLAUDE.first().first) }
    var estado by remember { mutableStateOf<String?>(null) }
    var probando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Conectar Claude · paso $paso de 4", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { paso / 4f }, color = Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth())
                when (paso) {
                    1 -> {
                        Text("Crea tu cuenta en la consola de Claude. Es distinta de la app de chat de Claude: es la que usan las aplicaciones.")
                        OutlinedButton(onClick = { abrir(ctx, "https://platform.claude.com/") }) { Text("Abrir platform.claude.com", color = Kls.Azul) }
                        Text("Entra con tu correo o tu cuenta de Google. Vuelve aquí cuando hayas iniciado sesión.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    2 -> {
                        Text("Recarga saldo. Claude cobra por uso con saldo prepagado; para Kalesa alcanza con una recarga pequeña para empezar.")
                        OutlinedButton(onClick = { abrir(ctx, "https://platform.claude.com/settings/billing") }) { Text("Abrir Facturación (Billing)", color = Kls.Azul) }
                        Text("Pulsa «Purchase credits», elige el monto y paga con tarjeta. Puedes dejar apagada la recarga automática para no gastar de más.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    3 -> {
                        Text("Crea la llave (API key) que usará Kalesa.")
                        OutlinedButton(onClick = { abrir(ctx, "https://platform.claude.com/settings/keys") }) { Text("Abrir API keys", color = Kls.Azul) }
                        Text("Pulsa «Create key», ponle de nombre «Kalesa» y cópiala. Empieza por sk-ant- y solo se muestra una vez: si la pierdes, crea otra.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    4 -> {
                        OutlinedTextField(key, { key = it.trim(); estado = null }, label = { Text("Llave (sk-ant-…)") }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = {
                            val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()?.let { key = it; estado = null }
                        }) { Text("Pegar del portapapeles", color = Kls.Oro) }
                        MODELOS_CLAUDE.forEach { (id, nombre) -> Opcion(nombre, "", modelo == id) { modelo = id } }
                        estado?.let { Text(it, color = if (it.startsWith("✓")) Kls.OkTexto else Kls.NoTexto, fontSize = 13.sp) }
                    }
                }
            }
        },
        confirmButton = {
            if (paso < 4) TextButton(onClick = { paso++ }) { Text("Listo, siguiente", color = Kls.Azul, fontWeight = FontWeight.Bold) }
            else TextButton(enabled = key.startsWith("sk-ant-") && !probando, onClick = {
                probando = true; estado = "Probando la llave…"
                scope.launch {
                    val r = runCatching { ClaudeProveedor(key, modelo).chat("Responde solo: listo", listOf(Msg("user", "hola")), maxTokens = 10) }
                    probando = false
                    r.onSuccess { estado = "✓ Conectado"; onListo(key, modelo); toast(ctx, "Claude conectado ✓"); onDismiss() }
                     .onFailure { estado = it.message }
                }
            }) { Text(if (probando) "Probando…" else "Probar y guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = { if (paso > 1) paso-- else onDismiss() }) { Text(if (paso > 1) "Atrás" else "Cancelar", color = Kls.Gris) }
        }
    )
}

@Composable
internal fun EmparejarDialog(onDismiss: () -> Unit, onListo: (String, String, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val encontradas by remember { buscarEstaciones(ctx) }.collectAsState(initial = emptyList())
    var url by remember { mutableStateOf("") }
    var codigo by remember { mutableStateOf("") }
    var estado by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Emparejar con tu PC", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("El teléfono y la PC deben estar en el mismo Wi-Fi, con la Estación abierta.", color = Kls.Gris, fontSize = 13.sp)
                if (encontradas.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Kls.Oro)
                    Spacer(Modifier.width(8.dp)); Text("Buscando estaciones…", fontSize = 13.sp)
                }
                encontradas.forEach { e -> Opcion(e.nombre, e.url, url == e.url) { url = e.url } }
                OutlinedTextField(url, { url = it.trim() }, label = { Text("O escribe la dirección (ej: 192.168.1.20:8765)") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(codigo, { codigo = it.filter(Char::isDigit).take(6) }, label = { Text("Código de 6 números") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                estado?.let { Text(it, color = if (it.startsWith("✓")) Kls.OkTexto else Kls.NoTexto, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = url.isNotBlank() && codigo.length == 6 && !trabajando, onClick = {
                trabajando = true; estado = "Conectando…"
                val base = (if (url.startsWith("http")) url else "http://$url").let { if (Regex(":\\d+$").containsMatchIn(it)) it else "$it:8765" }
                scope.launch {
                    runCatching { emparejar(base, codigo, "${Build.MANUFACTURER} ${Build.MODEL}") }
                        .onSuccess { (token, nombre) -> onListo(base, token, nombre); toast(ctx, "Emparejado con $nombre ✓"); onDismiss() }
                        .onFailure { estado = it.message ?: "No se pudo conectar" }
                    trabajando = false
                }
            }) { Text("Emparejar", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}
