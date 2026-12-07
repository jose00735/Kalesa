package com.klsbeauty.app.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.IaConfig
import com.klsbeauty.app.ai.ChatEnCurso
import com.klsbeauty.app.data.Conversaciones
import com.klsbeauty.app.data.db.ChatDiaEntity
import com.klsbeauty.app.data.db.ChatMensajeEntity
import com.klsbeauty.app.ui.theme.Kls
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Fondo del chat: papel cálido de la marca, como el fondo de WhatsApp pero en arena. */
private val FondoChat = Color(0xFFEFE6DA)
private val BurbujaMia = Color(0xFFDCE4EE)
private val BurbujaGerente = Color(0xFFFFFDF9)

private val SUGERENCIAS = listOf(
    "¿Cómo vamos este mes frente a la meta?",
    "Quiero crear una membresía",
    "¿A quién debería escribirle hoy?",
    "¿Qué servicio me conviene promocionar?",
    "¿Qué tengo que comprar esta semana?"
)

/**
 * Chat con el gerente al estilo WhatsApp: burbujas con hora y vistos, «escribiendo…»,
 * la barra de escribir sube con el teclado. Cada día empieza limpio y lo anterior se guarda por día.
 */
@Composable
fun GerenteChat(c: AppContainer, cfg: IaConfig, inicio: String? = null) {
    var diaAbierto by remember { mutableStateOf<ChatDiaEntity?>(null) }
    var verDias by remember { mutableStateOf(false) }
    when {
        diaAbierto != null -> DiaAnterior(c, diaAbierto!!) { diaAbierto = null }
        verDias -> DiasAnteriores(c, { verDias = false }) { diaAbierto = it }
        else -> ChatDeHoy(c, cfg, inicio) { verDias = true }
    }
}

@Composable
private fun ChatDeHoy(c: AppContainer, cfg: IaConfig, inicio: String?, onDias: () -> Unit) {
    val ctx = LocalContext.current
    // El día se vuelve a mirar mientras el chat está abierto: si pasa la medianoche, los mensajes
    // nuevos se guardan en el día nuevo y la pantalla tiene que seguirlos (antes se quedaba en el
    // día en que se abrió y no aparecía nada más).
    var hoy by remember { mutableLongStateOf(Conversaciones.hoy()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15_000); hoy = Conversaciones.hoy() } }
    val mensajes by rememberFlow(emptyList<ChatMensajeEntity>(), hoy) { c.repo.chat.mensajesDe(hoy) }
    val anteriores by rememberFlow(emptyList<ChatDiaEntity>(), hoy) { c.repo.chat.anteriores(hoy) }
    var texto by remember { mutableStateOf("") }
    // La conversación sigue aunque se cierre esta pantalla (ver ChatEnCurso).
    val pensando by ChatEnCurso.pensando.collectAsState()
    val enVivo by ChatEnCurso.enVivo.collectAsState()
    val alFrente by ChatEnCurso.appAlFrente.collectAsState()
    LaunchedEffect(alFrente) { if (alFrente) { hoy = Conversaciones.hoy(); ChatEnCurso.leido(ctx) } }
    // Cuando el gerente termina de responder (pudo cruzar la medianoche mientras pensaba).
    LaunchedEffect(pensando) { hoy = Conversaciones.hoy() }
    DisposableEffect(Unit) {
        ChatEnCurso.chatVisible.value = true
        ChatEnCurso.leido(ctx)
        onDispose { ChatEnCurso.chatVisible.value = false }
    }
    val porAclarar by rememberFlow(emptyList<com.klsbeauty.app.data.db.NotaGerente>()) { c.repo.notas.abiertas(com.klsbeauty.app.data.Aclarar.TIPO) }
    var verAclarar by remember { mutableStateOf(false) }
    var inicioEnviado by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    fun enviar(t: String) {
        if (t.isBlank() || pensando) return
        texto = ""
        hoy = Conversaciones.hoy() // el mensaje se guarda en este día: que la pantalla lo muestre
        ChatEnCurso.enviar(ctx, c, t)
    }

    // Mensaje que llega desde el panel (recorrido, «seguir aclarando»): se envía una sola vez.
    LaunchedEffect(inicio) { if (!inicio.isNullOrBlank() && !inicioEnviado) { inicioEnviado = true; enviar(inicio) } }

    Column(Modifier.fillMaxSize().background(FondoChat)) {
        if (porAclarar.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().background(Kls.Fondo)) {
                Row(Modifier.fillMaxWidth().clickable { verAclarar = !verAclarar }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Por aclarar (${porAclarar.size})", color = Kls.Azul, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(if (verAclarar) "Ocultar" else "Ver temas", color = Kls.Oro, fontSize = 12.sp)
                }
                if (verAclarar) porAclarar.forEach { n ->
                    Text("• ${n.texto}", color = Kls.Texto, fontSize = 13.sp, modifier = Modifier.fillMaxWidth()
                        .clickable(enabled = !pensando) { verAclarar = false; enviar("Hablemos de: ${n.texto}") }.padding(horizontal = 20.dp, vertical = 6.dp))
                }
            }
        }
        if (anteriores.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().background(Kls.Fondo).clickable(onClick = onDias).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.History, null, tint = Kls.Oro, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Días anteriores (${anteriores.size})", color = Kls.Azul, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("Cada día empieza limpio", color = Kls.Gris, fontSize = 11.sp)
            }
        }
        Burbujas(mensajes, pensando, enVivo, Modifier.weight(1f), vacio = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Escríbele al gerente", style = MaterialTheme.typography.titleLarge, color = Kls.Azul)
                Spacer(Modifier.height(6.dp))
                Text("Pregúntale por las cifras, pídele un plan o arma con él una membresía: te va preguntando lo que necesita.",
                    color = Kls.Gris, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        })
        if (mensajes.isEmpty() && !pensando) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                items((if (porAclarar.isNotEmpty()) listOf("Sigamos con lo que queda por aclarar") else emptyList()) + SUGERENCIAS) { s ->
                    Surface(onClick = { enviar(s) }, shape = RoundedCornerShape(18.dp), color = BurbujaGerente, shadowElevation = 1.dp) {
                        Text(s, color = Kls.Azul, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
        }
        BarraEscribir(texto, { texto = it }, habilitado = !pensando) { enviar(texto) }
    }
}

