package com.klsbeauty.app.data

import androidx.room.withTransaction
import com.klsbeauty.app.data.db.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** Acceso único a los datos: DAOs, ajustes y el historial de cambios con deshacer. */
class Repository(val db: KlsDatabase, val settings: SettingsStore) {
    val services get() = db.services()
    val clients get() = db.clients()
    val visits get() = db.visits()
    val appointments get() = db.appointments()
    val products get() = db.products()
    val fixedCosts get() = db.fixedCosts()
    val expenses get() = db.expenses()
    val investment get() = db.investment()
    val checklist get() = db.checklist()
    val market get() = db.market()
    val staff get() = db.staff()
    val photos get() = db.photos()
    val changes get() = db.changes()
    val solicitudes get() = db.solicitudes()
    val notas get() = db.notas()
    val estrategias get() = db.estrategias()
    val planes get() = db.planes()
    val membresias get() = db.membresias()
    val chat get() = db.chat()

    val nombres: Nombres = object : Nombres {
        override suspend fun clienta(id: Long?): String = id?.let { clients.get(it)?.name } ?: "Sin registrar"
        override suspend fun persona(id: Long?): String = id?.let { staff.get(it)?.name } ?: "Yo (dueña)"
        override suspend fun servicio(id: Long?): String = id?.let { services.get(it)?.name } ?: "—"
    }

    fun nuevoLote(): String = UUID.randomUUID().toString()

    /** Carga los datos iniciales (servicios, insumos, costos, inversión, ruta y precios) una sola vez. */
    suspend fun seedIfNeeded() = withContext(Dispatchers.IO) {
        if (settings.isSeeded()) return@withContext
        if (services.count() == 0) {
            services.insertAll(Seed.services)
            products.insertAll(Seed.products)
            fixedCosts.insertAll(Seed.fixedCosts)
            investment.insertAll(Seed.investment)
            checklist.insertAll(Seed.checklist)
            val porCodigo = services.list().associateBy { it.code }
            market.insertPrices(Seed.market.map { (code, p) -> p.copy(serviceId = porCodigo[code]?.id) })
            market.insertLabor(Seed.labor)
        }
        settings.markSeeded()
    }

    private suspend fun <T : Any> registrar(
        tabla: Tabla<T>, entityId: Long, accion: String, antes: T?, despues: T?,
        motivo: Motivo, lote: String, ahora: Long = com.klsbeauty.app.Reloj.ms()
    ): Long = changes.insert(
        ChangeEntity(
            at = ahora, tabla = tabla.clave, entityId = entityId, accion = accion,
            titulo = tabla.titulo(despues ?: antes!!, nombres),
            detalle = tabla.detalle(accion, antes, despues, nombres),
            antes = tabla.json(antes), despues = tabla.json(despues),
            nota = motivo.nota.trim(), factura = motivo.factura, lote = lote, deshechoPor = null
        )
    )

    /** Crea o edita y deja constancia en el historial. Devuelve el id de la fila. */
    suspend fun <T : Any> guardar(tabla: Tabla<T>, nuevo: T, motivo: Motivo = Motivo(), lote: String = nuevoLote()): Long =
        db.withTransaction {
            var id = tabla.id(nuevo)
            val antes = if (id != 0L) tabla.leer(this, id) else null
            if (antes != null && antes == nuevo) return@withTransaction id
            val nid = tabla.escribir(this, nuevo)
            if (id == 0L) id = nid
            val despues = tabla.leer(this, id) ?: nuevo
            registrar(tabla, id, if (antes == null) Accion.CREAR else Accion.EDITAR, antes, despues, motivo, lote)
            id
        }

    suspend fun <T : Any> borrar(tabla: Tabla<T>, item: T, motivo: Motivo = Motivo(), lote: String = nuevoLote()) {
        db.withTransaction {
            val id = tabla.id(item)
            val antes = tabla.leer(this, id) ?: return@withTransaction
            tabla.eliminar(this, antes)
            registrar(tabla, id, Accion.BORRAR, antes, null, motivo, lote)
        }
    }

