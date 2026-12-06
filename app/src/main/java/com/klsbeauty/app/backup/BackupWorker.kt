package com.klsbeauty.app.backup

import android.app.PendingIntent
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.klsbeauty.app.KlsApp
import com.klsbeauty.app.notify.Notifications
import android.content.Intent

/** Backup diario automático; avisa con una notificación para guardarlo en Drive. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        val container = (applicationContext as KlsApp).container
        val file = container.backup.createBackup()
        val intent = container.backup.driveIntent(file).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(
            applicationContext, 7, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        Notifications.post(
            applicationContext, Notifications.ID_BACKUP, Notifications.CH_BACKUP, "Backup listo ✨",
            "Se guardó ${file.name} con su informe en PDF. Toca \"Guardar en Drive\" para tener una copia en la nube.",
            "Guardar en Drive" to pending
        )
        Result.success()
    } catch (t: Throwable) {
        Result.retry()
    }
}
