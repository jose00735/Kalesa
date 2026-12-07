package com.klsbeauty.app.notify

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.klsbeauty.app.MainActivity
import com.klsbeauty.app.R
import com.klsbeauty.app.ai.ChatEnCurso
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Mientras el gerente responde, la app sigue viva aunque cambies de aplicación: sin esto Android
 * congela el proceso (o duerme el Wi-Fi) y se corta la conexión con la Estación o la nube.
 * Muestra una notificación discreta «El gerente está respondiendo…» y se apaga sola al terminar.
 */
class ServicioGerente : Service() {
    companion object {
        private const val CANAL = "gerente_trabajando"
        private const val ID = 401
        /** Tope por si algo se queda colgado (el pedido a la Estación espera hasta 10 min). */
        private const val TOPE_MS = 12 * 60 * 1000L

        fun crearCanal(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL, "Gerente respondiendo", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Mantiene la conexión con la IA mientras usas otras apps"
                    setShowBadge(false)
                })
        }

        /** Se llama justo al enviar el mensaje (la app al frente o «Responder» en la notificación). */
        fun iniciar(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, ServicioGerente::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Primero la notificación: Android exige startForeground en pocos segundos.
        val tipo = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        val ok = runCatching { ServiceCompat.startForeground(this, ID, notificacion(), tipo) }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }

        if (cpu == null) cpu = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kalesa:gerente").apply { acquire(TOPE_MS) }
        if (wifi == null) wifi = runCatching {
            @Suppress("DEPRECATION")
            applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "kalesa:gerente")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()

        scope.launch {
            ChatEnCurso.pensando.first { !it } // ya respondió (o nunca empezó)
            parar()
        }
        scope.launch { kotlinx.coroutines.delay(TOPE_MS); parar() }
        return START_NOT_STICKY
    }

    private fun parar() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { if (cpu?.isHeld == true) cpu?.release() }
        runCatching { if (wifi?.isHeld == true) wifi?.release() }
        super.onDestroy()
    }

    private fun notificacion() = NotificationCompat.Builder(this, CANAL)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFF133551.toInt())
        .setContentTitle("El gerente está respondiendo…")
        .setContentText("Puedes usar otras apps; te aviso cuando termine.")
        .setProgress(0, 0, true)
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(PendingIntent.getActivity(this, ID,
            Intent(this, MainActivity::class.java).putExtra(NotificacionChat.EXTRA_ABRIR, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()
}
