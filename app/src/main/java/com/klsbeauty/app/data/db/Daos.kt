package com.klsbeauty.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ServiceDao {
    @Query("SELECT * FROM servicios WHERE id = :id")
    suspend fun get(id: Long): ServiceEntity?

    @Query("SELECT * FROM servicios ORDER BY category, name")
    fun all(): Flow<List<ServiceEntity>>

    @Query("SELECT * FROM servicios ORDER BY category, name")
    suspend fun list(): List<ServiceEntity>

    @Query("SELECT COUNT(*) FROM servicios")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(e: ServiceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<ServiceEntity>)

    @Delete
    suspend fun delete(e: ServiceEntity)
}

@Dao
interface ClientDao {
    @Query("SELECT * FROM clientes WHERE id = :id")
    suspend fun get(id: Long): ClientEntity?

    @Query("SELECT * FROM clientes ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<ClientEntity>>

    @Query("SELECT * FROM clientes ORDER BY name COLLATE NOCASE")
    suspend fun list(): List<ClientEntity>

    @Query("SELECT * FROM clientes WHERE id = :id")
    fun byId(id: Long): Flow<ClientEntity?>

    @Upsert
    suspend fun upsert(e: ClientEntity): Long

    @Delete
    suspend fun delete(e: ClientEntity)
}

@Dao
interface VisitDao {
    @Query("SELECT * FROM visitas WHERE id = :id")
    suspend fun get(id: Long): VisitEntity?

    @Query("SELECT * FROM visitas ORDER BY day DESC, id DESC")
    fun all(): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visitas")
    suspend fun list(): List<VisitEntity>

    @Query("SELECT * FROM visitas WHERE clientId = :clientId ORDER BY day DESC")
    fun byClient(clientId: Long): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visitas WHERE clientId = :clientId")
    suspend fun listByClient(clientId: Long): List<VisitEntity>

    @Upsert
    suspend fun upsert(e: VisitEntity): Long

    @Delete
    suspend fun delete(e: VisitEntity)

    @Query("DELETE FROM visitas WHERE clientId = :clientId")
    suspend fun deleteByClient(clientId: Long)
}

@Dao
interface AppointmentDao {
    @Query("SELECT * FROM citas WHERE id = :id")
    suspend fun get(id: Long): AppointmentEntity?

    @Query("SELECT * FROM citas ORDER BY startMillis")
    fun all(): Flow<List<AppointmentEntity>>

    @Query("SELECT * FROM citas WHERE startMillis BETWEEN :from AND :to ORDER BY startMillis")
    suspend fun between(from: Long, to: Long): List<AppointmentEntity>

    @Upsert
    suspend fun upsert(e: AppointmentEntity): Long

    @Delete
    suspend fun delete(e: AppointmentEntity)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM inventario WHERE id = :id")
    suspend fun get(id: Long): ProductEntity?

    @Query("SELECT * FROM inventario ORDER BY category, name")
    fun all(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM inventario")
    suspend fun list(): List<ProductEntity>

    @Upsert
    suspend fun upsert(e: ProductEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<ProductEntity>)

    @Delete
    suspend fun delete(e: ProductEntity)
}

@Dao
interface FixedCostDao {
    @Query("SELECT * FROM gastos_fijos WHERE id = :id")
    suspend fun get(id: Long): FixedCostEntity?

    @Query("SELECT * FROM gastos_fijos ORDER BY type, concept")
    fun all(): Flow<List<FixedCostEntity>>

    @Query("SELECT * FROM gastos_fijos")
    suspend fun list(): List<FixedCostEntity>

    @Upsert
    suspend fun upsert(e: FixedCostEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<FixedCostEntity>)

    @Delete
    suspend fun delete(e: FixedCostEntity)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM gastos WHERE id = :id")
    suspend fun get(id: Long): ExpenseEntity?

    @Query("SELECT * FROM gastos ORDER BY day DESC")
    fun all(): Flow<List<ExpenseEntity>>

    @Upsert
    suspend fun upsert(e: ExpenseEntity): Long

