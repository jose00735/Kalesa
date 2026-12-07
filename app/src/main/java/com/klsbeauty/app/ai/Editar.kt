package com.klsbeauty.app.ai

import androidx.sqlite.db.SimpleSQLiteQuery
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.Reloj
import com.klsbeauty.app.data.Accion
import com.klsbeauty.app.data.HistorialJson
import com.klsbeauty.app.data.Motivo
import com.klsbeauty.app.data.Tabla
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.TipoCampo
import com.klsbeauty.app.data.VENTANA_DESHACER_MS
import com.klsbeauty.app.data.db.*
import com.klsbeauty.app.domain.Fmt
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Todo lo que la dueña puede editar a mano, el gerente lo puede editar desde el chat: precios y
 * costos de servicios, inventario, gastos, equipo, datos del negocio… Usa las mismas tablas y el
 * mismo camino que las pantallas (repo.guardar / repo.borrar), así que pide la misma nota que la
 * pantalla exige, queda en Historial con «Gerente (chat)» y se puede deshacer durante 7 días.
 * Solo el chat con la dueña tiene estas herramientas (las rondas automáticas no).
 */
private val TABLAS_TXT = "servicios, clientes, visitas (ventas), citas, inventario, gastos_fijos, gastos, inversion, checklist (ruta), " +
    "precios_mercado, mano_de_obra (sueldos de referencia), equipo, planes, plan_items, membresias, membresia_pagos, fotos, ajustes (datos del negocio)"

val HERRAMIENTAS_EDICION = listOf(
    Herramienta("ver_datos",
        "Muestra registros de una tabla de la app con su número (id) y sus campos editables, para poder cambiarlos con editar_dato. " +
            "Tablas: $TABLAS_TXT. Sin «buscar» muestra los más recientes; con id muestra ese registro completo.",
        esquema("tabla" to "Una de: $TABLAS_TXT", "buscar" to "Texto a buscar (nombre, concepto, clienta…), opcional", "id" to "Número del registro, opcional",
            requeridos = listOf("tabla"))),
    Herramienta("editar_dato",
        "Cambia uno o varios campos de un registro, igual que si la dueña lo editara a mano (por ejemplo el precio o el costo de materiales " +
            "de un servicio, el stock de un producto, el valor de un gasto, la comisión de alguien del equipo o la meta de utilidad). " +
            "Úsala SOLO cuando la dueña lo pida claramente en este chat. Si no sabes el id, usa ver_datos primero. " +
            "«cambios» es un JSON con el nombre del campo (o su etiqueta) y el valor nuevo, por ejemplo {\"price\":\"50000\",\"supplyCost\":\"8000\"} o {\"Precio Kalesa\":\"50 mil\"}. " +
            "Dinero en pesos («45.000», «45 mil»), fechas AAAA-MM-DD, fecha y hora «AAAA-MM-DD HH:mm», sí/no, y clienta/servicio/persona por nombre o id.",
        esquema("tabla" to "Una de: $TABLAS_TXT", "id" to "Número del registro (para ajustes usa 1)", "cambios" to "JSON {campo: valor nuevo}",
            "motivo" to "Por qué se cambia, con las palabras de la dueña (algunas tablas lo exigen)", requeridos = listOf("tabla", "id", "cambios"))),
    Herramienta("crear_dato",
        "Crea un registro nuevo, igual que con el botón «+» de la app: servicio, producto de inventario, gasto fijo, gasto, artículo de inversión, " +
            "tarea de la ruta, precio de la competencia, sueldo de referencia, persona del equipo o venta. Para clientas usa crear_clienta, para citas " +
            "agendar_cita y para planes de membresía proponer_plan. Úsala SOLO cuando la dueña lo pida claramente. «campos» va como en editar_dato.",
        esquema("tabla" to "servicios, inventario, gastos_fijos, gastos, inversion, checklist, precios_mercado, mano_de_obra, equipo o visitas",
            "campos" to "JSON {campo: valor}", "motivo" to "Por qué, con las palabras de la dueña (algunas tablas lo exigen)", requeridos = listOf("tabla", "campos"))),
    Herramienta("borrar_dato",
        "Borra un registro de cualquier tabla (servicio, producto, gasto fijo, persona del equipo, precio de la competencia…) por su id, " +
            "igual que el botón «Borrar» de la app. Para clientas, citas, ventas y gastos sigue sirviendo la herramienta borrar. " +
            "Úsala SOLO cuando la dueña lo pida claramente. Se puede restaurar 7 días con restaurar. Para dejar de vender un servicio sin perder su historia, mejor editarlo con active=no.",
        esquema("tabla" to "Una de: $TABLAS_TXT", "id" to "Número del registro", "motivo" to "Por qué se borra, con las palabras de la dueña")),
    Herramienta("cambios_recientes",
        "Lo que se creó o editó en los últimos 7 días (en la app o desde el chat), con su número para deshacerlo con deshacer_cambio.",
        esquema("tabla" to "Opcional: solo esa tabla", requeridos = emptyList())),
    Herramienta("deshacer_cambio", "Deshace una creación o edición (con el número que da cambios_recientes): el registro vuelve a como estaba.",
        esquema("id" to "Número del cambio", "motivo" to "Por qué, con las palabras de la dueña", requeridos = listOf("id"))),
)

