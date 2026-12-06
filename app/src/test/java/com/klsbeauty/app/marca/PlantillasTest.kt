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

    @Test fun dibujaCartaServicioYMembresia() {
        val l = Lienzo(ApplicationProvider.getApplicationContext())
        val salida = File("build/plantillas").apply { mkdirs() }
        val carta = listOf("Manicure semipermanente" to 38_000L, "Pedicure semipermanente" to 40_000L, "Diseño de cejas" to 15_000L, "Lifting de pestañas" to 60_000L,
            "Depilación con cera" to 12_000L, "Maquillaje social" to 80_000L, "Tinte completo cabello medio" to 110_000L, "Tratamiento de hidratación" to 45_000L)
            .map { (n, p) -> ItemCarta(n, p, desde = true, icono = Icono.para("", n)) }
        val cta = "Agenda por WhatsApp 300 000 0000 · @kalesa.belleza"
        for (f in Formato.entries) {
            for ((nombre, pieza) in listOf(
                "CARTA8" to Pieza(Plantilla.CARTA, etiqueta = "Resalta tu belleza", titulo = "Nuestros servicios", cta = cta, items = carta),
                "CARTA3" to Pieza(Plantilla.CARTA, etiqueta = "Lista de precios", titulo = "Cejas y pestañas", cta = cta, items = carta.subList(2, 5)),
                "SERVICIO" to Pieza(Plantilla.SERVICIO, etiqueta = "Uñas", titulo = "Manicure semipermanente", subtitulo = "Brillo y color hasta por 3 semanas", detalle = "Diseño sencillo incluido",
                    cta = cta, items = listOf(carta[0]), precio = "$ 38.000", precioNota = "desde"),
                "MEMBRESIA" to Pieza(Plantilla.MEMBRESIA, etiqueta = "Membresía Kalesa", titulo = "Manos siempre lindas", subtitulo = "Prioridad en la agenda y diseño incluido",
                    detalle = "Ahorras $ 18.000 frente al precio de cada servicio", cta = cta, precio = "$ 99.000", precioNota = "al mes",
                    items = listOf(ItemCarta("2 × Manicure semipermanente", icono = Icono.UNAS), ItemCarta("1 × Diseño de cejas", icono = Icono.CEJAS)))
            )) {
                val b = l.dibujar(pieza, f)
                assertEquals(f.w, b.width)
                File(salida, "nueva_${nombre}_${f.name}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }

    /** Promoción, aviso, frase y servicio con una foto de internet (build/foto_prueba.jpg si existe; si no, un degradé). */
    @Test fun dibujaConFoto() {
        val l = Lienzo(ApplicationProvider.getApplicationContext())
        val salida = File("build/plantillas").apply { mkdirs() }
        val foto = File("build/foto_prueba.jpg").takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
            ?: Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB07A6C.toInt()) }
        val cta = "Agenda por WhatsApp 300 000 0000 · @kalesa.belleza"
        val credito = "Foto: Ana Pérez · CC BY"
        for (f in Formato.entries) for ((n, p) in listOf(
            "PROMO" to Pieza(Plantilla.PROMO, etiqueta = "Solo esta semana", titulo = "20 % en semipermanente", subtitulo = "Manicure semipermanente", detalle = "Cupos limitados · aparta tu cita", cta = cta, foto = foto, credito = credito),
            "AVISO" to Pieza(Plantilla.AVISO, etiqueta = "Novedad", titulo = "Llegó el polygel", subtitulo = "Uñas más livianas y resistentes", detalle = "Pregúntanos por los diseños", cta = cta, foto = foto, credito = credito),
            "LEMA" to Pieza(Plantilla.LEMA, titulo = "Tu belleza, nuestra pasión", etiqueta = "Belleza · Bienestar · Confianza", cta = cta, foto = foto, credito = credito),
            "SERVICIO" to Pieza(Plantilla.SERVICIO, etiqueta = "Uñas", titulo = "Manicure semipermanente", subtitulo = "Brillo y color hasta por 3 semanas", cta = cta,
                items = listOf(ItemCarta("Manicure semipermanente", 38_000L, true, foto, Icono.UNAS)), precio = "$ 38.000", precioNota = "desde", foto = foto, credito = credito)
        )) {
            val b = l.dibujar(p, f)
            assertEquals(f.w, b.width)
            File(salida, "foto_${n}_${f.name}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test fun iconoSegunServicio() {
        assertEquals(Icono.UNAS, Icono.para("Uñas", "Combo manos y pies semipermanente"))
        assertEquals(Icono.CEJAS, Icono.para("Belleza integral", "Cejas con henna"))
        assertEquals(Icono.PESTANAS, Icono.para("Belleza integral", "Lifting de pestañas"))
        assertEquals(Icono.CABELLO, Icono.para("Cabello", "Keratina"))
        assertEquals(Icono.COLOR, Icono.para("Color", "Mechas o balayage (desde)"))
        assertEquals(Icono.DEPILACION, Icono.para("Belleza integral", "Depilación con cera (bozo o axila)"))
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
