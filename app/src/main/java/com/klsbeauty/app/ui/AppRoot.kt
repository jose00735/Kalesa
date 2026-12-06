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
                composable("estudio?promo={promo}", listOf(navArgument("promo") { type = NavType.LongType; defaultValue = 0L })) {
                    EstudioScreen(c, nav, it.arguments?.getLong("promo")?.takeIf { p -> p > 0 })
                }
            }
        }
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
