package com.klsbeauty.app.ai

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.NotaGerente
import com.klsbeauty.app.data.db.SolicitudEntity
import java.net.HttpURLConnection
import java.net.URL

/**
 * Canal por donde la dueña habla con el gerente. Hoy: el chat de la app. Diseño listo para WhatsApp
 * (ver docs/whatsapp-gerente.md): un "relay" con HTTPS público recibe el webhook de WhatsApp Cloud API
 * y la app lo consulta. El gerente es el mismo en todos los canales: [atenderMensaje].
 */
interface CanalGerente {
    val nombre: String
    /** Mensajes nuevos que llegaron por el canal. */
    suspend fun entrantes(): List<MensajeEntrante>
    /** Envía un texto a un número o conversación del canal. */
    suspend fun enviar(destino: String, texto: String)
    /** Marca mensajes como atendidos para no repetirlos. */
    suspend fun confirmar(ids: List<String>)
}

data class MensajeEntrante(val id: String, val remitente: String, val texto: String, val at: Long)

/** Comandos rápidos que funcionan sin IA (útiles por WhatsApp): cuota, pedidos, hecho N, responder N texto. */
suspend fun comandoRapido(c: AppContainer, texto: String): String? {
    val t = texto.trim()
    val partes = t.split(Regex("\\s+"), limit = 3)
    return when (partes.firstOrNull()?.lowercase()) {
        "cuota" -> calcularCuota(c).frase()
        "pedidos" -> c.repo.solicitudes.listPendientes().sortedBy { it.prioridad }.take(10)
            .joinToString("\n") { "#${it.id} ${it.titulo}" }.ifBlank { "No hay pedidos pendientes ✨" }
        "hecho", "listo" -> {
            val id = partes.getOrNull(1)?.trimStart('#')?.toLongOrNull() ?: return "Escribe: hecho <número del pedido>"
            val s = c.repo.solicitudes.get(id) ?: return "No encuentro el pedido #$id"
            if (s.tipo == SolicitudEntity.COMPRA || s.tipo == SolicitudEntity.REPORTE || s.tipo == SolicitudEntity.PROMO)
                return "El pedido #$id necesita datos: respóndelo desde la app (Gerente IA)."
            c.repo.solicitudes.upsert(s.copy(estado = SolicitudEntity.HECHA, respuesta = partes.getOrNull(2) ?: "Hecho"))
            "Listo, #$id marcado como hecho ✓"
        }
        "responder" -> {
            val id = partes.getOrNull(1)?.trimStart('#')?.toLongOrNull() ?: return "Escribe: responder <número> <tu respuesta>"
            val r = partes.getOrNull(2) ?: return "Falta tu respuesta"
            val s = c.repo.solicitudes.get(id) ?: return "No encuentro el pedido #$id"
            c.repo.notas.upsert(NotaGerente(tipo = "RESPUESTA", area = s.area, texto = "P: ${s.titulo} · R: $r", solicitudId = s.id))
            c.repo.solicitudes.upsert(s.copy(estado = SolicitudEntity.HECHA, respuesta = r))
            "Gracias, lo anoto ✓"
        }
        else -> null
    }
}

/** Atiende lo que llegó por un canal: solo de números autorizados, con historial por remitente. */
class Despachador(private val ctx: Context, private val c: AppContainer, private val canal: CanalGerente, private val autorizados: Set<String>) {
    private val historiales = HashMap<String, MutableList<Msg>>()

    suspend fun ronda(): Int {
        val nuevos = canal.entrantes()
        for (m in nuevos) {
            if (m.remitente.filter(Char::isDigit) !in autorizados.map { it.filter(Char::isDigit) }) continue
            val respuesta = comandoRapido(c, m.texto) ?: runCatching {
                val h = historiales.getOrPut(m.remitente) { mutableListOf() }
                h += Msg("user", m.texto)
                val (texto, msgs) = atenderMensaje(ctx, c, h)
                h.clear(); h.addAll(msgs.takeLast(20))
                texto
            }.getOrElse { "No pude pensar la respuesta ahora (${it.message}). Comandos sin IA: cuota, pedidos, hecho N, responder N texto." }
            canal.enviar(m.remitente, respuesta)
        }
        canal.confirmar(nuevos.map { it.id })
        return nuevos.size
    }
}

/**
 * Cliente del relay de WhatsApp (contrato en docs/whatsapp-gerente.md). Está listo pero apagado:
 * hace falta montar el relay y la cuenta de WhatsApp Cloud API antes de activarlo.
 */
class RelayWhatsApp(private val base: String, private val token: String) : CanalGerente {
    override val nombre = "WhatsApp"

    private fun http(metodo: String, ruta: String, cuerpo: JsonObject? = null): String {
        val con = (URL(base.trimEnd('/') + ruta).openConnection() as HttpURLConnection).apply {
            requestMethod = metodo; connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token"); setRequestProperty("Content-Type", "application/json")
            if (cuerpo != null) { doOutput = true; outputStream.use { it.write(cuerpo.toString().toByteArray()) } }
        }
        return con.inputStream.bufferedReader().use { it.readText() }.also { con.disconnect() }
    }

    override suspend fun entrantes(): List<MensajeEntrante> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val arr = com.google.gson.JsonParser.parseString(http("GET", "/mensajes")).asJsonArray
        arr.map { val o = it.asJsonObject; MensajeEntrante(o["id"].asString, o["de"].asString, o["texto"].asString, o["at"].asLong) }
    }

    override suspend fun enviar(destino: String, texto: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        http("POST", "/enviar", JsonObject().apply { addProperty("a", destino); addProperty("texto", texto.take(4000)) }); Unit
    }

    override suspend fun confirmar(ids: List<String>) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (ids.isNotEmpty()) http("POST", "/confirmar", JsonObject().apply { add("ids", JsonArray().apply { ids.forEach { add(it) } }) }); Unit
    }
}