suspend fun ejecutarEdicion(c: AppContainer, l: Llamada, efectos: Efectos): String? = when (l.nombre) {
    "ver_datos" -> ver(c, l)
    "editar_dato" -> editar(c, l, efectos)
    "crear_dato" -> crear(c, l, efectos)
    "borrar_dato" -> borrarDato(c, l, efectos)
    "cambios_recientes" -> recientes(c, l)
    "deshacer_cambio" -> deshacerCambio(c, l, efectos)
    else -> null
}

// ---------- tablas ----------

private val ALIAS = mapOf(
    "servicio" to "servicios", "clientas" to "clientes", "clienta" to "clientes", "ventas" to "visitas", "venta" to "visitas",
    "cita" to "citas", "agenda" to "citas", "productos" to "inventario", "producto" to "inventario", "gasto_fijo" to "gastos_fijos",
    "gasto" to "gastos", "otros_gastos" to "gastos", "ruta" to "checklist", "mercado" to "precios_mercado", "competencia" to "precios_mercado",
    "sueldos" to "mano_de_obra", "datos_del_negocio" to "ajustes", "negocio" to "ajustes", "plan" to "planes", "membresia" to "membresias",
)

private fun plano(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

private fun tablaDe(nombre: String): Tabla<Any>? {
    val k = plano(nombre).replace(Regex("[\\s-]+"), "_")
    return Tablas.de(ALIAS[k] ?: k)
}

private fun arg(l: Llamada, k: String): String = l.args.get(k)?.takeIf { !it.isJsonNull }?.let { if (it.isJsonPrimitive) it.asString else it.toString() }?.trim().orEmpty()

/** Registros nuevos que el gerente puede crear: lo mismo que pone la pantalla al tocar «+». */
private suspend fun plantilla(c: AppContainer, clave: String): Pair<Any, List<String>>? {
    val hoy = Reloj.hoy()
    val ciudad = c.repo.settings.current().city
    return when (clave) {
        "servicios" -> ServiceEntity(code = "", category = "", name = "", price = 0) to listOf("name", "price")
        "inventario" -> ProductEntity(code = "", name = "", category = "") to listOf("name")
        "gastos_fijos" -> FixedCostEntity(concept = "", monthly = 0) to listOf("concept", "monthly")
        "gastos" -> ExpenseEntity(day = hoy.toEpochDay(), concept = "", amount = 0) to listOf("concept", "amount")
        "inversion" -> InvestmentEntity(category = "", item = "") to listOf("item")
        "checklist" -> ChecklistItemEntity(stage = 1, text = "") to listOf("text")
        "precios_mercado" -> MarketPriceEntity(date = hoy.toString(), city = ciudad, source = "", observed = "", price = 0) to listOf("observed", "price")
        "mano_de_obra" -> LaborRefEntity(year = hoy.year.toString(), city = ciudad, role = "", mode = "", payMin = 0, payMax = 0, source = "") to listOf("role")
        "equipo" -> StaffEntity(name = "") to listOf("name")
        "visitas" -> VisitEntity(serviceId = 0, day = hoy.toEpochDay(), price = 0) to listOf("serviceId")
        else -> null
    }
}

// ---------- lectura ----------

private suspend fun ids(c: AppContainer, t: Tabla<Any>, tope: Int): List<Long> {
    if (t.clave == "ajustes") return listOf(1L)
    // Consulta directa: Room no deja hacerla en el hilo principal (el chat corre ahí).
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        c.repo.db.query(SimpleSQLiteQuery("SELECT id FROM ${t.clave} ORDER BY id DESC LIMIT $tope"))
            .use { buildList { while (it.moveToNext()) add(it.getLong(0)) } }
    }
}

