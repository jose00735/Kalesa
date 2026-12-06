package com.klsbeauty.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.ui.theme.Kls

data class Bar(val label: String, val value: Float, val color: Color = Kls.Azul, val caption: String = "")

@Composable
fun BarChart(bars: List<Bar>, modifier: Modifier = Modifier, alto: Int = 140) {
    val max = (bars.maxOfOrNull { it.value } ?: 0f).coerceAtLeast(1f)
    Row(modifier.fillMaxWidth().height((alto + 40).dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEach { b ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                if (b.caption.isNotEmpty()) Text(b.caption, fontSize = 10.sp, color = Kls.Gris)
                Box(Modifier.fillMaxWidth().height((alto * (b.value / max)).coerceAtLeast(2f).dp)
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(b.color))
                Text(b.label, fontSize = 11.sp, color = Kls.Texto)
            }
        }
    }
}

@Composable
fun HBarChart(bars: List<Bar>, max: Float? = null, modifier: Modifier = Modifier) {
    val tope = (max ?: bars.maxOfOrNull { it.value } ?: 1f).coerceAtLeast(1f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        bars.forEach { b ->
            Column {
                Row {
                    Text(b.label, Modifier.weight(1f), fontSize = 13.sp, color = Kls.Texto)
                    if (b.caption.isNotEmpty()) Text(b.caption, fontSize = 12.sp, color = Kls.Gris)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Kls.Arena)) {
                    Box(Modifier.fillMaxWidth((b.value / tope).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(b.color))
                }
            }
        }
    }
}

@Composable
fun ProgressRing(progress: Float, centro: String, modifier: Modifier = Modifier, color: Color = Kls.Oro, tam: Int = 96) {
    Box(modifier.size(tam.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val d = Size(size.width - w, size.height - w)
            drawArc(Kls.Arena, 0f, 360f, false, Offset(w / 2, w / 2), d, style = Stroke(w))
            drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(w / 2, w / 2), d, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(centro, fontWeight = FontWeight.Bold, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
    }
}

/** Cascada GRR/NRR: base, pérdidas, contracción, ampliación y lo que queda. */
@Composable
fun RetentionWaterfall(base: Long, lost: Long, contraction: Long, expansion: Long, modifier: Modifier = Modifier) {
    val final = base - lost - contraction + expansion
    val bars = listOf(
        Bar("Base", base.toFloat(), Kls.Azul), Bar("Perdidas", lost.toFloat(), Kls.NoTexto),
        Bar("Contracción", contraction.toFloat(), Kls.Rosa), Bar("Expansión", expansion.toFloat(), Kls.OkTexto),
        Bar("Hoy", final.toFloat(), Kls.OroClaro)
    )
    BarChart(bars, modifier)
}

@Composable
fun Legend(items: List<Pair<String, Color>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { (t, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(c))
                Spacer(Modifier.width(4.dp)); Text(t, fontSize = 11.sp, color = Kls.Gris)
            }
        }
    }
}
