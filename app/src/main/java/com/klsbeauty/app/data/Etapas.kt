package com.klsbeauty.app.data

/** Las 11 etapas del manual (0 a 10), con su módulo en la app. */
data class Etapa(
    val numero: Int,
    val nombre: String,
    val cuando: String,
    val objetivo: String,
    val resumen: List<String>,
    val modulo: String,
    val moduloNombre: String
)

object Etapas {
    val todas: List<Etapa> = listOf(Etapa(0, "Fundamentos", "Semana 1-2", "Saber qué vendes y a quién", listOf("Escribe tu propuesta de valor en una frase: para quién, qué ofreces y qué te hace diferente.", "Define el retrato de tu clienta ideal.", "Visita o escribe a 5 salones como cliente incógnito (\"ir como clienta normal a la competencia\") y anota sus precios.", "Escoge 3 diferenciadores: cercanía, bioseguridad visible, puntualidad, garantía."), "mercado", "Mercado y mano de obra"),
        Etapa(1, "Legal y bioseguridad", "Semana 2-5", "Abrir sin miedo a una multa", listOf("RUT y matrícula mercantil en la Cámara de Comercio de Santa Marta.", "Concepto sanitario favorable (\"certificado de la Secretaría de Salud\") según la Resolución 2117 de 2010.", "Manual de bioseguridad (Res. 2827 de 2006), plan de residuos, fumigación, extintor y botiquín.", "Autorización de datos de las clientas (Ley 1581 de 2012)."), "ruta", "Esta lista de chequeo"),
        Etapa(2, "Montaje del garaje", "Semana 3-6", "Un espacio lindo y sanitario", listOf("Gasta primero en lo que exige la ley y lo que te deja trabajar; decoración después.", "Separa el garaje del resto de la casa, con luz blanca y buena ventilación.", "Guarda una reserva de caja (\"plata solo para emergencias del negocio\") que no se toca.", "Las compras de fase B se pagan con utilidades, no con el capital inicial."), "inversion", "Inversión"),
        Etapa(3, "Servicios y precios", "Semana 4-6", "Cobrar lo justo y ganar", listOf("Costea cada servicio (\"calcula cuánto te cuesta en materiales\").", "Mira la ganancia por hora, no solo el precio.", "Cobra extras, arma combos y sube precios una vez al año.", "Actualiza los precios de la competencia cada 3 meses."), "servicios", "Servicios y precios"),
        Etapa(4, "Finanzas", "Semana 5-6", "Saber si ganas antes de abrir", listOf("Conoce tus gastos fijos (\"los que pagas aunque no venga nadie\").", "Punto de equilibrio (\"ventas donde no ganas ni pierdes\") = gastos fijos ÷ margen.", "Cuenta solo para el negocio y sueldo fijo el mismo día cada mes.", "Excedente: 50 % reinversión, 30 % reserva, 20 % impuestos y legales."), "finanzas", "Finanzas"),
        Etapa(5, "Marca y lanzamiento", "Semana 6-8", "Agenda llena el primer mes", listOf("Instagram como vitrina, WhatsApp Business para vender, Google Maps para que te encuentren.", "Fotos con 6-10 modelos antes de abrir.", "Preventa con descuento y programa de referidas desde la primera clienta.", "Responde en menos de 15 minutos ofreciendo dos horarios concretos."), "agenda", "Agenda"),
        Etapa(6, "Inventario", "Desde la apertura", "Nunca quedarte sin material", listOf("Cada producto con stock mínimo (\"cantidad con la que vuelves a pedir\").", "Conteo cada sábado y pedido semanal.", "PEPS: \"primero en entrar, primero en salir\".", "No compres todos los colores: los 20 que más se piden + 4 o 5 de temporada."), "inventario", "Inventario"),
        Etapa(7, "Clientela", "Desde la apertura", "Conocer a cada clienta", listOf("Book of business (\"tu cartera de clientas y lo que les gusta\").", "Ficha en la primera visita, actualizada en cada visita.", "Registra cada servicio vendido.", "Nunca sale una clienta sin su próxima cita."), "clientas", "Clientas"),
        Etapa(8, "Retención", "Mes 3 en adelante", "Que vuelvan y gasten más", listOf("GRR (\"de lo que te pagaban, cuánto conservas\"): meta 75 % o más.", "NRR (\"lo mismo, sumando lo que gastan de más\"): meta 100 % o más.", "Escribe cada semana a las clientas en riesgo.", "Tarjeta de fidelidad, garantía y detalle de cumpleaños."), "retencion", "Retención"),
        Etapa(9, "Equipo", "Mes 6 en adelante", "Crecer sin hacerlo todo tú", listOf("Contrata cuando la ocupación pase del 80 % dos meses seguidos.", "Una empleada de salario mínimo cuesta mucho más que el salario: calcula el costo real.", "La comisión solo se paga cuando hay venta; cuidado con el \"contrato realidad\".", "Prueba técnica, manual de bioseguridad y estándar de atención Kalesa."), "equipo", "Equipo"),
        Etapa(10, "Escalar", "Año 2", "De salón a marca", listOf("Escalar (\"crecer sin que el trabajo crezca igual que tus horas\").", "Orden: subir ticket → membresías → segunda silla → productos → cursos → segundo punto.", "Solo se escala lo que ya funciona: varios meses en la meta con GRR alto.", "Escribe tus procesos para poder delegar."), "finanzas", "Finanzas"));
}
