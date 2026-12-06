package com.klsbeauty.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.klsbeauty.app.KlsApp
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import java.time.LocalDate
import java.time.ZoneId

/** Resumen de la mañana: citas de hoy, productos por pedir, clientas en riesgo y cumpleaños. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as KlsApp).container
        val repo = container.repo
        val settings = repo.settings.current()
        val hoy = LocalDate.now()
        val zona = ZoneId.systemDefault()
        val desde = hoy.atStartOfDay(zona).toInstant().toEpochMilli()
        val hasta = hoy.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli() - 1
        val citas = repo.appointments.between(desde, hasta).filter { it.status != AppointmentEntity.Estado.CANCELADA }
        val porPedir = repo.products.list().count { Metrics.stockStatus(it) != StockStatus.OK }
        val clientas = repo.clients.list()
        val riesgo = Metrics.clientStats(clientas, repo.visits.list(), settings, hoy).count { it.status == ClientStatus.RIESGO }
        val cumples = Metrics.birthdays(clientas, 0, hoy)
        val lineas = buildList {
            add("📅 Citas hoy: ${citas.size}")
            if (porPedir > 0) add("📦 Productos por pedir: $porPedir")
            if (riesgo > 0) add("💌 Clientas en riesgo para escribir: $riesgo")
            cumples.forEach { add("🎂 Hoy cumple años: ${it.second.name}") }
        }
        Notifications.post(
            applicationContext, Notifications.ID_RESUMEN, Notifications.CH_AVISOS,
            "Buenos días, ${settings.businessName} ✨", lineas.joinToString("\n")
        )
        return Result.success()
    }
}