    /** Suma o resta existencias; los ajustes seguidos del mismo producto se agrupan en un solo renglón. */
    suspend fun ajustarStock(p: ProductEntity, delta: Double, ahora: Long = com.klsbeauty.app.Reloj.ms()) {
        db.withTransaction {
            val cur = products.get(p.id) ?: return@withTransaction
            val nuevo = cur.copy(
                stock = maxOf(cur.stock + delta, 0.0),
                purchaseDay = if (delta > 0) com.klsbeauty.app.Reloj.hoy().toEpochDay() else cur.purchaseDay
            )
            if (nuevo == cur) return@withTransaction
            products.upsert(nuevo)
            val tabla = Tablas.inventario
            val last = changes.latestFor(tabla.clave, p.id)
            if (last != null && last.accion == Accion.AJUSTE && last.deshechoPor == null && ahora - last.at < 180_000) {
                val antes = last.antes?.let { tabla.desdeJson(it, cur) }
                if (antes == null || antes.stock != nuevo.stock) {
                    changes.update(last.copy(at = ahora, detalle = tabla.detalle(Accion.AJUSTE, antes, nuevo, nombres), despues = tabla.json(nuevo)))
                }
            } else {
                registrar(tabla, p.id, Accion.AJUSTE, cur, nuevo, Motivo(), nuevoLote(), ahora)
            }
        }
    }

    /** Borra a la clienta junto con sus fotos y ventas, todo en un mismo lote. */
    suspend fun borrarClienta(cl: ClientEntity, motivo: Motivo) {
        db.withTransaction {
            val lote = nuevoLote()
            photos.listByClient(cl.id).forEach { borrar(Tablas.fotos, it, motivo, lote) }
            visits.listByClient(cl.id).forEach { borrar(Tablas.ventas, it, motivo, lote) }
            borrar(Tablas.clientas, cl, motivo, lote)
        }
    }

    fun sePuedeDeshacer(ch: ChangeEntity, ahora: Long = com.klsbeauty.app.Reloj.ms()): Boolean =
        ch.deshechoPor == null && ahora - ch.at <= VENTANA_DESHACER_MS && Tablas.de(ch.tabla) != null

    suspend fun posterioresDe(ch: ChangeEntity): List<ChangeEntity> = changes.laterFor(ch.tabla, ch.entityId, ch.id)

    suspend fun deshacer(ch: ChangeEntity, nota: String = "", lote: String = nuevoLote()): Long? =
        db.withTransaction {
            val tabla = Tablas.de(ch.tabla) ?: return@withTransaction null
            val ids = listOf(ch.id) + posterioresDe(ch).map { it.id }
            val nuevoId = aplicarEstado(tabla, ch.entityId, ch.antes, nota.ifBlank { "Deshacer: ${ch.titulo}" }, lote)
            if (ch.accion == Accion.DESHACER) changes.clearUndone(ch.id)
            changes.markUndone(ids, nuevoId ?: 0L)
            nuevoId
        }

    /** Deshace todo un lote (p. ej. una clienta con sus ventas y fotos). Devuelve cuántos cambios revirtió. */
    suspend fun deshacerLote(lote: String, nota: String = ""): Int =
        db.withTransaction {
            val nuevo = nuevoLote()
            var n = 0
            for (item in changes.byLote(lote).filter { it.deshechoPor == null }) {
                deshacer(item, nota, nuevo)
                n++
            }
            n
        }

    @Suppress("UNCHECKED_CAST")
    private suspend fun aplicarEstado(tabla: Tabla<*>, entityId: Long, json: String?, nota: String, lote: String): Long? {
        val t = tabla as Tabla<Any>
        val actual = t.leer(this, entityId)
        val objetivo = json?.let { t.desdeJson(it, actual) }
        if (actual == objetivo) return null
        if (objetivo == null) t.eliminar(this, actual!!) else t.escribir(this, objetivo)
        return registrar(t, entityId, Accion.DESHACER, actual, objetivo, Motivo(nota), lote)
    }

    private suspend fun cambiosDesde(ms: Long): Map<Pair<String, Long>, List<ChangeEntity>> =
        changes.since(ms + 1).filter { Tablas.de(it.tabla) != null }.groupBy { it.tabla to it.entityId }

    /** Cuántos registros por área cambiarían si se vuelve al momento [ms]. */
    suspend fun previewVolverA(ms: Long): Map<String, Int> =
        cambiosDesde(ms).keys.groupingBy { Tablas.de(it.first)!!.area }.eachCount()

    /** Devuelve cada registro modificado después de [ms] a como estaba entonces. */
    suspend fun volverA(ms: Long, etiqueta: String): Int =
        db.withTransaction {
            val lote = nuevoLote()
            var n = 0
            for ((clave, lista) in cambiosDesde(ms)) {
                val tabla = Tablas.de(clave.first) ?: continue
                val primero = lista.last() // la lista viene de más nueva a más vieja
                val nuevoId = aplicarEstado(tabla, primero.entityId, primero.antes, "Volver al $etiqueta", lote)
                changes.markUndone(lista.filter { it.deshechoPor == null }.map { it.id }, nuevoId ?: 0L)
                if (nuevoId != null) n++
            }
            n
        }
}
