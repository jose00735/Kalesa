package com.klsbeauty.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.klsbeauty.app.data.db.*
import com.klsbeauty.app.domain.Fmt
import java.time.LocalDate
import kotlin.math.roundToLong

/** Cómo va una membresía en su periodo actual. */
data class EstadoMembresia(
    val m: MembresiaEntity,
    val plan: PlanEntity?,
    val items: List<PlanItemEntity>,
    /** Sesiones tomadas en el periodo actual, por servicio. */
    val usos: Map<Long, Int>,
    val hoy: Long
) {
    val activa get() = m.estado == MembresiaEntity.ACTIVA
    val vencida get() = activa && hoy > m.vence
    val diasParaVencer get() = (m.vence - hoy).toInt()
    fun incluidas(serviceId: Long) = items.firstOrNull { it.serviceId == serviceId }?.cantidad ?: 0
    fun quedan(serviceId: Long) = (incluidas(serviceId) - (usos[serviceId] ?: 0)).coerceAtLeast(0)
    val totalIncluidas get() = items.sumOf { it.cantidad }
    val totalUsadas get() = items.sumOf { minOf(usos[it.serviceId] ?: 0, it.cantidad) }
    val totalQuedan get() = totalIncluidas - totalUsadas
    /** Se puede usar hoy para este servicio. */
    fun cubre(serviceId: Long, dia: Long = hoy) = activa && dia in m.periodoInicio..m.vence && quedan(serviceId) > 0
}

/** Cuánto deja un plan frente a lo que cuesta atenderlo. */
data class MargenPlan(val valorLista: Long, val materiales: Long, val variables: Long, val ganancia: Long, val nivel: Int, val texto: String) {
    val ahorroPct get() = if (valorLista > 0) ((valorLista - (ganancia + materiales + variables)) * 100 / valorLista).toInt() else 0
}

/** Reglas de las membresías: valor de cada sesión, márgenes, inscribir, renovar y usar. */
object Membresias {

    /**
     * Parte del precio del plan que vale una sesión de [serviceId]: se reparte en proporción al precio de lista.
     * Así Finanzas reconoce el ingreso cuando se presta el servicio.
     */
    fun valorSesion(plan: PlanEntity, items: List<PlanItemEntity>, servicios: Map<Long, ServiceEntity>, serviceId: Long): Long {
        val total = items.sumOf { (servicios[it.serviceId]?.price ?: 0L) * it.cantidad }
        val propio = servicios[serviceId]?.price ?: return 0L
        if (total <= 0L) return 0L
        return (plan.precio.toDouble() * propio / total).roundToLong()
    }

    fun margen(plan: PlanEntity, items: List<PlanItemEntity>, servicios: Map<Long, ServiceEntity>, s: BusinessSettings): MargenPlan {
        val lista = items.sumOf { (servicios[it.serviceId]?.price ?: 0L) * it.cantidad }
        val mat = items.sumOf { (servicios[it.serviceId]?.supplyCost ?: 0L) * it.cantidad }
        val variables = (plan.precio * s.variableCostPct / 100.0).roundToLong()
        val gan = plan.precio - mat - variables
        val pct = if (plan.precio > 0) gan * 100 / plan.precio else 0
        // Precio mínimo para dejar al menos el 30 % del plan después de materiales y costos variables.
        val minimo = (mat / (0.70 - s.variableCostPct / 100.0)).roundToLong()
        val (nivel, texto) = when {
            items.isEmpty() -> 1 to "Agrega los servicios que incluye el plan."
            gan <= 0 -> 2 to "Así pierdes ${Fmt.money(-gan)} por clienta cada periodo. El precio mínimo sano es ${Fmt.money(minimo)}."
            pct < 30 -> 1 to "Te quedan ${Fmt.money(gan)} por clienta ($pct % del plan). Funciona para fidelizar, pero lo sano es cobrar desde ${Fmt.money(minimo)}."
            else -> 0 to "Te quedan ${Fmt.money(gan)} por clienta cada periodo ($pct % del plan) ✓"
        }
        return MargenPlan(lista, mat, variables, gan, nivel, texto)
    }

    fun estado(m: MembresiaEntity, planes: Map<Long, PlanEntity>, items: List<PlanItemEntity>, visitas: List<VisitEntity>, hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()): EstadoMembresia {
        val usos = visitas.filter { it.membresiaId == m.id && it.day in m.periodoInicio..m.vence }.groupingBy { it.serviceId }.eachCount()
        return EstadoMembresia(m, planes[m.planId], items.filter { it.planId == m.planId }, usos, hoy)
    }

    suspend fun estados(repo: Repository, hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()): List<EstadoMembresia> {
        val planes = repo.planes.list().associateBy { it.id }
        val items = repo.planes.listItems()
        val visitas = repo.visits.list().filter { it.membresiaId != null }
        return repo.membresias.list().map { estado(it, planes, items, visitas, hoy) }
    }

    /** Guarda el plan y deja sus servicios exactamente como [incluidos] (serviceId → veces), todo en un lote del historial. */
    suspend fun guardarPlan(repo: Repository, plan: PlanEntity, incluidos: Map<Long, Int>, motivo: Motivo = Motivo()): Long {
        val lote = repo.nuevoLote()
        val id = repo.guardar(Tablas.planes, plan, motivo, lote)
        val actuales = repo.planes.itemsDe(id)
        actuales.filter { (incluidos[it.serviceId] ?: 0) <= 0 }.forEach { repo.borrar(Tablas.planItems, it, motivo, lote) }
        incluidos.filter { it.value > 0 }.forEach { (sid, n) ->
            val prev = actuales.firstOrNull { it.serviceId == sid }
            repo.guardar(Tablas.planItems, (prev ?: PlanItemEntity(planId = id, serviceId = sid)).copy(cantidad = n), motivo, lote)
        }
        return id
    }

