package com.klsbeauty.app.ai

import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Accion
import com.klsbeauty.app.data.Motivo
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.VENTANA_DESHACER_MS
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.ChangeEntity
import com.klsbeauty.app.domain.Fmt
import kotlinx.coroutines.flow.first
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Borrar y restaurar desde el chat. Solo el chat con la dueña tiene estas herramientas
 * (las rondas automáticas del gerente no). Todo pasa por el historial de la app, así que
 * cada borrado se puede deshacer durante 7 días, aquí o en Historial → Volver atrás.
 */
val HERRAMIENTAS_BORRADO = listOf(
    Herramienta("borrados_recientes", "Lo que se borró en los últimos 7 días (en la app o desde el chat), con su número para restaurarlo.", esquema()),
    Herramienta("borrar",
        "Borra UNA cita, venta, gasto o clienta. Úsala SOLO cuando la dueña lo pida claramente en este chat. Si hay varias que coinciden, " +
            "te devuelve la lista con números: pregúntale cuál y vuelve a llamarla con el id. Borrar una clienta borra también sus ventas y fotos. " +
            "Para una cita que no se hará, CANCELAR_CITA la deja en la agenda como cancelada.",
        esquema("que" to "CITA, CANCELAR_CITA, VENTA, GASTO o CLIENTA",
            "clienta" to "Nombre de la clienta (para CITA, VENTA o CLIENTA)",
            "fecha" to "AAAA-MM-DD (para CITA, VENTA o GASTO)",
            "hora" to "HH:mm en 24 horas, si es cita y hay varias ese día",
            "concepto" to "Concepto del gasto (para GASTO)",
            "id" to "Número exacto, cuando ya te mostré la lista",
            "motivo" to "Por qué se borra, con las palabras de la dueña",
            requeridos = listOf("que", "motivo"))),
    Herramienta("restaurar", "Devuelve algo que se borró (con el número que da borrados_recientes). Si era una clienta, vuelven también sus ventas y fotos.",
        esquema("id" to "Número del borrado")),
)

/** Lo que de verdad se borró o restauró en esta respuesta, para avisarle a la dueña. */
class Efectos {
    val lineas: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    val borro get() = lineas.any { it.startsWith(BORRADO) }
    val restauro get() = lineas.any { it.startsWith(RESTAURADO) }
    val tocoClientas get() = lineas.any { it.startsWith(CLIENTA) }
    /** Cambió algún dato (fichas de clientas, precios, inventario…). */
    val edito get() = lineas.any { it.startsWith(CLIENTA) || it.startsWith(EDITADO) }

    companion object {
        const val BORRADO = "🗑 Borrado:"
        const val RESTAURADO = "↩ Restaurado:"
        const val CLIENTA = "👤"
        const val EDITADO = "✏"
    }
}

/**
 * Pide la huella antes de borrar y, mientras espera, el chat dice que necesita la autorización
 * (lo que el modelo alcanzó a escribir antes, como «listo, la borré», se reemplaza).
 */
internal suspend fun autorizar(accion: String, detalle: String): Boolean {
    ChatEnCurso.enVivo.value = "🔒 Para $accion necesito tu autorización. Confírmala con tu huella en la ventana que se abrió."
    val ok = com.klsbeauty.app.auth.Huella.confirmar(accion.replaceFirstChar { it.uppercase() }, detalle)
    ChatEnCurso.enVivo.value = if (ok) "✅ Autorizado. Haciéndolo…" else "✋ No lo autorizaste: no se borró nada."
    return ok
}

/** Ejecuta una herramienta de borrado; null si no es de este grupo. */
suspend fun ejecutarBorrado(c: AppContainer, l: Llamada, efectos: Efectos): String? = when (l.nombre) {
    "borrados_recientes" -> borradosRecientes(c)
    "borrar" -> borrar(c, l, efectos)
    "restaurar" -> restaurar(c, l, efectos)
    else -> null
}

private fun arg(l: Llamada, k: String) = l.args.get(k)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

