package com.klsbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ui.components.EmptyState

@Composable private fun P(t: String) = EmptyState(t)
@Composable fun DashboardScreen(c: AppContainer, nav: NavHostController) = P("Panel general")
@Composable fun AgendaScreen(c: AppContainer) = P("Agenda")
@Composable fun ClientsScreen(c: AppContainer, nav: NavHostController) = P("Clientas")
@Composable fun SalesScreen(c: AppContainer) = P("Ventas")
@Composable fun PendingScreen(c: AppContainer, nav: NavHostController) = P("Pendientes")
@Composable fun InventoryScreen(c: AppContainer) = P("Inventario")
@Composable fun FinanceScreen(c: AppContainer) = P("Finanzas")
@Composable fun RetentionScreen(c: AppContainer) = P("Retención")
@Composable fun RouteScreen(c: AppContainer, nav: NavHostController) = P("Ruta")
@Composable fun ServicesScreen(c: AppContainer) = P("Servicios")
@Composable fun ReportsScreen(c: AppContainer) = P("Reportes")
@Composable fun InvestmentScreen(c: AppContainer) = P("Inversión")
@Composable fun TeamScreen(c: AppContainer) = P("Equipo")
@Composable fun MarketScreen(c: AppContainer) = P("Mercado")
@Composable fun GlossaryScreen() = P("Glosario")
@Composable fun HistorialScreen(c: AppContainer, nav: NavHostController) = P("Historial")
@Composable fun SettingsScreen(c: AppContainer) = P("Ajustes")
@Composable fun EtapaScreen(c: AppContainer, n: Int) = P("Etapa $n")
@Composable fun ClientDetailScreen(c: AppContainer, id: Long, nav: NavHostController) = P("Clienta $id")
@Composable fun VolverAtrasScreen(c: AppContainer) = P("Volver atrás")
