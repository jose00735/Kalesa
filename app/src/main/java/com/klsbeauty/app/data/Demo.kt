package com.klsbeauty.app.data

import androidx.room.withTransaction
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.db.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Demostración: un salón inventado que lleva seis meses creciendo y hoy está en su punto de equilibrio
 * (las ventas ya cubren todos los gastos fijos, incluido el arriendo). Sirve para ver cómo se ve la app
 * con el negocio andando. Todo se borra al decirle al gerente que ahora sí va en serio.
 */
object Demo {
    /** Gastos que la demostración suma a las plantillas del manual: un salón con local propio. */
    val gastosExtra = listOf(
        FixedCostEntity(concept = "Arriendo del local", monthly = 900_000L, type = "Arriendo", notes = "Demostración"),
        FixedCostEntity(concept = "Contador (mensual)", monthly = 150_000L, type = "Legal", notes = "Demostración")
    )

    /** Qué tan cerca del punto de equilibrio estuvo cada mes, del más viejo al anterior al actual. */
    private val curva = listOf(0.45, 0.60, 0.74, 0.87, 1.03)

    private val nombres = listOf("Laura", "Paola", "Daniela", "Valentina", "Camila", "Andrea", "Natalia", "Carolina", "Mariana", "Juliana",
        "Sofía", "Isabella", "Luisa", "Diana", "Katherine", "Yuliana", "Melissa", "Vanessa", "Tatiana", "Lorena", "Marcela", "Patricia",
        "Gloria", "Sandra", "Adriana", "Claudia", "Mónica", "Ángela", "Viviana", "Liliana", "Jennifer", "Stefany", "Alejandra", "Gabriela",
        "Manuela", "Salomé", "Ximena", "Paula", "Karen", "Lina", "Johana", "Erika", "Yesenia", "Margarita", "Rosa", "Esther", "Fernanda", "Ana")
    private val apellidos = listOf("Rodríguez", "Gómez", "Martínez", "Pérez", "Díaz", "Hernández", "Romero", "Castro", "Vargas", "Ospina",
        "Mejía", "Rojas", "Cárdenas", "Pinto", "Barrios", "De la Hoz", "Charris", "Granados", "Orozco", "Fontalvo")
    private val fuentes = listOf("Instagram", "Referida", "WhatsApp", "Pasó por el local", "Facebook")

    /** Cuántas veces sale cada servicio (por código): el semipermanente manda, como en un salón real. */
    private val peso = mapOf("U03" to 25.0, "U01" to 10.0, "U04" to 10.0, "B01" to 8.0, "U06" to 8.0, "U02" to 6.0, "U05" to 6.0,
        "U07" to 4.0, "U10" to 4.0, "U08" to 3.0, "C01" to 3.0, "B02" to 3.0, "B03" to 3.0, "B04" to 3.0, "U09" to 2.0, "U11" to 2.0,
        "U12" to 2.0, "C04" to 2.0, "C05" to 2.0, "C02" to 1.0, "B05" to 1.0, "C03" to 0.5)

    data class Datos(
        val clientas: List<ClientEntity>, val visitas: List<VisitEntity>, val citas: List<AppointmentEntity>,
        val gastos: List<ExpenseEntity>, val plan: PlanEntity, val planItems: List<PlanItemEntity>,
        val membresias: List<MembresiaEntity>, val pagos: List<MembresiaPagoEntity>
    )

    private fun laborable(d: LocalDate) = d.dayOfWeek != DayOfWeek.SUNDAY

    /** Aporte de un servicio a cubrir gastos fijos: precio − materiales − costos variables. */
    fun aporte(s: ServiceEntity, precio: Long, varPct: Int) = precio - s.supplyCost - precio * varPct / 100.0

