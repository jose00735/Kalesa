package com.klsbeauty.app.ai

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Fechas comerciales que mueven a las clientas de un salón en Colombia (y en Santa Marta).
 * Se calculan para cualquier año: el gerente las ve con anticipación para preparar campañas.
 */
data class FechaComercial(
    val clave: String,
    val nombre: String,
    val dia: LocalDate,        // el día clave
    val desde: LocalDate,      // cuándo empezar la campaña
    val hasta: LocalDate,      // cuándo termina la temporada
    val area: Area,
    val ideas: List<String>
)

object Calendario {
    private fun nEsimo(anio: Int, mes: Int, dow: DayOfWeek, n: Int) = LocalDate.of(anio, mes, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, dow))

    /** Domingo de Pascua (algoritmo anónimo gregoriano). */
    fun pascua(anio: Int): LocalDate {
        val a = anio % 19; val b = anio / 100; val c = anio % 100; val d = b / 4; val e = b % 4
        val f = (b + 8) / 25; val g = (b - f + 1) / 3; val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4; val l = (32 + 2 * e + 2 * i - h - k) % 7; val m = (a + 11 * h + 22 * l) / 451
        val mes = (h + l - 7 * m + 114) / 31; val dia = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(anio, mes, dia)
    }

    fun delAnio(a: Int): List<FechaComercial> {
        val madre = nEsimo(a, 5, DayOfWeek.SUNDAY, 2)
        val amor = nEsimo(a, 9, DayOfWeek.SATURDAY, 3)
        val pascua = pascua(a)
        return listOf(
            FechaComercial("temporada-turistica-inicio-$a", "Temporada de vacaciones (enero)", LocalDate.of(a, 1, 1), LocalDate.of(a, 1, 1), LocalDate.of(a, 1, 15), Area.MARKETING,
                listOf("Santa Marta se llena de turistas: pedicure y manicure 'listas para la playa'", "Alianzas con hoteles, hostales y Airbnb del sector", "Atender sin cita en horas valle")),
            FechaComercial("cuesta-enero-$a", "Cuesta de enero", LocalDate.of(a, 1, 16), LocalDate.of(a, 1, 10), LocalDate.of(a, 2, 15), Area.FINANZAS,
                listOf("Mes flojo: cuidar gastos y llenar huecos con clientas frecuentes", "Ajustar precios con el nuevo salario mínimo y avisar con 2 semanas", "Retoques a precio de clienta fiel en lugar de descuentos generales")),
            FechaComercial("mujer-$a", "Día de la Mujer (8 de marzo)", LocalDate.of(a, 3, 8), LocalDate.of(a, 2, 25), LocalDate.of(a, 3, 8), Area.MARKETING,
                listOf("Planes para empresas: manicure exprés para el personal femenino", "Combo 'consiéntete' con spa de manos", "Bonos de regalo para que las parejas o jefes los compren")),
            FechaComercial("semana-santa-$a", "Semana Santa", pascua.minusDays(3), pascua.minusDays(17), pascua, Area.MARKETING,
                listOf("Temporada alta de turismo en Santa Marta: abrir agenda antes de viajar", "Pedicure para viaje y playa", "Definir horario de los días santos con anticipación")),
            FechaComercial("madre-$a", "Día de la Madre (segundo domingo de mayo)", madre, madre.minusDays(21), madre, Area.MARKETING,
                listOf("La fecha más fuerte del primer semestre: abrir agenda y pedir abono desde 3 semanas antes", "Bonos de regalo para que los hijos los compren", "Combo madre e hija", "Horario extendido la semana anterior")),
            FechaComercial("prima-junio-$a", "Prima de mitad de año y vacaciones", LocalDate.of(a, 6, 20), LocalDate.of(a, 6, 10), LocalDate.of(a, 7, 15), Area.MARKETING,
                listOf("La prima se paga a más tardar el 30 de junio: clientas con más presupuesto", "Paquetes de vacaciones (manicure + pedicure)", "Turismo de mitad de año en Santa Marta")),
            FechaComercial("amor-amistad-$a", "Amor y Amistad (tercer sábado de septiembre)", amor, amor.minusDays(18), amor, Area.MARKETING,
                listOf("Bonos para el amigo secreto", "Promoción para ir con la amiga (2 personas)", "Diseños de corazones y tonos rojos y rosados en redes")),
            FechaComercial("halloween-$a", "Halloween", LocalDate.of(a, 10, 31), LocalDate.of(a, 10, 15), LocalDate.of(a, 10, 31), Area.MARKETING,
                listOf("Diseños temáticos de uñas para disfraces y fiestas", "Concurso de diseño en Instagram (que etiqueten a una amiga)")),
            FechaComercial("grados-fiestas-$a", "Grados y fiestas de fin de año", LocalDate.of(a, 11, 28), LocalDate.of(a, 11, 1), LocalDate.of(a, 12, 6), Area.MARKETING,
                listOf("Paquetes para graduandas y sus mamás", "Alianzas con colegios y academias cercanas", "Agendar con anticipación para fiestas de empresa")),
            FechaComercial("diciembre-$a", "Diciembre: prima, Navidad y Año Nuevo", LocalDate.of(a, 12, 24), LocalDate.of(a, 11, 15), LocalDate.of(a, 12, 31), Area.MARKETING,
                listOf("La prima de diciembre se paga a más tardar el 20: el mes de más demanda", "Vender citas con anticipación desde mediados de noviembre y pedir abono", "Horario extendido y lista de espera para cancelaciones", "Diseños navideños, velitas (7 de diciembre) y fin de año", "Comprar inventario extra antes del 1 de diciembre", "Temporada turística en Santa Marta hasta mediados de enero")),
            FechaComercial("precios-anuales-$a", "Revisión anual de precios", LocalDate.of(a, 1, 15), LocalDate.of(a - 1, 12, 15), LocalDate.of(a, 1, 31), Area.FINANZAS,
                listOf("Subir precios según el salario mínimo y los costos", "Avisar a las clientas con 2 semanas", "Mantener un servicio de entrada para no perder clientas sensibles al precio"))
        )
    }

    /** Fechas cuya campaña empieza o está activa en los próximos [dias]. */
    fun proximas(hoy: LocalDate = com.klsbeauty.app.Reloj.hoy(), dias: Int = 60): List<FechaComercial> =
        (delAnio(hoy.year) + delAnio(hoy.year + 1))
            .filter { it.hasta >= hoy && it.desde <= hoy.plusDays(dias.toLong()) }
            .sortedBy { it.desde }

    /** Quincena: muchos reciben el pago el 15 y el 30; las clientas agendan uno o dos días después. */
    fun esQuincena(d: LocalDate = com.klsbeauty.app.Reloj.hoy()) = d.dayOfMonth in 15..17 || d.dayOfMonth >= 30 || d.dayOfMonth <= 2
}

