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
        PhotoEntity::class, ChangeEntity::class, SolicitudEntity::class
    ],
    version = 3,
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

        fun build(context: Context): KlsDatabase =
            Room.databaseBuilder(context.applicationContext, KlsDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
