package com.klsbeauty.app

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Hora de la app. Normalmente es la del teléfono; la prueba beta la adelanta para simular días de trabajo
 * (todo lo del negocio y del gerente la usa). Las pausas por límite de los servicios de IA siguen en tiempo real.
 */
object Reloj {
    @Volatile var desfase: Long = 0L
    fun ms(): Long = System.currentTimeMillis() + desfase
    fun instante(): Instant = Instant.ofEpochMilli(ms())
    fun ahoraLocal(): LocalDateTime = LocalDateTime.ofInstant(instante(), java.time.ZoneId.systemDefault())
    fun hoy(): LocalDate = ahoraLocal().toLocalDate()
    fun hora(): LocalTime = ahoraLocal().toLocalTime()
    /** Lleva el reloj a ese momento (solo la prueba beta). */
    fun ir(a: LocalDateTime) { desfase = a.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis() }
    fun real() { desfase = 0L }
}

/** Avisos internos para la prueba beta: herramientas ejecutadas, motores usados, errores. Sin oyente no hace nada. */
object Sonda {
    @Volatile var oyente: ((tipo: String, detalle: String) -> Unit)? = null
    fun avisar(tipo: String, detalle: String) { oyente?.invoke(tipo, detalle) }
    val activa get() = oyente != null
}
