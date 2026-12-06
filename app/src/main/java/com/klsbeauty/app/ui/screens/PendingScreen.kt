package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.IsoFields

enum class Periodo(val titulo: String) { HOY("Hoy"), SEMANA("Esta semana"), MES("Este mes") }

data class Rutina(val id: String, val periodo: Periodo, val titulo: String, val detalle: String, val destino: String? = null)
data class Pendiente(val id: String, val titulo: String, val detalle: String, val destino: String)

private val RUTINAS = listOf(
    Rutina("d_abrir", Periodo.HOY, "Bioseguridad al abrir", "Superficies desinfectadas, herramientas en bolsa sellada, canecas listas"),
    Rutina("d_fichas", Periodo.HOY, "Revisar la agenda y las fichas de las clientas de hoy", "Colores, forma, bebida favorita", "agenda"),
    Rutina("d_ventas", Periodo.HOY, "Registrar las ventas del día", "Alimenta finanzas, fichas y GRR/NRR", "ventas"),
    Rutina("d_esteril", Periodo.HOY, "Esterilizar herramientas y sacar residuos al cerrar", ""),
    Rutina("s_caja", Periodo.SEMANA, "Cierre de caja", "Ventas, gastos y saldo de la cuenta de Kalesa", "finanzas"),
    Rutina("s_conteo", Periodo.SEMANA, "Conteo rápido de inventario", "Usa los botones − y + del inventario", "inventario"),
    Rutina("s_redes", Periodo.SEMANA, "Planear 3 publicaciones e historias", "Antes y después, proceso, tendencias"),
    Rutina("s_historial", Periodo.SEMANA, "Revisar el historial de la semana", "¿Algún cambio sin nota o que no reconoces? Se puede deshacer", "historial"),
    Rutina("s_pauta", Periodo.SEMANA, "Poner pauta al reel que mejor funcionó", "Mujeres de 18 a 45 años a 3–5 km"),
    Rutina("m_sueldo", Periodo.MES, "Pagarte tu sueldo y repartir el excedente", "50 % reinversión · 30 % reserva · 20 % impuestos", "finanzas"),
    Rutina("m_pdf", Periodo.MES, "Generar el cierre mensual en PDF", "Último día del mes", "reportes"),
    Rutina("m_grr", Periodo.MES, "Revisar GRR, NRR y clientas perdidas", "", "retencion"),
    Rutina("m_mejora", Periodo.MES, "Escoger UNA mejora para el próximo mes", "Y medirla")
)

private fun clavePeriodo(p: Periodo, hoy: LocalDate = com.klsbeauty.app.Reloj.hoy()) = when (p) {
    Periodo.HOY -> hoy.toString()
    Periodo.SEMANA -> "${hoy.get(IsoFields.WEEK_BASED_YEAR)}-W${hoy.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
    Periodo.MES -> "${hoy.year}-${hoy.monthValue}"
}

private fun plural(n: Int, uno: String, varios: String) = if (n == 1) uno else varios

