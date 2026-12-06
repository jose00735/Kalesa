package com.klsbeauty.app.data

/** Datos del negocio que se pueden cambiar en Ajustes. */
data class BusinessSettings(
    val businessName: String = "Kalesa Belleza Integral",
    val city: String = "Santa Marta, Magdalena",
    val capital: Long = 3_000_000L,
    val profitGoal: Long = 1_500_000L,
    val variableCostPct: Int = 4,
    val smmlv: Long = 1_750_905L,
    val transportAid: Long = 249_095L,
    val commissionPct: Int = 45,
    val workDaysMonth: Int = 24,
    val productiveHoursDay: Int = 7,
    val people: Int = 1,
    val defaultFrequencyDays: Int = 21,
    val lostAfterDays: Int = 90,
    val retentionMonths: Int = 3,
    val expiryAlertDays: Int = 60
)
