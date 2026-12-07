package com.klsbeauty.app.ai

import android.content.Context
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Conversaciones
import com.klsbeauty.app.data.db.ChatMensajeEntity
import com.klsbeauty.app.notify.NotificacionChat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Lo que el motor va escribiendo, palabra por palabra. Solo lo usan los pedidos del chat
 * (los avisos del gerente en segundo plano siguen pidiendo la respuesta completa).
 */
class EnVivo(val alEscribir: (String) -> Unit) : AbstractCoroutineContextElement(Clave) {
    companion object Clave : CoroutineContext.Key<EnVivo>
}

/**
 * La conversación con el gerente vive aquí y no en la pantalla: se puede cerrar el chat
 * (o la burbuja) mientras responde y la respuesta llega igual, con una notificación
 * como la de una app de mensajes si no la estás viendo.
 */
object ChatEnCurso {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** El gerente está respondiendo. */
    val pensando = MutableStateFlow(false)
    /** Lo que lleva escrito la respuesta en curso (vacío: todavía no escribe). */
    val enVivo = MutableStateFlow("")
    /** El chat está en pantalla y la app al frente: entonces no hace falta notificar. */
    val chatVisible = MutableStateFlow(false)
    val appAlFrente = MutableStateFlow(false)
    /** Respuestas que llegaron sin que las vieras (el número de la burbuja). */
    val sinLeer = MutableStateFlow(0)
    /** La notificación pidió abrir el chat. */
    val pedirAbrir = MutableStateFlow(false)
    /** El gerente armó una promoción en el chat: la app va al Estudio de marca y crea el anuncio a la vista. */
    val abrirEstudio = MutableStateFlow<Long?>(null)

    /** La pidió la dueña en el chat, así que queda aprobada (igual que al tocar «Aprobar» en Pedidos). */
    private suspend fun aprobarPromo(c: AppContainer, id: Long) {
        val s = c.repo.solicitudes.get(id) ?: return
        if (s.estado != com.klsbeauty.app.data.db.SolicitudEntity.PENDIENTE) return
        c.repo.notas.upsert(com.klsbeauty.app.data.db.NotaGerente(tipo = "PLAN", area = "MARKETING",
            texto = "Promoción aprobada: ${s.titulo.removePrefix("Aprueba: ")}. Medir en 7 días.", solicitudId = s.id))
        c.repo.solicitudes.upsert(s.copy(estado = com.klsbeauty.app.data.db.SolicitudEntity.HECHA, respuesta = "Aprobada desde el chat"))
    }

    fun viendo(): Boolean = chatVisible.value && appAlFrente.value

    fun leido(ctx: Context) {
        sinLeer.value = 0
        NotificacionChat.limpiar(ctx)
    }

    fun enviar(ctx: Context, c: AppContainer, t: String) {
        val pregunta = t.trim()
        if (pregunta.isEmpty() || pensando.value) return
        val app = ctx.applicationContext
        pensando.value = true
        enVivo.value = ""
        // Mantiene viva la conexión si cambias de app mientras responde.
        com.klsbeauty.app.notify.ServicioGerente.iniciar(app)
        scope.launch {
            try {
                Conversaciones.guardar(c.repo, ChatMensajeEntity.DUENA, pregunta)
                // El gerente ve solo la conversación de hoy; lo de días anteriores lo recuerda por su bitácora.
                val contexto = c.repo.chat.listMensajesDe(Conversaciones.hoy()).filter { !it.error }.map { Msg(it.rol, it.texto) }
                var promo: Long? = null
                val r = runCatching {
                    withContext(EnVivo { enVivo.value = it }) { atenderMensaje(app, c, contexto) { promo = it }.first }
                }
                val (texto, error) = r.fold(
                    { it.ifBlank { "Listo." } to false },
                    { (it.message ?: "No pude responder. Revisa la conexión del motor de IA.") to true })
                Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, texto, error = error)
                promo?.let { aprobarPromo(c, it); abrirEstudio.value = it }
                if (!viendo()) {
                    sinLeer.value += 1
                    NotificacionChat.mensaje(app, texto, error)
                }
            } finally {
                pensando.value = false
                enVivo.value = ""
            }
        }
    }
}
