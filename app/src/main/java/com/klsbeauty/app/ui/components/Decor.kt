package com.klsbeauty.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.klsbeauty.app.ui.theme.Kls

/** Corona de Kalesa dentro de un lienzo centrado en el origen (coordenadas de -70 a 70). */
fun corona(scope: DrawScope, color: Color, escala: Float) = with(scope) {
    val c = Offset(size.width / 2, size.height / 2)
    fun p(x: Float, y: Float) = Offset(c.x + x * escala, c.y + y * escala)
    val path = Path().apply {
        moveTo(p(-60f, 26f).x, p(-60f, 26f).y)
        listOf(-70f to -30f, -34f to -2f, 0f to -46f, 34f to -2f, 70f to -30f, 60f to 26f).forEach {
            lineTo(p(it.first, it.second).x, p(it.first, it.second).y)
        }
        close()
    }
    drawPath(path, color, style = Stroke(width = 7f * escala, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val a = p(-62f, 34f)
    drawRoundRect(color, a, Size(124f * escala, 14f * escala), CornerRadius(7f * escala))
    listOf(Triple(-70f, -38f, 9f), Triple(0f, -56f, 10f), Triple(70f, -38f, 9f)).forEach { (x, y, r) ->
        drawCircle(color, r * escala, p(x, y))
    }
}

@Composable
fun Coronita(size: Dp = 22.dp, color: Color = Kls.Oro) {
    Canvas(Modifier.size(size)) { corona(this, color, this.size.minDimension / 150f) }
}

@Composable
fun DivisorOro(ancho: Dp = 220.dp, alto: Dp = 22.dp) {
    Canvas(Modifier.width(ancho).height(alto)) {
        val y = size.height / 2
        val medio = size.width / 2
        drawLine(Kls.OroClaro, Offset(0f, y), Offset(medio - 22.dp.toPx(), y), 1.dp.toPx())
        drawLine(Kls.OroClaro, Offset(medio + 22.dp.toPx(), y), Offset(size.width, y), 1.dp.toPx())
        val r = 4.dp.toPx()
        val rombo = Path().apply {
            moveTo(medio, y - r); lineTo(medio + r, y); lineTo(medio, y + r); lineTo(medio - r, y); close()
        }
        drawPath(rombo, Kls.Oro)
        drawCircle(Kls.OroClaro, 2.dp.toPx(), Offset(medio - 14.dp.toPx(), y))
        drawCircle(Kls.OroClaro, 2.dp.toPx(), Offset(medio + 14.dp.toPx(), y))
    }
}

@Composable
fun EsquinaOro(tam: Dp = 28.dp) {
    Canvas(Modifier.size(tam)) {
        val w = 1.5.dp.toPx()
        drawLine(Kls.OroClaro, Offset(0f, 0f), Offset(size.width, 0f), w)
        drawLine(Kls.OroClaro, Offset(0f, 0f), Offset(0f, size.height), w)
    }
}

@Composable
fun ArcoKalesa(modifier: Modifier = Modifier, color: Color = Kls.OroClaro) {
    Canvas(modifier) {
        drawArc(color, 180f, 180f, false, Offset(0f, 0f), Size(size.width, size.width),
            style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
fun LogoKalesa(tam: Dp = 120.dp) {
    Box {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.klsbeauty.app.R.drawable.logo_kalesa),
            contentDescription = "Kalesa", modifier = Modifier.size(tam)
        )
    }
}
