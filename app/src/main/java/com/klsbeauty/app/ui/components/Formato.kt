package com.klsbeauty.app.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * El formato sencillo que usan los modelos (Markdown): **negrita**, *cursiva* o _cursiva_,
 * títulos con «#» y viñetas con «-» o «*». Los símbolos no se muestran.
 * Sirve también a medio escribir: un «**» que todavía no se cierra se esconde.
 */
fun conFormato(texto: String): AnnotatedString = buildAnnotatedString {
    val lineas = texto.split('\n')
    lineas.forEachIndexed { n, cruda ->
        var linea = cruda
        val titulo = Regex("^\\s{0,3}#{1,6}\\s+").find(linea)
        if (titulo != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { enLinea(linea.substring(titulo.range.last + 1).trimEnd('#', ' ')) }
        } else {
            val vineta = Regex("^(\\s*)[-*+]\\s+").find(linea)
            if (vineta != null) {
                append(vineta.groupValues[1]); append("• ")
                linea = linea.substring(vineta.range.last + 1)
            }
            enLinea(linea)
        }
        if (n < lineas.lastIndex) append('\n')
    }
}

/** Solo el texto, sin los símbolos de formato (para copiar o para notificaciones). */
fun sinFormato(texto: String): String = conFormato(texto).text

private fun AnnotatedString.Builder.enLinea(s: String) {
    var negrita = false
    var cursiva: Char? = null
    var i = 0
    fun estilo() = SpanStyle(
        fontWeight = if (negrita) FontWeight.Bold else null,
        fontStyle = if (cursiva != null) FontStyle.Italic else null,
    )
    val trozo = StringBuilder()
    fun soltar() {
        if (trozo.isEmpty()) return
        if (negrita || cursiva != null) withStyle(estilo()) { append(trozo.toString()) } else append(trozo.toString())
        trozo.clear()
    }
    while (i < s.length) {
        val c = s[i]
        if ((c == '*' || c == '_') && i + 1 < s.length && s[i + 1] == c) {
            // «**» o «__»: abre si hay con qué cerrarlo (o si la respuesta aún se está escribiendo y es lo último).
            val cierre = s.indexOf("$c$c", i + 2)
            if (negrita || cierre > i + 2 || cierre == -1 && s.substring(i + 2).isNotBlank()) {
                soltar(); negrita = !negrita; i += 2; continue
            }
            if (cierre == -1) { i += 2; continue } // «**» suelto al final: se esconde
        }
        if ((c == '*' || c == '_') && cursiva == null) {
            val antes = s.getOrNull(i - 1)
            val despues = s.getOrNull(i + 1)
            val cierre = s.indexOf(c, i + 1)
            // Solo si parece énfasis: pegado a una palabra y con su pareja (así «5 * 3» o «mi_archivo» quedan iguales).
            if (despues != null && !despues.isWhitespace() && (antes == null || !antes.isLetterOrDigit()) &&
                cierre > i + 1 && !s[cierre - 1].isWhitespace() && s.getOrNull(cierre + 1)?.isLetterOrDigit() != true) {
                soltar(); cursiva = c; i++; continue
            }
        } else if (c == cursiva) {
            soltar(); cursiva = null; i++; continue
        }
        trozo.append(c); i++
    }
    soltar()
}
