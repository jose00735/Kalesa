package com.klsbeauty.app.domain

import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Formatos de dinero, fechas y números en español de Colombia. */
object Fmt {
    private val es = Locale("es", "CO")
    private val nf: NumberFormat = NumberFormat.getIntegerInstance(es).apply { isGroupingUsed = true }
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", es)

    fun money(v: Long): String {
        val n = nf.format(abs(v)).replace(',', '.').replace(' ', '.')
        return (if (v < 0) "-$ " else "$ ") + n
    }

    fun money(v: Double): String = money(v.roundToLong())

    fun num(v: Double, dec: Int = 0): String {
        if (dec == 0) return nf.format(v.roundToLong()).replace(',', '.')
        return String.format(es, "%.${dec}f", v)
    }

    fun pct(v: Double): String = "${(v * 100).roundToLong()} %"

    fun day(epochDay: Long?): String = epochDay?.let { LocalDate.ofEpochDay(it).format(dayFmt) } ?: "—"

    fun month(ym: YearMonth): String {
        val s = ym.format(monthFmt)
        return if (s.isNotEmpty()) s[0].toString().uppercase(Locale.ROOT) + s.substring(1) else s
    }

    fun parseDouble(s: String): Double =
        s.replace(",", ".").filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull() ?: 0.0

    fun parseDay(s: String): Long? =
        runCatching { LocalDate.parse(s.trim(), dayFmt).toEpochDay() }.getOrNull()

    fun parseLong(s: String): Long =
        s.filter { it.isDigit() || it == '-' }.toLongOrNull() ?: 0L
}
