package com.klsbeauty.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.klsbeauty.app.KlsApp
import com.klsbeauty.app.MainActivity
import com.klsbeauty.app.R
import com.klsbeauty.app.ai.ChatEnCurso

/**
 * Las respuestas del gerente como en una app de mensajes: aviso emergente con su nombre,
 * los mensajes que no has leído apilados y un botón «Responder» para contestar sin abrir la app.
 */
object NotificacionChat {
    const val CANAL = "chat_gerente"
    private const val ID = 400
    private const val CLAVE_TEXTO = "texto"
    const val EXTRA_ABRIR = "abrir_chat"

    private val yo = Person.Builder().setName("Tú").build()
    private val gerente = Person.Builder().setName("Gerente").setKey("gerente").setImportant(true).build()
    /** Lo que se muestra apilado: (de quién, texto, hora). Se vacía al abrir el chat. */
    private val pendientes = mutableListOf<Triple<Person, String, Long>>()

    fun crearCanal(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Mensajes del gerente", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Respuestas del gerente IA en el chat"
            }
        )
    }

    fun mensaje(ctx: Context, texto: String, error: Boolean) {
        synchronized(pendientes) {
            pendientes += Triple(gerente, if (error) "⚠ $texto" else com.klsbeauty.app.ui.components.sinFormato(texto), System.currentTimeMillis())
            while (pendientes.size > 8) pendientes.removeAt(0)
        }
        publicar(ctx, alertar = true)
    }

    /** Lo que contestaste desde la notificación se ve en ella mientras el gerente responde. */
    fun respondiste(ctx: Context, texto: String) {
        synchronized(pendientes) { pendientes += Triple(yo, texto, System.currentTimeMillis()) }
        publicar(ctx, alertar = false)
    }

    fun limpiar(ctx: Context) {
        synchronized(pendientes) { pendientes.clear() }
        NotificationManagerCompat.from(ctx).cancel(ID)
    }

    private fun publicar(ctx: Context, alertar: Boolean) {
        if (!Notifications.canPost(ctx)) return
        val estilo = NotificationCompat.MessagingStyle(yo)
        synchronized(pendientes) { pendientes.forEach { (p, t, at) -> estilo.addMessage(t, at, p) } }
        val abrir = PendingIntent.getActivity(ctx, ID,
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_ABRIR, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val responder = PendingIntent.getBroadcast(ctx, ID, Intent(ctx, RespuestaChat::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val accion = NotificationCompat.Action.Builder(0, "Responder", responder)
            .addRemoteInput(RemoteInput.Builder(CLAVE_TEXTO).setLabel("Mensaje al gerente").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true)
            .build()
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF133551.toInt())
            .setStyle(estilo)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!alertar)
            .addAction(accion)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(ID, n) } catch (_: SecurityException) {}
    }

    /** Lo que se escribió en «Responder». */
    fun textoDe(intent: Intent): String? = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CLAVE_TEXTO)?.toString()
}

/** Contestar desde la notificación: el mensaje entra al chat y el gerente responde en otra notificación. */
class RespuestaChat : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val texto = NotificacionChat.textoDe(intent)?.trim().orEmpty()
        if (texto.isEmpty()) return
        NotificacionChat.respondiste(ctx, texto)
        val c = (ctx.applicationContext as KlsApp).container
        ChatEnCurso.enviar(ctx, c, texto)
    }
}