private suspend fun mostrar(c: AppContainer, t: Tabla<Any>, e: Any, completo: Boolean): String {
    val o = HistorialJson.gson.toJsonTree(e).asJsonObject
    val campos = t.campos.filter { (_, cp) -> cp.tipo != TipoCampo.OCULTO }.entries.let { if (completo) it else it.take(7) }
    val partes = campos.mapNotNull { (k, cp) ->
        val v = legible(c, o.get(k), cp.tipo)
        if (!completo && (v == "—" || v.isBlank())) null else "$k (${cp.etiqueta}): $v"
    }
    return "#${t.id(e)} ${t.titulo(e, c.repo.nombres)}\n  " + partes.joinToString(if (completo) "\n  " else " · ")
}

private suspend fun legible(c: AppContainer, e: JsonElement?, tipo: TipoCampo): String {
    if (e == null || e.isJsonNull) return "—"
    return runCatching {
        when (tipo) {
            TipoCampo.DINERO -> Fmt.money(e.asLong)
            TipoCampo.FECHA -> LocalDate.ofEpochDay(e.asLong).toString()
            TipoCampo.FECHA_HORA -> Instant.ofEpochMilli(e.asLong).atZone(ZoneId.systemDefault()).toLocalDateTime().withSecond(0).withNano(0).toString().replace('T', ' ')
            TipoCampo.BOOL -> if (e.asBoolean) "sí" else "no"
            TipoCampo.CLIENTA -> c.repo.nombres.clienta(e.asLong)
            TipoCampo.SERVICIO -> c.repo.nombres.servicio(e.asLong)
            TipoCampo.PERSONA -> c.repo.nombres.persona(e.asLong)
            else -> e.asString
        }
    }.getOrDefault(e.toString())
}

private suspend fun ver(c: AppContainer, l: Llamada): String {
    val t = tablaDe(arg(l, "tabla")) ?: return "No conozco la tabla «${arg(l, "tabla")}». Tablas: $TABLAS_TXT."
    arg(l, "id").removePrefix("#").toLongOrNull()?.let { id ->
        val e = t.leer(c.repo, id) ?: return "No hay ningún registro #$id en ${t.clave}."
        return mostrar(c, t, e, completo = true)
    }
    val q = plano(arg(l, "buscar"))
    val palabras = q.split(Regex("\\s+")).filter { it.length >= 2 }
    val filas = mutableListOf<String>()
    for (id in ids(c, t, if (palabras.isEmpty()) 15 else 800)) {
        val e = t.leer(c.repo, id) ?: continue
        if (palabras.isNotEmpty()) {
            val texto = plano(t.titulo(e, c.repo.nombres) + " " + HistorialJson.gson.toJson(e))
            if (!palabras.all { it in texto }) continue
        }
        filas += mostrar(c, t, e, completo = false)
        if (filas.size >= 15) break
    }
    if (filas.isEmpty()) return if (q.isEmpty()) "La tabla ${t.clave} está vacía." else "No encontré nada con «${arg(l, "buscar")}» en ${t.clave}."
    return filas.joinToString("\n") + "\nCampos que se pueden cambiar: " +
        t.campos.filter { it.value.tipo != TipoCampo.OCULTO }.map { (k, cp) -> "$k=${cp.etiqueta}" }.joinToString(", ")
}

// ---------- valores ----------