    /** Genera el negocio inventado. Puro y repetible (misma semilla, mismos datos) para poder probarlo. */
    fun generar(servicios: List<ServiceEntity>, fijos: Long, varPct: Int, hoy: LocalDate = com.klsbeauty.app.Reloj.hoy(), rnd: Random = Random(7)): Datos {
        val activos = servicios.filter { it.active && (peso[it.code] ?: 0.0) > 0 }
        val total = activos.sumOf { peso[it.code]!! }
        fun servicio(): ServiceEntity {
            var x = rnd.nextDouble() * total
            for (s in activos) { x -= peso[s.code]!!; if (x <= 0) return s }
            return activos.last()
        }
        val clientas = mutableListOf<ClientEntity>()
        val visitas = mutableListOf<VisitEntity>()
        fun nuevaClienta(dia: LocalDate): ClientEntity {
            val n = "${nombres[clientas.size % nombres.size]} ${apellidos[rnd.nextInt(apellidos.size)]}"
            val c = ClientEntity(id = clientas.size + 1L, name = n, firstVisitDay = dia.toEpochDay(), source = fuentes[rnd.nextInt(fuentes.size)],
                birthday = if (rnd.nextInt(3) > 0) "%02d-%02d".format(rnd.nextInt(1, 13), rnd.nextInt(1, 29)) else "",
                favoriteLine = if (rnd.nextInt(5) == 0) "Color" else "Uñas", dataConsent = true,
                createdAt = dia.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            clientas += c; return c
        }

        val actual = YearMonth.from(hoy)
        for ((k, f) in (curva + 1.0).withIndex()) {
            val ym = actual.minusMonths((curva.size - k).toLong())
            val esActual = ym == actual
            val ultimoDia = if (esActual) hoy.minusDays(1) else ym.atEndOfMonth()
            val dias = (1..ultimoDia.dayOfMonth).map { ym.atDay(it) }.filter(::laborable)
            if (dias.isEmpty()) continue
            // El mes en curso va al ritmo del equilibrio: lo cubre completo al terminar el mes.
            val meta = fijos * f * (if (esActual) ultimoDia.dayOfMonth.toDouble() / ym.lengthOfMonth() else 1.0)
            var cubierto = 0.0
            while (cubierto < meta) {
                val dia = dias[rnd.nextInt(dias.size)]
                val nueva = clientas.isEmpty() || rnd.nextDouble() < (if (k == 0) 0.7 else 0.22)
                val cl = if (nueva) nuevaClienta(dia) else clientas.filter { (it.firstVisitDay ?: 0) <= dia.toEpochDay() }.randomOrNull(rnd) ?: nuevaClienta(dia)
                val s = servicio()
                visitas += VisitEntity(clientId = cl.id, serviceId = s.id, day = dia.toEpochDay(), price = s.price,
                    tip = if (rnd.nextInt(5) == 0) rnd.nextLong(2, 6) * 1000 else 0L, rating = if (rnd.nextInt(8) == 0) 4 else 5)
                cubierto += aporte(s, s.price, varPct)
            }
        }
        // La primera visita real de cada clienta (pudo quedar antes por el sorteo de días).
        val primera = visitas.groupBy { it.clientId }.mapValues { (_, v) -> v.minOf { it.day } }
        val clientasOk = clientas.map { c -> primera[c.id]?.let { c.copy(firstVisitDay = it) } ?: c }

        // Membresía: dos manicures semipermanentes al mes con descuento.
        val semi = servicios.firstOrNull { it.code == "U03" } ?: activos.first()
        val plan = PlanEntity(id = 1, nombre = "Manos lindas todo el mes", precio = semi.price * 2 * 90 / 100 / 1000 * 1000, vigenciaDias = 30,
            beneficio = "Retiro gratis y prioridad en la agenda de diciembre")
        val items = listOf(PlanItemEntity(id = 1, planId = 1, serviceId = semi.id, cantidad = 2))
        val valorSesion = plan.precio / 2
        val fieles = clientasOk.sortedBy { it.firstVisitDay }.take(6)
        val membresias = mutableListOf<MembresiaEntity>(); val pagos = mutableListOf<MembresiaPagoEntity>()
        val hoyD = hoy.toEpochDay()
        fieles.forEachIndexed { i, cl ->
            val id = i + 1L
            val periodo = hoyD - (3 + i * 4)              // periodos que vencen en fechas distintas
            val inicio = periodo - 60
            membresias += MembresiaEntity(id = id, clientId = cl.id, planId = 1, inicio = inicio, periodoInicio = periodo, vence = periodo + 29)
            for (p in 0..2) {
                val desde = inicio + p * 30
                pagos += MembresiaPagoEntity(membresiaId = id, day = desde, monto = plan.precio, desde = desde, hasta = desde + 29, nota = if (p == 0) "Inscripción" else "Renovación")
            }
            if (i % 2 == 0 && periodo + 1 < hoyD) visitas += VisitEntity(clientId = cl.id, serviceId = semi.id, day = periodo + 1, price = valorSesion, membresiaId = id)
        }

        // Agenda de la semana que viene.
        val citas = mutableListOf<AppointmentEntity>()
        val horas = listOf(9, 11, 14, 16)
        var d = hoy
        repeat(6) {
            while (!laborable(d)) d = d.plusDays(1)
            horas.shuffled(rnd).take(rnd.nextInt(2, 4)).sorted().forEach { h ->
                if (d == hoy && h <= com.klsbeauty.app.Reloj.hora().hour) return@forEach
                val cl = clientasOk[rnd.nextInt(clientasOk.size)]; val s = servicio()
                val cerca = d.toEpochDay() - hoyD <= 1
                citas += AppointmentEntity(clientId = cl.id, clientName = cl.name, serviceId = s.id,
                    startMillis = d.atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), durationMin = s.durationMin,
                    status = if (cerca && rnd.nextBoolean()) AppointmentEntity.Estado.CONFIRMADA else AppointmentEntity.Estado.PENDIENTE)
            }
            d = d.plusDays(1)
        }

        val gastos = (0..curva.size).flatMap { k ->
            val ym = actual.minusMonths(k.toLong())
            listOf(
                ExpenseEntity(day = ym.atDay(5).toEpochDay(), concept = "Domicilio de insumos", category = "Insumos", amount = rnd.nextLong(12, 26) * 1000),
                ExpenseEntity(day = ym.atDay(18).toEpochDay(), concept = "Detalles de cumpleaños para clientas", category = "Mercadeo", amount = rnd.nextLong(20, 41) * 1000)
            ).filter { it.day <= hoyD }
        }
        return Datos(clientasOk, visitas, citas, gastos, plan, items, membresias, pagos)
    }