/** Estrategias probadas para salones de belleza: el gerente las consulta y las propone cuando aplican. */
data class Jugada(val titulo: String, val area: Area, val cuando: String, val como: String, val medir: String)

object Playbook {
    val jugadas = listOf(
        Jugada("Agendar la próxima cita antes de que se vaya", Area.CLIENTAS, "Siempre, al cerrar cada servicio",
            "Ofrecer fecha concreta según el retoque del servicio y confirmar por WhatsApp 1–2 días antes; las citas reagendadas una sola vez se cancelan mucho", "Porcentaje de clientas que salen con cita y cuántas asisten"),
        Jugada("Recuperar clientas a los 60–90 días", Area.CLIENTAS, "Cuando aparecen clientas en riesgo",
            "Mensaje personal con su servicio favorito y un espacio disponible; volver a escribir es más barato que conseguir clientas nuevas", "Clientas en riesgo que vuelven en 15 días"),
        Jugada("Plan mensual o membresía de uñas", Area.FINANZAS, "Cuando ya hay clientas que vienen cada 2–3 semanas",
            "Pago mensual fijo por 2 servicios con un beneficio (diseño incluido o prioridad en agenda); da ingreso fijo", "Clientas inscritas, visitas por mes de las inscritas"),
        Jugada("Programa de referidas", Area.MARKETING, "Siempre; más fuerte al abrir",
            "La clienta que trae a una amiga recibe un beneficio y la amiga también (diseño gratis o un % en el primer servicio)", "Clientas nuevas por referida al mes"),
        Jugada("Precio en horas valle", Area.OPERACION, "Cuando hay días u horas que siempre quedan vacíos",
            "Descuento moderado (10–15 %) solo en esas horas para mover la demanda, nunca en las horas llenas", "Ocupación de las horas valle antes y después"),
        Jugada("Combos y servicios adicionales", Area.MARKETING, "Para subir el ticket promedio",
            "Manicure + pedicure, spa de manos, diseño o retiro incluidos; ofrecerlos durante el servicio", "Ticket promedio y % de servicios con adicional"),
        Jugada("Bonos de regalo", Area.MARKETING, "Antes de Madre, Amor y Amistad, Navidad y Día de la Mujer",
            "Bono impreso o digital con la marca; quien lo compra trae a una clienta nueva", "Bonos vendidos y redimidos"),
        Jugada("Antes y después en redes (reels)", Area.MARKETING, "Cada semana",
            "3 publicaciones semanales: trabajos con permiso de la clienta, proceso, tendencias; pauta pequeña al que mejor funcione a 3–5 km", "Mensajes que llegan por Instagram y citas que salen de ahí"),
        Jugada("Reseñas en Google", Area.MARKETING, "Desde la apertura",
            "Pedir la reseña al final de un buen servicio con el enlace directo; responder todas", "Número de reseñas y calificación"),
        Jugada("Alianzas locales", Area.MARKETING, "Temporada turística, grados y fechas especiales",
            "Hoteles y hostales, gimnasios, tiendas de ropa, peluquerías sin uñas, colegios para grados: bonos cruzados", "Clientas nuevas por alianza"),
        Jugada("Campaña de quincena", Area.MARKETING, "Los días 15 y 30 (más 1–2 días)",
            "Recordatorio de agenda y de retoques justo cuando las clientas reciben su pago", "Citas agendadas en esos días"),
        Jugada("Abono para reservar en temporada alta", Area.FINANZAS, "Diciembre, Día de la Madre, Semana Santa",
            "Pedir un abono para apartar la cita evita que se pierdan espacios por inasistencias", "Inasistencias en temporada"),
        Jugada("Lista de espera", Area.OPERACION, "Semanas con agenda llena",
            "Anotar a las clientas que no alcanzaron cupo y llamarlas cuando alguien cancele", "Espacios cancelados que se vuelven a llenar"),
        Jugada("Saludo y regalo de cumpleaños", Area.CLIENTAS, "Cada semana",
            "Mensaje personal y diseño de regalo o un % la semana del cumpleaños", "Cumpleañeras que agendan"),
        Jugada("Compras justas de inventario", Area.INVENTARIO, "Cada semana y antes de temporadas",
            "Comprar lo sugerido por la app, con extra solo antes de temporada alta; usar primero lo que vence", "Agotados y productos vencidos al mes")
    )
}
