package com.klsbeauty.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.klsDataStore: DataStore<Preferences> by preferencesDataStore(name = "kls_settings")

/** Widgets que se pueden mostrar en el tablero. [byDefault] = vienen activados la primera vez. */
enum class WidgetType(val title: String, val byDefault: Boolean = true) {
    PENDIENTES("Pendientes de hoy, la semana y el mes"),
    PROXIMAS_CITAS("Próximas citas"),
    VENTAS_META("Ventas del mes vs. meta"),
    UTILIDAD("Utilidad estimada del mes"),
    CITAS_HOY("Citas de hoy (lista simple)", false),
    PUNTO_EQUILIBRIO("Punto de equilibrio"),
    RETENCION("Retención GRR / NRR"),
    CLIENTAS("Estado de la clientela"),
    INVENTARIO("Alertas de inventario"),
    CUMPLEANOS("Cumpleaños próximos"),
    TICKET_OCUPACION("Ticket y ocupación"),
    VENTAS_6M("Ventas últimos 6 meses"),
    RUTA("Avance de la ruta (etapas)"),
    BACKUP("Último backup")
}

/** Ajustes del negocio, usuario administradora y preferencias guardados en DataStore. */
class SettingsStore(private val context: Context) {

    private object K {
        val name = stringPreferencesKey("business_name")
        val city = stringPreferencesKey("city")
        val capital = longPreferencesKey("capital")
        val goal = longPreferencesKey("profit_goal")
        val varPct = intPreferencesKey("var_pct")
        val smmlv = longPreferencesKey("smmlv")
        val aux = longPreferencesKey("aux")
        val commission = intPreferencesKey("commission")
        val days = intPreferencesKey("days")
        val hours = intPreferencesKey("hours")
        val people = intPreferencesKey("people")
        val freq = intPreferencesKey("freq")
        val lost = intPreferencesKey("lost")
        val retMonths = intPreferencesKey("ret_months")
        val expiry = intPreferencesKey("expiry")
        val adminUser = stringPreferencesKey("admin_user")
        val adminSalt = stringPreferencesKey("admin_salt")
        val adminHash = stringPreferencesKey("admin_hash")
        val seeded = booleanPreferencesKey("seeded")
        val widgets = stringPreferencesKey("widgets")
        val widgetsKnown = stringPreferencesKey("widgets_known")
        val rutinas = stringPreferencesKey("rutinas")
        val lastBackup = longPreferencesKey("last_backup")
        val lastBackupFile = stringPreferencesKey("last_backup_file")
        val biometric = booleanPreferencesKey("biometric_enabled")
        val arranque = booleanPreferencesKey("arranque_hecho")
        val recorrido = booleanPreferencesKey("recorrido_pendiente")
        val demo = booleanPreferencesKey("demo_activa")
        val demoBackup = stringPreferencesKey("demo_backup")
        val etapa = stringPreferencesKey("etapa_negocio")
        val avisoVisto = longPreferencesKey("aviso_gerente_visto")
    }

    private val store get() = context.klsDataStore

    val settings: Flow<BusinessSettings> = store.data.map { p ->
        val d = BusinessSettings()
        BusinessSettings(
            businessName = p[K.name]?.takeUnless { it == "KLS Beauty" } ?: d.businessName,
            city = p[K.city] ?: d.city,
            capital = p[K.capital] ?: d.capital,
            profitGoal = p[K.goal] ?: d.profitGoal,
            variableCostPct = p[K.varPct] ?: d.variableCostPct,
            smmlv = p[K.smmlv] ?: d.smmlv,
            transportAid = p[K.aux] ?: d.transportAid,
            commissionPct = p[K.commission] ?: d.commissionPct,
            workDaysMonth = p[K.days] ?: d.workDaysMonth,
            productiveHoursDay = p[K.hours] ?: d.productiveHoursDay,
            people = p[K.people] ?: d.people,
            defaultFrequencyDays = p[K.freq] ?: d.defaultFrequencyDays,
            lostAfterDays = p[K.lost] ?: d.lostAfterDays,
            retentionMonths = p[K.retMonths] ?: d.retentionMonths,
            expiryAlertDays = p[K.expiry] ?: d.expiryAlertDays
        )
    }

    suspend fun save(s: BusinessSettings) {
        store.edit {
            it[K.name] = s.businessName
            it[K.city] = s.city
            it[K.capital] = s.capital
            it[K.goal] = s.profitGoal
            it[K.varPct] = s.variableCostPct
            it[K.smmlv] = s.smmlv
            it[K.aux] = s.transportAid
            it[K.commission] = s.commissionPct
            it[K.days] = s.workDaysMonth
            it[K.hours] = s.productiveHoursDay
            it[K.people] = s.people
            it[K.freq] = s.defaultFrequencyDays
            it[K.lost] = s.lostAfterDays
            it[K.retMonths] = s.retentionMonths
            it[K.expiry] = s.expiryAlertDays
        }
    }

