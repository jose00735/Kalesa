package com.klsbeauty.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Motivo
import com.klsbeauty.app.data.Tabla
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

/** Pide la razón de un cambio importante (precios, costos, borrados) para dejarla en el historial. */
@Composable
fun MotivoDialog(titulo: String, confirmar: String, onDismiss: () -> Unit, onConfirm: (Motivo) -> Unit) {
    var nota by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(titulo, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column {
                Text("Este cambio queda registrado en el Historial. ¿Por qué lo haces?", fontSize = 13.sp, color = Kls.Gris)
                OutlinedTextField(
                    value = nota, onValueChange = { nota = it }, label = { Text("Motivo") },
                    colors = klsFieldColors(), modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = nota.isNotBlank(), onClick = { onConfirm(Motivo(nota.trim())); onDismiss() }) {
                Text(confirmar, color = Kls.Azul)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}

@Composable
fun BorrarDialog(que: String, onDismiss: () -> Unit, onConfirm: (Motivo) -> Unit) =
    MotivoDialog("¿Borrar $que?", "Borrar", onDismiss) { m ->
        // Siempre con la huella (o el PIN del teléfono) antes de borrar.
        com.klsbeauty.app.auth.Huella.pedir("Borrar $que", "Motivo: ${m.nota}") { onConfirm(m) }
    }

/** Devuelve una función "guardar": pide motivo solo si el cambio lo exige, y si no guarda directo. */
@Composable
fun <T : Any> rememberGuardar(c: AppContainer, tabla: Tabla<T>, despues: (Long) -> Unit = {}): (T?, T) -> Unit {
    val scope = rememberCoroutineScope()
    var pendiente by remember { mutableStateOf<Pair<T?, T>?>(null) }
    pendiente?.let { (antes, nuevo) ->
        MotivoDialog("Guardar cambio", "Guardar", { pendiente = null }) { m ->
            scope.launch { despues(c.repo.guardar(tabla, nuevo, m)) }
        }
    }
    return { antes, nuevo ->
        if (tabla.requiereMotivo(antes, nuevo)) pendiente = antes to nuevo
        else scope.launch { despues(c.repo.guardar(tabla, nuevo)) }
    }
}
