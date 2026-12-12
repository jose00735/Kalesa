package com.klsbeauty.app.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.Reloj
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.AppointmentEntity.Estado
import com.klsbeauty.app.data.db.ClientEntity
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.domain.Metrics
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Herramientas del gerente sobre clientas y agenda: buscar una clienta, ver horas libres concretas y agendar.
 * Horario supuesto de 9:00 a 19:00 (de lunes a sábado; domingo solo si el salón trabaja más de 26 días al mes).
 */
object Agenda {
    val ABRE: LocalTime = LocalTime.of(9, 0)
    val CIERRA: LocalTime = LocalTime.of(19, 0)
    private val z: ZoneId get() = ZoneId.systemDefault()

    private fun sinTildes(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().trim()
    private fun ms(d: LocalDateTime) = d.atZone(z).toInstant().toEpochMilli()
    private fun fecha(ms: Long) = Instant.ofEpochMilli(ms).atZone(z).toLocalDateTime()

    /** Clientas cuyo nombre coincide (todas las palabras buscadas aparecen en el nombre). También acepta el id. */
    suspend fun buscarClientas(c: AppContainer, q: String): List<ClientEntity> {
        val todas = c.repo.clients.list()
        q.trim().removePrefix("#").toLongOrNull()?.let { id -> todas.firstOrNull { it.id == id }?.let { return listOf(it) } }
        val palabras = sinTildes(q).split(Regex("\\s+")).filter { it.length >= 2 }
        if (palabras.isEmpty()) return emptyList()
        // Cada palabra buscada debe ser el comienzo de una palabra del nombre: «Ana» no es «Adriana» ni «Daniela».
        val coinciden = todas.filter { cl -> val n = sinTildes(cl.name).split(Regex("\\s+")); palabras.all { p -> n.any { it.startsWith(p) } } }
        return coinciden.filter { sinTildes(it.name) == sinTildes(q) }.ifEmpty { coinciden }
    }

    suspend fun servicioDe(c: AppContainer, q: String): ServiceEntity? {
        val sv = c.repo.services.list().filter { it.active }
        val s = sinTildes(q)
        return sv.firstOrNull { sinTildes(it.name) == s } ?: sv.firstOrNull { sinTildes(it.name).contains(s) || s.contains(sinTildes(it.name)) }
            ?: sv.maxByOrNull { x -> sinTildes(x.name).split(" ").count { it.length > 3 && it in s } }?.takeIf { x -> sinTildes(x.name).split(" ").any { it.length > 3 && it in s } }
    }

    suspend fun buscarClienta(c: AppContainer, q: String): String {
        val encontradas = buscarClientas(c, q)
        if (encontradas.isEmpty()) return "No hay ninguna clienta que se llame «$q». Pregúntale a la dueña el nombre completo o si es nueva."
        val s = c.repo.settings.current()
        val stats = Metrics.clientStats(c.repo.clients.list(), c.repo.visits.list(), s).associateBy { it.client.id }
        val servicios = c.repo.services.list().associateBy { it.id }
        val ahora = Reloj.ms()
        val citas = c.repo.appointments.between(ahora, ahora + 60L * 86_400_000).filter { it.status != Estado.CANCELADA }
        return JsonArray().apply {
            encontradas.take(5).forEach { cl ->
                val st = stats[cl.id]
                add(JsonObject().apply {
                    addProperty("id", cl.id); addProperty("nombre", cl.name)
                    addProperty("visitas", st?.visits ?: 0); addProperty("gastado", st?.total ?: 0)
                    addProperty("ultima_visita", st?.lastDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "nunca")
                    addProperty("dias_sin_venir", st?.takeIf { it.lastDay != null }?.daysSince ?: -1)
                    addProperty("suele_volver_cada_dias", st?.frequencyDays?.toLong() ?: 0)
                    addProperty("estado", st?.status?.label ?: "Nueva")
                    addProperty("servicio_favorito", servicios[st?.favoriteServiceId]?.name ?: cl.favoriteLine)
                    addProperty("proxima_cita", citas.filter { it.clientId == cl.id }.minByOrNull { it.startMillis }?.let { fecha(it.startMillis).toString() } ?: "ninguna")
                })
            }
            if (encontradas.size > 1) add(JsonObject().apply {
                addProperty("nota", "Hay ${encontradas.size} clientas con ese nombre: pregúntale a la dueña cuál es nombrándolas (" +
                    encontradas.take(5).joinToString(" / ") { it.name } + ") y, cuando responda, agenda con su id sin volver a confirmar.")
            })
        }.toString()
    }

    private suspend fun trabaja(c: AppContainer, d: LocalDate) = !(c.repo.settings.current().workDaysMonth <= 26 && d.dayOfWeek == DayOfWeek.SUNDAY)

    /** Horas libres de un día en bloques de [minutos], sin chocar con citas. */
    suspend fun libres(c: AppContainer, d: LocalDate, minutos: Int = 60): List<LocalTime> {
        if (!trabaja(c, d)) return emptyList()
        val citas = c.repo.appointments.between(ms(d.atStartOfDay()), ms(d.plusDays(1).atStartOfDay()))
            .filter { it.status != Estado.CANCELADA && it.status != Estado.NO_ASISTIO }
        val ahora = Reloj.ahoraLocal()
        val out = mutableListOf<LocalTime>()
        var t = ABRE
        while (!t.plusMinutes(minutos.toLong()).isAfter(CIERRA)) {
            val ini = d.atTime(t); val fin = ini.plusMinutes(minutos.toLong())
            val choca = citas.any { a -> val ai = fecha(a.startMillis); ini.isBefore(ai.plusMinutes(a.durationMin.toLong())) && ai.isBefore(fin) }
            if (!choca && ini.isAfter(ahora)) out += t
            t = t.plusMinutes(30)
        }
        return out
    }

    /** Huecos de hoy y los [dias] siguientes (dias=1: hoy y mañana), o solo de [fecha] si viene. */
    suspend fun huecos(c: AppContainer, dias: Int, fecha: LocalDate? = null): JsonArray {
        val hoy = Reloj.hoy()
        val rango = if (fecha != null) listOf(fecha) else (0..dias.coerceIn(0, 14)).map { hoy.plusDays(it.toLong()) }
        return JsonArray().apply {
            rango.forEach { d ->
                if (!trabaja(c, d)) return@forEach
                val l = libres(c, d)
                add(JsonObject().apply {
                    addProperty("dia", d.toString()); addProperty("dia_semana", d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es")))
                    addProperty("horas_libres_para_1h", l.joinToString(", ") { it.toString() }.ifBlank { "lleno" })
                })
            }
        }
    }

    /** Agenda una cita si el hueco está libre; si choca, propone las horas libres más cercanas. */
    /** La cita (activa) que ya ocupa ese espacio, si hay; las canceladas y las inasistencias no ocupan. */
    suspend fun ocupada(c: AppContainer, cita: AppointmentEntity): AppointmentEntity? {
        if (cita.status == Estado.CANCELADA || cita.status == Estado.NO_ASISTIO) return null
        val dia = fecha(cita.startMillis).toLocalDate()
        val fin = cita.startMillis + cita.durationMin.coerceAtLeast(1) * 60_000L
        return c.repo.appointments.between(ms(dia.atStartOfDay()), ms(dia.plusDays(1).atStartOfDay()))
            .filter { it.id != cita.id && it.status != Estado.CANCELADA && it.status != Estado.NO_ASISTIO }
            .firstOrNull { o -> o.startMillis < fin && cita.startMillis < o.startMillis + o.durationMin * 60_000L }
    }

    /** «No hay espacio: a esa hora está la cita de Ana (14:00, 60 min). Horas libres ese día: …» */
    suspend fun sinEspacio(c: AppContainer, cita: AppointmentEntity, otra: AppointmentEntity): String {
        val dia = fecha(cita.startMillis).toLocalDate()
        val nombre = otra.clientName.ifBlank { otra.clientId?.let { c.repo.clients.get(it)?.name } ?: "otra clienta" }
        val hora = fecha(cita.startMillis).toLocalTime()
        val otras = libres(c, dia, cita.durationMin).sortedBy { kotlin.math.abs(it.toSecondOfDay() - hora.toSecondOfDay()) }.take(4).sorted()
        return "No hay espacio: a esa hora ya está la cita de $nombre (${fecha(otra.startMillis).toLocalTime()}, ${otra.durationMin} min). " +
            if (otras.isEmpty()) "Ese día está lleno." else "Horas libres ese día: ${otras.joinToString()}."
    }

    suspend fun agendar(c: AppContainer, clienta: String, servicio: String, fechaTxt: String, horaTxt: String, notas: String): String {
        val dia = runCatching { LocalDate.parse(fechaTxt.trim()) }.getOrNull() ?: return "La fecha debe ir como AAAA-MM-DD (hoy es ${Reloj.hoy()})."
        val hora = runCatching { LocalTime.parse(horaTxt.trim().let { if (it.length == 4) "0$it" else it }) }.getOrNull() ?: return "La hora debe ir como HH:mm en 24 horas, por ejemplo 15:00."
        val inicio = dia.atTime(hora)
        if (inicio.isBefore(Reloj.ahoraLocal())) return "Esa hora ya pasó (ahora es ${Reloj.ahoraLocal().withNano(0)})."
        if (!trabaja(c, dia)) return "Ese día el salón no trabaja."
        if (hora.isBefore(ABRE) || hora.isAfter(CIERRA.minusMinutes(30))) return "Está fuera del horario ($ABRE a $CIERRA). Confírmalo con la dueña antes de agendar."
        val sv = servicioDe(c, servicio) ?: return "No encontré el servicio «$servicio». Usa la herramienta servicios para ver los nombres."
        val encontradas = buscarClientas(c, clienta)
        if (encontradas.size > 1) return "Hay ${encontradas.size} clientas con ese nombre: " + encontradas.take(5).joinToString { "${it.name} (id ${it.id})" } + ". Pregunta cuál es o usa el id."
        val cl = encontradas.firstOrNull()
        val dur = sv.durationMin.coerceAtLeast(30)
        val nueva = AppointmentEntity(clientId = cl?.id, clientName = cl?.name ?: clienta.trim(), serviceId = sv.id,
            startMillis = ms(inicio), durationMin = dur, notes = notas.take(200))
        // Un espacio ocupado nunca se sobrescribe: se avisa que no hay espacio y se ofrecen otras horas.
        ocupada(c, nueva)?.let { return "NO SE AGENDÓ. ${sinEspacio(c, nueva, it)} Dile a la dueña que no hay espacio y pregúntale cuál prefiere." }
        // Por el historial, como en la pantalla: queda quién la agendó y se puede deshacer.
        val id = c.repo.guardar(com.klsbeauty.app.data.Tablas.citas, nueva, com.klsbeauty.app.data.Motivo("Gerente (chat)"))
        com.klsbeauty.app.Sonda.avisar("cita", "id=$id ${cl?.name ?: clienta} ${sv.name} $inicio")
        return "Cita #$id agendada: ${cl?.name ?: "${clienta.trim()} (clienta nueva, no está en la lista)"} · ${sv.name} · $dia a las $hora (${dur} min). Queda Pendiente hasta que la dueña la confirme."
    }
}
