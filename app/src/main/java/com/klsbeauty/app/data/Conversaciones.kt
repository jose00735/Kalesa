package com.klsbeauty.app.data

import androidx.room.withTransaction
import com.klsbeauty.app.data.db.ChatDiaEntity
import com.klsbeauty.app.data.db.ChatMensajeEntity
import java.time.LocalDate

/**
 * Chat con el gerente guardado por día: la pantalla abre limpia cada mañana (solo el día de hoy)
 * y los días anteriores quedan como historial (un día → sus mensajes).
 */
object Conversaciones {
    fun hoy(): Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()

    /** Guarda un mensaje en el día que le toca y actualiza el resumen del día. */
    suspend fun guardar(repo: Repository, rol: String, texto: String, error: Boolean = false, dia: Long = hoy(), ahora: Long = com.klsbeauty.app.Reloj.ms()): Long =
        repo.db.withTransaction {
            val d = repo.chat.dia(dia) ?: ChatDiaEntity(dia = dia).let { it.copy(id = repo.chat.upsertDia(it)) }
            val titulo = d.titulo.ifBlank { if (rol == ChatMensajeEntity.DUENA) titulo(texto) else "" }
            repo.chat.upsertDia(d.copy(titulo = titulo, mensajes = d.mensajes + 1, ultimo = ahora))
            repo.chat.insert(ChatMensajeEntity(diaId = d.id, at = ahora, rol = rol, texto = texto.trim(), error = error))
        }

    /** Primera pregunta del día, corta, para reconocer la conversación en el historial. */
    fun titulo(t: String): String {
        val limpio = t.trim().replace(Regex("\\s+"), " ")
        return if (limpio.length <= 60) limpio else limpio.take(60).substringBeforeLast(' ') + "…"
    }
}