/** «45.000», «$45.000», «45 mil», «1,5 millones», «45k» → 45000. */
internal fun dineroDe(s: String): Long? {
    val t = plano(s).replace("$", "").replace("cop", "").replace("pesos", "").trim()
    val mult = when {
        Regex("(millon|millones|mm|palos?)$").containsMatchIn(t) -> 1_000_000.0
        Regex("(mil|k)$").containsMatchIn(t) -> 1_000.0
        else -> 1.0
    }
    val num = t.replace(Regex("[^0-9.,]"), "")
    if (num.isEmpty()) return null
    val v = if (mult > 1.0) num.replace(',', '.').toDoubleOrNull()
    else {
        // Separadores de miles: «45.000» o «45,000»; «45.5» con un decimal suelto se toma como número.
        val sinMiles = if (Regex("^\\d{1,3}([.,]\\d{3})+$").matches(num)) num.replace(Regex("[.,]"), "") else num.replace(',', '.')
        sinMiles.toDoubleOrNull()
    }
    return v?.let { Math.round(it * mult) }
}

private fun diaDe(s: String): LocalDate? {
    val t = plano(s)
    val hoy = Reloj.hoy()
    return when (t) {
        "hoy" -> hoy; "manana" -> hoy.plusDays(1); "ayer" -> hoy.minusDays(1); "pasado manana" -> hoy.plusDays(2)
        else -> runCatching { LocalDate.parse(t) }.getOrNull()
            ?: Regex("^(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{2,4}))?$").find(t)?.destructured?.let { (d, m, a) ->
                runCatching { LocalDate.of(if (a.isEmpty()) hoy.year else a.toInt().let { if (it < 100) 2000 + it else it }, m.toInt(), d.toInt()) }.getOrNull()
            }
    }
}

private fun momentoDe(s: String): LocalDateTime? {
    val t = s.trim().replace('T', ' ')
    val partes = t.split(Regex("\\s+"), limit = 2)
    val dia = diaDe(partes[0]) ?: return null
    val hora = partes.getOrNull(1)?.let { h -> runCatching { LocalTime.parse(h.padStart(5, '0')) }.getOrNull() } ?: return null
    return dia.atTime(hora)
}

private fun siNo(s: String): Boolean? = when (plano(s)) {
    "si", "true", "1", "activo", "activa", "verdadero", "hecha", "hecho", "comprado" -> true
    "no", "false", "0", "inactivo", "inactiva", "falso", "pendiente" -> false
    else -> null
}

/** Convierte el valor que dio la IA al tipo del campo. Devuelve el JSON o un error para la IA. */
private suspend fun valor(c: AppContainer, t: Tabla<Any>, campo: String, crudo: JsonElement): Result<JsonElement> {
    val cp = t.campos[campo]!!
    val tipoJava = runCatching { t.cls.getDeclaredField(campo).type }.getOrNull()
    val s = if (crudo.isJsonNull) "" else if (crudo.isJsonPrimitive) crudo.asString.trim() else crudo.toString()
    fun err(m: String) = Result.failure<JsonElement>(IllegalArgumentException("${cp.etiqueta}: $m"))
    val anulable = tipoJava != null && !tipoJava.isPrimitive && tipoJava != String::class.java
    if (s.isEmpty() || plano(s) in setOf("ninguno", "ninguna", "nada", "null", "vacio")) {
        return if (anulable) Result.success(JsonNull.INSTANCE) else if (tipoJava == String::class.java) Result.success(JsonPrimitive("")) else err("no puede quedar vacío")
    }
    return when (cp.tipo) {
        TipoCampo.DINERO -> dineroDe(s)?.takeIf { it >= 0 }?.let { Result.success(JsonPrimitive(it)) } ?: err("«$s» no es un valor en pesos")
        TipoCampo.FECHA -> diaDe(s)?.let { Result.success(JsonPrimitive(it.toEpochDay())) } ?: err("la fecha debe ir como AAAA-MM-DD")
        TipoCampo.FECHA_HORA -> momentoDe(s)?.let { Result.success(JsonPrimitive(it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())) }
            ?: err("debe ir como AAAA-MM-DD HH:mm")
        TipoCampo.DECIMAL -> s.replace(',', '.').replace(Regex("[^0-9.\\-]"), "").toDoubleOrNull()?.let { Result.success(JsonPrimitive(it)) } ?: err("«$s» no es un número")
        TipoCampo.BOOL -> siNo(s)?.let { Result.success(JsonPrimitive(it)) } ?: err("responde sí o no")
        TipoCampo.CLIENTA -> {
            val r = Agenda.buscarClientas(c, s)
            when (r.size) { 1 -> Result.success(JsonPrimitive(r[0].id)); 0 -> err("no hay ninguna clienta «$s»")
                else -> err("hay varias: " + r.take(5).joinToString { "#${it.id} ${it.name}" } + "; usa el id") }
        }
        TipoCampo.SERVICIO -> {
            val todos = c.repo.services.list()
            (s.removePrefix("#").toLongOrNull()?.let { id -> todos.firstOrNull { it.id == id } } ?: Agenda.servicioDe(c, s))
                ?.let { Result.success(JsonPrimitive(it.id)) } ?: err("no encontré el servicio «$s»")
        }
        TipoCampo.PERSONA -> {
            if (plano(s) in setOf("yo", "duena", "la duena")) Result.success(JsonNull.INSTANCE)
            else {
                val todas = c.repo.staff.list()
                (s.removePrefix("#").toLongOrNull()?.let { id -> todas.firstOrNull { it.id == id } } ?: todas.firstOrNull { plano(it.name).contains(plano(s)) })
                    ?.let { Result.success(JsonPrimitive(it.id)) } ?: err("no hay nadie del equipo llamado «$s»")
            }
        }
        else -> when (tipoJava) {
            Int::class.javaPrimitiveType, Int::class.javaObjectType, Long::class.javaPrimitiveType, Long::class.javaObjectType ->
                s.replace(Regex("[^0-9\\-]"), "").toLongOrNull()?.let { Result.success(JsonPrimitive(it)) } ?: err("«$s» no es un número entero")
            Double::class.javaPrimitiveType, Double::class.javaObjectType ->
                s.replace(',', '.').toDoubleOrNull()?.let { Result.success(JsonPrimitive(it)) } ?: err("«$s» no es un número")
            else -> {
                if (t.clave == "citas" && campo == "status") {
                    AppointmentEntity.Estado.todos.firstOrNull { plano(it) == plano(s) }?.let { Result.success(JsonPrimitive(it)) }
                        ?: err("debe ser uno de: ${AppointmentEntity.Estado.todos.joinToString()}")
                } else Result.success(JsonPrimitive(s.take(500)))
            }
        }
    }
}

