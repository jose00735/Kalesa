package com.klsbeauty.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ui.components.Coronita
import com.klsbeauty.app.ui.navigation.Destino
import com.klsbeauty.app.ui.navigation.Seccion
import com.klsbeauty.app.ui.screens.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight

private enum class Auth { LOADING, SETUP, LOGIN, IN }

@Composable
fun AppRoot(c: AppContainer) {
    var auth by remember { mutableStateOf(Auth.LOADING) }
    LaunchedEffect(Unit) { auth = if (c.auth.hasAdmin()) Auth.LOGIN else Auth.SETUP }
    when (auth) {
        Auth.LOADING -> Box(Modifier.fillMaxSize().background(Kls.Fondo), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Kls.Oro)
        }
        Auth.SETUP -> LoginScreen(c, true) { auth = Auth.IN }
        Auth.LOGIN -> LoginScreen(c, false) { auth = Auth.IN }
        Auth.IN -> ConArranque(c)
    }
}

/** En una instalación nueva (sin datos) primero va el arranque; quien ya tenía datos entra directo. */
@Composable
private fun ConArranque(c: AppContainer) {
    val hecho by c.settings.arranqueHecho.collectAsState(initial = false)
    var decidido by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(hecho) {
        decidido = when (hecho) {
            true -> true
            false -> null
            null -> if (c.repo.clients.list().isNotEmpty() || c.repo.visits.list().isNotEmpty()) { c.settings.setArranque(true); true } else false
        }
    }
    when (decidido) {
        null -> Box(Modifier.fillMaxSize().background(Kls.Fondo))
        false -> ArranqueScreen(c) { decidido = true }
        true -> MainScaffold(c)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MainScaffold(c: AppContainer) {
    val nav = rememberNavController()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val entrada by nav.currentBackStackEntryAsState()
    val ruta = entrada?.destination?.route ?: Destino.INICIO.route
    val actual = Destino.entries.firstOrNull { ruta == it.route || ruta.startsWith(it.route + "/") || ruta.startsWith(it.route + "?") }
    val demo by c.settings.demo.collectAsState(initial = false)
    var salirDemo by remember { mutableStateOf(false) }
    // Qué secciones se usan, para que el gerente acompañe la adopción de la app.
    LaunchedEffect(ruta) { c.uso.registrar(ruta) }
    val enBarra = actual in Destino.barra
    // Con el teclado abierto la barra de abajo se esconde, como en WhatsApp: todo el espacio es para escribir.
    val teclado = WindowInsets.isImeVisible

    fun ir(d: Destino) {
        nav.navigate(d.route) {
            popUpTo(Destino.INICIO.route) { saveState = true }
            launchSingleTop = true; restoreState = true
        }
        scope.launch { drawer.close() }
    }

    if (salirDemo) DemoSalida(c, nav) { salirDemo = false }
    // Prueba beta: la combinación de volumen (solo en la demostración) abre su pantalla.
    val pedirBeta by com.klsbeauty.app.beta.Simulador.pedirPantalla.collectAsState()
    LaunchedEffect(pedirBeta) {
        if (pedirBeta) { com.klsbeauty.app.beta.Simulador.pedirPantalla.value = false; nav.navigate("beta") { launchSingleTop = true } }
    }

    // El chat con el gerente, a mano desde cualquier pantalla (burbuja) y al tocar su notificación.
    val cfgIa by c.ia.config.collectAsState(initial = com.klsbeauty.app.ai.IaConfig())
    val chatVisible by com.klsbeauty.app.ai.ChatEnCurso.chatVisible.collectAsState()
    var chatAbierto by remember { mutableStateOf(false) }
    val pedirChat by com.klsbeauty.app.ai.ChatEnCurso.pedirAbrir.collectAsState()
    LaunchedEffect(pedirChat) { if (pedirChat) { com.klsbeauty.app.ai.ChatEnCurso.pedirAbrir.value = false; if (!chatVisible) chatAbierto = true } }
    // Huella antes de borrar (botones «Borrar» y borrados que pide el gerente en el chat).
    val ctxHuella = androidx.compose.ui.platform.LocalContext.current
    val pedidoHuella by com.klsbeauty.app.auth.Huella.pedido.collectAsState()
    val alFrenteHuella by com.klsbeauty.app.ai.ChatEnCurso.appAlFrente.collectAsState()
    var mostrado by remember { mutableStateOf<com.klsbeauty.app.auth.Huella.Pedido?>(null) }
    var sinBloqueo by remember { mutableStateOf<com.klsbeauty.app.auth.Huella.Pedido?>(null) }
    LaunchedEffect(pedidoHuella, alFrenteHuella) {
        val p = pedidoHuella ?: return@LaunchedEffect
        // El PIN del teléfono abre otra pantalla y la app pasa por segundo plano: no volver a pedirlo.
        if (!alFrenteHuella || mostrado === p) return@LaunchedEffect
        mostrado = p
        val act = com.klsbeauty.app.auth.Biometric.findActivity(ctxHuella)
        fun fin(ok: Boolean) { p.responder(ok); com.klsbeauty.app.auth.Huella.pedido.compareAndSet(p, null) }
        if (act != null && com.klsbeauty.app.auth.Huella.haySeguridad(ctxHuella)) com.klsbeauty.app.auth.Huella.mostrar(act, p, ::fin)
        else sinBloqueo = p
    }
    sinBloqueo?.let { p ->
        fun fin(ok: Boolean) { p.responder(ok); com.klsbeauty.app.auth.Huella.pedido.compareAndSet(p, null); sinBloqueo = null }
        AlertDialog(onDismissRequest = { fin(false) }, containerColor = Kls.Tarjeta,
            title = { Text(p.titulo, color = Kls.Azul) },
            text = { Text(p.detalle + "\n\nTu teléfono no tiene huella ni bloqueo de pantalla; actívalos en Ajustes del teléfono para proteger tus datos.") },
            confirmButton = { TextButton(onClick = { fin(true) }) { Text("Sí, borrar", color = Kls.NoTexto) } },
            dismissButton = { TextButton(onClick = { fin(false) }) { Text("Cancelar", color = Kls.Gris) } })
    }

    // Promoción armada en el chat: cierra el chat y va al Estudio de marca, donde el anuncio se crea a la vista.
    // Si la app estaba en segundo plano, espera a que vuelvas para que lo veas.
    val promoDelChat by com.klsbeauty.app.ai.ChatEnCurso.abrirEstudio.collectAsState()
    val appAlFrente by com.klsbeauty.app.ai.ChatEnCurso.appAlFrente.collectAsState()
    LaunchedEffect(promoDelChat, appAlFrente) {
        val id = promoDelChat ?: return@LaunchedEffect
        if (!appAlFrente) return@LaunchedEffect
        com.klsbeauty.app.ai.ChatEnCurso.abrirEstudio.value = null
        chatAbierto = false
        nav.navigate("estudio?promo=$id&auto=true") { launchSingleTop = true }
    }
    if (chatAbierto) {
        ModalBottomSheet(onDismissRequest = { chatAbierto = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Kls.Fondo) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.92f).imePadding()) {
                com.klsbeauty.app.ui.screens.GerenteChat(c, cfgIa)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Kls.Fondo) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Coronita(30.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Kalesa", style = MaterialTheme.typography.titleLarge, color = Kls.Azul)
                            Text("Belleza Integral", color = Kls.Gris, fontSize = 12.sp)
                        }
                    }
                    Seccion.entries.forEach { s ->
                        if (s.titulo.isNotEmpty()) {
                            Text(s.titulo.uppercase(), color = Kls.Oro, fontSize = 11.sp, letterSpacing = 2.sp,
                                modifier = Modifier.padding(start = 20.dp, top = 12.dp))
                            Text(s.sub, color = Kls.Gris, fontSize = 11.sp, modifier = Modifier.padding(start = 20.dp, bottom = 4.dp))
                        } else HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Kls.Linea)
                        Destino.entries.filter { it.seccion == s }.forEach { d ->
                            NavigationDrawerItem(
                                label = { Text(d.titulo) }, icon = { Icon(d.icono, null) },
                                selected = d == actual, onClick = { ir(d) },
                                colors = NavigationDrawerItemDefaults.colors(
                                    selectedContainerColor = Kls.Azul, selectedTextColor = Kls.OroBrillo,
                                    selectedIconColor = Kls.OroBrillo, unselectedContainerColor = Color0
                                ),
                                modifier = Modifier.padding(horizontal = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Kls.Fondo,
            topBar = { Column {
                TopAppBar(
                    title = { Text(actual?.titulo ?: titleFor(ruta), style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menú") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Kls.Fondo, titleContentColor = Kls.Azul,
                        navigationIconContentColor = Kls.Azul)
                )
                if (demo) Row(Modifier.fillMaxWidth().background(Kls.AlertaFondo).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Demostración · los datos son inventados", color = Kls.Azul, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { salirDemo = true }) { Text("Empezar en serio", color = Kls.Azul, fontSize = 13.sp) }
                }
            } },
            bottomBar = {
                if (!teclado) NavigationBar(containerColor = Kls.Azul) {
                    Destino.barra.forEach { d ->
                        NavigationBarItem(
                            selected = d == actual, onClick = { ir(d) },
                            icon = { Icon(d.icono, null) }, label = { Text(d.etiquetaCorta, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Kls.Azul, selectedTextColor = Kls.OroBrillo,
                                indicatorColor = Kls.OroBrillo, unselectedIconColor = Kls.Beige, unselectedTextColor = Kls.Beige
                            )
                        )
                    }
                }
            }
        ) { pad ->
            NavHost(nav, startDestination = Destino.INICIO.route, modifier = Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) {
                Destino.entries.forEach { d -> composable(d.route) { Pantalla(d, c, nav) } }
                composable("ruta/{n}", listOf(navArgument("n") { type = NavType.IntType })) {
                    EtapaScreen(c, it.arguments?.getInt("n") ?: 1)
                }
                composable("clienta/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                    ClientDetailScreen(c, it.arguments?.getLong("id") ?: 0L, nav)
                }
                composable("historial/volver") { VolverAtrasScreen(c) }
                composable("ajustes/ia") { IaSettingsScreen(c) }
                composable("beta") { PruebaBetaScreen(c) }
                composable("gerente?tab={tab}&inicio={inicio}", listOf(
                    navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("inicio") { type = NavType.StringType; defaultValue = "" })) {
                    GerenteScreen(c, nav, it.arguments?.getInt("tab") ?: 0, it.arguments?.getString("inicio")?.takeIf { m -> m.isNotBlank() })
                }
                composable("membresias?propuesta={propuesta}", listOf(navArgument("propuesta") { type = NavType.LongType; defaultValue = 0L })) {
                    MembresiasScreen(c, it.arguments?.getLong("propuesta")?.takeIf { p -> p > 0 })
                }
                composable("estudio?promo={promo}&auto={auto}", listOf(
                    navArgument("promo") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("auto") { type = NavType.BoolType; defaultValue = false })) {
                    EstudioScreen(c, nav, it.arguments?.getLong("promo")?.takeIf { p -> p > 0 }, auto = it.arguments?.getBoolean("auto") == true)
                }
            }
        }
    }
    if (!chatVisible && !teclado && cfgIa.modo != com.klsbeauty.app.ai.ModoIa.APAGADO) BurbujaChat { chatAbierto = true }
    }
}

/** Burbuja flotante del chat (se puede arrastrar): gira mientras el gerente responde y cuenta lo no leído. */
@Composable
private fun BurbujaChat(onAbrir: () -> Unit) {
    val pensando by com.klsbeauty.app.ai.ChatEnCurso.pensando.collectAsState()
    val sinLeer by com.klsbeauty.app.ai.ChatEnCurso.sinLeer.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val densidad = androidx.compose.ui.platform.LocalDensity.current
    // Dónde la dejaste (en dp): sobrevive a abrir el chat, a cambiar de pantalla y a cerrar la app.
    var desplazo by remember { mutableStateOf(PosicionBurbuja.leer(ctx)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Hasta dónde se mueve sin salirse de la pantalla (medido desde su lugar de inicio, abajo a la derecha).
        val izq = -(maxWidth - 60.dp - 16.dp).value
        val arriba = -(maxHeight - 60.dp - PosicionBurbuja.ABAJO).value
        val abajo = (PosicionBurbuja.ABAJO - 8.dp).value
        // Como las «cabezas de chat» de Messenger: la burbuja persigue al dedo con un resorte
        // (llega con un poquito de retraso y se pasa un pelín), y al soltarla brinca al borde más cercano.
        var arrastrando by remember { mutableStateOf(false) }
        val visible by androidx.compose.animation.core.animateOffsetAsState(
            androidx.compose.ui.geometry.Offset(desplazo.x.coerceIn(izq, 8f), desplazo.y.coerceIn(arriba, abajo)),
            androidx.compose.animation.core.spring(
                dampingRatio = if (arrastrando) 0.6f else 0.45f,
                stiffness = if (arrastrando) 600f else 300f),
            label = "burbuja")
        val escala by androidx.compose.animation.core.animateFloatAsState(
            if (arrastrando) 1.12f else 1f,
            androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 500f), label = "escala")
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = PosicionBurbuja.ABAJO)
            .offset(visible.x.dp, visible.y.dp)
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .pointerInput(izq, arriba, abajo) {
                detectDragGestures(
                    onDragStart = { arrastrando = true },
                    onDragEnd = {
                        arrastrando = false
                        // Se pega al lado más cercano (izquierda o derecha), a la altura donde la soltaste.
                        val lado = if (desplazo.x < izq / 2) izq + 16f else 0f // 16 dp de margen a cada lado
                        desplazo = androidx.compose.ui.geometry.Offset(lado, desplazo.y.coerceIn(arriba, abajo))
                        PosicionBurbuja.guardar(ctx, desplazo)
                    },
                    onDragCancel = { arrastrando = false },
                ) { cambio, d ->
                    cambio.consume()
                    desplazo = androidx.compose.ui.geometry.Offset(
                        (desplazo.x + with(densidad) { d.x.toDp().value }).coerceIn(izq, 8f),
                        (desplazo.y + with(densidad) { d.y.toDp().value }).coerceIn(arriba, abajo))
                }
            }
            .size(60.dp)) {
            Box(Modifier.fillMaxSize().shadow(6.dp, CircleShape).clip(CircleShape).background(Kls.Azul).clickable(onClick = onAbrir),
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Chat, "Chat con el gerente", tint = Kls.OroBrillo, modifier = Modifier.size(28.dp))
            }
            if (pensando) CircularProgressIndicator(Modifier.fillMaxSize(), color = Kls.OroBrillo, strokeWidth = 2.5.dp)
            if (sinLeer > 0) Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFFD93025)),
                contentAlignment = Alignment.Center) {
                Text(if (sinLeer > 9) "9+" else sinLeer.toString(), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** El lugar de la burbuja. Empieza por encima de los botones «Agregar» de las pantallas. */
object PosicionBurbuja {
    /** Distancia inicial al borde de abajo: barra de navegación (~80) + botón flotante (~72) + aire. */
    val ABAJO = 168.dp
    private var enMemoria: androidx.compose.ui.geometry.Offset? = null

    fun leer(ctx: android.content.Context): androidx.compose.ui.geometry.Offset = enMemoria ?: run {
        val p = ctx.getSharedPreferences("burbuja_chat", android.content.Context.MODE_PRIVATE)
        androidx.compose.ui.geometry.Offset(p.getFloat("x", 0f), p.getFloat("y", 0f)).also { enMemoria = it }
    }

    fun guardar(ctx: android.content.Context, o: androidx.compose.ui.geometry.Offset) {
        enMemoria = o
        ctx.getSharedPreferences("burbuja_chat", android.content.Context.MODE_PRIVATE).edit()
            .putFloat("x", o.x).putFloat("y", o.y).apply()
    }
}

@Composable
private fun DemoSalida(c: AppContainer, nav: NavHostController, onDismiss: () -> Unit) =
    SalirDemoDialog(c, onDismiss) { nav.navigate(Destino.INICIO.route) { popUpTo(0) } }

private val Color0 = androidx.compose.ui.graphics.Color.Transparent

private fun titleFor(ruta: String) = when {
    ruta.startsWith("ruta/") -> "Etapa"
    ruta.startsWith("clienta/") -> "Ficha de clienta"
    ruta == "historial/volver" -> "Volver atrás"
    ruta == "ajustes/ia" -> "Inteligencia artificial"
    ruta.startsWith("estudio?") -> "Estudio de marca"
    else -> "Kalesa"
}

@Composable
fun Pantalla(d: Destino, c: AppContainer, nav: NavHostController) {
    when (d) {
        Destino.INICIO -> DashboardScreen(c, nav)
        Destino.AGENDA -> AgendaScreen(c)
        Destino.CLIENTAS -> ClientsScreen(c, nav)
        Destino.VENTAS -> SalesScreen(c)
        Destino.PENDIENTES -> PendingScreen(c, nav)
        Destino.INVENTARIO -> InventoryScreen(c)
        Destino.FINANZAS -> FinanceScreen(c)
        Destino.RETENCION -> RetentionScreen(c, nav)
        Destino.RUTA -> RouteScreen(c, nav)
        Destino.SERVICIOS -> ServicesScreen(c)
        Destino.REPORTES -> ReportsScreen(c)
        Destino.INVERSION -> InvestmentScreen(c)
        Destino.EQUIPO -> TeamScreen(c)
        Destino.MERCADO -> MarketScreen(c)
        Destino.GLOSARIO -> GlossaryScreen()
        Destino.HISTORIAL -> HistorialScreen(c, nav)
        Destino.AJUSTES -> SettingsScreen(c, nav)
        Destino.GERENTE -> GerenteScreen(c, nav)
        Destino.ESTUDIO -> EstudioScreen(c, nav)
        Destino.ESTRATEGIAS -> TableroScreen(c)
        Destino.MEMBRESIAS -> MembresiasScreen(c)
    }
}
