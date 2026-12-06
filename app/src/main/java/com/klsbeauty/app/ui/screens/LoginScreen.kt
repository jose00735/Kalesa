package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.auth.Biometric
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import com.klsbeauty.app.ui.theme.Pinyon
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(c: AppContainer, setup: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bioOn by c.settings.biometricEnabled.collectAsState(initial = false)
    val bioDisponible = remember { Biometric.isAvailable(ctx) }

    LaunchedEffect(setup) {
        if (!setup) user = c.auth.adminName()
    }
    fun pedirHuella() {
        val act = Biometric.findActivity(ctx) ?: return
        Biometric.prompt(act, "Entrar a Kalesa", "Usa tu huella o tu rostro", onSuccess = onDone, onError = { })
    }
    LaunchedEffect(setup, bioOn) { if (!setup && bioOn && bioDisponible) pedirHuella() }

    Column(
        Modifier.fillMaxSize().background(Kls.Fondo).verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        LogoKalesa(110.dp)
        Text("Kalesa", style = MaterialTheme.typography.displaySmall, color = Kls.Azul)
        Text("Tu belleza, nuestra pasión", fontFamily = Pinyon, fontSize = 22.sp, color = Kls.Oro)
        Text("BELLEZA · BIENESTAR · CONFIANZA", color = Kls.Oro, fontSize = 10.sp, letterSpacing = 3.sp)
        DivisorOro()
        Spacer(Modifier.height(12.dp))
        Text(if (setup) "Crea tu cuenta de administradora" else "Bienvenida de nuevo",
            style = MaterialTheme.typography.titleLarge, color = Kls.Azul, textAlign = TextAlign.Center)
        if (setup) {
            Text("Al crearla se cargan las plantillas del manual: servicios, precios, inventario, gastos, inversión y la ruta de 11 etapas.",
                color = Kls.Gris, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp))
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FieldInput(FieldSpec("u", "Usuario"), user) { user = it }
            FieldInput(FieldSpec("p", "Contraseña", type = FieldType.PASSWORD), pass) { pass = it }
            if (setup) {
                FieldInput(FieldSpec("p2", "Repite la contraseña", type = FieldType.PASSWORD), pass2) { pass2 = it }
                if (bioDisponible) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Entrar también con huella o rostro", Modifier.weight(1f))
                    Switch(checked = bio, onCheckedChange = { bio = it })
                }
            }
            error?.let { Text(it, color = Kls.NoTexto, fontSize = 13.sp) }
            Button(
                onClick = {
                    scope.launch {
                        if (setup) {
                            when {
                                user.isBlank() -> error = "Escribe un usuario"
                                pass.length < 6 -> error = "La contraseña debe tener al menos 6 caracteres"
                                pass != pass2 -> error = "Las contraseñas no coinciden"
                                else -> {
                                    c.auth.createAdmin(user.trim(), pass)
                                    c.settings.setBiometric(bio)
                                    c.repo.seedIfNeeded()
                                    onDone()
                                }
                            }
                        } else if (c.auth.login(user.trim(), pass)) onDone()
                        else error = "Usuario o contraseña incorrectos"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(if (setup) "Crear y entrar" else "Entrar", fontWeight = FontWeight.SemiBold) }
            if (!setup && bioOn && bioDisponible) {
                OutlinedButton(onClick = { pedirHuella() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Usa tu huella o tu rostro", color = Kls.Azul)
                }
            }
        }
    }
}
