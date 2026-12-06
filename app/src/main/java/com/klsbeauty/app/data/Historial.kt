package com.klsbeauty.app.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.klsbeauty.app.domain.Fmt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cuántos días hacia atrás se puede "volver atrás" y deshacer cambios. */
const val DIAS_DESHACER = 7
const val VENTANA_DESHACER_MS = 604_800_000L

object Accion {
    const val CREAR = "CREAR"
    const val EDITAR = "EDITAR"
    const val BORRAR = "BORRAR"
    const val AJUSTE = "AJUSTE"
    const val DESHACER = "DESHACER"

    fun etiqueta(a: String): String = when (a) {
        EDITAR -> "Editado"
        BORRAR -> "Borrado"
        AJUSTE -> "Ajuste de stock"
        DESHACER -> "Deshacer"
        CREAR -> "Nuevo"
        else -> a
    }
}

/** Nota (obligatoria en algunas tablas) y foto de la factura que justifica un cambio. */
data class Motivo(val nota: String = "", val factura: String? = null) {
    val vacio: Boolean get() = nota.isBlank() && (factura == null || factura.isBlank())
}

enum class TipoCampo { TEXTO, DINERO, FECHA, FECHA_HORA, DECIMAL, BOOL, CLIENTA, SERVICIO, PERSONA, OCULTO }

data class Campo(val etiqueta: String, val tipo: TipoCampo = TipoCampo.TEXTO)

/** Resuelve ids en nombres legibles para el historial. */
interface Nombres {
    suspend fun clienta(id: Long?): String
    suspend fun persona(id: Long?): String
    suspend fun servicio(id: Long?): String
}

object HistorialJson {
    val gson: Gson = GsonBuilder().serializeNulls().create()
    fun obj(json: String?): JsonObject? = json?.let { JsonParser.parseString(it).asJsonObject }
}

internal val oculto = Campo("", TipoCampo.OCULTO)
internal fun campos(vararg pares: Pair<String, Campo>): LinkedHashMap<String, Campo> = linkedMapOf(*pares)
internal fun t(etiqueta: String) = Campo(etiqueta)
internal fun dinero(etiqueta: String) = Campo(etiqueta, TipoCampo.DINERO)
internal fun fecha(etiqueta: String) = Campo(etiqueta, TipoCampo.FECHA)
internal fun bool(etiqueta: String) = Campo(etiqueta, TipoCampo.BOOL)
internal val horaFmt: SimpleDateFormat get() = SimpleDateFormat("dd/MM HH:mm", Locale.US)

/**
 * Descripción de una tabla para el historial: sus campos con etiqueta, cómo se lee, escribe y borra,
 * y si exige nota o foto de factura.
 */
class Tabla<T : Any>(
    val clave: String,
    val area: String,
    val cls: Class<T>,
    val campos: LinkedHashMap<String, Campo>,
    val id: (T) -> Long,
    val titulo: suspend (T, Nombres) -> String,
    val leer: suspend (Repository, Long) -> T?,
    val escribir: suspend (Repository, T) -> Long,
    val eliminar: suspend (Repository, T) -> Unit,
    val obligatorio: (String, Set<String>) -> Boolean = { a, _ -> a == Accion.BORRAR },
    val factura: Boolean = false
) {
    fun json(e: T?): String? = e?.let { HistorialJson.gson.toJson(it) }

    /** Reconstruye una entidad desde su JSON, completando con [base] los campos que falten. */
    fun desdeJson(json: String, base: T?): T {
        val o = JsonParser.parseString(json).asJsonObject
        if (base != null) {
            for ((k, v) in HistorialJson.gson.toJsonTree(base).asJsonObject.entrySet()) {
                if (!o.has(k)) o.add(k, v)
            }
        }
        return HistorialJson.gson.fromJson(o, cls)
    }

    private fun tree(e: T?): JsonObject? = e?.let { HistorialJson.gson.toJsonTree(it).asJsonObject }

    /** Claves (de campos visibles) que cambiaron entre [antes] y [despues]. */
    fun cambiados(antes: T?, despues: T?): Set<String> {
        val a = tree(antes)
        val d = tree(despues)
        return campos.filter { (k, c) -> c.tipo != TipoCampo.OCULTO && a?.get(k) != d?.get(k) }.keys
    }

    fun requiereMotivo(antes: T?, nuevo: T): Boolean {
        val accion = if (antes == null) Accion.CREAR else Accion.EDITAR
        val cambios = cambiados(antes, nuevo)
        return (accion == Accion.CREAR || cambios.isNotEmpty()) && obligatorio(accion, cambios)
    }

    /** Texto legible de lo que cambió (o de lo que había, si se creó o borró). */
    suspend fun detalle(accion: String, antes: T?, despues: T?, nombres: Nombres): String {
        val a = tree(antes)
        val d = tree(despues)
        val lineas = mutableListOf<String>()
        for ((k, c) in campos) {
            if (c.tipo == TipoCampo.OCULTO) continue
            val va = a?.get(k)
            val vd = d?.get(k)
            if (a != null && d != null) {
                if (va != vd) lineas += "${c.etiqueta}: ${fmt(va, c, nombres)} → ${fmt(vd, c, nombres)}"
            } else {
                val s = fmt(vd ?: va, c, nombres)
                if (s != "—" && s.isNotBlank()) lineas += "${c.etiqueta}: $s"
            }
        }
        val tope = if (accion == Accion.DESHACER || accion == Accion.AJUSTE || accion == Accion.EDITAR) 12 else 6
        return lineas.take(tope).joinToString("\n")
    }

    private suspend fun fmt(e: JsonElement?, c: Campo, nombres: Nombres): String {
        if (e == null || e.isJsonNull) return "—"
        return when (c.tipo) {
            TipoCampo.DINERO -> Fmt.money(e.asLong)
            TipoCampo.FECHA -> Fmt.day(e.asLong)
            TipoCampo.FECHA_HORA -> SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(e.asLong))
            TipoCampo.DECIMAL -> Fmt.num(e.asDouble, 1)
            TipoCampo.BOOL -> if (e.asBoolean) "Sí" else "No"
            TipoCampo.CLIENTA -> nombres.clienta(e.asLong)
            TipoCampo.SERVICIO -> nombres.servicio(e.asLong)
            TipoCampo.PERSONA -> nombres.persona(e.asLong)
            else -> {
                val s = e.asString.ifBlank { "—" }
                if (s.length > 60) s.take(57) + "…" else s
            }
        }
    }
}
