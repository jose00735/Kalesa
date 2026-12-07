package com.klsbeauty.app.ai

import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Motivo
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.ClientEntity

/**
 * Crear clientas y completar sus fichas desde el chat. Pasa por el historial de la app
 * (se puede deshacer en Historial) y la app le muestra a la dueña lo que cambió.
 */
/** Campo de la herramienta → (cómo se aplica a la ficha, descripción para la IA). */
private val CAMPOS_FICHA: Map<String, Pair<(ClientEntity, String) -> ClientEntity, String>> = linkedMapOf(
    "telefono" to Pair({ c, v -> c.copy(phone = v) }, "WhatsApp, si la dueña lo dio"),
    "cumpleanos" to Pair({ c, v -> c.copy(birthday = v) }, "Cumpleaños, por ejemplo 14 de marzo"),
    "como_nos_conocio" to Pair({ c, v -> c.copy(source = v) }, "Cómo llegó: referida, Instagram, pasaba por ahí…"),
    "linea_favorita" to Pair({ c, v -> c.copy(favoriteLine = v) }, "Uñas, Color, Cejas…"),
    "forma" to Pair({ c, v -> c.copy(nailShape = v) }, "Forma de uñas que prefiere"),
    "largo" to Pair({ c, v -> c.copy(nailLength = v) }, "Largo de uñas que prefiere"),
    "colores" to Pair({ c, v -> c.copy(colors = v) }, "Colores que le gustan"),
    "estilo" to Pair({ c, v -> c.copy(style = v) }, "Estilo: natural, francés, diseños…"),
    "bebida" to Pair({ c, v -> c.copy(drink = v) }, "Qué le gusta tomar mientras la atienden"),
    "atencion" to Pair({ c, v -> c.copy(attentionPref = v) }, "Cómo prefiere que la atiendan: conversar, en silencio…"),
    "cuidados" to Pair({ c, v -> c.copy(careNotes = listOf(c.careNotes, v).filter { it.isNotBlank() }.joinToString("; ")) },
        "Alergias, sensibilidad, cuidados especiales (se agrega)"),
)

val HERRAMIENTAS_CLIENTAS = listOf(
    Herramienta("crear_clienta",
        "Crea la ficha de una clienta nueva cuando la dueña te la presente o te pida agendar a alguien que no está en la lista. " +
            "Si ya hay una con un nombre parecido, te la muestra: pregúntale si es la misma. Puedes incluir de una vez los datos que te haya dado.",
        esquema("nombre" to "Nombre y apellido", "aunque_exista" to "«si» solo si la dueña confirmó que es otra persona con nombre parecido",
            *CAMPOS_FICHA.map { (k, v) -> k to v.second }.toTypedArray(), requeridos = listOf("nombre"))),
    Herramienta("anotar_clienta",
        "Completa o corrige la ficha de una clienta que ya existe con lo que te cuente la dueña (gustos, cumpleaños, bebida, cuidados…). " +
            "Solo los campos que te dio; «cuidados» se agrega a lo que ya había. No le pidas teléfonos ni datos personales: anota los que ella te dé.",
        esquema("clienta" to "Nombre o id de la clienta", *CAMPOS_FICHA.map { (k, v) -> k to v.second }.toTypedArray(), requeridos = listOf("clienta"))),
)

suspend fun ejecutarClientas(c: AppContainer, l: Llamada, efectos: Efectos): String? = when (l.nombre) {
    "crear_clienta" -> crear(c, l, efectos)
    "anotar_clienta" -> anotar(c, l, efectos)
    else -> null
}

private fun arg(l: Llamada, k: String) = l.args.get(k)?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

private fun aplicar(base: ClientEntity, l: Llamada): ClientEntity =
    CAMPOS_FICHA.entries.fold(base) { cl, (k, v) -> arg(l, k).takeIf { it.isNotEmpty() }?.let { v.first(cl, it.take(300)) } ?: cl }

private suspend fun crear(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val nombre = arg(l, "nombre").replace(Regex("\\s+"), " ").take(80)
    if (nombre.length < 2) return "Falta el nombre de la clienta."
    if (arg(l, "aunque_exista").lowercase() !in setOf("si", "sí", "true")) {
        val parecidas = Agenda.buscarClientas(c, nombre)
        if (parecidas.isNotEmpty()) return "Ya hay clientas con ese nombre: " + parecidas.take(5).joinToString(", ") { "#${it.id} ${it.name}" } +
            ". Pregúntale a la dueña si es alguna de ellas (entonces usa anotar_clienta) o si es otra persona (llama de nuevo con aunque_exista=si)."
    }
    val nueva = aplicar(ClientEntity(name = nombre), l)
    val id = c.repo.guardar(Tablas.clientas, nueva, Motivo("Gerente (chat)"))
    val datos = cambios(ClientEntity(name = nombre), nueva)
    efectos.lineas += "${Efectos.CLIENTA} nueva clienta ${nombre}" + if (datos.isNotEmpty()) " ($datos)" else ""
    return "Clienta #$id creada: $nombre. Ya se le pueden agendar citas y registrar ventas."
}

private suspend fun anotar(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val q = arg(l, "clienta")
    val encontradas = Agenda.buscarClientas(c, q)
    val cl = when (encontradas.size) {
        0 -> return "No hay ninguna clienta «$q». Si es nueva, créala con crear_clienta."
        1 -> encontradas[0]
        else -> return "Hay varias: " + encontradas.take(6).joinToString(", ") { "#${it.id} ${it.name}" } + ". Pregúntale a la dueña cuál y usa el id."
    }
    val nueva = aplicar(cl, l)
    if (nueva == cl) return "No había nada nuevo que anotar en la ficha de ${cl.name}."
    c.repo.guardar(Tablas.clientas, nueva, Motivo("Gerente (chat)"))
    val datos = cambios(cl, nueva)
    efectos.lineas += "${Efectos.CLIENTA} ficha de ${cl.name}: $datos"
    return "Ficha de ${cl.name} actualizada: $datos."
}

/** «Cumpleaños: 14 de marzo · Bebida: tinto» con lo que cambió. */
private fun cambios(antes: ClientEntity, despues: ClientEntity): String {
    val nombres = mapOf("phone" to "WhatsApp", "birthday" to "Cumpleaños", "source" to "Cómo llegó", "favoriteLine" to "Línea", "nailShape" to "Forma",
        "nailLength" to "Largo", "colors" to "Colores", "style" to "Estilo", "drink" to "Bebida", "attentionPref" to "Atención", "careNotes" to "Cuidados")
    val a = com.klsbeauty.app.data.HistorialJson.gson.toJsonTree(antes).asJsonObject
    val d = com.klsbeauty.app.data.HistorialJson.gson.toJsonTree(despues).asJsonObject
    return nombres.filter { (k, _) -> a.get(k) != d.get(k) }.map { (k, n) -> "$n: ${d.get(k).asString}" }.joinToString(" · ")
}
