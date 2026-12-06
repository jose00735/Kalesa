package com.klsbeauty.app.domain

import com.klsbeauty.app.data.db.ClientEntity
import java.time.LocalDate
import java.time.YearMonth

enum class ClientStatus(val label: String) {
    ACTIVA("Activa"), RIESGO("En riesgo"), PERDIDA("Perdida"), NUEVA_SIN_VISITAS("Sin visitas")
}

enum class StockStatus(val label: String) { OK("OK"), PEDIR("Pedir"), AGOTADO("Agotado") }

enum class Movement(val label: String) {
    NUEVA("Nueva"), PERDIDA("Perdida"), EXPANSION("Expansión"), CONTRACCION("Contracción"), IGUAL("Se mantuvo")
}

data class ClientStats(
    val client: ClientEntity,
    val visits: Int,
    val total: Long,
    val lastDay: Long?,
    val frequencyDays: Double,
    val daysSince: Long,
    val status: ClientStatus,
    val favoriteServiceId: Long?
)

data class RetentionRow(val client: ClientEntity, val base: Long, val actual: Long, val movement: Movement)

data class Retention(
    val baseFrom: LocalDate,
    val baseTo: LocalDate,
    val actFrom: LocalDate,
    val actTo: LocalDate,
    val base: Long,
    val actualFromBase: Long,
    val lost: Long,
    val contraction: Long,
    val expansion: Long,
    val newRevenue: Long,
    val nBase: Int,
    val nLost: Int,
    val rows: List<RetentionRow>
) {
    /** Retención bruta: cuánto de lo vendido antes se conserva sin contar ampliaciones. */
    val grr: Double get() = if (base > 0) (base - lost - contraction).toDouble() / base else 0.0

    /** Retención neta: lo que las clientas de antes vendieron ahora frente a lo que vendieron entonces. */
    val nrr: Double get() = if (base > 0) actualFromBase.toDouble() / base else 0.0

    /** Porcentaje de clientas que dejaron de venir. */
    val churn: Double get() = if (nBase > 0) nLost.toDouble() / nBase else 0.0
}

data class MonthSummary(
    val month: YearMonth,
    val ventas: Long,
    val insumos: Long,
    val variables: Long,
    val fijos: Long,
    val otrosGastos: Long,
    val propinas: Long,
    val servicios: Int,
    val horas: Double,
    val capacidadHoras: Double,
    val clientasAtendidas: Int,
    val clientasNuevas: Int
) {
    val contribucion: Long get() = ventas - insumos - variables
    val utilidad: Long get() = contribucion - fijos - otrosGastos
    val ticket: Double get() = if (servicios > 0) ventas.toDouble() / servicios else 0.0
    val ocupacion: Double get() = if (capacidadHoras > 0.0) horas / capacidadHoras else 0.0
    val mcPct: Double get() = if (ventas > 0) contribucion.toDouble() / ventas else 0.0
}
