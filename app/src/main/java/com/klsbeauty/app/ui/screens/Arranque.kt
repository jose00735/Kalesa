package com.klsbeauty.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.*
import com.klsbeauty.app.data.Aclarar
import com.klsbeauty.app.data.Adopcion
import com.klsbeauty.app.data.Demo
import com.klsbeauty.app.data.db.NotaGerente
import com.klsbeauty.app.data.db.SolicitudEntity
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import com.klsbeauty.app.ui.theme.Pinyon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** Ruta para abrir el chat del gerente con un primer mensaje de la dueña. */
fun rutaChat(mensaje: String) = "gerente?tab=1&inicio=${Uri.encode(mensaje)}"

const val MSG_RECORRIDO = "Hagamos el recorrido: cuéntame cómo ves el negocio hoy y repasemos lo que todavía no tienes claro."
const val MSG_SEGUIR = "Sigamos con lo que queda por aclarar."

// ---------------------------------------------------------------- Arranque (primer inicio)

/**
 * Primer inicio: 1) conectar al gerente con un motor de IA, 2) contarle en qué punto está el negocio,
 * 3) empezar. En cada paso, discreto abajo, se puede pedir una demostración con un negocio inventado.
 */
@Composable
fun ArranqueScreen(c: AppContainer, onListo: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    val s by c.settings.settings.collectAsState(initial = com.klsbeauty.app.data.BusinessSettings())
    var paso by remember { mutableIntStateOf(1) }
    var asistente by remember { mutableStateOf<Motor?>(null) }
    var demo by remember { mutableStateOf(false) }
    var nombre by remember(s.businessName) { mutableStateOf(s.businessName) }
    var ciudad by remember(s.city) { mutableStateOf(s.city) }
    var etapa by remember { mutableStateOf("") }
    val logo = remember { ctx.assets.open("marca/logo_azul.png").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }
    val conectado = listOf(Motor.GRATIS, Motor.LOCAL, Motor.CLAUDE).firstOrNull { cfg.listo(it) }

    fun usar(m: Motor) = scope.launch {
        c.ia.modo(ModoIa.GERENTE); c.ia.motorGerente(m)
        if (m != Motor.LOCAL) c.ia.motorAnuncios(m)
    }

    Column(Modifier.fillMaxSize().background(Kls.Fondo).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(logo, "Kalesa Belleza Integral", Modifier.width(130.dp))
        LinearProgressIndicator(progress = { paso / 3f }, color = Kls.Oro, trackColor = Kls.Arena, modifier = Modifier.fillMaxWidth())
        Text("Paso $paso de 3", color = Kls.Gris, fontSize = 12.sp)
        when (paso) {
            1 -> {
                Text("Conecta a tu gerente", style = MaterialTheme.typography.headlineSmall, color = Kls.Azul, textAlign = TextAlign.Center)
                Text("Tu gerente revisa el negocio, te pide lo importante y te acompaña a usar la app. Primero necesita un motor de inteligencia artificial.",
                    color = Kls.Gris, textAlign = TextAlign.Center, fontSize = 14.sp)
                OpcionMotor("Gratis en la nube", "Recomendado para empezar: Gemini, Groq u OpenRouter, sin tarjeta.", cfg.listo(Motor.GRATIS)) { asistente = Motor.GRATIS }
                OpcionMotor("Tu PC (Estación Kalesa)", "Gratis y privado; la PC debe estar encendida.", cfg.listo(Motor.LOCAL)) { asistente = Motor.LOCAL }
                OpcionMotor("Claude", "El más capaz; se paga por uso.", cfg.listo(Motor.CLAUDE)) { asistente = Motor.CLAUDE }
                Button(onClick = { conectado?.let { usar(it) }; paso = 2 }, enabled = conectado != null, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul, contentColor = Kls.OroBrillo), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(if (conectado != null) "Seguir con ${conectado.titulo}" else "Conecta uno para seguir", fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = { paso = 2 }) { Text("Lo conecto después (solo reglas fijas)", color = Kls.Gris, fontSize = 13.sp) }
            }
            2 -> {
                Text("Cuéntame de tu negocio", style = MaterialTheme.typography.headlineSmall, color = Kls.Azul, textAlign = TextAlign.Center)
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre del negocio") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ciudad, { ciudad = it }, label = { Text("Ciudad") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                Text("¿En qué punto estás?", fontWeight = FontWeight.Medium, color = Kls.Azul, modifier = Modifier.fillMaxWidth())
                listOf("Todavía no abro: estoy preparando el salón", "Ya abrí y estoy arrancando", "Ya tengo clientas fijas y quiero crecer").forEach { e ->
                    Opcion(e, "", etapa == e) { etapa = e }
                }
                Button(onClick = {
                    scope.launch {
                        c.settings.save(s.copy(businessName = nombre.trim().ifBlank { s.businessName }, city = ciudad.trim().ifBlank { s.city }))
                        if (etapa.isNotBlank()) c.settings.setEtapa(etapa)
                        paso = 3
                    }
                }, shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul, contentColor = Kls.OroBrillo),
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Continuar", fontWeight = FontWeight.SemiBold) }
                TextButton(onClick = { paso = 1 }) { Text("Atrás", color = Kls.Gris) }
            }
            else -> {
                Text("Listo para empezar", style = MaterialTheme.typography.headlineSmall, color = Kls.Azul, textAlign = TextAlign.Center)
                Text("Tu belleza, nuestra pasión", fontFamily = Pinyon, fontSize = 24.sp, color = Kls.Oro)
                KlsCard {
                    Text("Lo que viene", fontWeight = FontWeight.Medium, color = Kls.Azul)
                    Text("• Tu gerente te hace un recorrido: cómo está el negocio hoy y la lista de lo que todavía no tiene claro.", fontSize = 14.sp)
                    Text("• Eliges si hablan de todo o empiezan por algunos temas. Siempre te dice qué queda por aclarar.", fontSize = 14.sp)
                    Text("• Cada vez que abras la app, el panel te muestra lo que te pidió y lo pendiente.", fontSize = 14.sp)
                }
                Button(onClick = {
                    scope.launch {
                        c.settings.setArranque(true); c.settings.setRecorrido(true)
                        Aclarar.revisar(c); onListo()
                    }
                }, shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul, contentColor = Kls.OroBrillo),
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Empezar", fontWeight = FontWeight.SemiBold) }
                TextButton(onClick = { paso = 2 }) { Text("Atrás", color = Kls.Gris) }
            }
        }
        Spacer(Modifier.height(8.dp))
        // Discreto a propósito: quien quiere mirar antes de comprometerse lo encuentra; el camino normal es el de arriba.
        Text("¿Prefieres ver primero cómo se vería funcionando?", color = Kls.Gris, fontSize = 12.sp,
            modifier = Modifier.clickable { demo = true }.padding(8.dp))
    }

    when (asistente) {
        Motor.GRATIS -> AsistenteGratis(onDismiss = { asistente = null }) { n, s, k, cat -> scope.launch { c.ia.gratisAgregar(n, s, k, cat); usar(Motor.GRATIS) } }
        Motor.LOCAL -> EmparejarDialog(onDismiss = { asistente = null }) { u, t, n -> scope.launch { c.ia.local(u, t, n); usar(Motor.LOCAL) } }
        Motor.CLAUDE -> AsistenteClaude(onDismiss = { asistente = null }) { k, m -> scope.launch { c.ia.claude(k, m); usar(Motor.CLAUDE) } }
        else -> {}
    }
    if (demo) DemoDialog(c, onDismiss = { demo = false }) { onListo() }
}