private fun plano(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

private fun parecido(nombre: String, buscado: String): Boolean {
    val n = plano(nombre); val b = plano(buscado)
    return b.isNotEmpty() && (n.contains(b) || b.split(Regex("\\s+")).all { it in n })
}

private val zona: ZoneId get() = ZoneId.systemDefault()
private fun cuando(ms: Long) = Instant.ofEpochMilli(ms).atZone(zona).toLocalDateTime().let { "${it.toLocalDate()} ${"%02d:%02d".format(it.hour, it.minute)}" }

private suspend fun borradosRecientes(c: AppContainer): String {
    val ahora = com.klsbeauty.app.Reloj.ms()
    val lotes = c.repo.changes.since(ahora - VENTANA_DESHACER_MS)
        .filter { it.accion == Accion.BORRAR && it.deshechoPor == null && Tablas.de(it.tabla) != null }
        .groupBy { it.lote }
    if (lotes.isEmpty()) return "No se ha borrado nada en los últimos 7 días."
    return lotes.values.take(20).joinToString("\n") { grupo ->
        val principal = grupo.maxBy { it.id } // en una clienta, ella se borra de último
        val extra = if (grupo.size > 1) " (con ${grupo.size - 1} registros suyos)" else ""
        val nota = principal.nota.takeIf { it.isNotBlank() }?.let { " — motivo: $it" } ?: ""
        "#${principal.id} · ${cuando(principal.at)} · ${Tablas.de(principal.tabla)!!.area}: ${principal.titulo}$extra$nota"
    }
}

private suspend fun restaurar(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val id = arg(l, "id").filter { it.isDigit() }.toLongOrNull() ?: return "Falta el número del borrado (míralo con borrados_recientes)."
    val ch: ChangeEntity = c.repo.changes.get(id) ?: return "No existe el borrado #$id."
    if (ch.accion != Accion.BORRAR) return "El #$id no es un borrado."
    if (!c.repo.sePuedeDeshacer(ch)) return "El #$id ya no se puede restaurar (ya se restauró o pasaron más de 7 días)."
    val n = c.repo.deshacerLote(ch.lote, "Restaurado desde el chat del gerente")
    if (n == 0) return "No había nada que restaurar en el #$id."
    val linea = "${Efectos.RESTAURADO} ${ch.titulo}" + if (n > 1) " (y ${n - 1} registros suyos)" else ""
    efectos.lineas += linea
    return "$linea. Ya está de nuevo en la app."
}

private suspend fun borrar(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val que = arg(l, "que").uppercase().replace(' ', '_')
    val motivo = arg(l, "motivo").ifBlank { return "Falta el motivo: pregúntale a la dueña por qué lo borra." }
    val nota = Motivo("Gerente (chat): $motivo")
    val id = arg(l, "id").filter { it.isDigit() }.toLongOrNull()
    val fecha = arg(l, "fecha").takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return "Fecha inválida, usa AAAA-MM-DD." }
    val clienta = arg(l, "clienta")
    val r = c.repo
    val clientas = r.clients.list()
    val servicios = r.services.list().associateBy { it.id }

    fun hecho(titulo: String, extra: String = ""): String {
        val linea = "${Efectos.BORRADO} $titulo$extra"
        efectos.lineas += linea
        return "$linea. Se puede restaurar durante 7 días (pídemelo o en Historial)."
    }
    /** La dueña confirma con su huella antes de borrar; null si confirmó. */
    suspend fun sinHuella(que: String): String? =
        if (autorizar("borrar $que", "Lo pidió el gerente en el chat. Motivo: $motivo")) null
        else "NO SE BORRÓ NADA: la dueña no confirmó con su huella (canceló o no respondió). Díselo y no insistas."
    fun cual(opciones: List<String>) = "Hay ${opciones.size} que coinciden; pregúntale a la dueña cuál y vuelve a llamar con el id:\n" + opciones.take(12).joinToString("\n")

    when (que) {
        "CITA", "CANCELAR_CITA" -> {
            val candidatas: List<AppointmentEntity> = if (id != null) listOfNotNull(r.appointments.get(id)) else {
                val dia = fecha ?: return "Dime la fecha de la cita (AAAA-MM-DD)."
                val desde = dia.atStartOfDay(zona).toInstant().toEpochMilli()
                val hora = arg(l, "hora")
                r.appointments.between(desde, desde + 86_400_000L).filter { ap ->
                    val nombre = clientas.firstOrNull { it.id == ap.clientId }?.name ?: ap.clientName
                    (clienta.isEmpty() || parecido(nombre, clienta)) &&
                        (hora.isEmpty() || cuando(ap.startMillis).endsWith(hora.padStart(5, '0')))
                }
            }
            val nombreDe = { ap: AppointmentEntity -> clientas.firstOrNull { it.id == ap.clientId }?.name ?: ap.clientName }
            val desc = { ap: AppointmentEntity -> "#${ap.id} · ${cuando(ap.startMillis)} · ${nombreDe(ap)} · ${servicios[ap.serviceId]?.name ?: ""} · ${ap.status}" }
            val ap = when (candidatas.size) { 0 -> return "No encontré esa cita."; 1 -> candidatas[0]; else -> return cual(candidatas.map(desc)) }
            val titulo = "cita de ${nombreDe(ap)}, ${cuando(ap.startMillis)}"
            if (que == "CANCELAR_CITA") {
                if (ap.status == AppointmentEntity.Estado.CANCELADA) return "Esa cita ya estaba cancelada."
                if (!autorizar("cancelar la $titulo", "Lo pidió el gerente en el chat. Motivo: $motivo"))
                    return "NO SE CANCELÓ: la dueña no confirmó con su huella. Díselo y no insistas."
                r.guardar(Tablas.citas, ap.copy(status = AppointmentEntity.Estado.CANCELADA), nota)
                val linea = "${Efectos.BORRADO} se canceló la $titulo (sigue en la agenda como cancelada)"
                efectos.lineas += linea
                return "$linea. Se puede deshacer en Historial."
            }
            sinHuella("la $titulo")?.let { return it }
            r.borrar(Tablas.citas, ap, nota)
            return hecho(titulo)
        }
        "VENTA" -> {
            val candidatas = if (id != null) listOfNotNull(r.visits.get(id)) else {
                val dia = fecha ?: return "Dime la fecha de la venta (AAAA-MM-DD)."
                r.visits.list().filter { v ->
                    v.day == dia.toEpochDay() && (clienta.isEmpty() || parecido(clientas.firstOrNull { it.id == v.clientId }?.name ?: "", clienta))
                }
            }
            val desc = { v: com.klsbeauty.app.data.db.VisitEntity ->
                "#${v.id} · ${LocalDate.ofEpochDay(v.day)} · ${clientas.firstOrNull { it.id == v.clientId }?.name ?: "Sin registrar"} · ${servicios[v.serviceId]?.name ?: ""} · ${Fmt.money(v.price)}"
            }
            val v = when (candidatas.size) { 0 -> return "No encontré esa venta."; 1 -> candidatas[0]; else -> return cual(candidatas.map(desc)) }
            sinHuella("la venta ${desc(v).substringAfter(" · ")}")?.let { return it }
            r.borrar(Tablas.ventas, v, nota)
            return hecho("venta ${desc(v).substringAfter(" · ")}")
        }
        "GASTO" -> {
            val concepto = arg(l, "concepto")
            val candidatas = if (id != null) listOfNotNull(r.expenses.get(id)) else {
                if (fecha == null && concepto.isEmpty()) return "Dime la fecha o el concepto del gasto."
                r.expenses.all().first().filter { g ->
                    (fecha == null || g.day == fecha.toEpochDay()) && (concepto.isEmpty() || parecido(g.concept, concepto))
                }
            }
            val desc = { g: com.klsbeauty.app.data.db.ExpenseEntity -> "#${g.id} · ${LocalDate.ofEpochDay(g.day)} · ${g.concept} · ${Fmt.money(g.amount)}" }
            val g = when (candidatas.size) { 0 -> return "No encontré ese gasto."; 1 -> candidatas[0]; else -> return cual(candidatas.map(desc)) }
            sinHuella("el gasto ${desc(g).substringAfter(" · ")}")?.let { return it }
            r.borrar(Tablas.gastos, g, nota)
            return hecho("gasto ${desc(g).substringAfter(" · ")}")
        }
        "CLIENTA" -> {
            val candidatas = if (id != null) listOfNotNull(r.clients.get(id)) else {
                if (clienta.isEmpty()) return "Dime el nombre de la clienta."
                clientas.filter { parecido(it.name, clienta) }
            }
            val cl = when (candidatas.size) { 0 -> return "No encontré esa clienta."; 1 -> candidatas[0]
                else -> return cual(candidatas.map { "#${it.id} · ${it.name}" }) }
            val ventas = r.visits.listByClient(cl.id).size
            sinHuella("a ${cl.name}" + if (ventas > 0) " con sus $ventas ventas y fotos" else "")?.let { return it }
            r.borrarClienta(cl, nota)
            return hecho("clienta ${cl.name}", if (ventas > 0) " con sus $ventas ventas y fotos" else "")
        }
        else -> return "Solo puedo borrar CITA, CANCELAR_CITA, VENTA, GASTO o CLIENTA. Lo demás lo borra la dueña en su sección."
    }
}
