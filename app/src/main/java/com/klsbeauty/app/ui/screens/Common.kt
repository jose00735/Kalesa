package com.klsbeauty.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.db.*
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.MonthSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Foto del negocio en un momento: lo que las pantallas necesitan para calcular sus tarjetas. */
data class Biz(
    val s: BusinessSettings,
    val services: List<ServiceEntity>,
    val visits: List<VisitEntity>,
    val clients: List<ClientEntity>,
    val fixed: List<FixedCostEntity>,
    val expenses: List<ExpenseEntity>,
    val products: List<ProductEntity>,
    val appointments: List<AppointmentEntity>,
    val staff: List<StaffEntity>,
    val checklist: List<ChecklistItemEntity>,
    val investment: List<InvestmentEntity>
) {
    val serviceMap: Map<Long, ServiceEntity> get() = services.associateBy { it.id }
    val activeStaff: Int get() = staff.count { it.active }
    fun month(ym: YearMonth): MonthSummary =
        Metrics.month(ym, visits, serviceMap, fixed, expenses, s, activeStaff)

    fun mcPct(m: MonthSummary): Double =
        if (m.ventas > 0) m.mcPct else Metrics.catalogMarginPct(services, s.variableCostPct)
}

@Composable
fun <T> rememberFlow(initial: T, key: Any? = null, create: () -> Flow<T>): State<T> {
    val flow = remember(key) { create() }
    return flow.collectAsState(initial = initial)
}

@Composable
fun rememberBiz(c: AppContainer): Biz {
    val repo = c.repo
    val inicial = BusinessSettings()
    val flow = remember(c) {
        val parte1 = combine(
            c.settings.settings, repo.services.all(), repo.visits.all(), repo.clients.all(), repo.fixedCosts.all()
        ) { s, sv, v, cl, f -> listOf<Any>(s, sv, v, cl, f) }
        val parte2 = combine(
            repo.expenses.all(), repo.products.all(), repo.appointments.all(), repo.staff.all(), repo.checklist.all()
        ) { e, p, a, st, ch -> listOf<Any>(e, p, a, st, ch) }
        combine(parte1, parte2, repo.investment.all()) { x, y, inv ->
            @Suppress("UNCHECKED_CAST")
            Biz(
                x[0] as BusinessSettings, x[1] as List<ServiceEntity>, x[2] as List<VisitEntity>,
                x[3] as List<ClientEntity>, x[4] as List<FixedCostEntity>, y[0] as List<ExpenseEntity>,
                y[1] as List<ProductEntity>, y[2] as List<AppointmentEntity>, y[3] as List<StaffEntity>,
                y[4] as List<ChecklistItemEntity>, inv
            )
        }
    }
    val biz by flow.collectAsState(
        initial = Biz(inicial, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    )
    return biz
}

private val dtFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val dowFmt = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale("es", "CO"))
private fun zone(): ZoneId = ZoneId.systemDefault()

fun millisToText(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone()).format(dtFmt)
fun millisToTime(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone()).format(timeFmt)
fun millisToDate(ms: Long): LocalDate = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone()).toLocalDate()
fun textToMillis(s: String): Long? =
    runCatching { LocalDateTime.parse(s.trim(), dtFmt).atZone(zone()).toInstant().toEpochMilli() }.getOrNull()

fun dayTitle(d: LocalDate): String = d.format(dowFmt).replaceFirstChar { it.uppercase(Locale.ROOT) }
fun startMillis(d: LocalDate): Long = d.atStartOfDay(zone()).toInstant().toEpochMilli()

/** Número listo para wa.me: si son 10 dígitos y empieza por 3 (celular colombiano) antepone el 57. */
fun waNumber(phone: String): String {
    val digitos = phone.filter { it.isDigit() }
    return if (digitos.length == 10 && digitos.startsWith("3")) "57$digitos" else digitos
}

fun openWhatsApp(ctx: Context, phone: String, text: String) {
    if (phone.isBlank()) {
        Toast.makeText(ctx, "Esta clienta no tiene WhatsApp registrado", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${waNumber(phone)}?text=${Uri.encode(text)}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, "No se encontró WhatsApp", Toast.LENGTH_SHORT).show()
    }
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

fun firstName(name: String): String = name.trim().split(" ").firstOrNull() ?: name

/** "Hoy · 10:58 a. m." y, si falta poco, "en 44 min". */
fun relativeLabel(ms: Long, ahora: Long = com.klsbeauty.app.Reloj.ms()): Pair<String, String> {
    val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone())
    val dia = dt.toLocalDate()
    val hoy = com.klsbeauty.app.Reloj.hoy()
    val hora = dt.format(DateTimeFormatter.ofPattern("h:mm a", Locale("es", "CO"))).lowercase(Locale.ROOT)
    val cuando = when (dia) {
        hoy -> "Hoy"
        hoy.plusDays(1) -> "Mañana"
        else -> dia.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale("es", "CO"))).replace(".", "")
            .replaceFirstChar { it.uppercase(Locale.ROOT) }
    }
    val min = (ms - ahora) / 60000
    val falta = when {
        min < 0 -> "en curso"
        min < 60 -> "en $min min"
        min < 1440 && dia == hoy -> "en ${min / 60} h"
        else -> ""
    }
    return "$cuando · $hora" to falta
}