@Composable
private fun OpcionMotor(titulo: String, detalle: String, listo: Boolean, onClick: () -> Unit) {
    KlsCard(onClick = if (listo) null else onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titulo, fontWeight = FontWeight.Medium, color = Kls.Azul)
                Text(detalle, color = Kls.Gris, fontSize = 12.sp)
            }
            if (listo) Tag("Conectado ✓", TagKind.OK) else Text("Conectar", color = Kls.Oro, fontWeight = FontWeight.Medium)
        }
    }
}

// ---------------------------------------------------------------- Demostración

/** Explica la demostración y la carga. Si había datos reales, antes se guarda un backup automático. */
@Composable
fun DemoDialog(c: AppContainer, onDismiss: () -> Unit, onCargada: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cargando by remember { mutableStateOf(false) }
    val reales by produceState(false) { value = Demo.hayDatosReales(c) }
    AlertDialog(
        onDismissRequest = { if (!cargando) onDismiss() }, containerColor = Kls.Tarjeta,
        title = { Text("Ver una demostración", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cargo un salón inventado que lleva seis meses abierto y hoy está en su punto de equilibrio: ya cubre todos sus gastos, arriendo incluido. Verás clientas, ventas, agenda, inventario, una membresía y al gerente trabajando.")
                Text("Todo es de prueba. Cuando quieras, dile al gerente «ahora sí vamos con lo real» o usa Ajustes → Demostración: se borra lo inventado y empiezas con tu negocio.", color = Kls.Gris, fontSize = 13.sp)
                if (reales) InfoBox(BoxKind.ALERTA, "Tienes datos guardados", "La demostración los reemplaza. Antes guardo un backup automático para que puedas restaurarlo en Ajustes → Backups.")
                if (cargando) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Kls.Oro)
                    Spacer(Modifier.width(8.dp)); Text("Armando el negocio de prueba…", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !cargando, onClick = {
                cargando = true
                scope.launch {
                    val r = runCatching { Demo.cargar(c) }
                    cargando = false
                    r.onSuccess { b -> toast(ctx, if (b != null) "Demostración lista · backup guardado: $b" else "Demostración lista"); onDismiss(); onCargada() }
                        .onFailure { toast(ctx, "No se pudo cargar: ${it.message}") }
                }
            }) { Text("Cargar la demostración", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(enabled = !cargando, onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}

/** Confirmación para salir de la demostración y empezar con el negocio real. */
@Composable
fun SalirDemoDialog(c: AppContainer, onDismiss: () -> Unit, onListo: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var trabajando by remember { mutableStateOf(false) }
    val backup by c.settings.demoBackup.collectAsState(initial = "")
    AlertDialog(
        onDismissRequest = { if (!trabajando) onDismiss() }, containerColor = Kls.Tarjeta,
        title = { Text("Empezar con tu negocio real", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Se borran las clientas, ventas, citas y pedidos de prueba. Quedan las plantillas del manual, tu usuario y la conexión de la IA. El gerente arranca el recorrido con tu negocio.")
                if (backup.isNotBlank()) Text("Tus datos de antes de la demostración están en el backup «$backup» (Ajustes → Backups).", color = Kls.Gris, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !trabajando, onClick = {
                trabajando = true
                scope.launch { Demo.salir(c); trabajando = false; toast(ctx, "Listo: empezamos con tu negocio real"); onDismiss(); onListo() }
            }) { Text(if (trabajando) "Borrando…" else "Borrar y empezar", color = Kls.NoTexto, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(enabled = !trabajando, onClick = onDismiss) { Text("Seguir viendo", color = Kls.Gris) } }
    )
}

// ---------------------------------------------------------------- Recorrido

/** Foto del negocio hoy, en frases cortas (sin IA). */
suspend fun estadoNegocio(c: AppContainer): List<String> {
    val r = c.repo
    val s = c.settings.current()
    val servicios = r.services.list(); val visitas = r.visits.list(); val fijos = r.fixedCosts.list()
    val m = Metrics.month(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy()), visitas, servicios.associateBy { it.id }, fijos, r.expenses.all().first(), s, r.staff.list().count { it.active })
    val mc = if (m.ventas > 0) m.mcPct else Metrics.catalogMarginPct(servicios, s.variableCostPct)
    val pe = Metrics.breakEven(Metrics.fixedTotal(fijos), mc)
    val clientas = r.clients.list()
    val ahora = com.klsbeauty.app.Reloj.ms()
    val citas = r.appointments.all().first().count { it.startMillis in ahora..(ahora + 7 * 86_400_000L) && it.status != "Cancelada" }
    val pedir = r.products.list().count { Metrics.stockStatus(it) != StockStatus.OK }
    return buildList {
        if (c.settings.demo.first()) add("Estás en la demostración: todo lo que ves es inventado.")
        val hoy = com.klsbeauty.app.Reloj.hoy()
        val ritmo = pe * (hoy.dayOfMonth - 1).coerceAtLeast(1) / hoy.lengthOfMonth()
        add(if (m.ventas > 0) "Ventas del mes: ${Fmt.money(m.ventas)}, el ${(m.ventas * 100 / ritmo.coerceAtLeast(1.0)).toInt()} % de lo que toca a esta altura para cubrir los gastos (punto de equilibrio: ${Fmt.money(pe)} al mes)."
            else "Este mes no hay ventas registradas. Tu punto de equilibrio es ${Fmt.money(pe)} al mes.")
        val pasado = Metrics.month(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy()).minusMonths(1), visitas, servicios.associateBy { it.id }, fijos, r.expenses.all().first(), s, r.staff.list().count { it.active })
        if (pasado.ventas > 0) add("El mes pasado: ${Fmt.money(pasado.ventas)} · utilidad ${Fmt.money(pasado.utilidad)}.")
        if (clientas.isEmpty()) add("Todavía no hay clientas registradas.")
        else Metrics.clientStats(clientas, visitas, s).let { st ->
            add("${clientas.size} clientas: ${st.count { it.status == ClientStatus.ACTIVA }} activas y ${st.count { it.status == ClientStatus.RIESGO }} en riesgo.")
        }
        add(if (citas == 0) "No hay citas en los próximos 7 días." else "$citas citas en los próximos 7 días.")
        if (pedir > 0) add("$pedir productos por pedir en el inventario.")
        add(resumenRuta(c).first + ".")
    }
}

/** El recorrido inicial: estado del negocio, lo que el gerente no tiene claro y por dónde empezar. */
@Composable
fun RecorridoDialog(c: AppContainer, nav: NavHostController, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    val temas by rememberFlow(emptyList<NotaGerente>()) { c.repo.notas.abiertas(Aclarar.TIPO) }
    val estado by produceState(emptyList<String>()) { Aclarar.revisar(c); value = estadoNegocio(c) }
    val marcados = remember { mutableStateListOf<Long>() }
    val ia = cfg.modo != ModoIa.APAGADO && cfg.listo(cfg.gerente)
    fun terminar(ruta: String?) = scope.launch {
        c.settings.setRecorrido(false); onDismiss()
        ruta?.let { nav.navigate(it) }
    }
    AlertDialog(
        onDismissRequest = {}, containerColor = Kls.Tarjeta,
        title = { Text("Recorrido con tu gerente", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ASÍ ESTÁ HOY", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                if (estado.isEmpty()) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Kls.Oro)
                estado.forEach { Text("• $it", fontSize = 14.sp, color = Kls.Texto) }
                HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 4.dp))
                Text("LO QUE TODAVÍA NO TENGO CLARO (${temas.size})", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                if (temas.isEmpty()) Text("Nada por ahora: los datos ya me dicen lo que necesito.", color = Kls.Gris, fontSize = 13.sp)
                Text(if (ia) "Marca los temas por los que quieres empezar, o hablemos de todo." else "Toca un tema para ir a donde se completa. Con la IA conectada lo conversamos.",
                    color = Kls.Gris, fontSize = 12.sp)
                temas.forEach { n ->
                    val t = Aclarar.tema(n.texto)
                    Row(Modifier.fillMaxWidth().clickable {
                        if (ia) { if (n.id in marcados) marcados.remove(n.id) else marcados.add(n.id) } else t?.let { terminar(it.ruta) }
                    }.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                        if (ia) Checkbox(n.id in marcados, { on -> if (on) marcados.add(n.id) else marcados.remove(n.id) }, colors = CheckboxDefaults.colors(checkedColor = Kls.Azul))
                        Column(Modifier.weight(1f).padding(top = if (ia) 12.dp else 0.dp)) {
                            Text(n.texto, fontWeight = FontWeight.Medium, color = Kls.Texto)
                            t?.let { Text(it.porque, color = Kls.Gris, fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (ia) TextButton(onClick = {
                val elegidos = temas.filter { it.id in marcados }.map { it.texto }
                terminar(rutaChat(if (elegidos.isEmpty()) MSG_RECORRIDO else
                    "Hagamos el recorrido empezando por: ${elegidos.joinToString(", ")}. Luego seguimos con lo demás."))
            }) { Text(if (marcados.isEmpty()) "Hablemos de todo" else "Empezar por ${marcados.size}", color = Kls.Azul, fontWeight = FontWeight.Bold) }
            else TextButton(onClick = { terminar("ajustes/ia") }) { Text("Conectar a mi gerente", color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { terminar(null) }) { Text("Lo veo después", color = Kls.Gris) } }
    )
}

// ---------------------------------------------------------------- Aviso del gerente en el panel

/** Lo que hay del gerente: pedidos pendientes, su última nota, temas por aclarar y secciones olvidadas. */
data class AvisoGerente(
    val pedidos: List<SolicitudEntity>, val nota: NotaGerente?, val aclarar: List<NotaGerente>,
    val atrasos: List<Adopcion.Atraso>, val cuota: String?
) {
    val hayAlgo get() = pedidos.isNotEmpty() || aclarar.isNotEmpty() || atrasos.isNotEmpty()
    /** Momento de lo más nuevo: si es posterior a lo último visto, el aviso vuelve a saltar. */
    val novedad get() = maxOf(pedidos.maxOfOrNull { it.creada } ?: 0L, nota?.at ?: 0L)
    val resumen get() = listOfNotNull(
        pedidos.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "pedido" else "pedidos"}" },
        aclarar.size.takeIf { it > 0 }?.let { "$it por aclarar" },
        atrasos.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "sección olvidada" else "secciones olvidadas"}" }
    ).joinToString(" · ").ifBlank { "Todo al día ✓" }
}

@Composable
fun rememberAviso(c: AppContainer): AvisoGerente? {
    val pedidos by rememberFlow(emptyList<SolicitudEntity>()) { c.repo.solicitudes.pendientesLista() }
    val nota by rememberFlow<NotaGerente?>(null) { c.repo.notas.ultima() }
    val aclarar by rememberFlow(emptyList<NotaGerente>()) { c.repo.notas.abiertas(Aclarar.TIPO) }
    val extra by produceState<Pair<List<Adopcion.Atraso>, String?>?>(null, pedidos.size) {
        Aclarar.revisar(c)
        value = c.uso.atrasadas() to runCatching { calcularCuota(c).frase() }.getOrNull()
    }
    val e = extra ?: return null
    return AvisoGerente(pedidos, nota, aclarar, e.first, e.second)
}

/** Tarjeta fija arriba del panel: resume lo del gerente y abre el aviso. */
@Composable
fun TarjetaGerente(a: AvisoGerente, onClick: () -> Unit) {
    KlsCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tu gerente", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                Text(a.resumen, color = if (a.hayAlgo) Kls.Texto else Kls.OkTexto, fontSize = 13.sp)
            }
            Text("Ver ›", color = Kls.Oro, fontWeight = FontWeight.Medium)
        }
    }
}

/** El diálogo que salta en el panel con lo último del gerente. */
@Composable
fun AvisoGerenteDialog(c: AppContainer, a: AvisoGerente, nav: NavHostController, onDismiss: () -> Unit) {
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    var abierta by remember { mutableStateOf<SolicitudEntity?>(null) }
    val ia = cfg.modo != ModoIa.APAGADO && cfg.listo(cfg.gerente)
    fun ir(ruta: String) { onDismiss(); nav.navigate(ruta) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Tu gerente te dejó…", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                a.cuota?.let { Text("🎯 $it", fontSize = 14.sp) }
                if (a.pedidos.isNotEmpty()) {
                    Text("LO QUE TE PIDIÓ", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                    a.pedidos.take(5).forEach { s ->
                        Row(Modifier.fillMaxWidth().clickable { abierta = s }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.titulo, Modifier.weight(1f), fontSize = 14.sp, color = if (s.tipo == SolicitudEntity.REAL) Kls.NoTexto else Kls.Texto)
                            Spacer(Modifier.width(6.dp))
                            Tag(if (s.prioridad == 1) "Urgente" else tipoTexto(s.tipo), if (s.prioridad == 1) TagKind.NO else TagKind.ALERTA)
                        }
                    }
                    if (a.pedidos.size > 5) Text("y ${a.pedidos.size - 5} más en Pedidos", color = Kls.Gris, fontSize = 12.sp)
                }
                a.nota?.takeIf { com.klsbeauty.app.Reloj.ms() - it.at < 7 * 86_400_000L }?.let { n ->
                    Text("LO ÚLTIMO QUE ANOTÓ", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                    Text(n.texto, fontSize = 13.sp, color = Kls.Gris, maxLines = 4)
                }
                if (a.aclarar.isNotEmpty()) {
                    Text("POR ACLARAR (${a.aclarar.size})", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                    Text(a.aclarar.take(3).joinToString(" · ") { it.texto } + if (a.aclarar.size > 3) "…" else "", fontSize = 13.sp)
                    if (ia) OutlinedButton(onClick = { ir(rutaChat(MSG_SEGUIR)) }) { Text("Seguir aclarando", color = Kls.Azul) }
                }
                if (a.atrasos.isNotEmpty()) {
                    Text("PARA QUE LE SAQUES PROVECHO A LA APP", color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp)
                    a.atrasos.take(2).forEach { t ->
                        Column(Modifier.fillMaxWidth().clickable { ir(t.meta.ruta) }.padding(vertical = 2.dp)) {
                            Text(t.frase, fontSize = 13.sp)
                            Text("Abrir ${t.meta.nombre} ›", color = Kls.Oro, fontSize = 12.sp)
                        }
                    }
                }
                if (!a.hayAlgo) Text("Todo al día. Buen trabajo ✨", color = Kls.OkTexto)
            }
        },
        confirmButton = { TextButton(onClick = { ir("gerente?tab=0&inicio=") }) { Text("Ver pedidos", color = Kls.Azul, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar", color = Kls.Gris) } }
    )
    abierta?.let { s -> ResponderDialog(c, cfg, s, nav) { abierta = null } }
}