@Composable
private fun BarraEscribir(texto: String, onTexto: (String) -> Unit, habilitado: Boolean, onEnviar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp), color = BurbujaGerente, shadowElevation = 1.dp) {
            TextField(texto, onTexto, placeholder = { Text("Mensaje", color = Kls.Gris) }, maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Kls.Azul,
                    focusedTextColor = Kls.Texto, unfocusedTextColor = Kls.Texto
                ), modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.width(6.dp))
        val listo = texto.isNotBlank() && habilitado
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (listo) Kls.Azul else Kls.Gris.copy(alpha = .35f))
            .clickable(enabled = listo, onClick = onEnviar), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Send, "Enviar", tint = if (listo) Kls.OroBrillo else Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

/** Lista de burbujas pegada abajo (como WhatsApp): al abrir el teclado sigue viéndose lo último. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Burbujas(mensajes: List<ChatMensajeEntity>, pensando: Boolean, enVivo: String, modifier: Modifier, vacio: @Composable () -> Unit) {
    val estado = rememberLazyListState()
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    LaunchedEffect(mensajes.size, pensando) { if (mensajes.isNotEmpty()) estado.animateScrollToItem(0) }
    if (mensajes.isEmpty() && !pensando) { Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) { vacio() }; return }
    val invertidos = mensajes.asReversed()
    LazyColumn(modifier.fillMaxWidth(), state = estado, reverseLayout = true, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        // Lo que el gerente va escribiendo (con la PC se ve palabra por palabra); antes, los puntitos.
        if (pensando) item(key = "escribiendo") { if (enVivo.isBlank()) Escribiendo() else BurbujaEnVivo(enVivo) }
        items(invertidos.size, key = { invertidos[it].id }) { i ->
            val m = invertidos[i]
            val anterior = invertidos.getOrNull(i + 1) // en pantalla queda arriba
            val siguiente = invertidos.getOrNull(i - 1)
            val primeraDelGrupo = anterior == null || anterior.rol != m.rol
            val respondida = m.rol == ChatMensajeEntity.DUENA && (siguiente != null || !pensando)
            Column {
                if (anterior == null || millisToDate(anterior.at) != millisToDate(m.at)) FechaChip(millisToDate(m.at))
                Burbuja(m, primeraDelGrupo, respondida, Modifier.padding(top = if (primeraDelGrupo) 8.dp else 2.dp)) {
                    clip.setText(AnnotatedString(com.klsbeauty.app.ui.components.sinFormato(m.texto))); toast(ctx, "Mensaje copiado")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Burbuja(m: ChatMensajeEntity, primera: Boolean, respondida: Boolean, modifier: Modifier, onCopiar: () -> Unit) {
    val mia = m.rol == ChatMensajeEntity.DUENA
    // La «colita» de WhatsApp: la esquina de arriba del lado de quien habla queda en punta en el primer mensaje del grupo.
    val forma = RoundedCornerShape(topStart = if (!mia && primera) 2.dp else 12.dp, topEnd = if (mia && primera) 2.dp else 12.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = if (mia) Arrangement.End else Arrangement.Start) {
        Box(Modifier.widthIn(max = 310.dp).padding(start = if (mia) 48.dp else 0.dp, end = if (mia) 0.dp else 48.dp)
            .shadow(1.dp, forma).clip(forma).background(if (m.error) Kls.NoFondo else if (mia) BurbujaMia else BurbujaGerente)
            .combinedClickable(onClick = {}, onLongClick = onCopiar).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 5.dp)) {
            Column {
                if (!mia && primera) Text(if (m.error) "No se pudo responder" else "Gerente", color = if (m.error) Kls.NoTexto else Kls.Oro, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(com.klsbeauty.app.ui.components.conFormato(m.texto), color = if (m.error) Kls.NoTexto else Kls.Texto, fontSize = 15.sp, lineHeight = 20.sp)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    Text(millisToTime(m.at), color = Kls.Gris, fontSize = 11.sp)
                    if (mia) {
                        Spacer(Modifier.width(3.dp))
                        Icon(Icons.Filled.DoneAll, if (respondida) "Respondido" else "Enviado", tint = if (respondida) Kls.AzulClaro else Kls.Gris, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun BurbujaEnVivo(texto: String) {
    val forma = RoundedCornerShape(2.dp, 12.dp, 12.dp, 12.dp)
    val t = rememberInfiniteTransition(label = "cursor")
    val a by t.animateFloat(1f, 0f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "parpadeo")
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(Modifier.widthIn(max = 310.dp).padding(end = 48.dp).shadow(1.dp, forma).clip(forma).background(BurbujaGerente)
            .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
            Column {
                Text("Gerente · escribiendo…", color = Kls.Oro, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(com.klsbeauty.app.ui.components.conFormato(texto), color = Kls.Texto, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f, fill = false))
                    Box(Modifier.padding(start = 2.dp, bottom = 3.dp).size(2.dp, 15.dp).alpha(a).background(Kls.Oro))
                }
            }
        }
    }
}

@Composable
private fun Escribiendo() {
    val t = rememberInfiniteTransition(label = "escribiendo")
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.shadow(1.dp, RoundedCornerShape(2.dp, 12.dp, 12.dp, 12.dp)).clip(RoundedCornerShape(2.dp, 12.dp, 12.dp, 12.dp))
            .background(BurbujaGerente).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(3) { i ->
                val a by t.animateFloat(.25f, 1f, infiniteRepeatable(tween(520, delayMillis = i * 160, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "punto$i")
                Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(Kls.Oro))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text("revisando los números…", color = Kls.Gris, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
    }
}

private val fechaFmt = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale("es", "CO"))

private fun nombreDia(d: LocalDate): String = when (d) {
    com.klsbeauty.app.Reloj.hoy() -> "Hoy"
    com.klsbeauty.app.Reloj.hoy().minusDays(1) -> "Ayer"
    else -> d.format(fechaFmt).replaceFirstChar { it.uppercase(Locale.ROOT) }
}

@Composable
private fun FechaChip(d: LocalDate) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(nombreDia(d), color = Kls.Gris, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.shadow(1.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Kls.Tarjeta).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun DiasAnteriores(c: AppContainer, onVolver: () -> Unit, onAbrir: (ChatDiaEntity) -> Unit) {
    val hoy = remember { Conversaciones.hoy() }
    val dias by rememberFlow(emptyList<ChatDiaEntity>(), hoy) { c.repo.chat.anteriores(hoy) }
    androidx.activity.compose.BackHandler(onBack = onVolver)
    Column(Modifier.fillMaxSize().background(Kls.Fondo)) {
        CabeceraVolver("Días anteriores", onVolver)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(dias, key = { it.id }) { d ->
                Column(Modifier.fillMaxWidth().clickable { onAbrir(d) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(nombreDia(LocalDate.ofEpochDay(d.dia)), color = Kls.Azul, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("${d.mensajes} mensajes", color = Kls.Gris, fontSize = 12.sp)
                    }
                    Text(d.titulo.ifBlank { "Conversación" }, color = Kls.Gris, fontSize = 13.sp, maxLines = 1)
                }
                HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
private fun DiaAnterior(c: AppContainer, d: ChatDiaEntity, onVolver: () -> Unit) {
    val mensajes by rememberFlow(emptyList<ChatMensajeEntity>(), d.dia) { c.repo.chat.mensajesDe(d.dia) }
    androidx.activity.compose.BackHandler(onBack = onVolver)
    Column(Modifier.fillMaxSize().background(FondoChat)) {
        CabeceraVolver(nombreDia(LocalDate.ofEpochDay(d.dia)), onVolver)
        Burbujas(mensajes, false, "", Modifier.weight(1f), vacio = {})
        Text("Solo lectura · para seguir el tema, pregúntalo hoy", color = Kls.Gris, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().background(Kls.Fondo).padding(12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun CabeceraVolver(titulo: String, onVolver: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Kls.Fondo).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Kls.Azul) }
        Text(titulo, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
    }
}
