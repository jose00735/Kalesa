package com.klsbeauty.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.Motor
import com.klsbeauty.app.beta.Simulador
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls

/** Prueba beta (se abre en la demostración con volumen arriba, abajo, arriba en menos de 2 segundos). */
@Composable
fun PruebaBetaScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val e by Simulador.estado.collectAsState()
    val cfg by c.ia.config.collectAsState(initial = null)
    var dias by remember { mutableIntStateOf(15) }
    var confirmar by remember { mutableStateOf(false) }
    val lista = rememberLazyListState()
    // La pantalla no se apaga mientras corre la prueba
    val vista = LocalView.current
    DisposableEffect(e.corriendo) { vista.keepScreenOn = e.corriendo; onDispose { vista.keepScreenOn = false } }
    LaunchedEffect(e.lineas.size) { if (e.lineas.isNotEmpty()) lista.scrollToItem(e.lineas.lastIndex) }

    // Algún motor listo (el del gerente o uno de respaldo, igual que en la app)
    // Motores listos para cada papel (Nano no maneja herramientas: no sirve de gerente)
    val conHerramientas = cfg?.let { k -> listOf(Motor.LOCAL, Motor.GRATIS, Motor.CLAUDE).filter { k.listo(it) } } ?: emptyList()
    val paraTexto = conHerramientas + Motor.NANO
    val listo = conHerramientas.isNotEmpty()
    var mGerente by remember { mutableStateOf<Motor?>(null) }
    var mDuena by remember { mutableStateOf<Motor?>(null) }
    var mAnuncios by remember { mutableStateOf<Motor?>(null) }
    LaunchedEffect(cfg) {
        val k = cfg ?: return@LaunchedEffect
        if (mGerente !in conHerramientas) mGerente = k.gerente.takeIf { it in conHerramientas } ?: conHerramientas.firstOrNull()
        if (mDuena !in paraTexto) mDuena = (listOf(Motor.LOCAL, k.anuncios, Motor.GRATIS).firstOrNull { it in conHerramientas }) ?: conHerramientas.firstOrNull()
        if (mAnuncios !in paraTexto) mAnuncios = k.anuncios.takeIf { k.listo(it) } ?: conHerramientas.firstOrNull()
    }
    // Antes de empezar la pantalla se desplaza (en teléfonos pequeños el botón quedaba fuera de la vista)
    val desplazar = if (e.lineas.isEmpty()) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(Modifier.fillMaxSize().then(desplazar).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader("Prueba beta", "Simulación de ${dias} días")
        if (!e.corriendo && e.zip == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 7, 15).forEach { n -> FilterChip(dias == n, { dias = n }, { Text("$n días") }) }
            }
            Button({ confirmar = true }, Modifier.fillMaxWidth().height(52.dp), enabled = listo,
                colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Empezar la prueba de $dias días", fontWeight = FontWeight.SemiBold) }
            if (listo) {
                Text("Quién hace cada papel", fontWeight = FontWeight.SemiBold, color = Kls.Texto)
                EleccionMotor("Gerente (la IA que se prueba)", conHerramientas, mGerente) { mGerente = it }
                EleccionMotor("Dueña simulada (la que escribe y responde)", paraTexto, mDuena) { mDuena = it }
                EleccionMotor("Anuncios del Estudio", paraTexto, mAnuncios) { mAnuncios = it }
                if (mGerente != null && mGerente == mDuena) Text("La dueña y el gerente usan la misma IA: sirve, pero con dos distintas la prueba es más realista.", color = Kls.Gris, fontSize = 12.sp)
            }
            if (cfg != null && !listo) Text("No hay ningún motor de IA en la nube o en la PC listo. Configura uno en Ajustes → Inteligencia artificial (Gemini Nano no sirve para el gerente).", color = Kls.NoTexto, fontSize = 13.sp)
            Text("El gerente trabaja ${dias} días seguidos con su motor de verdad y otra conversación, con el mismo motor, hace de dueña: " +
                "pide horas libres, agenda citas, avisa de una clienta que no viene, pide anuncios y prueba casos difíciles. " +
                "El reloj salta de evento en evento. Al final queda un .zip con las conversaciones, la bitácora y los anuncios.",
                color = Kls.Gris, fontSize = 14.sp)
            InfoBox(BoxKind.NOTA, "Cuota", "Gasta cuota de los motores elegidos (unos 150 a 250 pedidos en 15 días). Mientras corre, el gerente y los anuncios de la app usan lo elegido aquí; al terminar vuelven los de Ajustes.")
            InfoBox(BoxKind.ALERTA, "Borra la demostración", "La prueba recarga la demostración al empezar y al terminar. Tus datos reales no se tocan.")
        }

        if (e.corriendo || e.zip != null || e.error != null) {
            Text(e.fecha.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold, color = Kls.Texto)
            LinearProgressIndicator({ e.progreso }, Modifier.fillMaxWidth().height(8.dp), color = Kls.Oro, trackColor = Kls.Linea)
            Text("${(e.progreso * 100).toInt()} % · ${e.paso}", color = Kls.Gris, fontSize = 13.sp)
        }
        e.error?.let { InfoBox(BoxKind.ALERTA, "Se detuvo", it) }
        if (!e.corriendo && e.zip != null) {
            InfoBox(BoxKind.IDEA, "Prueba terminada", "OK: ${e.ok} · Fallos: ${e.fallos} · Revisar: ${e.revisar}" +
                (e.enDescargas?.let { "\nGuardada en $it" } ?: ""))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    val f = e.zip ?: return@Button
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, "Enviar la prueba"))
                }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Compartir .zip") }
                OutlinedButton({ Simulador.estado.value = Simulador.Estado() }) { Text("Otra prueba") }
            }
        }
        if (e.corriendo) OutlinedButton({ Simulador.cancelar() }, Modifier.fillMaxWidth()) { Text("Detener") }

        if (e.lineas.isNotEmpty()) {
            Text("Bitácora en vivo", fontWeight = FontWeight.SemiBold, color = Kls.Texto)
            LazyColumn(Modifier.fillMaxWidth().weight(1f).background(Kls.AzulProfundo, RoundedCornerShape(10.dp)).padding(10.dp), state = lista) {
                items(e.lineas) { l -> Text(l, color = Kls.Arena, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp) }
            }
        }
    }

    if (confirmar) ConfirmDialog("¿Empezar la prueba?", "Se recarga la demostración, el reloj de la app se adelanta $dias días mientras corre y gasta cuota de la IA. Deja el teléfono conectado y con internet.",
        "Empezar", { confirmar = false }) { confirmar = false; 
        val g = mGerente; val d = mDuena; val a = mAnuncios
        Simulador.iniciar(ctx, c, dias, if (g != null && d != null && a != null) Simulador.Motores(g, d, a) else null) }
}

private fun corto(m: Motor) = when (m) { Motor.LOCAL -> "Tu PC"; Motor.GRATIS -> "Gratis (nube)"; Motor.CLAUDE -> "Claude"; Motor.NANO -> "Gemini Nano" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EleccionMotor(titulo: String, opciones: List<Motor>, actual: Motor?, onElegir: (Motor) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titulo, color = Kls.Gris, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            opciones.forEach { m -> FilterChip(actual == m, { onElegir(m) }, { Text(corto(m)) }) }
        }
    }
}