    @Delete
    suspend fun delete(e: ExpenseEntity)
}

@Dao
interface InvestmentDao {
    @Query("SELECT * FROM inversion WHERE id = :id")
    suspend fun get(id: Long): InvestmentEntity?

    @Query("SELECT * FROM inversion ORDER BY phase, category, id")
    fun all(): Flow<List<InvestmentEntity>>

    @Query("SELECT * FROM inversion ORDER BY phase, category, id")
    suspend fun list(): List<InvestmentEntity>

    @Upsert
    suspend fun upsert(e: InvestmentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<InvestmentEntity>)

    @Delete
    suspend fun delete(e: InvestmentEntity)
}

@Dao
interface ChecklistDao {
    @Query("SELECT * FROM checklist WHERE id = :id")
    suspend fun get(id: Long): ChecklistItemEntity?

    @Query("SELECT * FROM checklist ORDER BY stage, sortOrder, id")
    fun all(): Flow<List<ChecklistItemEntity>>

    @Upsert
    suspend fun upsert(e: ChecklistItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(e: List<ChecklistItemEntity>)

    @Delete
    suspend fun delete(e: ChecklistItemEntity)
}

@Dao
interface MarketDao {
    @Query("SELECT * FROM precios_mercado WHERE id = :id")
    suspend fun getPrice(id: Long): MarketPriceEntity?

    @Query("SELECT * FROM mano_de_obra WHERE id = :id")
    suspend fun getLabor(id: Long): LaborRefEntity?

    @Query("SELECT * FROM precios_mercado ORDER BY date DESC, id DESC")
    fun prices(): Flow<List<MarketPriceEntity>>

    @Query("SELECT * FROM mano_de_obra ORDER BY year DESC, id DESC")
    fun labor(): Flow<List<LaborRefEntity>>

    @Upsert
    suspend fun upsertPrice(e: MarketPriceEntity): Long