    /** ¿Hay datos de verdad que se perderían? (para hacer un backup antes). */
    suspend fun hayDatosReales(c: AppContainer): Boolean =
        !c.settings.demo.first() && (c.repo.clients.list().isNotEmpty() || c.repo.visits.list().isNotEmpty())

    /** Borra todo, vuelve a cargar las plantillas del manual y deja la app como recién instalada (el usuario y la IA se conservan). */
    private suspend fun empezarDeCero(c: AppContainer) {
        withContext(Dispatchers.IO) { c.db.clearAllTables() }
        c.settings.resetSeeded()
        c.repo.seedIfNeeded()
    }

    /** Carga la demostración. Si había datos reales, primero guarda un backup y devuelve su nombre. */
    suspend fun cargar(c: AppContainer): String? = withContext(Dispatchers.IO) {
        val backup = if (hayDatosReales(c)) c.backup.createBackup(informe = false).name else null
        empezarDeCero(c)
        val r = c.repo
        gastosExtra.forEach { r.fixedCosts.upsert(it) }
        val s = c.settings.current()
        val servicios = r.services.list()
        val datos = generar(servicios, r.fixedCosts.list().sumOf { it.monthly }, s.variableCostPct)
        c.db.withTransaction {
            datos.clientas.forEach { r.clients.upsert(it) }
            datos.visitas.forEach { r.visits.upsert(it) }
            datos.citas.forEach { r.appointments.upsert(it) }
            datos.gastos.forEach { r.expenses.upsert(it) }
            r.planes.upsert(datos.plan); datos.planItems.forEach { r.planes.upsertItem(it) }
            datos.membresias.forEach { r.membresias.upsert(it) }
            datos.pagos.forEach { r.membresias.upsertPago(it) }
        }
        val hoy = com.klsbeauty.app.Reloj.hoy().toEpochDay()
        // Inventario andando: casi todo con existencias, un par por pedir y uno por vencer.
        r.products.list().forEachIndexed { i, p ->
            val stock = when (i % 7) { 3 -> (p.minStock * 0.5); 5 -> 0.0; else -> p.minStock * (2 + i % 3) }
            r.products.upsert(p.copy(stock = stock, purchaseDay = hoy - 20 - i % 15, expiryDay = if (i == 2) hoy + 35 else p.expiryDay))
        }
        // La ruta va por la etapa de crecimiento: ya abrió.
        r.checklist.all().first().forEach { it0 -> if (it0.stage <= 9 || (it0.stage == 10 && it0.sortOrder % 2 == 0)) r.checklist.upsert(it0.copy(done = true)) }
        r.investment.list().filter { it.phase == "A" }.forEach { r.investment.upsert(it.copy(purchased = true)) }

        // Lo que el gerente ya viene haciendo.
        val ahora = com.klsbeauty.app.Reloj.ms()
        val quien = datos.clientas.map { it.name.substringBefore(' ') }
        listOf(
            SolicitudEntity(tipo = SolicitudEntity.CONTACTO, titulo = "Escríbele a ${quien[3]} y ${quien[8]}: llevan más de 40 días sin venir", detalle = "Ofréceles el combo de manos y pies para esta semana.", origen = "IA", area = "CLIENTAS", prioridad = 1, creada = ahora - 3_600_000),
            SolicitudEntity(tipo = SolicitudEntity.TAREA, titulo = "Confirma las citas de mañana por WhatsApp", detalle = "Una cita sin confirmar es la que más se pierde.", origen = "REGLA", area = "OPERACION", prioridad = 1, creada = ahora - 7_200_000),
            SolicitudEntity(tipo = SolicitudEntity.TAREA, titulo = "Publica el antes y después del polygel de ayer", detalle = "Los martes y miércoles son los días flojos: la publicación es para llenarlos.", origen = "IA", area = "MARKETING", creada = ahora - 10_800_000),
            SolicitudEntity(tipo = SolicitudEntity.PREGUNTA, titulo = "¿Qué te dicen las clientas del precio del semipermanente?", detalle = "Estamos en el punto de equilibrio: si lo aceptan bien, subirlo 3.000 pesos nos acerca a tu sueldo.", origen = "IA", area = "FINANZAS", creada = ahora - 86_400_000)
        ).forEach { r.solicitudes.upsert(it) }
        r.notas.upsert(NotaGerente(tipo = "PLAN", area = "GENERAL", at = ahora - 2 * 86_400_000,
            texto = "Revisión semanal: el mes pasado cubrimos todos los gastos (punto de equilibrio). Ahora el objetivo es tu sueldo: llenar martes y miércoles, recuperar a las clientas que se atrasan y vender 4 membresías más."))
        r.notas.upsert(NotaGerente(tipo = "RESULTADO", area = "MARKETING", at = ahora - 5 * 86_400_000,
            texto = "El combo de manos y pies de los martes subió 30 % las ventas de ese día frente a las 2 semanas anteriores."))
        listOf(
            EstrategiaEntity(titulo = "Martes de combo", descripcion = "Combo de manos y pies con 10 % los martes para llenar el día flojo.", area = "MARKETING", columna = EstrategiaEntity.EN_CURSO, origen = "IA", medir = "Ventas de los martes vs. las 4 semanas anteriores", inicio = ahora - 14 * 86_400_000),
            EstrategiaEntity(titulo = "Recuperar clientas atrasadas", descripcion = "Mensaje personal a las que pasan de 1,5 veces su frecuencia.", area = "CLIENTAS", columna = EstrategiaEntity.EN_CURSO, origen = "IA", medir = "Cuántas vuelven en 15 días"),
            EstrategiaEntity(titulo = "Membresía Manos lindas", descripcion = "Dos semipermanentes al mes con 10 % y prioridad en diciembre.", area = "FINANZAS", columna = EstrategiaEntity.HECHA, origen = "IA", resultado = "6 clientas inscritas: ingreso fijo cada mes"),
            EstrategiaEntity(titulo = "Alianza con el gimnasio del barrio", descripcion = "Bono de bienvenida para sus socias.", area = "MARKETING", columna = EstrategiaEntity.IDEA, origen = "IA")
        ).forEach { r.estrategias.upsert(it) }

        c.settings.setEtapa("Demostración: salón abierto hace 6 meses, en su punto de equilibrio")
        c.settings.setDemo(true, backup ?: "")
        c.settings.setArranque(true)
        c.settings.setRecorrido(true)
        Aclarar.revisar(c)
        backup
    }

    /** Sale de la demostración: borra lo inventado y arranca con el negocio real (con su recorrido). */
    suspend fun salir(c: AppContainer) = withContext(Dispatchers.IO) {
        empezarDeCero(c)
        c.settings.setDemo(false)
        c.settings.setEtapa("")
        c.settings.setRecorrido(true)
        Aclarar.revisar(c)
    }
}
