package com.klsbeauty.app.ui

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.klsbeauty.app.ui.components.conFormato
import com.klsbeauty.app.ui.components.sinFormato
import org.junit.Assert.*
import org.junit.Test

/** El chat muestra **negrita**, *cursiva*, títulos y viñetas sin enseñar los símbolos. */
class FormatoTest {
    private fun negritas(t: String) = conFormato(t).let { a -> a.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { a.text.substring(it.start, it.end) } }

    @Test fun negritaYCursiva() {
        val a = conFormato("Vamos **muy bien** hoy, *casi* en la meta")
        assertEquals("Vamos muy bien hoy, casi en la meta", a.text)
        assertEquals(listOf("muy bien"), negritas("Vamos **muy bien** hoy, *casi* en la meta"))
        assertTrue(a.spanStyles.any { it.item.fontStyle == FontStyle.Italic && a.text.substring(it.start, it.end) == "casi" })
    }

    @Test fun titulosYVinetas() {
        assertEquals("Resumen\n• Uñas: 5\n• Color: 2", sinFormato("## Resumen\n- Uñas: **5**\n* Color: 2"))
        assertEquals(listOf("Resumen", "5"), negritas("## Resumen\n- Uñas: **5**\n* Color: 2"))
    }

    @Test fun noTocaLoQueNoEsFormato() {
        assertEquals("5 * 3 = 15 y mi_archivo_nuevo", sinFormato("5 * 3 = 15 y mi_archivo_nuevo"))
    }

    @Test fun aMedioEscribirNoEnsenaLosAsteriscos() {
        assertEquals("Vamos muy", sinFormato("Vamos **muy"))
        assertEquals(listOf("muy"), negritas("Vamos **muy"))
        assertEquals("Vamos ", sinFormato("Vamos **"))
    }
}