/** Aplica {campo: valor} sobre [base]. Acepta la clave del campo o su etiqueta, con o sin tildes. */
private suspend fun aplicar(c: AppContainer, t: Tabla<Any>, base: Any, cambiosTxt: String): Result<Any> {
    val cambios = runCatching { JsonParser.parseString(cambiosTxt).asJsonObject }.getOrElse {
        // También «Precio: 50000; Costo de materiales: 8000».
        JsonObject().apply {
            cambiosTxt.split(Regex("[;\\n]")).map { it.split(Regex("[:=]"), limit = 2) }.filter { it.size == 2 }
                .forEach { (k, v) -> addProperty(k.trim().trim('"'), v.trim().trim('"')) }
        }.takeIf { it.size() > 0 } ?: return Result.failure(IllegalArgumentException("«cambios» debe ser un JSON como {\"price\":\"50000\"}."))
    }
    val o = HistorialJson.gson.toJsonTree(base).asJsonObject
    val errores = mutableListOf<String>()
    for ((k, v) in cambios.entrySet()) {
        val campo = t.campos.entries.firstOrNull { (ck, cp) -> cp.tipo != TipoCampo.OCULTO && (ck.equals(k, true) || plano(cp.etiqueta) == plano(k)) }?.key
        if (campo == null) { errores += "«$k» no es un campo de ${t.clave} (campos: ${t.campos.filter { it.value.tipo != TipoCampo.OCULTO }.keys.joinToString()})"; continue }
        valor(c, t, campo, v).fold({ o.add(campo, it) }, { errores += it.message.orEmpty() })
    }
    if (errores.isNotEmpty()) return Result.failure(IllegalArgumentException(errores.joinToString(". ") + ". No se cambió nada."))
    return Result.success(HistorialJson.gson.fromJson(o, t.cls))
}

// ---------- acciones ----------