    suspend fun current(): BusinessSettings = settings.first()

    /** Usuario administradora: nombre, sal y hash de la contraseña. */
    data class Admin(val user: String, val salt: String, val hash: String)

    val admin: Flow<Admin?> = store.data.map { p ->
        val u = p[K.adminUser]
        val s = p[K.adminSalt]
        val h = p[K.adminHash]
        if (u == null || s == null || h == null) null else Admin(u, s, h)
    }

    suspend fun saveAdmin(a: Admin) {
        store.edit {
            it[K.adminUser] = a.user
            it[K.adminSalt] = a.salt
            it[K.adminHash] = a.hash
        }
    }

    suspend fun isSeeded(): Boolean = store.data.map { it[K.seeded] ?: false }.first()

    /** Vuelve a cargar las plantillas del manual la próxima vez (al salir de la demostración). */
    suspend fun resetSeeded() { store.edit { it[K.seeded] = false } }

    // ---------- Primer inicio, recorrido y demostración ----------

    /** null = todavía no se decide (instalación nueva sin datos → se muestra el arranque). */
    val arranqueHecho: Flow<Boolean?> = store.data.map { it[K.arranque] }
    suspend fun setArranque(hecho: Boolean) { store.edit { it[K.arranque] = hecho } }

    /** El recorrido con el gerente se muestra en el panel mientras esté pendiente. */
    val recorridoPendiente: Flow<Boolean> = store.data.map { it[K.recorrido] ?: false }
    suspend fun setRecorrido(pendiente: Boolean) { store.edit { it[K.recorrido] = pendiente } }

    val demo: Flow<Boolean> = store.data.map { it[K.demo] ?: false }
    val demoBackup: Flow<String> = store.data.map { it[K.demoBackup] ?: "" }
    suspend fun setDemo(on: Boolean, backup: String? = null) {
        store.edit { it[K.demo] = on; if (backup != null) it[K.demoBackup] = backup }
    }

    /** En qué punto está el negocio, contado por la dueña en el arranque (abierto, por abrir…). */
    val etapa: Flow<String> = store.data.map { it[K.etapa] ?: "" }
    suspend fun setEtapa(e: String) { store.edit { it[K.etapa] = e } }

    /** Hasta cuándo vio la dueña el aviso del gerente en el panel. */
    val avisoVisto: Flow<Long> = store.data.map { it[K.avisoVisto] ?: 0L }
    suspend fun setAvisoVisto(ms: Long) { store.edit { it[K.avisoVisto] = ms } }

    suspend fun markSeeded() {
        store.edit { it[K.seeded] = true }
    }

    /** Widgets activos del tablero; los nuevos que vienen por defecto se agregan al inicio. */
    val widgets: Flow<List<WidgetType>> = store.data.map { p ->
        val guardado = p[K.widgets]
        if (guardado.isNullOrBlank()) {
            WidgetType.entries.filter { it.byDefault }
        } else {
            val activos = guardado.split(",").mapNotNull { n -> WidgetType.entries.firstOrNull { it.name == n } }
            val conocidos = (p[K.widgetsKnown] ?: guardado).split(",").toSet()
            val nuevos = WidgetType.entries.filter { it.byDefault && it.name !in conocidos }
            nuevos + activos
        }
    }

    suspend fun saveWidgets(list: List<WidgetType>) {
        store.edit {
            it[K.widgets] = if (list.isEmpty()) "NONE" else list.joinToString(",") { w -> w.name }
            it[K.widgetsKnown] = WidgetType.entries.joinToString(",") { w -> w.name }
        }
    }

    private fun parseRutinas(s: String): Map<String, String> =
        s.split(";").mapNotNull { par ->
            val x = par.split("=")
            if (x.size == 2) x[0] to x[1] else null
        }.toMap()

    /** Rutinas marcadas como hechas: id → período (por ejemplo la fecha o la semana). */
    val routineDone: Flow<Map<String, String>> = store.data.map { parseRutinas(it[K.rutinas] ?: "") }

    suspend fun setRoutine(id: String, period: String?) {
        store.edit {
            val m = parseRutinas(it[K.rutinas] ?: "").toMutableMap()
            if (period == null) m.remove(id) else m[id] = period
            it[K.rutinas] = m.entries.joinToString(";") { e -> "${e.key}=${e.value}" }
        }
    }

    /** Fecha (ms) y nombre del último backup. */
    val lastBackup: Flow<Pair<Long, String>> =
        store.data.map { (it[K.lastBackup] ?: 0L) to (it[K.lastBackupFile] ?: "") }

    suspend fun setLastBackup(millis: Long, file: String) {
        store.edit {
            it[K.lastBackup] = millis
            it[K.lastBackupFile] = file
        }
    }

    val biometricEnabled: Flow<Boolean> = store.data.map { it[K.biometric] ?: false }

    suspend fun setBiometric(on: Boolean) {
        store.edit { it[K.biometric] = on }
    }
}
