package com.klsbeauty.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.klsbeauty.app.MainActivity
import com.klsbeauty.app.R
import com.klsbeauty.app.backup.BackupWorker
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object Notifications {
    const val CH_AVISOS = "avisos"
    const val CH_BACKUP = "backup"
    const val ID_RESUMEN = 100
    const val ID_BACKUP = 200

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_AVISOS, "Avisos del negocio", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Citas, inventario bajo, clientas en riesgo y cumpleaños"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BACKUP, "Backups", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aviso del backup diario"
            }
        )
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun post(ctx: Context, id: Int, channel: String, title: String, text: String, action: Pair<String, PendingIntent>? = null) {
        if (!canPost(ctx)) return
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF133551.toInt())
            .setContentTitle(title)
            .setContentText(text.lineSequence().firstOrNull() ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(true)
        if (action != null) b.addAction(0, action.first, action.second)
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    private fun delayUntil(hour: Int, minute: Int): Long {
        val now = LocalDateTime.now()
        var objetivo = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!objetivo.isAfter(now)) objetivo = objetivo.plusDays(1)
        return Duration.between(now, objetivo).toMinutes()
    }

    /** Backup diario a las 9 p. m. y resumen del día a las 8 a. m. */
    fun scheduleWork(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork(
            "backup_diario", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayUntil(21, 0), TimeUnit.MINUTES).build()
        )
        wm.enqueueUniquePeriodicWork(
            "resumen_diario", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayUntil(8, 0), TimeUnit.MINUTES).build()
        )
    }
}
