package com.klsbeauty.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.auth.Biometric
import com.klsbeauty.app.data.BusinessSettings
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(c: AppContainer, nav: NavHostController? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val s = b.s
    val bio by c.settings.biometricEnabled.collectAsState(initial = false)
    val ultimo by c.settings.lastBackup.collectAsState(initial = 0L to "")
    val cambios by rememberFlow(emptyList<com.klsbeauty.app.data.db.ChangeEntity>()) { c.repo.changes.recent(500) }
    var backups by remember { mutableStateOf(c.backup.list()) }
    var editar by remember { mutableStateOf(false) }
    var clave by remember { mutableStateOf(false) }
    var restaurar by remember { mutableStateOf<File?>(null) }
    val guardar = rememberGuardar(c, Tablas.ajustes)
    val ahora = com.klsbeauty.app.Reloj.ms()
    val fmt = remember { SimpleDateFormat("yyyyMMdd_HHmm", Locale.US) }

    val exportar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { toast(ctx, if (c.backup.exportTo(uri)) "Backup exportado ✓" else "No se pudo exportar"); backups = c.backup.list() }
    }
    val importar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { c.backup.importFrom(uri)?.let { toast(ctx, it) } ?: c.backup.restartApp() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeader("Tu negocio", "Ajustes y backups")
        Text("Aquí cambias los números del negocio (capital, meta, salario mínimo…). Todos los paneles se recalculan solos.", color = Kls.Gris, fontSize = 13.sp)
        SectionTitle("Demostración y recorrido")
        val enDemo by c.settings.demo.collectAsState(initial = false)
        var verDemo by remember { mutableStateOf(false) }
        var salirDemo by remember { mutableStateOf(false) }
        KlsCard {
            if (enDemo) {
                Text("Estás viendo la demostración", fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = Kls.Azul)
                Text("Los datos son inventados: un salón en su punto de equilibrio. Cuando quieras, empieza con tu negocio real.", color = Kls.Gris, fontSize = 13.sp)
                Button(onClick = { salirDemo = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Empezar con mis datos reales") }
            } else {
                Text("Mira cómo se vería un salón ya funcionando, con clientas, ventas y al gerente trabajando. Después vuelves a tus datos.", color = Kls.Gris, fontSize = 13.sp)
                OutlinedButton(onClick = { verDemo = true }) { Text("Ver la demostración", color = Kls.Azul) }
            }
            TextButton(onClick = { scope.launch { c.settings.setRecorrido(true); nav?.navigate("inicio") } }) { Text("Repetir el recorrido con el gerente", color = Kls.Oro) }
        }
        if (verDemo) DemoDialog(c, onDismiss = { verDemo = false }) { nav?.navigate("inicio") { popUpTo(0) } }
        if (salirDemo) SalirDemoDialog(c, onDismiss = { salirDemo = false }) { nav?.navigate("inicio") { popUpTo(0) } }
        SectionTitle("Datos del negocio")
        KlsCard(onClick = { editar = true }) {
            KeyValue("Nombre", s.businessName); KeyValue("Capital inicial", Fmt.money(s.capital))
            KeyValue("Meta de utilidad mensual", Fmt.money(s.profitGoal)); KeyValue("Costos variables", "${s.variableCostPct} % de las ventas")
            KeyValue("Salario mínimo / auxilio", "${Fmt.money(s.smmlv)} / ${Fmt.money(s.transportAid)}")
            KeyValue("Días de trabajo · horas productivas", "${s.workDaysMonth} días · ${s.productiveHoursDay} h")
            KeyValue("Comisión por defecto", "${s.commissionPct} %"); KeyValue("Clienta perdida después de", "${s.lostAfterDays} días")
            Text("Toca para editar", color = Kls.Oro, fontSize = 12.sp)
        }
        SectionTitle("Inteligencia artificial")
        KlsCard(onClick = { nav?.navigate("ajustes/ia") }) {
            Text("Gerente IA, anuncios, IA local (tu PC), Claude y Gemini Nano", color = Kls.Texto)
            Text("Toca para configurar", color = Kls.Oro, fontSize = 12.sp)
        }
        SectionTitle("Historial y revisiones")
        KlsCard {
            Text("Cada cambio queda registrado con su nota y su factura. Puedes deshacer un cambio o volver todo a como estaba un día de los últimos 7.", color = Kls.Gris, fontSize = 13.sp)
            KeyValue("Cambios en los últimos 7 días", cambios.count { ahora - it.at <= 7 * 86_400_000L }.toString())
            Row { TextButton(onClick = { nav?.navigate("historial") }) { Text("Ver historial", color = Kls.Azul) }
                TextButton(onClick = { nav?.navigate("historial/volver") }) { Text("Volver atrás", color = Kls.Azul) } }
        }
        SectionTitle("Backups")
        Text("El backup automático se hace cada noche (9 p. m.) y te avisa con el botón de compartir para enviarlo a Drive.", color = Kls.Gris, fontSize = 13.sp)
        KeyValue("Último backup", if (ultimo.first == 0L) "Nunca" else millisToText(ultimo.first))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { val f = c.backup.createBackup(); backups = c.backup.list(); ctx.startActivity(c.backup.driveIntent(f)) } },
                colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Guardar ahora") }
            OutlinedButton(onClick = { exportar.launch("Kalesa_backup_${fmt.format(Date())}.zip") }) { Text("Exportar", color = Kls.Azul) }
            OutlinedButton(onClick = { importar.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) { Text("Importar", color = Kls.Azul) }
        }
        SectionTitle("Backups en el teléfono")
        backups.forEach { f ->
            KlsCard(onClick = { restaurar = f }) {
                Text(f.name, color = Kls.Azul, fontSize = 13.sp)
                Text("${f.length() / 1024} KB · ${millisToText(f.lastModified())}", color = Kls.Gris, fontSize = 12.sp)
            }
        }
        SectionTitle("Seguridad")
        KlsCard {
            if (Biometric.isAvailable(ctx)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Entrar con huella o rostro")
                        Text("La contraseña sigue funcionando como respaldo.", color = Kls.Gris, fontSize = 12.sp)
                    }
                    Switch(checked = bio, onCheckedChange = { on ->
                        if (!on) scope.launch { c.settings.setBiometric(false) }
                        else Biometric.findActivity(ctx)?.let { act ->
                            Biometric.prompt(act, "Activar huella o rostro", "Confirma que eres tú", {
                                scope.launch { c.settings.setBiometric(true); toast(ctx, "Huella o rostro activado ✓") }
                            }, { it?.let { m -> toast(ctx, m) } })
                        }
                    })
                }
            }
            TextButton(onClick = { clave = true }) { Text("Cambiar contraseña", color = Kls.Azul) }
            Text("Si olvidas la contraseña: no hay forma de recuperarla desde la app. Guarda la contraseña en un lugar seguro y mantén tus backups al día.", color = Kls.Gris, fontSize = 12.sp)
        }
        Text("Kalesa Belleza Integral · versión 1.4", color = Kls.Gris, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }

    if (editar) FormDialog("Datos del negocio", listOf(
        FieldSpec("nombre", "Nombre del negocio", s.businessName), FieldSpec("ciudad", "Ciudad", s.city),
        FieldSpec("capital", "Capital inicial", s.capital.toString(), FieldType.MONEY),
        FieldSpec("meta", "Meta de utilidad mensual (tu sueldo)", s.profitGoal.toString(), FieldType.MONEY),
        FieldSpec("var", "Costos variables (% de ventas)", s.variableCostPct.toString(), FieldType.INT, help = "Descuentos, promos, desechables extra"),
        FieldSpec("smmlv", "Salario mínimo (actualiza cada enero)", s.smmlv.toString(), FieldType.MONEY),
        FieldSpec("aux", "Auxilio de transporte", s.transportAid.toString(), FieldType.MONEY),
        FieldSpec("com", "Comisión por defecto (%)", s.commissionPct.toString(), FieldType.INT),
        FieldSpec("dias", "Días de trabajo al mes", s.workDaysMonth.toString(), FieldType.INT),
        FieldSpec("horas", "Horas productivas al día", s.productiveHoursDay.toString(), FieldType.INT),
        FieldSpec("personas", "Personas que atienden (sin contar el equipo registrado)", s.people.toString(), FieldType.INT),
        FieldSpec("freq", "Frecuencia típica de una clienta (días)", s.defaultFrequencyDays.toString(), FieldType.INT),
        FieldSpec("lost", "Clienta perdida después de (días)", s.lostAfterDays.toString(), FieldType.INT),
        FieldSpec("ret", "Meses del periodo de retención", s.retentionMonths.toString(), FieldType.INT),
        FieldSpec("venc", "Alerta de vencimiento (días)", s.expiryAlertDays.toString(), FieldType.INT)
    ), { editar = false }) { f ->
        guardar(s, BusinessSettings(
            businessName = f["nombre"].orEmpty(), city = f["ciudad"].orEmpty(), capital = Fmt.parseLong(f["capital"].orEmpty()),
            profitGoal = Fmt.parseLong(f["meta"].orEmpty()), variableCostPct = f["var"]?.toIntOrNull() ?: s.variableCostPct,
            smmlv = Fmt.parseLong(f["smmlv"].orEmpty()), transportAid = Fmt.parseLong(f["aux"].orEmpty()),
            commissionPct = f["com"]?.toIntOrNull() ?: s.commissionPct, workDaysMonth = f["dias"]?.toIntOrNull() ?: s.workDaysMonth,
            productiveHoursDay = f["horas"]?.toIntOrNull() ?: s.productiveHoursDay, people = f["personas"]?.toIntOrNull() ?: s.people,
            defaultFrequencyDays = f["freq"]?.toIntOrNull() ?: s.defaultFrequencyDays, lostAfterDays = f["lost"]?.toIntOrNull() ?: s.lostAfterDays,
            retentionMonths = f["ret"]?.toIntOrNull() ?: s.retentionMonths, expiryAlertDays = f["venc"]?.toIntOrNull() ?: s.expiryAlertDays))
    }
    if (clave) FormDialog("Cambiar contraseña", listOf(
        FieldSpec("actual", "Contraseña actual", type = FieldType.PASSWORD), FieldSpec("nueva", "Nueva contraseña (mínimo 6)", type = FieldType.PASSWORD)
    ), { clave = false }) { f ->
        scope.launch {
            val nueva = f["nueva"].orEmpty()
            when {
                nueva.length < 6 -> toast(ctx, "La nueva contraseña debe tener al menos 6 caracteres")
                c.auth.changePassword(f["actual"].orEmpty(), nueva) -> toast(ctx, "Contraseña cambiada ✓")
                else -> toast(ctx, "La contraseña actual no es correcta")
            }
        }
    }
    restaurar?.let { f ->
        ConfirmDialog("¿Restaurar este backup?", "Se reemplazarán TODOS los datos actuales (antes se guarda una copia de lo actual). La app se reiniciará.", "Restaurar", { restaurar = null }) {
            scope.launch { c.backup.importFrom(android.net.Uri.fromFile(f))?.let { toast(ctx, it) } ?: c.backup.restartApp() }
        }
    }
}
