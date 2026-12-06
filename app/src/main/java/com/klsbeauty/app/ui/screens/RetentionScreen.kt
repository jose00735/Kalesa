package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import java.time.LocalDate

@Composable
fun RetentionScreen(c: AppContainer, nav: NavHostController? = null) {
    val ctx = LocalContext.current
    val b = rememberBiz(c)
    val meses = b.s.retentionMonths
    val r = remember(b.clients, b.visits, meses) { Metrics.retention(b.clients, b.visits, meses) }
    val stats = remember(b.clients, b.visits, b.s) { Metrics.clientStats(b.clients, b.visits, b.s) }
    val enRiesgo = stats.filter { it.status == ClientStatus.RIESGO }
    val hoy = com.klsbeauty.app.Reloj.hoy().toEpochDay()
    val nuevas = stats.filter { s -> s.visits > 0 && (b.visits.filter { it.clientId == s.client.id }.minOf { it.day }) <= hoy - 45 }
    val volvieron = nuevas.count { it.visits >= 2 }
    val retorno = if (nuevas.isEmpty()) 0.0 else volvieron.toDouble() / nuevas.size
    val activas = stats.count { it.status == ClientStatus.ACTIVA }
    val ventas3 = Metrics.lastMonthsSales(b.visits, 3).sumOf { it.second }
    val gastoMensual = if (activas > 0) ventas3 / 3.0 / activas else 0.0
    val ltv = gastoMensual * 24 * Metrics.catalogMarginPct(b.services, b.s.variableCostPct).coerceAtLeast(0.3)
    val mercadeo = b.fixed.filter { it.type == "Mercadeo" }.sumOf { it.monthly }
    val nuevasMes = b.month(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())).clientasNuevas
    val cac = if (nuevasMes > 0) mercadeo.toDouble() / nuevasMes else 0.0

    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageHeader("Fidelidad", "Retención") }
        if (r.base <= 0) {
            item { EmptyState("Aún no hay suficientes datos") }
            item { Text("Para calcular GRR y NRR necesitas ventas registradas en los dos periodos ($meses meses). Mientras tanto, registra cada visita con su clienta.", color = Kls.Gris) }
        } else {
            item {
                ResumenBox(listOf(
                    "GRR (retención bruta): ${Fmt.pct(r.grr)} · meta 75 % o más.",
                    "NRR (retención neta): ${Fmt.pct(r.nrr)} · meta 100 % o más.",
                    "Churn (clientas perdidas): ${Fmt.pct(r.churn)} de las ${r.nBase} del periodo anterior.",
                    "Compara los últimos $meses meses con los $meses anteriores. Las clientas nuevas se miden aparte."
                ))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("GRR", Fmt.pct(r.grr), Modifier.weight(1f), progress = r.grr.toFloat(), color = if (r.grr >= 0.75) Kls.OkTexto else Kls.NoTexto)
                    StatCard("NRR", Fmt.pct(r.nrr), Modifier.weight(1f), progress = (r.nrr / 1.2).toFloat(), color = if (r.nrr >= 1.0) Kls.OkTexto else Kls.AlertaTexto)
                }
            }
            item {
                KlsCard {
                    KeyValue("Ingresos del periodo anterior (base)", Fmt.money(r.base))
                    KeyValue("(–) Clientas que no volvieron (${r.nLost})", Fmt.money(r.lost))
                    KeyValue("(–) Contracción (gastan menos)", Fmt.money(r.contraction))
                    KeyValue("(+) Expansión (gastan más)", Fmt.money(r.expansion))
                    KeyValue("Ventas de clientas nuevas (aparte)", Fmt.money(r.newRevenue))
                }
            }
            item { RetentionWaterfall(r.base, r.lost, r.contraction, r.expansion) }
            item {
                InfoBox(
                    if (r.grr >= 0.75) BoxKind.IDEA else BoxKind.ALERTA, "GRR",
                    when {
                        r.grr >= 0.9 -> "Excelente: casi nadie se va. Enfócate en expansión (NRR)."
                        r.grr >= 0.75 -> "Bien. Revisa las perdidas una por una: ¿por qué se fueron?"
                        r.grr >= 0.6 -> "Alerta: refuerza próxima cita, seguimiento y calidad."
                        else -> "Urgente: algo en la experiencia falla. Pide opiniones."
                    }
                )
            }
            item {
                InfoBox(
                    if (r.nrr >= 1.0) BoxKind.IDEA else BoxKind.NOTA, "NRR",
                    when {
                        r.nrr >= 1.0 -> "Tus clientas actuales hacen crecer el negocio solas."
                        r.nrr >= 0.8 -> "Estable: necesitas clientas nuevas para crecer."
                        else -> "El negocio se encoge si no entran clientas nuevas."
                    }
                )
            }
        }
        item { SectionTitle("Otras métricas") }
        item {
            KlsCard {
                KeyValue("Retorno de nuevas (45 días)", Fmt.pct(retorno))
                Text("meta 60 % o más", color = Kls.Gris, fontSize = 12.sp)
                KeyValue("LTV a 2 años", Fmt.money(ltv))
                Text("valor de una clienta activa", color = Kls.Gris, fontSize = 12.sp)
                KeyValue("CAC", Fmt.money(cac))
                Text("costo de conseguir una clienta", color = Kls.Gris, fontSize = 12.sp)
                KeyValue("Gasto mensual por clienta", "${Fmt.money(gastoMensual)} · $activas activas")
                if (cac > 0) Text("LTV (${Fmt.money(ltv)}) debe ser mucho mayor que el CAC (${Fmt.money(cac)}).", color = Kls.Gris, fontSize = 12.sp)
            }
        }
        item { SectionTitle("Escríbeles esta semana") }
        if (enRiesgo.isEmpty()) item { Text("No hay clientas en riesgo ✨", color = Kls.Gris) }
        enRiesgo.forEach { s ->
            item(key = s.client.id) {
                val fav = b.serviceMap[s.favoriteServiceId]?.name ?: "servicio"
                KlsCard(onClick = { nav?.navigate("clienta/${s.client.id}") }) {
                    Text(s.client.name, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                    Text("${s.daysSince} días sin venir · suele volver cada ${Fmt.num(s.frequencyDays)}", color = Kls.Gris, fontSize = 13.sp)
                    TextButton(onClick = {
                        openWhatsApp(ctx, s.client.phone, "Hola ${firstName(s.client.name)}, te extrañamos en ${b.s.businessName} 💗 Tu $fav ya está para retoque. ¿Te aparto un espacio esta semana? ✨")
                    }) { Text("Escribir por WhatsApp", color = Kls.Oro) }
                }
            }
        }
    }
}