    @Upsert
    suspend fun upsertLabor(e: LaborRefEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrices(e: List<MarketPriceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLabor(e: List<LaborRefEntity>)

    @Delete
    suspend fun deletePrice(e: MarketPriceEntity)

    @Delete
    suspend fun deleteLabor(e: LaborRefEntity)
}

@Dao
interface StaffDao {
    @Query("SELECT * FROM equipo WHERE id = :id")
    suspend fun get(id: Long): StaffEntity?

    @Query("SELECT * FROM equipo ORDER BY active DESC, name")
    fun all(): Flow<List<StaffEntity>>

    @Query("SELECT * FROM equipo ORDER BY active DESC, name")
    suspend fun list(): List<StaffEntity>

    @Upsert
    suspend fun upsert(e: StaffEntity): Long

    @Delete
    suspend fun delete(e: StaffEntity)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM fotos WHERE id = :id")
    suspend fun get(id: Long): PhotoEntity?

    @Query("SELECT * FROM fotos WHERE clientId = :clientId ORDER BY takenAt DESC")
    fun byClient(clientId: Long): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM fotos WHERE clientId = :clientId")
    suspend fun listByClient(clientId: Long): List<PhotoEntity>

    @Insert
    suspend fun insert(e: PhotoEntity): Long

    @Upsert
    suspend fun upsert(e: PhotoEntity): Long

    @Delete
    suspend fun delete(e: PhotoEntity)
}

@Dao
interface ChangeDao {
    @Query("SELECT * FROM historial ORDER BY at DESC, id DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<ChangeEntity>>

    @Query("SELECT * FROM historial WHERE at >= :from ORDER BY at DESC, id DESC")
    suspend fun since(from: Long): List<ChangeEntity>

    @Query("SELECT * FROM historial WHERE lote = :lote ORDER BY id DESC")
    suspend fun byLote(lote: String): List<ChangeEntity>

    @Query("SELECT * FROM historial WHERE tabla = :tabla AND entityId = :id ORDER BY id DESC LIMIT 1")
    suspend fun latestFor(tabla: String, id: Long): ChangeEntity?

    @Query("SELECT * FROM historial WHERE tabla = :tabla AND entityId = :id AND id > :after AND deshechoPor IS NULL")
    suspend fun laterFor(tabla: String, id: Long, after: Long): List<ChangeEntity>

    @Query("SELECT * FROM historial WHERE id = :id")
    suspend fun get(id: Long): ChangeEntity?

    @Query("SELECT COUNT(*) FROM historial")
    suspend fun count(): Int

    @Insert
    suspend fun insert(e: ChangeEntity): Long

    @Delete
    suspend fun delete(e: ChangeEntity)

    @Update
    suspend fun update(e: ChangeEntity)

    @Query("UPDATE historial SET deshechoPor = NULL WHERE deshechoPor = :by")
    suspend fun clearUndone(by: Long)

    @Query("UPDATE historial SET deshechoPor = :by WHERE id IN (:ids)")
    suspend fun markUndone(ids: List<Long>, by: Long)
}

@Dao
interface SolicitudDao {
    @Query("SELECT * FROM solicitudes ORDER BY (estado = 'PENDIENTE') DESC, creada DESC LIMIT 200")
    fun all(): Flow<List<SolicitudEntity>>

    @Query("SELECT COUNT(*) FROM solicitudes WHERE estado = 'PENDIENTE'")
    fun pendientes(): Flow<Int>

    @Query("SELECT * FROM solicitudes WHERE estado = 'PENDIENTE' ORDER BY prioridad ASC, creada DESC")
    fun pendientesLista(): Flow<List<SolicitudEntity>>

    @Query("SELECT * FROM solicitudes WHERE estado = 'PENDIENTE'")
    suspend fun listPendientes(): List<SolicitudEntity>

    @Query("SELECT COUNT(*) FROM solicitudes WHERE clave = :clave")
    suspend fun existe(clave: String): Int

    @Upsert
    suspend fun upsert(e: SolicitudEntity): Long

    @Query("SELECT COUNT(*) FROM solicitudes WHERE creada >= :desde")
    suspend fun creadasDesde(desde: Long): Int

    @Query("SELECT * FROM solicitudes WHERE id = :id")
    suspend fun get(id: Long): SolicitudEntity?

    @Query("SELECT * FROM solicitudes WHERE creada >= :desde ORDER BY creada DESC")
    suspend fun desde(desde: Long): List<SolicitudEntity>
}

@Dao
interface NotaDao {
    @Query("SELECT * FROM gerente_notas WHERE vigente = 1 AND tipo != 'ACLARAR' ORDER BY at DESC LIMIT :n")
    suspend fun recientes(n: Int): List<NotaGerente>

    /** Temas por aclarar (y otras notas por tipo) que siguen abiertos. */
    @Query("SELECT * FROM gerente_notas WHERE tipo = :tipo AND vigente = 1 ORDER BY at ASC")
    fun abiertas(tipo: String): Flow<List<NotaGerente>>

    @Query("SELECT * FROM gerente_notas WHERE tipo = :tipo ORDER BY at ASC")
    suspend fun listDeTipo(tipo: String): List<NotaGerente>

    @Query("SELECT * FROM gerente_notas WHERE id = :id")
    suspend fun get(id: Long): NotaGerente?

    @Query("SELECT * FROM gerente_notas WHERE tipo != 'ACLARAR' ORDER BY at DESC LIMIT 1")
    fun ultima(): Flow<NotaGerente?>

    @Query("SELECT * FROM gerente_notas ORDER BY at DESC LIMIT 300")
    fun all(): Flow<List<NotaGerente>>

    @Upsert
    suspend fun upsert(e: NotaGerente): Long
}

@Dao
interface EstrategiaDao {
    @Query("SELECT * FROM estrategias WHERE columna != 'DESCARTADA' ORDER BY actualizada DESC")
    fun activas(): Flow<List<EstrategiaEntity>>

    @Query("SELECT * FROM estrategias WHERE columna != 'DESCARTADA' ORDER BY actualizada DESC")
    suspend fun listActivas(): List<EstrategiaEntity>

    @Query("SELECT * FROM estrategias WHERE id = :id")
    suspend fun get(id: Long): EstrategiaEntity?

    @Query("SELECT COUNT(*) FROM estrategias WHERE clave = :clave")
    suspend fun existe(clave: String): Int

    @Upsert
    suspend fun upsert(e: EstrategiaEntity): Long
}


@Dao
interface PlanDao {
    @Query("SELECT * FROM planes ORDER BY activo DESC, precio")
    fun all(): Flow<List<PlanEntity>>
    @Query("SELECT * FROM planes ORDER BY activo DESC, precio")
    suspend fun list(): List<PlanEntity>
    @Query("SELECT * FROM planes WHERE id = :id")
    suspend fun get(id: Long): PlanEntity?
    @Upsert
    suspend fun upsert(e: PlanEntity): Long
    @Delete
    suspend fun delete(e: PlanEntity)

    @Query("SELECT * FROM plan_items")
    fun items(): Flow<List<PlanItemEntity>>
    @Query("SELECT * FROM plan_items")
    suspend fun listItems(): List<PlanItemEntity>
    @Query("SELECT * FROM plan_items WHERE planId = :planId")
    suspend fun itemsDe(planId: Long): List<PlanItemEntity>
    @Query("SELECT * FROM plan_items WHERE id = :id")
    suspend fun item(id: Long): PlanItemEntity?
    @Upsert
    suspend fun upsertItem(e: PlanItemEntity): Long
    @Delete
    suspend fun deleteItem(e: PlanItemEntity)
}

@Dao
interface MembresiaDao {
    @Query("SELECT * FROM membresias ORDER BY (estado = 'ACTIVA') DESC, vence")
    fun all(): Flow<List<MembresiaEntity>>
    @Query("SELECT * FROM membresias ORDER BY (estado = 'ACTIVA') DESC, vence")
    suspend fun list(): List<MembresiaEntity>
    @Query("SELECT * FROM membresias WHERE id = :id")
    suspend fun get(id: Long): MembresiaEntity?
    @Query("SELECT * FROM membresias WHERE clientId = :clientId AND estado = 'ACTIVA'")
    suspend fun activasDe(clientId: Long): List<MembresiaEntity>
    @Upsert
    suspend fun upsert(e: MembresiaEntity): Long
    @Delete
    suspend fun delete(e: MembresiaEntity)

    @Query("SELECT * FROM membresia_pagos ORDER BY day DESC")
    fun pagos(): Flow<List<MembresiaPagoEntity>>
    @Query("SELECT * FROM membresia_pagos ORDER BY day DESC")
    suspend fun listPagos(): List<MembresiaPagoEntity>
    @Query("SELECT * FROM membresia_pagos WHERE id = :id")
    suspend fun pago(id: Long): MembresiaPagoEntity?
    @Upsert
    suspend fun upsertPago(e: MembresiaPagoEntity): Long
    @Delete
    suspend fun deletePago(e: MembresiaPagoEntity)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_dias WHERE dia = :dia")
    suspend fun dia(dia: Long): ChatDiaEntity?
    @Query("SELECT * FROM chat_dias WHERE dia < :hoy AND mensajes > 0 ORDER BY dia DESC")
    fun anteriores(hoy: Long): Flow<List<ChatDiaEntity>>
    @Upsert
    suspend fun upsertDia(e: ChatDiaEntity): Long

    @Query("SELECT m.* FROM chat_mensajes m JOIN chat_dias d ON d.id = m.diaId WHERE d.dia = :dia ORDER BY m.at, m.id")
    fun mensajesDe(dia: Long): Flow<List<ChatMensajeEntity>>
    @Query("SELECT m.* FROM chat_mensajes m JOIN chat_dias d ON d.id = m.diaId WHERE d.dia = :dia ORDER BY m.at, m.id")
    suspend fun listMensajesDe(dia: Long): List<ChatMensajeEntity>
    @Insert
    suspend fun insert(e: ChatMensajeEntity): Long
}
