package com.klsbeauty.app.marca

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.db.ServiceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class PlantillasTest {
    private val servicios = listOf(
        ServiceEntity(1, "U02", "Uñas", "Manicure semipermanente", 38_000, supplyCost = 6_000, durationMin = 60),
        ServiceEntity(2, "C01", "Color", "Retoque de tinte", 70_000, supplyCost = 25_000, durationMin = 90)
    )

    @Test fun dibujaTodasLasPlantillas() {
        val l = Lienzo(ApplicationProvider.getApplicationContext())
        val salida = File("build/plantillas").apply { mkdirs() }
        val base = Pieza(etiqueta = "Solo hoy", titulo = "40 % en uñas", subtitulo = "Manicure semipermanente: antes $ 38.000, ahora $ 22.800",
            detalle = "Cupos limitados · aparta tu cita", cta = "Agenda por WhatsApp 300 000 0000 · @kalesa.belleza")
        for (p in Plantilla.entries) for (f in Formato.entries) {
            val pieza = if (p == Plantilla.LEMA) base.copy(titulo = "Tu belleza, nuestra pasión", etiqueta = "Belleza · Bienestar · Confianza") else base.copy(plantilla = p)
            val b = l.dibujar(pieza.copy(plantilla = p), f)
            assertEquals(f.w, b.width)
            File(salida, "${p.name}_${f.name}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test fun reglasDeMarca() {
        val (p, notas) = Marca.ajustar(Pieza(titulo = "SUPER PROMO BARATA!!! 💅", etiqueta = "hoy"), "300 000 0000", "")
        assertTrue(p.titulo, !p.titulo.contains("💅") && !p.titulo.contains("!!") && !p.titulo.contains("BARATA", true))
        assertTrue(notas.isNotEmpty())
        assertTrue(p.cta.contains("300 000 0000"))
    }

    @Test fun revisaDescuento() {
        val s = BusinessSettings()
        assertEquals(0, Marca.revisar(servicios[0], 20, s).nivel)
        assertEquals(2, Marca.revisar(servicios[0], 90, s).nivel)
    }

    @Test fun plantillaFijaEntiendeElPedido() {
        val r = Marca.plantillaFija("anuncia que hoy hay 40% en uñas semipermanente", servicios)
        assertEquals(40, r.descuento); assertEquals(1L, r.servicio?.id); assertEquals("Solo hoy", r.pieza.etiqueta)
    }
}
