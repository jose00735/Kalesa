package com.klsbeauty.app.domain

import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.db.*
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.roundToLong

/** Cálculos del negocio: márgenes, punto de equilibrio, clientas, retención e inventario. */
object Metrics {

    fun breakEven(fijos: Long, mcPct: Double): Double = if (mcPct > 0.0) fijos / mcPct else 0.0

    fun salesForGoal(fijos: Long, goal: Long, mcPct: Double): Double =
        if (mcPct > 0.0) (fijos + goal) / mcPct else 0.0

    /** Ganancia de un servicio después de insumos y costos variables (comisión de datáfono, etc.). */
    fun margin(s: ServiceEntity, varPct: Int): Double = (s.price - s.supplyCost) - (s.price * varPct / 100.0)

    fun marginPct(s: ServiceEntity, varPct: Int): Double = if (s.price > 0) margin(s, varPct) / s.price else 0.0

    fun marginPerHour(s: ServiceEntity, varPct: Int): Double =
        if (s.durationMin > 0) margin(s, varPct) / (s.durationMin / 60.0) else 0.0

    fun catalogMarginPct(services: List<ServiceEntity>, varPct: Int): Double {
        val activos = services.filter { it.active && it.price > 0 }
        return if (activos.isEmpty()) 0.8 else activos.map { marginPct(it, varPct) }.average()
    }

    fun fixedTotal(f: List<FixedCostEntity>): Long = f.sumOf { it.monthly }

    fun month(
        ym: YearMonth,
        visits: List<VisitEntity>,
        services: Map<Long, ServiceEntity>,
        fixed: List<FixedCostEntity>,
        expenses: List<ExpenseEntity>,
        settings: BusinessSettings,
        activeStaff: Int
    ): MonthSummary {
        val ini = ym.atDay(1).toEpochDay()
        val fin = ym.atEndOfMonth().toEpochDay()
        val delMes = visits.filter { it.day in ini..fin }
        val ventas = delMes.sumOf { it.price }
        val insumos = delMes.sumOf { services[it.serviceId]?.supplyCost ?: 0L }
        val horas = delMes.sumOf { (services[it.serviceId]?.durationMin ?: 60) / 60.0 }
        val primera = visits.filter { it.clientId != null }.groupBy { it.clientId }
            .mapValues { (_, v) -> v.minOf { it.day } }
        val atendidas = delMes.mapNotNull { it.clientId }.toSet()
        val nuevas = atendidas.count { (primera[it] ?: Long.MAX_VALUE) in ini..fin }
        val otros = expenses.filter { it.day in ini..fin }.sumOf { it.amount }
        val capacidad = settings.workDaysMonth * settings.productiveHoursDay * max(settings.people + activeStaff, 1)
        val variables = (settings.variableCostPct * ventas / 100.0).roundToLong()
        return MonthSummary(
            ym, ventas, insumos, variables, fixedTotal(fixed), otros, delMes.sumOf { it.tip },
            delMes.size, horas, capacidad.toDouble(), atendidas.size, nuevas
        )
    }

    fun lastMonthsSales(visits: List<VisitEntity>, n: Int, today: LocalDate = com.klsbeauty.app.Reloj.hoy()): List<Pair<YearMonth, Long>> {
        val actual = YearMonth.from(today)
        return (n - 1 downTo 0).map { k ->
            val ym = actual.minusMonths(k.toLong())
            val ini = ym.atDay(1).toEpochDay()
            val fin = ym.atEndOfMonth().toEpochDay()
            ym to visits.filter { it.day in ini..fin }.sumOf { it.price }
        }
    }

    fun clientStats(
        clients: List<ClientEntity>,
        visits: List<VisitEntity>,
        settings: BusinessSettings,
        today: LocalDate = com.klsbeauty.app.Reloj.hoy()
    ): List<ClientStats> {
        val porClienta = visits.filter { it.clientId != null }.groupBy { it.clientId!! }
        val hoy = today.toEpochDay()
        return clients.map { c ->
            val propias = (porClienta[c.id] ?: emptyList()).filter { it.day <= hoy }.sortedBy { it.day }
            val dias = propias.map { it.day }.distinct()
            val intervalos = dias.zipWithNext { a, b -> (b - a).toDouble() }.filter { it > 0.0 }
            val frecuencia = if (intervalos.isEmpty()) settings.defaultFrequencyDays.toDouble()
            else intervalos.sorted()[intervalos.size / 2]
            val ultimo = dias.lastOrNull()
            val desde = if (ultimo == null) Long.MAX_VALUE else hoy - ultimo
            val estado = when {
                ultimo == null -> ClientStatus.NUEVA_SIN_VISITAS
                desde <= 1.5 * frecuencia -> ClientStatus.ACTIVA
                desde <= settings.lostAfterDays.toLong() -> ClientStatus.RIESGO
                else -> ClientStatus.PERDIDA
            }
            var favorito: Map.Entry<Long, Int>? = null
            propias.groupingBy { it.serviceId }.eachCount().entries.forEach { e ->
                if (favorito == null || favorito!!.value < e.value) favorito = e
            }
            ClientStats(c, propias.size, propias.sumOf { it.price }, ultimo, frecuencia, desde, estado, favorito?.key)
        }
    }