    /** Inscribe a la clienta y registra el primer cobro. */
    suspend fun inscribir(repo: Repository, clientId: Long, plan: PlanEntity, desde: Long, monto: Long, nota: String = ""): Long {
        val lote = repo.nuevoLote()
        val vence = desde + plan.vigenciaDias - 1
        val id = repo.guardar(Tablas.membresias, MembresiaEntity(clientId = clientId, planId = plan.id, inicio = desde, periodoInicio = desde, vence = vence, notas = nota), lote = lote)
        repo.guardar(Tablas.pagosMembresia, MembresiaPagoEntity(membresiaId = id, day = com.klsbeauty.app.Reloj.hoy().toEpochDay(), monto = monto, desde = desde, hasta = vence, nota = "Inscripción"), lote = lote)
        return id
    }

    /** Cobra el siguiente periodo. Si se renueva tarde, el nuevo periodo empieza hoy. */
    suspend fun renovar(repo: Repository, m: MembresiaEntity, plan: PlanEntity, monto: Long, hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()) {
        val lote = repo.nuevoLote()
        val desde = if (hoy > m.vence) hoy else m.vence + 1
        val hasta = desde + plan.vigenciaDias - 1
        repo.guardar(Tablas.membresias, m.copy(periodoInicio = desde, vence = hasta, estado = MembresiaEntity.ACTIVA), lote = lote)
        repo.guardar(Tablas.pagosMembresia, MembresiaPagoEntity(membresiaId = m.id, day = hoy, monto = monto, desde = desde, hasta = hasta, nota = "Renovación"), lote = lote)
    }

    /** La primera membresía activa de la clienta que cubre ese servicio en ese día. */
    suspend fun cubre(repo: Repository, clientId: Long?, serviceId: Long, dia: Long): EstadoMembresia? {
        clientId ?: return null
        val planes = repo.planes.list().associateBy { it.id }
        val items = repo.planes.listItems()
        val visitas = repo.visits.list().filter { it.membresiaId != null }
        return repo.membresias.activasDe(clientId).map { estado(it, planes, items, visitas) }.firstOrNull { it.cubre(serviceId, dia) }
    }

    /** Ingreso fijo al mes de las membresías activas (cada plan llevado a 30 días). */
    fun ingresoMensual(estados: List<EstadoMembresia>): Long =
        estados.filter { it.activa && !it.vencida }.sumOf { e -> e.plan?.let { it.precio * 30 / it.vigenciaDias.coerceAtLeast(1) } ?: 0L }

    /** Resumen para el gerente: planes, inscritas, ingreso fijo, uso y renovaciones. Sin datos personales más allá del primer nombre. */
    suspend fun resumen(repo: Repository): JsonObject {
        val hoy = com.klsbeauty.app.Reloj.hoy().toEpochDay()
        val sv = repo.services.list().associateBy { it.id }
        val s = repo.settings.current()
        val planes = repo.planes.list()
        val items = repo.planes.listItems()
        val est = estados(repo, hoy)
        val clientas = repo.clients.list().associateBy { it.id }
        val mesIni = com.klsbeauty.app.Reloj.hoy().withDayOfMonth(1).toEpochDay()
        val cobrado = repo.membresias.listPagos().filter { it.day >= mesIni }.sumOf { it.monto }
        return JsonObject().apply {
            add("planes", JsonArray().apply {
                planes.forEach { p ->
                    val its = items.filter { it.planId == p.id }
                    val mg = margen(p, its, sv, s)
                    add(JsonObject().apply {
                        addProperty("id", p.id); addProperty("nombre", p.nombre); addProperty("precio", p.precio); addProperty("dias", p.vigenciaDias)
                        addProperty("se_vende", p.activo); addProperty("beneficio", p.beneficio)
                        addProperty("incluye", its.joinToString(", ") { "${it.cantidad}× ${sv[it.serviceId]?.name ?: "?"}" })
                        addProperty("valor_en_lista", mg.valorLista); addProperty("ganancia_por_clienta", mg.ganancia); addProperty("revision", mg.texto)
                        addProperty("inscritas_activas", est.count { it.m.planId == p.id && it.activa && !it.vencida })
                    })
                }
            })
            addProperty("inscritas_activas", est.count { it.activa && !it.vencida })
            addProperty("vencidas_sin_renovar", est.count { it.vencida })
            addProperty("ingreso_fijo_mensual", ingresoMensual(est))
            addProperty("cobrado_este_mes", cobrado)
            add("por_vencer_7_dias", JsonArray().apply {
                est.filter { it.activa && !it.vencida && it.diasParaVencer in 0..7 }.forEach { e ->
                    add(JsonObject().apply {
                        addProperty("membresia", e.m.id); addProperty("clienta", clientas[e.m.clientId]?.name?.split(" ")?.firstOrNull() ?: "?")
                        addProperty("plan", e.plan?.nombre); addProperty("vence", LocalDate.ofEpochDay(e.m.vence).toString()); addProperty("sesiones_sin_usar", e.totalQuedan)
                    })
                }
            })
            addProperty("sesiones_usadas_periodo", est.filter { it.activa }.sumOf { it.totalUsadas })
            addProperty("sesiones_incluidas_periodo", est.filter { it.activa }.sumOf { it.totalIncluidas })
        }
    }
}