private suspend fun editar(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val t = tablaDe(arg(l, "tabla")) ?: return "No conozco la tabla «${arg(l, "tabla")}». Tablas: $TABLAS_TXT."
    val id = if (t.clave == "ajustes") 1L else arg(l, "id").removePrefix("#").toLongOrNull() ?: return "Falta el id. Búscalo con ver_datos."
    val antes = t.leer(c.repo, id) ?: return "No hay ningún registro #$id en ${t.clave}. Búscalo con ver_datos."
    val nuevo = aplicar(c, t, antes, arg(l, "cambios")).getOrElse { return it.message.orEmpty() }
    val cambiados = t.cambiados(antes, nuevo)
    if (cambiados.isEmpty()) return "Ya estaba así; no hubo nada que cambiar."
    val motivo = arg(l, "motivo")
    if (motivo.isBlank() && t.requiereMotivo(antes, nuevo)) return "Ese cambio pide una nota (la app la exige también a mano). Pregúntale a la dueña por qué y llama de nuevo con «motivo»."
    if (antes is AppointmentEntity && nuevo is AppointmentEntity) {
        // Cambiar la clienta o el servicio de una cita es ocupar el espacio de otra persona: no se sobrescribe.
        if (antes.status != AppointmentEntity.Estado.CANCELADA && (cambiados.any { it in setOf("clientName", "serviceId") } || antes.clientId != nuevo.clientId)) {
            val de = antes.clientName.ifBlank { c.repo.nombres.clienta(antes.clientId) }
            return "NO SE GUARDÓ: ese espacio ya es de la cita de $de y no se sobrescribe con otra clienta u otro servicio. " +
                "Si quieres agendar a alguien más, usa agendar_cita en una hora libre (huecos_agenda). Si la dueña quiere corregir esa cita, que lo haga en Agenda → Editar."
        }
        if ("startMillis" in cambiados || "durationMin" in cambiados || "status" in cambiados)
            Agenda.ocupada(c, nuevo)?.let { return "NO SE GUARDÓ. " + Agenda.sinEspacio(c, nuevo, it) + " Pregúntale a la dueña." }
    }
    c.repo.guardar(t, nuevo, Motivo(motivo.ifBlank { "Pedido en el chat" }.let { "Gerente (chat): $it" }))
    val detalle = t.detalle(Accion.EDITAR, antes, nuevo, c.repo.nombres).replace("\n", " · ")
    efectos.lineas += "${Efectos.EDITADO} ${t.titulo(nuevo, c.repo.nombres)}: $detalle"
    return "Guardado. ${t.titulo(nuevo, c.repo.nombres)}: $detalle. Se puede deshacer 7 días (deshacer_cambio o Historial)."
}

private suspend fun crear(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val t = tablaDe(arg(l, "tabla")) ?: return "No conozco la tabla «${arg(l, "tabla")}»."
    when (t.clave) {
        "clientes" -> return "Para clientas usa crear_clienta."
        "citas" -> return "Para citas usa agendar_cita (revisa que la hora esté libre)."
        "planes", "plan_items", "membresias", "membresia_pagos" -> return "Los planes se arman con proponer_plan y las inscripciones y cobros se hacen en la pantalla Membresías."
    }
    val (base, requeridos) = plantilla(c, t.clave) ?: return "Desde el chat no se pueden crear registros en ${t.clave}."
    var nuevo = aplicar(c, t, base, arg(l, "campos")).getOrElse { return it.message.orEmpty() }
    // Una venta sin precio toma el precio del servicio, como en la pantalla.
    if (nuevo is VisitEntity && nuevo.price == 0L) nuevo = nuevo.copy(price = c.repo.services.get(nuevo.serviceId)?.price ?: 0L)
    val o = HistorialJson.gson.toJsonTree(nuevo).asJsonObject
    val faltan = requeridos.filter { k -> o.get(k).let { it == null || it.isJsonNull || it.asString.isBlank() || it.asString == "0" || it.asString == "0.0" } }
    if (faltan.isNotEmpty()) return "Falta: " + faltan.joinToString { t.campos[it]?.etiqueta ?: it } + ". Pregúntaselo a la dueña. No se creó nada."
    val motivo = arg(l, "motivo")
    if (motivo.isBlank() && t.requiereMotivo(null, nuevo)) return "Crear esto pide una nota (la app la exige también a mano). Pregúntale a la dueña el motivo y llama de nuevo con «motivo»."
    val id = c.repo.guardar(t, nuevo, Motivo("Gerente (chat): " + motivo.ifBlank { "Pedido en el chat" }))
    val guardado = t.leer(c.repo, id) ?: nuevo
    efectos.lineas += "${Efectos.EDITADO} nuevo: ${t.titulo(guardado, c.repo.nombres)}"
    return "Creado #$id: " + mostrar(c, t, guardado, completo = false).substringAfter("\n").trim() + ". Se puede deshacer 7 días."
}

