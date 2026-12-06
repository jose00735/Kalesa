package com.klsbeauty.app

import android.content.Context
import com.klsbeauty.app.auth.AuthManager
import com.klsbeauty.app.backup.BackupManager
import com.klsbeauty.app.data.Repository
import com.klsbeauty.app.data.SettingsStore
import com.klsbeauty.app.data.db.KlsDatabase

/** Reúne las piezas compartidas de la app (base de datos, ajustes, acceso y respaldos). */
class AppContainer(context: Context) {
    private val app: Context = context.applicationContext
    val settings = SettingsStore(app)
    val db: KlsDatabase = KlsDatabase.build(app)
    val repo = Repository(db, settings)
    val auth = AuthManager(settings)
    val backup = BackupManager(app, this)
    val ia = com.klsbeauty.app.ai.IaStore(app)
    /** Qué secciones usa la dueña y cuáles lleva tiempo sin abrir. */
    val uso = com.klsbeauty.app.data.Adopcion(app)
}
