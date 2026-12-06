package com.klsbeauty.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.R

val Jost = FontFamily(
    Font(R.font.jost_regular, FontWeight.Light),
    Font(R.font.jost_regular, FontWeight.Normal),
    Font(R.font.jost_medium, FontWeight.Medium),
    Font(R.font.jost_semibold, FontWeight.SemiBold),
    Font(R.font.jost_semibold, FontWeight.Bold)
)

val Cormorant = FontFamily(
    Font(R.font.cormorant_medium, FontWeight.Normal),
    Font(R.font.cormorant_medium, FontWeight.Medium),
    Font(R.font.cormorant_semibold, FontWeight.SemiBold),
    Font(R.font.cormorant_bold, FontWeight.Bold)
)

/** Letra de firma para la marca ("Kalesa" en script). */
val Pinyon = FontFamily(Font(R.font.pinyon_script, FontWeight.Normal))

// Nombres heredados de versiones anteriores de la marca.
val Poppins = Jost
val Lora = Cormorant

private val KlsColors = lightColorScheme(
    primary = Kls.Azul,
    onPrimary = Kls.OroBrillo,
    primaryContainer = Kls.Beige,
    onPrimaryContainer = Kls.Azul,
    secondary = Kls.Oro,
    onSecondary = Kls.Blanco,
    secondaryContainer = Kls.Arena,
    onSecondaryContainer = Kls.Azul,
    tertiary = Kls.Rosa,
    onTertiary = Kls.Blanco,
    background = Kls.Fondo,
    onBackground = Kls.Texto,
    surface = Kls.Tarjeta,
    onSurface = Kls.Texto,
    surfaceVariant = Kls.Arena,
    onSurfaceVariant = Kls.Gris,
    error = Kls.NoTexto,
    outline = Kls.OroClaro,
    outlineVariant = Kls.Linea,
    surfaceContainer = Kls.Tarjeta,
    surfaceContainerHigh = Kls.Tarjeta,
    surfaceContainerHighest = Kls.Arena,
    surfaceContainerLow = Kls.Tarjeta
)

private val base = Typography()

private val KlsType = Typography(
    displaySmall = TextStyle(color = Kls.Azul, fontSize = 33.sp, fontWeight = FontWeight.Bold, fontFamily = Cormorant),
    headlineMedium = TextStyle(fontSize = 29.sp, fontWeight = FontWeight.Bold, fontFamily = Cormorant),
    headlineSmall = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold, fontFamily = Cormorant),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Cormorant),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFamily = Jost),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFamily = Jost),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, fontFamily = Jost),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, fontFamily = Jost),
    bodySmall = base.bodySmall.copy(fontSize = 12.5.sp, fontFamily = Jost),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, fontFamily = Jost),
    labelMedium = base.labelMedium.copy(fontFamily = Jost),
    labelSmall = base.labelSmall.copy(fontFamily = Jost)
)

@Composable
fun KlsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = KlsColors, typography = KlsType, content = content)
}