@Composable
fun PendingScreen(c: AppContainer, nav: NavHostController) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val hechas by c.settings.routineDone.collectAsState(initial = emptyMap())
    val ultimoBackup by c.settings.lastBackup.collectAsState(initial = 0L to "")
    val ahora = com.klsbeauty.app.Reloj.ms()
    val hoy = com.klsbeauty.app.Reloj.hoy()

    val auto = remember(b, ultimoBackup) {
        val l = mutableListOf<Pendiente>()
        val porCerrar = b.appointments.count { millisToDate(it.startMillis) == hoy && it.startMillis < ahora && it.status in listOf(Estado.PENDIENTE, Estado.CONFIRMADA) }
        if (porCerrar > 0) l += Pendiente("a_cerrar", "Cerrar $porCerrar ${plural(porCerrar, "cita de hoy", "citas de hoy")}", "Márcalas completadas para registrar la venta", "agenda")
        val porConfirmar = b.appointments.count { it.status == Estado.PENDIENTE && it.startMillis in ahora..(ahora + 2 * 86_400_000L) }
        if (porConfirmar > 0) l += Pendiente("a_confirmar", "Confirmar $porConfirmar ${plural(porConfirmar, "cita", "citas")}", "Recordar por WhatsApp", "agenda")
        Metrics.birthdays(b.clients, 7).forEach { (_, cl) ->
            l += Pendiente("a_cumple_${cl.id}", "Saludar a ${firstName(cl.name)} por su cumpleaños 🎂", "Diseño de regalo + 10 % esa semana", "clienta/${cl.id}")
        }
        val pedir = b.products.count { Metrics.stockStatus(it) != StockStatus.OK }
        if (pedir > 0) l += Pendiente("a_pedido", "Hacer el pedido: $pedir ${plural(pedir, "producto", "productos")}", "Mira la lista sugerida en Inventario", "inventario")
        val vence = b.products.count { Metrics.expiresSoon(it, b.s.expiryAlertDays) }
        if (vence > 0) l += Pendiente("a_vence", "Usar primero $vence ${plural(vence, "producto por vencer", "productos por vencer")}", "Revisa las fechas de vencimiento", "inventario")
        val riesgo = Metrics.clientStats(b.clients, b.visits, b.s).count { it.status == ClientStatus.RIESGO }
        if (riesgo > 0) l += Pendiente("a_riesgo", "Escribir a $riesgo ${plural(riesgo, "clienta en riesgo", "clientas en riesgo")}", "Antes de que se vuelvan perdidas", "clientas")
        val dias = if (ultimoBackup.first == 0L) null else (ahora - ultimoBackup.first) / 86_400_000L
        if (dias == null || dias >= 7) l += Pendiente("a_backup", "Guardar un backup en Drive", if (dias == null) "Todavía no hay ninguno" else "El último fue hace $dias días", "ajustes")
        val tareas = b.checklist.count { !it.done }
        if (tareas > 0) l += Pendiente("a_ruta", "Avanzar en la ruta del negocio", "Quedan $tareas tareas de las 11 etapas", "ruta")
        l
    }
    val anual = Rutina("m_matricula_${hoy.year}", Periodo.MES, "Renovar la matrícula mercantil", "Antes del 31 de marzo en la Cámara de Comercio", "mercado")
    val smmlv = Rutina("m_smmlv_${hoy.year}", Periodo.MES, "Actualizar salario mínimo y subir precios", "Ajustes → Datos del negocio; avisa a tus clientas con 2 semanas", "mercado")
    val sondeo = Rutina("m_sondeo_${hoy.year}-${(hoy.monthValue - 1) / 3}", Periodo.MES, "Sondeo de precios de la competencia", "Cada 3 meses: 5 salones como cliente incógnito", "mercado")
    val todas = RUTINAS + (if (hoy.monthValue in 1..3) listOf(anual) else emptyList()) + (if (hoy.monthValue == 1) listOf(smmlv) else emptyList()) + sondeo
    fun hecha(r: Rutina) = hechas[r.id] == clavePeriodo(r.periodo)
    val faltan = todas.count { it.periodo == Periodo.HOY && !hecha(it) } + auto.size

    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PageHeader("Rutina mínima", "Pendientes") }
        item { Text("Lo mínimo que hay que hacer para que Kalesa funcione, por día, semana y mes.", color = Kls.Gris, fontSize = 13.sp) }
        item { Text("✦ Automáticos: salen de tus datos y desaparecen solos cuando los resuelves.", color = Kls.Gris, fontSize = 12.sp) }
        item { Text("☐ Rutina: márcalos al hacerlos; se reinician cada día, semana o mes.", color = Kls.Gris, fontSize = 12.sp) }
        item { ResumenBox(listOf(if (faltan == 0) "¡Todo listo! ✨" else "Te faltan $faltan ${plural(faltan, "pendiente", "pendientes")} de hoy")) }
        item { SectionTitle("Según tus datos") }
        if (auto.isEmpty()) item { Text("Nada pendiente ✨", color = Kls.Gris, modifier = Modifier.padding(horizontal = 14.dp)) }
        items(auto, key = { it.id }) { p ->
            KlsCard(onClick = { nav.navigate(p.destino) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.titulo, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Text(p.detalle, color = Kls.Gris, fontSize = 12.sp)
                    }
                    Text("Abrir", color = Kls.Oro, fontSize = 13.sp)
                }
            }
        }
        Periodo.entries.forEach { per ->
            item { SectionTitle("${per.titulo} · Rutina mínima") }
            items(todas.filter { it.periodo == per }, key = { it.id }) { r ->
                val ok = hecha(r)
                KlsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = ok, onCheckedChange = { marcado ->
                            scope.launch { c.settings.setRoutine(r.id, if (marcado) clavePeriodo(r.periodo) else null) }
                        }, colors = CheckboxDefaults.colors(checkedColor = Kls.Azul))
                        Column(Modifier.weight(1f)) {
                            Text(r.titulo, color = if (ok) Kls.Gris else Kls.Texto)
                            if (r.detalle.isNotEmpty()) Text(r.detalle, color = Kls.Gris, fontSize = 12.sp)
                        }
                        r.destino?.let { d -> TextButton(onClick = { nav.navigate(d) }) { Text("Abrir", color = Kls.Oro) } }
                    }
                }
            }
        }
    }
}
