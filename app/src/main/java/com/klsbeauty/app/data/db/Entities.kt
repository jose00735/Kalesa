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
    val createdAt: Long = com.klsbeauty.app.Reloj.ms()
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
    val notes: String = "",
    /** Si el servicio se tomó de una membresía: su id. El precio es la parte del plan que vale esa sesión. */
    val membresiaId: Long? = null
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
    val takenAt: Long = com.klsbeauty.app.Reloj.ms()
)

@Entity(tableName = "historial", indices = [Index(value = ["at"]), Index(value = ["tabla", "entityId"]), Index(value = ["lote"])])
data class ChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long = com.klsbeauty.app.Reloj.ms(),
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
    val creada: Long = com.klsbeauty.app.Reloj.ms(),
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
        /** Plan de membresía propuesto por el gerente: la dueña lo revisa en el formulario y lo guarda. */
        const val PLAN = "PLAN"
        /** Salir de la demostración: se confirma y se borran los datos inventados. */
        const val REAL = "REAL"
    }
}

/** Bitácora del gerente: lo que decidió, preguntó, aprendió y planeó. Es su memoria entre conversaciones. */
@Entity(tableName = "gerente_notas", indices = [Index(value = ["at"])])
data class NotaGerente(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long = com.klsbeauty.app.Reloj.ms(),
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
    val creada: Long = com.klsbeauty.app.Reloj.ms(),
    val actualizada: Long = com.klsbeauty.app.Reloj.ms(),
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


/** Plan de membresía que vende el salón: precio por periodo y servicios incluidos (en [PlanItemEntity]). */
@Entity(tableName = "planes")
data class PlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val nombre: String,
    val precio: Long,
    val vigenciaDias: Int = 30,
    val beneficio: String = "",
    val activo: Boolean = true,
    val creado: Long = com.klsbeauty.app.Reloj.ms()
)

/** Cuántas veces por periodo incluye un plan cada servicio. */
@Entity(tableName = "plan_items", indices = [Index(value = ["planId"]), Index(value = ["planId", "serviceId"], unique = true)])
data class PlanItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val planId: Long,
    val serviceId: Long,
    val cantidad: Int = 1
)

/** Una clienta inscrita a un plan. El periodo vigente va de [periodoInicio] a [vence] (días epoch). */
@Entity(tableName = "membresias", indices = [Index(value = ["clientId"]), Index(value = ["planId"]), Index(value = ["estado"])])
data class MembresiaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val clientId: Long,
    val planId: Long,
    val inicio: Long,
    val periodoInicio: Long,
    val vence: Long,
    val estado: String = ACTIVA,
    val notas: String = ""
) {
    companion object {
        const val ACTIVA = "ACTIVA"
        const val CANCELADA = "CANCELADA"
    }
}

/** Cada cobro de una membresía (inscripción o renovación) con el periodo que paga. */
@Entity(tableName = "membresia_pagos", indices = [Index(value = ["membresiaId"]), Index(value = ["day"])])
data class MembresiaPagoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val membresiaId: Long,
    val day: Long,
    val monto: Long,
    val desde: Long,
    val hasta: Long,
    val nota: String = ""
)

/** Un día de conversación con el gerente. La pantalla muestra solo el de hoy; los demás quedan como historial. */
@Entity(tableName = "chat_dias", indices = [Index(value = ["dia"], unique = true)])
data class ChatDiaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dia: Long,
    val titulo: String = "",
    val mensajes: Int = 0,
    val ultimo: Long = com.klsbeauty.app.Reloj.ms()
)

/** Un mensaje del chat con el gerente (solo lo que se ve: lo de la dueña y lo del gerente). */
@Entity(tableName = "chat_mensajes", indices = [Index(value = ["diaId"]), Index(value = ["at"])],
    foreignKeys = [androidx.room.ForeignKey(entity = ChatDiaEntity::class, parentColumns = ["id"], childColumns = ["diaId"], onDelete = androidx.room.ForeignKey.CASCADE)])
data class ChatMensajeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val diaId: Long,
    val at: Long = com.klsbeauty.app.Reloj.ms(),
    val rol: String,
    val texto: String,
    val error: Boolean = false
) {
    companion object { const val DUENA = "user"; const val GERENTE = "assistant" }
}
