package com.klsbeauty.app.ai

import android.content.Context
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest

enum class EstadoNano(val texto: String) {
    DISPONIBLE("Listo en este teléfono"),
    DESCARGABLE("Hay que descargarlo (lo hace Android, gratis)"),
    DESCARGANDO("Descargándose…"),
    NO_DISPONIBLE("Este teléfono no tiene Gemini Nano"),
    ERROR("No se pudo consultar")
}

object Nano {
    suspend fun estado(): EstadoNano = runCatching {
        when (Generation.getClient().checkStatus()) {
            FeatureStatus.AVAILABLE -> EstadoNano.DISPONIBLE
            FeatureStatus.DOWNLOADABLE -> EstadoNano.DESCARGABLE
            FeatureStatus.DOWNLOADING -> EstadoNano.DESCARGANDO
            else -> EstadoNano.NO_DISPONIBLE
        }
    }.getOrElse { EstadoNano.ERROR }

    /** Descarga el modelo; avisa el progreso en bytes. Devuelve null si salió bien o el error. */
    suspend fun descargar(progreso: (Long) -> Unit): String? {
        var error: String? = null
        runCatching {
            Generation.getClient().download().collect { s ->
                when (s) {
                    is DownloadStatus.DownloadProgress -> progreso(s.totalBytesDownloaded)
                    is DownloadStatus.DownloadFailed -> error = s.e.message ?: "falló la descarga"
                    else -> {}
                }
            }
        }.onFailure { error = it.message }
        return error
    }
}

/** Gemini Nano en el propio teléfono: gratis y sin internet, pero sin herramientas y con poco contexto. */
class NanoProveedor(private val ctx: Context) : Proveedor {
    override val motor = Motor.NANO
    override val usaHerramientas = false

    override suspend fun chat(sistema: String, mensajes: List<Msg>, herramientas: List<Herramienta>, maxTokens: Int): Respuesta {
        when (Nano.estado()) {
            EstadoNano.DISPONIBLE -> {}
            EstadoNano.DESCARGABLE, EstadoNano.DESCARGANDO -> throw IaError("Gemini Nano aún no está descargado. Descárgalo en Ajustes → Inteligencia artificial.")
            else -> throw IaError("Este teléfono no tiene Gemini Nano. Usa la IA local o Claude para los anuncios.")
        }
        val prompt = buildString {
            appendLine(sistema); appendLine()
            mensajes.filter { it.rol != "tool" }.takeLast(4).forEach { appendLine((if (it.rol == "user") "Pedido: " else "Respuesta: ") + it.texto) }
            append("Respuesta:")
        }
        val r = Generation.getClient().generateContent(generateContentRequest(TextPart(prompt.take(6000))) {
            temperature = 0.4f
            maxOutputTokens = maxTokens.coerceAtMost(256)
        })
        val texto = r.candidates.firstOrNull()?.text.orEmpty()
        return Respuesta(texto.trim(), emptyList())
    }
}