private suspend fun borrarDato(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val t = tablaDe(arg(l, "tabla")) ?: return "No conozco la tabla «${arg(l, "tabla")}»."
    if (t.clave == "ajustes") return "Los datos del negocio no se borran; se pueden editar con editar_dato."
    val id = arg(l, "id").removePrefix("#").toLongOrNull() ?: return "Falta el id. Búscalo con ver_datos."
    val e = t.leer(c.repo, id) ?: return "No hay ningún registro #$id en ${t.clave}."
    val motivo = arg(l, "motivo")
    if (motivo.isBlank()) return "Para borrar hace falta el motivo. Pregúntaselo a la dueña."
    val titulo = t.titulo(e, c.repo.nombres)
    if (!com.klsbeauty.app.auth.Huella.confirmar("Borrar: $titulo", "Lo pidió el gerente en el chat. Motivo: $motivo"))
        return "NO SE BORRÓ NADA: la dueña no confirmó con su huella. Díselo y no insistas."
    val m = Motivo("Gerente (chat): $motivo")
    if (e is ClientEntity) c.repo.borrarClienta(e, m) else c.repo.borrar(t, e, m)
    efectos.lineas += "${Efectos.BORRADO} $titulo"
    return "Borrado: $titulo. Se puede restaurar durante 7 días (restaurar)."
}

private suspend fun recientes(c: AppContainer, l: Llamada): String {
    val filtro = arg(l, "tabla").takeIf { it.isNotBlank() }?.let { tablaDe(it)?.clave ?: return "No conozco la tabla «$it»." }
    val lista = c.repo.changes.since(Reloj.ms() - VENTANA_DESHACER_MS)
        .filter { (it.accion == Accion.EDITAR || it.accion == Accion.CREAR || it.accion == Accion.AJUSTE) && it.deshechoPor == null && Tablas.de(it.tabla) != null }
        .filter { filtro == null || it.tabla == filtro }
        .sortedByDescending { it.at }.take(20)
    if (lista.isEmpty()) return "No hay creaciones ni ediciones en los últimos 7 días" + (filtro?.let { " en $it" } ?: "") + "."
    val z = ZoneId.systemDefault()
    return lista.joinToString("\n") { ch ->
        val cuando = Instant.ofEpochMilli(ch.at).atZone(z).toLocalDateTime().withSecond(0).withNano(0).toString().replace('T', ' ')
        "#${ch.id} $cuando · ${ch.accion} · ${ch.titulo}: ${ch.detalle.replace("\n", " · ").take(200)}" + (if (ch.nota.isNotBlank()) " (nota: ${ch.nota.take(80)})" else "")
    }
}

private suspend fun deshacerCambio(c: AppContainer, l: Llamada, efectos: Efectos): String {
    val id = arg(l, "id").removePrefix("#").toLongOrNull() ?: return "Falta el número del cambio (usa cambios_recientes)."
    val ch = c.repo.changes.get(id) ?: return "No hay ningún cambio #$id."
    if (ch.accion == Accion.BORRAR) return "Ese es un borrado: usa restaurar."
    if (!c.repo.sePuedeDeshacer(ch)) return "El cambio #$id ya no se puede deshacer (ya se deshizo o pasaron más de 7 días)."
    // Deshacer una creación borra el registro: también con huella.
    if (ch.accion == Accion.CREAR && !com.klsbeauty.app.auth.Huella.confirmar("Borrar: ${ch.titulo}", "Deshacer su creación lo borra. Lo pidió el gerente en el chat."))
        return "NO SE DESHIZO: la dueña no confirmó con su huella."
    c.repo.deshacer(ch, "Gerente (chat): " + arg(l, "motivo").ifBlank { "deshacer ${ch.titulo}" })
    efectos.lineas += "${Efectos.RESTAURADO} se deshizo «${ch.titulo}»"
    return "Listo, se deshizo: ${ch.titulo} (${ch.detalle.replace("\n", " · ").take(200)})."
}