    /** Compara lo vendido a cada clienta en los últimos [months] meses con los [months] anteriores. */
    fun retention(
        clients: List<ClientEntity>,
        visits: List<VisitEntity>,
        months: Int,
        today: LocalDate = com.klsbeauty.app.Reloj.hoy()
    ): Retention {
        val actFrom = today.minusMonths(months.toLong()).plusDays(1)
        val baseTo = today.minusMonths(months.toLong())
        val baseFrom = today.minusMonths(months.toLong() * 2).plusDays(1)
        val porId = clients.associateBy { it.id }
        val base = HashMap<Long, Long>()
        val actual = HashMap<Long, Long>()
        for (v in visits) {
            val id = v.clientId ?: continue
            val d = LocalDate.ofEpochDay(v.day)
            if (!d.isBefore(baseFrom) && !d.isAfter(baseTo)) base[id] = (base[id] ?: 0L) + v.price
            else if (!d.isBefore(actFrom) && !d.isAfter(today)) actual[id] = (actual[id] ?: 0L) + v.price
        }
        val filas = ArrayList<RetentionRow>()
        var deBase = 0L; var perdido = 0L; var contraccion = 0L; var expansion = 0L; var nuevo = 0L; var nPerdidas = 0
        for (id in base.keys + actual.keys) {
            val c = porId[id] ?: continue
            val b = base[id] ?: 0L
            val a = actual[id] ?: 0L
            val mov: Movement
            if (b == 0L) {
                nuevo += a
                mov = Movement.NUEVA
            } else if (a == 0L) {
                perdido += b
                nPerdidas++
                mov = Movement.PERDIDA
            } else {
                mov = when {
                    a > 1.05 * b -> { expansion += a - b; Movement.EXPANSION }
                    a < b * 0.95 -> { contraccion += b - a; Movement.CONTRACCION }
                    else -> { if (a > b) expansion += a - b else contraccion += b - a; Movement.IGUAL }
                }
            }
            if (b > 0L) deBase += a
            filas.add(RetentionRow(c, b, a, mov))
        }
        return Retention(
            baseFrom, baseTo, actFrom, today, base.values.sum(), deBase, perdido, contraccion, expansion,
            nuevo, base.size, nPerdidas, filas.sortedByDescending { it.actual - it.base }
        )
    }

    /** Próximos cumpleaños dentro de [days] días; el campo guarda "día/mes" o "día-mes". */
    fun birthdays(clients: List<ClientEntity>, days: Int = 30, today: LocalDate = com.klsbeauty.app.Reloj.hoy()): List<Pair<LocalDate, ClientEntity>> =
        clients.mapNotNull { c ->
            val partes = c.birthday.split("/", "-").mapNotNull { it.trim().toIntOrNull() }
            if (partes.size < 2) return@mapNotNull null
            var f = runCatching { LocalDate.of(today.year, partes[1], partes[0]) }.getOrNull() ?: return@mapNotNull null
            if (f.isBefore(today)) f = f.plusYears(1)
            if (f.toEpochDay() - today.toEpochDay() <= days) f to c else null
        }.sortedBy { it.first }

    fun stockStatus(p: ProductEntity): StockStatus = when {
        p.stock <= 0.0 -> StockStatus.AGOTADO
        p.stock <= p.minStock -> StockStatus.PEDIR
        else -> StockStatus.OK
    }

    fun expiresSoon(p: ProductEntity, days: Int, today: LocalDate = com.klsbeauty.app.Reloj.hoy()): Boolean =
        p.expiryDay != null && p.expiryDay - today.toEpochDay() <= days

    fun suggestedOrder(p: ProductEntity): Double =
        if (stockStatus(p) == StockStatus.OK) 0.0 else max(p.minStock * 2 - p.stock, 1.0)

    fun costPerService(p: ProductEntity): Double = if (p.yieldServices > 0) p.unitCost.toDouble() / p.yieldServices else 0.0

    /** Cuánto cuesta realmente una persona contratada, más allá del salario mínimo. */
    fun employeeCost(s: BusinessSettings): List<Pair<String, Double>> {
        val smmlv = s.smmlv.toDouble()
        val aux = s.transportAid.toDouble()
        val d = smmlv + aux
        val d2 = 0.0833 * d
        return listOf(
            "Salario mínimo" to smmlv,
            "Auxilio de transporte" to aux,
            "Pensión (12 %)" to 0.12 * smmlv,
            "ARL riesgo I (0,522 %)" to 0.00522 * smmlv,
            "Caja de compensación (4 %)" to 0.04 * smmlv,
            "Cesantías (8,33 %)" to d2,
            "Intereses de cesantías (1 %)" to d * 0.01,
            "Prima de servicios (8,33 %)" to d2,
            "Vacaciones (4,17 %)" to smmlv * 0.0417
        )
    }
}
