package com.klsbeauty.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

enum class Seccion(val titulo: String, val sub: String) {
    DIARIO("Todos los días", "Lo que usas con cada clienta"),
    SEMANAL("Cada semana", "1 o 2 veces por semana"),
    MENSUAL("Cada mes o menos", "Planeación y ajustes del negocio"),
    APOYO("", "")
}

enum class Destino(val route: String, val titulo: String, val icono: ImageVector, val seccion: Seccion, val corto: String = "") {
    INICIO("inicio", "Panel general", Icons.Filled.Dashboard, Seccion.DIARIO, "Inicio"),
    AGENDA("agenda", "Agenda", Icons.Filled.Event, Seccion.DIARIO),
    CLIENTAS("clientas", "Clientas", Icons.Filled.Face, Seccion.DIARIO),
    VENTAS("ventas", "Ventas", Icons.Filled.PointOfSale, Seccion.DIARIO),
    PENDIENTES("pendientes", "Pendientes", Icons.Filled.TaskAlt, Seccion.DIARIO),
    GERENTE("gerente", "Gerente IA", Icons.Filled.SmartToy, Seccion.DIARIO),
    INVENTARIO("inventario", "Inventario", Icons.Filled.Inventory, Seccion.SEMANAL),
    FINANZAS("finanzas", "Finanzas", Icons.Filled.AccountBalanceWallet, Seccion.SEMANAL),
    RETENCION("retencion", "Retención GRR / NRR", Icons.Filled.Loyalty, Seccion.SEMANAL),
    ESTUDIO("estudio", "Estudio de marca", Icons.Filled.Campaign, Seccion.SEMANAL),
    ESTRATEGIAS("estrategias", "Estrategias", Icons.Filled.ViewKanban, Seccion.SEMANAL),
    MEMBRESIAS("membresias", "Membresías", Icons.Filled.CardMembership, Seccion.SEMANAL),
    RUTA("ruta", "Ruta del negocio", Icons.Filled.Flag, Seccion.MENSUAL),
    SERVICIOS("servicios", "Servicios y precios", Icons.Filled.Spa, Seccion.MENSUAL),
    REPORTES("reportes", "Reportes PDF", Icons.Filled.PictureAsPdf, Seccion.MENSUAL),
    INVERSION("inversion", "Inversión", Icons.Filled.Savings, Seccion.MENSUAL),
    EQUIPO("equipo", "Equipo", Icons.Filled.Groups, Seccion.MENSUAL),
    MERCADO("mercado", "Mercado y mano de obra", Icons.Filled.Storefront, Seccion.MENSUAL),
    GLOSARIO("glosario", "Glosario", Icons.Filled.Book, Seccion.APOYO),
    HISTORIAL("historial", "Historial de cambios", Icons.Filled.History, Seccion.APOYO),
    AJUSTES("ajustes", "Ajustes y backups", Icons.Filled.Settings, Seccion.APOYO);

    val etiquetaCorta get() = corto.ifEmpty { titulo }

    companion object {
        val barra = listOf(INICIO, AGENDA, CLIENTAS, VENTAS, PENDIENTES)
    }
}
