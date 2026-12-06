package com.klsbeauty.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "servicios")
data class ServiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val code: String,
    val category: String,
    val name: String,
    val price: Long,
    val rangeMin: Long = 0L,
    val rangeMax: Long = 0L,
    val durationMin: Int = 60,
    val supplyCost: Long = 0L,
    val rebuyDays: Int = 21,
    val notes: String = "",
    val active: Boolean = true
)

@Entity(tableName = "clientes")
data class ClientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val phone: String = "",
    val firstVisitDay: Long? = null,
    val source: String = "",
    val favoriteLine: String = "Uñas",
    val nailShape: String = "",
    val nailLength: String = "",
    val colors: String = "",
    val style: String = "",
    val birthday: String = "",
    val drink: String = "",
    val attentionPref: String = "",
    val careNotes: String = "",
    val dataConsent: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "visitas", indices = [Index(value = ["clientId"]), Index(value = ["day"])])
data class VisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clientId: Long? = null,
    val serviceId: Long,
    val day: Long,
    val price: Long,
    val tip: Long = 0L,
    val rating: Int = 5,
    val staffId: Long? = null,
    val notes: String = ""
)

@Entity(tableName = "citas", indices = [Index(value = ["startMillis"])])
data class AppointmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clientId: Long? = null,
    val clientName: String = "",
    val serviceId: Long? = null,
    val startMillis: Long,
    val durationMin: Int = 60,
    val status: String = Estado.PENDIENTE,
    val notes: String = ""
) {
    object Estado {
        const val PENDIENTE = "Pendiente"
        const val CONFIRMADA = "Confirmada"
        const val COMPLETADA = "Completada"
        const val CANCELADA = "Cancelada"
        const val NO_ASISTIO = "No asistió"
        val todos: List<String> = listOf(PENDIENTE, CONFIRMADA, COMPLETADA, CANCELADA, NO_ASISTIO)
    }
}

@Entity(tableName = "inventario")
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val code: String,
    val name: String,
    val category: String,
    val presentation: String = "",
    val unit: String = "unidad",
    val stock: Double = 0.0,
    val minStock: Double = 1.0,
    val unitCost: Long = 0L,
    val yieldServices: Int = 0,
    val supplier: String = "",
    val purchaseDay: Long? = null,
    val expiryDay: Long? = null,
    val notes: String = ""
)

@Entity(tableName = "gastos_fijos")
data class FixedCostEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val concept: String,
    val monthly: Long,
    val type: String = "Operación",
    val notes: String = ""
)

@Entity(tableName = "gastos", indices = [Index(value = ["day"])])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val day: Long,
    val concept: String,
    val category: String = "Otros",
    val amount: Long
)

@Entity(tableName = "inversion")
data class InvestmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val phase: String = "A",
    val category: String,
    val item: String,
    val quantity: Int = 1,
    val unitCost: Long = 0L,
    val alreadyHave: Boolean = false,
    val priority: String = "Imprescindible",
    val notes: String = "",
    val purchased: Boolean = false
)

@Entity(tableName = "checklist", indices = [Index(value = ["stage"])])
data class ChecklistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val stage: Int,
    val text: String,
    val done: Boolean = false,
    val sortOrder: Int = 0
)

@Entity(tableName = "precios_mercado")
data class MarketPriceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val date: String,
    val city: String,
    val source: String,
    val serviceId: Long? = null,
    val observed: String,
    val price: Long
)

@Entity(tableName = "mano_de_obra")
data class LaborRefEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val year: String,
    val city: String,
    val role: String,
    val mode: String,
    val payMin: Long,
    val payMax: Long,
    val source: String
)

@Entity(tableName = "equipo")
data class StaffEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val phone: String = "",
    val model: String = "Comisión",
    val commissionPct: Int = 45,
    val baseSalary: Long = 0L,
    val chairRentWeekly: Long = 0L,
    val active: Boolean = true,
    val startDay: Long? = null,
    val notes: String = ""
)

@Entity(tableName = "fotos", indices = [Index(value = ["clientId"])])
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clientId: Long,
    val path: String,
    val caption: String = "",
    val takenAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "historial", indices = [Index(value = ["at"]), Index(value = ["tabla", "entityId"]), Index(value = ["lote"])])
data class ChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long = System.currentTimeMillis(),
    val tabla: String,
    val entityId: Long,
    val accion: String,
    val titulo: String,
    val detalle: String = "",
    val antes: String? = null,
    val despues: String? = null,
    val nota: String = "",
    val factura: String? = null,
    val lote: String,
    val deshechoPor: Long? = null
)

/** Pedido del gerente (reglas o IA) a la administradora: comprar, reportar, escribir a alguien… */
@Entity(tableName = "solicitudes", indices = [Index(value = ["estado"]), Index(value = ["clave"])])
data class SolicitudEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val creada: Long = System.currentTimeMillis(),
    val tipo: String,
    val titulo: String,
    val detalle: String = "",
    val estado: String = PENDIENTE,
    val vence: Long? = null,
    val respuesta: String = "",
    val origen: String = "REGLA",
    val clave: String = "",
    val datos: String = "",
    @androidx.room.ColumnInfo(defaultValue = "OPERACION") val area: String = "OPERACION",
    @androidx.room.ColumnInfo(defaultValue = "2") val prioridad: Int = 2
) {
    companion object {
        const val PENDIENTE = "PENDIENTE"
        const val HECHA = "HECHA"
        const val DESCARTADA = "DESCARTADA"
        const val COMPRA = "COMPRA"
        const val REPORTE = "REPORTE"
        const val TAREA = "TAREA"
        const val CONTACTO = "CONTACTO"
        const val PREGUNTA = "PREGUNTA"
        const val PROMO = "PROMO"
    }
}

/** Bitácora del gerente: lo que decidió, preguntó, aprendió y planeó. Es su memoria entre conversaciones. */
@Entity(tableName = "gerente_notas", indices = [Index(value = ["at"])])
data class NotaGerente(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long = System.currentTimeMillis(),
    val tipo: String,
    val area: String = "GENERAL",
    val texto: String,
    val vigente: Boolean = true,
    val solicitudId: Long? = null
)


/** Tablero de estrategias del negocio: de la idea a hecha, con cómo medirla y su resultado. */
@Entity(tableName = "estrategias", indices = [Index(value = ["columna"]), Index(value = ["clave"])])
data class EstrategiaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val titulo: String,
    val descripcion: String = "",
    val area: String = "MARKETING",
    val columna: String = IDEA,
    val origen: String = "DUEÑA",
    val clave: String = "",
    val creada: Long = System.currentTimeMillis(),
    val actualizada: Long = System.currentTimeMillis(),
    val inicio: Long? = null,
    val fin: Long? = null,
    val medir: String = "",
    val resultado: String = ""
) {
    companion object {
        const val IDEA = "IDEA"
        const val EN_CURSO = "EN_CURSO"
        const val HECHA = "HECHA"
        const val DESCARTADA = "DESCARTADA"
        val COLUMNAS = listOf(IDEA, EN_CURSO, HECHA)
        fun nombre(c: String) = when (c) { IDEA -> "Ideas"; EN_CURSO -> "En curso"; HECHA -> "Hechas"; else -> "Descartadas" }
    }
}
