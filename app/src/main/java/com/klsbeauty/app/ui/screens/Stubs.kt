package com.klsbeauty.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ui.components.EmptyState

@Composable private fun P(t: String) = EmptyState(t)
@Composable fun DashboardScreen(c: AppContainer, nav: NavHostController) = P("Panel general")
@Composable fun ReportsScreen(c: AppContainer) = P("Reportes")
@Composable fun HistorialScreen(c: AppContainer, nav: NavHostController) = P("Historial")
@Composable fun SettingsScreen(c: AppContainer) = P("Ajustes")
@Composable fun VolverAtrasScreen(c: AppContainer) = P("Volver atrás")
