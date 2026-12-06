package com.klsbeauty.app.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Paleta Kalesa: azul gamuza, oro y arena. */
object Kls {
    val Azul = Color(0xFF133551)
    val AzulProfundo = Color(0xFF0B1F33)
    val AzulClaro = Color(0xFF2C5078)
    val Oro = Color(0xFF8A6324)
    val OroClaro = Color(0xFFBC8743)
    val OroBrillo = Color(0xFFF2D68F)
    val Beige = Color(0xFFE3D0BF)
    val Arena = Color(0xFFF1E9DF)
    val RosaPalo = Color(0xFFE0B8AC)
    val Rosa = Color(0xFFB07A6C)
    val RosaOscuro = Color(0xFF7A3E31)
    val Fondo = Color(0xFFF7F4EF)
    val Tarjeta = Color(0xFFFFFDF9)
    val Linea = Color(0xFFE6DACB)
    val Texto = Color(0xFF1E2A3C)
    val Gris = Color(0xFF6E6458)
    val Blanco = Color.White
    val OkFondo = Color(0xFFE2EEE3)
    val OkTexto = Color(0xFF2F6540)
    val NoFondo = Color(0xFFF6DEDA)
    val NoTexto = Color(0xFF9E2F2A)
    val AlertaFondo = Color(0xFFF7E8CC)
    val AlertaTexto = Color(0xFF7A5216)
    val NuevaFondo = Color(0xFFDCE4EE)
    val NuevaTexto = Color(0xFF133551)

    /** Oro metálico en degradado, para filetes y letras de la marca. */
    val OroDegradado: Brush = Brush.linearGradient(
        0f to Color(0xFF8A5F22),
        0.32f to Color(0xFFC9963F),
        0.52f to Color(0xFFF2D68F),
        0.7f to Color(0xFFBC8743),
        1f to Color(0xFF7A531B)
    )

    /** Fondo azul tipo gamuza con un brillo arriba a la izquierda. */
    fun gamuza(ancho: Float, alto: Float): Brush = Brush.radialGradient(
        0f to AzulClaro,
        0.5f to Azul,
        1f to Color(0xFF0A1D31),
        center = Offset(0.3f * ancho, 0.22f * alto),
        radius = maxOf(ancho, alto) * 1.05f
    )
}
