package com.klsbeauty.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.usoStore: DataStore<Preferences> by preferencesDataStore(name = "kls_uso")

/**
 * Adopción de la app (el gerente como CSM): qué secciones se usan, con qué frecuencia se espera usarlas
 * y cuáles lleva la dueña tiempo sin abrir. Solo guarda días de visita por sección, en el teléfono.
 */
class Adopcion(private val ctx: Context) {

    /** Lo que se espera de cada sección: cada cuántos días abrirla y para qué sirve, en palabras de la dueña. */
    data class Meta(val ruta: String, val nombre: String, val cadaDias: Int, val paraQue: String)

    companion object {
        val metas = listOf(
            Meta("agenda", "Agenda", 2, "confirmar las citas y ver los huecos que puedes llenar"),
            Meta("ventas", "Ventas", 2, "registrar cada servicio; sin ventas registradas el gerente trabaja a ciegas"),
            Meta("pendientes", "Pendientes", 3, "ver lo que toca hoy, en la semana y el mes"),
            Meta("gerente", "Gerente IA", 3, "revisar los pedidos del gerente y responderle"),
            Meta("clientas", "Clientas", 7, "seguir a las clientas que se atrasan y sus preferencias"),
            Meta("inventario", "Inventario", 7, "contar lo que queda y no quedarte sin materiales"),
            Meta("finanzas", "Finanzas", 10, "anotar gastos y ver cuánto falta para el punto de equilibrio"),
            Meta("estudio", "Estudio de marca", 10, "armar los anuncios de la semana con la marca"),
            Meta("estrategias", "Estrategias", 14, "ver qué está funcionando en el tablero"),
            Meta("membresias", "Membresías", 14, "cobrar renovaciones y registrar los usos"),
            Meta("retencion", "Retención", 30, "ver cuántas clientas vuelven mes a mes"),
            Meta("reportes", "Reportes PDF", 31, "sacar el informe del mes"),
            Meta("ajustes", "Ajustes y backups", 31, "hacer el backup del mes y revisar los números del negocio")
        )
        fun meta(ruta: String) = metas.firstOrNull { it.ruta == ruta }
        private const val DIAS_GUARDADOS = 90
    }

    /** Una sección atrasada: hace cuántos días no se abre frente a lo esperado. */
    data class Atraso(val meta: Meta, val dias: Int, val veces30: Int) {
        val frase get() = if (dias >= 999) "Todavía no has abierto ${meta.nombre}: sirve para ${meta.paraQue}."
            else "Hace $dias días no abres ${meta.nombre} (lo ideal es cada ${meta.cadaDias}): sirve para ${meta.paraQue}."
    }

    private val gson = Gson()
    private val tipo = object : TypeToken<Map<String, List<Long>>>() {}.type
    private object K { val dias = stringPreferencesKey("dias_por_seccion"); val desde = stringPreferencesKey("desde") }

    private fun leer(p: Preferences): Map<String, List<Long>> =
        p[K.dias]?.let { runCatching { gson.fromJson<Map<String, List<Long>>>(it, tipo) }.getOrNull() } ?: emptyMap()

    val visitas: Flow<Map<String, List<Long>>> = ctx.usoStore.data.map { leer(it) }

    /** Anota que hoy se abrió la sección (una vez por día). */
    suspend fun registrar(ruta: String, hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()) {
        val base = ruta.substringBefore('?').substringBefore('/')
        if (meta(base) == null) return
        ctx.usoStore.edit { p ->
            if (p[K.desde] == null) p[K.desde] = hoy.toString()
            val m = leer(p).toMutableMap()
            val l = m[base].orEmpty()
            if (l.lastOrNull() != hoy) m[base] = (l + hoy).filter { it > hoy - DIAS_GUARDADOS }
            p[K.dias] = gson.toJson(m)
        }
    }

    /**
     * Secciones atrasadas, de la más importante a la menos (las diarias primero).
     * No se reclama nada hasta que la app lleva en uso al menos el tiempo esperado de esa sección.
     */
    suspend fun atrasadas(hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()): List<Atraso> {
        val p = ctx.usoStore.data.first()
        val desde = p[K.desde]?.toLongOrNull() ?: return emptyList()
        return calcular(leer(p), desde, hoy)
    }

    internal fun calcular(dias: Map<String, List<Long>>, desde: Long, hoy: Long): List<Atraso> = metas.mapNotNull { m ->
        val l = dias[m.ruta].orEmpty()
        val sinAbrir = l.lastOrNull()?.let { (hoy - it).toInt() } ?: if (hoy - desde >= m.cadaDias) 999 else return@mapNotNull null
        // Margen de gracia: se avisa al pasar 1,5 veces lo esperado (mínimo un día extra).
        if (sinAbrir <= maxOf(m.cadaDias + 1, (m.cadaDias * 1.5).toInt())) null
        else Atraso(m, sinAbrir, l.count { it > hoy - 30 })
    }

    /** Resumen para el gerente: uso de los últimos 30 días frente a lo esperado. */
    suspend fun resumen(hoy: Long = com.klsbeauty.app.Reloj.hoy().toEpochDay()): String {
        val dias = visitas.first()
        val atrasos = atrasadas(hoy).associateBy { it.meta.ruta }
        return metas.joinToString("\n") { m ->
            val l = dias[m.ruta].orEmpty()
            val esperadas = (30 / m.cadaDias).coerceAtLeast(1)
            val ultima = l.lastOrNull()?.let { "hace ${hoy - it} días" } ?: "nunca"
            "${m.nombre}: ${l.count { it > hoy - 30 }} de ~$esperadas días esperados en 30 días; última vez $ultima" +
                (atrasos[m.ruta]?.let { " → ATRASADA" } ?: "")
        }
    }
}
