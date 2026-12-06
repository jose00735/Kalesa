package com.klsbeauty.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ServiceEntity::class, ClientEntity::class, VisitEntity::class, AppointmentEntity::class,
        ProductEntity::class, FixedCostEntity::class, ExpenseEntity::class, InvestmentEntity::class,
        ChecklistItemEntity::class, MarketPriceEntity::class, LaborRefEntity::class, StaffEntity::class,
        PhotoEntity::class, ChangeEntity::class, SolicitudEntity::class, NotaGerente::class, EstrategiaEntity::class,
        PlanEntity::class, PlanItemEntity::class, MembresiaEntity::class, MembresiaPagoEntity::class,
        ChatDiaEntity::class, ChatMensajeEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class KlsDatabase : RoomDatabase() {
    abstract fun appointments(): AppointmentDao
    abstract fun changes(): ChangeDao
    abstract fun checklist(): ChecklistDao
    abstract fun clients(): ClientDao
    abstract fun expenses(): ExpenseDao
    abstract fun fixedCosts(): FixedCostDao
    abstract fun investment(): InvestmentDao
    abstract fun market(): MarketDao
    abstract fun photos(): PhotoDao
    abstract fun products(): ProductDao
    abstract fun services(): ServiceDao
    abstract fun staff(): StaffDao
    abstract fun visits(): VisitDao
    abstract fun solicitudes(): SolicitudDao
    abstract fun notas(): NotaDao
    abstract fun estrategias(): EstrategiaDao
    abstract fun planes(): PlanDao
    abstract fun membresias(): MembresiaDao
    abstract fun chat(): ChatDao

    companion object {
        const val NAME = "kls_beauty.db"

        /** v1 → v2: llega el historial de cambios. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `historial` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `tabla` TEXT NOT NULL, `entityId` INTEGER NOT NULL, `accion` TEXT NOT NULL, `titulo` TEXT NOT NULL, `detalle` TEXT NOT NULL, `antes` TEXT, `despues` TEXT, `nota` TEXT NOT NULL, `factura` TEXT, `lote` TEXT NOT NULL, `deshechoPor` INTEGER)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_historial_at` ON `historial` (`at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_historial_tabla_entityId` ON `historial` (`tabla`, `entityId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_historial_lote` ON `historial` (`lote`)")
            }
        }

        /** v2 → v3: llegan las solicitudes del gerente. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `solicitudes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `creada` INTEGER NOT NULL, `tipo` TEXT NOT NULL, `titulo` TEXT NOT NULL, `detalle` TEXT NOT NULL, `estado` TEXT NOT NULL, `vence` INTEGER, `respuesta` TEXT NOT NULL, `origen` TEXT NOT NULL, `clave` TEXT NOT NULL, `datos` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_solicitudes_estado` ON `solicitudes` (`estado`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_solicitudes_clave` ON `solicitudes` (`clave`)")
            }
        }

        /** v3 → v4: áreas y prioridad en los pedidos, y la bitácora (memoria) del gerente. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `solicitudes` ADD COLUMN `area` TEXT NOT NULL DEFAULT 'OPERACION'")
                db.execSQL("ALTER TABLE `solicitudes` ADD COLUMN `prioridad` INTEGER NOT NULL DEFAULT 2")
                db.execSQL("CREATE TABLE IF NOT EXISTS `gerente_notas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `tipo` TEXT NOT NULL, `area` TEXT NOT NULL, `texto` TEXT NOT NULL, `vigente` INTEGER NOT NULL, `solicitudId` INTEGER)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gerente_notas_at` ON `gerente_notas` (`at`)")
            }
        }

        /** v4 → v5: tablero de estrategias. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `estrategias` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `titulo` TEXT NOT NULL, `descripcion` TEXT NOT NULL, `area` TEXT NOT NULL, `columna` TEXT NOT NULL, `origen` TEXT NOT NULL, `clave` TEXT NOT NULL, `creada` INTEGER NOT NULL, `actualizada` INTEGER NOT NULL, `inicio` INTEGER, `fin` INTEGER, `medir` TEXT NOT NULL, `resultado` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estrategias_columna` ON `estrategias` (`columna`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estrategias_clave` ON `estrategias` (`clave`)")
            }
        }

        /** v5 → v6: membresías (planes, inscritas, cobros y sesiones usadas) y el chat diario con el gerente. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `visitas` ADD COLUMN `membresiaId` INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `planes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `precio` INTEGER NOT NULL, `vigenciaDias` INTEGER NOT NULL, `beneficio` TEXT NOT NULL, `activo` INTEGER NOT NULL, `creado` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `plan_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `planId` INTEGER NOT NULL, `serviceId` INTEGER NOT NULL, `cantidad` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_items_planId` ON `plan_items` (`planId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_plan_items_planId_serviceId` ON `plan_items` (`planId`, `serviceId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `membresias` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `clientId` INTEGER NOT NULL, `planId` INTEGER NOT NULL, `inicio` INTEGER NOT NULL, `periodoInicio` INTEGER NOT NULL, `vence` INTEGER NOT NULL, `estado` TEXT NOT NULL, `notas` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_membresias_clientId` ON `membresias` (`clientId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_membresias_planId` ON `membresias` (`planId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_membresias_estado` ON `membresias` (`estado`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `membresia_pagos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `membresiaId` INTEGER NOT NULL, `day` INTEGER NOT NULL, `monto` INTEGER NOT NULL, `desde` INTEGER NOT NULL, `hasta` INTEGER NOT NULL, `nota` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_membresia_pagos_membresiaId` ON `membresia_pagos` (`membresiaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_membresia_pagos_day` ON `membresia_pagos` (`day`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `chat_dias` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dia` INTEGER NOT NULL, `titulo` TEXT NOT NULL, `mensajes` INTEGER NOT NULL, `ultimo` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chat_dias_dia` ON `chat_dias` (`dia`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `chat_mensajes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `diaId` INTEGER NOT NULL, `at` INTEGER NOT NULL, `rol` TEXT NOT NULL, `texto` TEXT NOT NULL, `error` INTEGER NOT NULL, FOREIGN KEY(`diaId`) REFERENCES `chat_dias`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_mensajes_diaId` ON `chat_mensajes` (`diaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_mensajes_at` ON `chat_mensajes` (`at`)")
            }
        }

        fun build(context: Context): KlsDatabase =
            Room.databaseBuilder(context.applicationContext, KlsDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}
