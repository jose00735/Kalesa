package com.klsbeauty.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.ui.screens.millisToText
import com.klsbeauty.app.ui.screens.textToMillis
import com.klsbeauty.app.ui.theme.Kls

val screenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

@Composable
fun PageHeader(etiqueta: String, titulo: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(etiqueta.uppercase(), color = Kls.Oro, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
        Text(titulo, style = MaterialTheme.typography.headlineSmall, color = Kls.Azul, textAlign = TextAlign.Center)
        DivisorOro()
    }
}

@Composable
fun SectionTitle(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp, 16.dp).background(Kls.OroClaro))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleLarge, fontSize = 18.sp, color = Kls.Azul)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Kls.Linea))
    }
}

@Composable
fun ResumenBox(items: List<String>, title: String = "En resumen") {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Kls.Tarjeta, Kls.Arena)))
            .border(1.dp, Kls.OroClaro, RoundedCornerShape(12.dp)).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Coronita(22.dp)
            Spacer(Modifier.width(8.dp))
            Text(title, color = Kls.Oro, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        items.forEach {
            Row { Text("•   ", color = Kls.OroClaro); Text(it, color = Kls.Texto, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

enum class BoxKind { NOTA, ALERTA, IDEA }

@Composable
fun InfoBox(kind: BoxKind, title: String, text: String) {
    val (bg, fg) = when (kind) {
        BoxKind.NOTA -> Kls.NuevaFondo to Kls.NuevaTexto
        BoxKind.ALERTA -> Kls.AlertaFondo to Kls.AlertaTexto
        BoxKind.IDEA -> Kls.OkFondo to Kls.OkTexto
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(bg).padding(12.dp)) {
        Text(title, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(text, color = Kls.Texto, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun KlsCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val base = modifier.fillMaxWidth().clip(shape).background(Kls.Tarjeta).border(1.dp, Kls.Linea, shape)
    Column((if (onClick != null) base.clickable(onClick = onClick) else base).padding(14.dp), content = content)
}

enum class TagKind { OK, NO, ALERTA, NUEVA, NEUTRA }

@Composable
fun Tag(text: String, kind: TagKind = TagKind.NEUTRA) {
    val (bg, fg) = when (kind) {
        TagKind.OK -> Kls.OkFondo to Kls.OkTexto
        TagKind.NO -> Kls.NoFondo to Kls.NoTexto
        TagKind.ALERTA -> Kls.AlertaFondo to Kls.AlertaTexto
        TagKind.NUEVA -> Kls.NuevaFondo to Kls.NuevaTexto
        TagKind.NEUTRA -> Kls.Arena to Kls.Gris
    }
    Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 9.dp, vertical = 3.dp))
}

@Composable
fun KeyValue(k: String, v: String, color: Color = Kls.Texto) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, color = Kls.Gris, style = MaterialTheme.typography.bodyMedium)
        Text(v, color = color, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun StatCard(
    title: String, value: String, modifier: Modifier = Modifier, sub: String? = null,
    progress: Float? = null, color: Color = Kls.Azul, onClick: (() -> Unit)? = null
) {
    KlsCard(modifier, onClick) {
        Text(title.uppercase(), color = Kls.Gris, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = color, style = MaterialTheme.typography.headlineSmall)
        if (progress != null) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, color = color, trackColor = Kls.Arena,
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)))
        }
        if (sub != null) Text(sub, color = Kls.Gris, fontSize = 12.sp)
    }
}

@Composable
fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Coronita(36.dp, Kls.OroClaro)
            Spacer(Modifier.height(8.dp))
            Text(text, color = Kls.Gris, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun AddFab(text: String, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick, containerColor = Kls.Azul, contentColor = Color.White,
        icon = { Icon(Icons.Filled.Add, null) }, text = { Text(text) }
    )
}

@Composable
fun SearchBox(value: String, onChange: (String) -> Unit, hint: String = "Buscar") {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, null) }, colors = klsFieldColors(),
        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun klsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Kls.Oro, unfocusedBorderColor = Kls.Linea, focusedLabelColor = Kls.Oro,
    cursorColor = Kls.Azul, focusedContainerColor = Kls.Tarjeta, unfocusedContainerColor = Kls.Tarjeta
)

enum class FieldType { TEXT, MULTILINE, MONEY, INT, DECIMAL, PHONE, PASSWORD, DATE, DATETIME, SELECT, SWITCH }

data class FieldSpec(
    val key: String, val label: String, val initial: String = "", val type: FieldType = FieldType.TEXT,
    val options: List<String> = emptyList(), val required: Boolean = false, val help: String? = null
)

@Composable
fun FieldInput(spec: FieldSpec, value: String, onChange: (String) -> Unit) {
    when (spec.type) {
        FieldType.SWITCH -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(spec.label, Modifier.weight(1f))
            Switch(checked = value == "true", onCheckedChange = { onChange(it.toString()) })
        }
        FieldType.SELECT -> SelectField(spec.label, value, spec.options, onChange)
        else -> {
            val teclado = when (spec.type) {
                FieldType.MONEY, FieldType.INT -> KeyboardType.Number
                FieldType.DECIMAL -> KeyboardType.Decimal
                FieldType.PHONE -> KeyboardType.Phone
                FieldType.PASSWORD -> KeyboardType.Password
                else -> KeyboardType.Text
            }
            OutlinedTextField(
                value = value, onValueChange = onChange,
                label = { Text(spec.label + if (spec.required) " *" else "") },
                supportingText = spec.help?.let { { Text(it) } },
                singleLine = spec.type != FieldType.MULTILINE,
                minLines = if (spec.type == FieldType.MULTILINE) 3 else 1,
                keyboardOptions = KeyboardOptions(keyboardType = teclado),
                visualTransformation = if (spec.type == FieldType.PASSWORD) PasswordVisualTransformation() else VisualTransformation.None,
                colors = klsFieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectField(label: String, value: String, options: List<String>, onChange: (String) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = abierto, onExpandedChange = { abierto = it }) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(abierto) }, colors = klsFieldColors(),
            shape = RoundedCornerShape(12.dp), modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); abierto = false }) }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmText: String = "Confirmar", onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmText, color = Kls.Azul) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}

@Composable
fun ChecklistRow(text: String, done: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onToggle(!done) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = done, onCheckedChange = onToggle, colors = CheckboxDefaults.colors(checkedColor = Kls.Azul))
        Text(text, color = if (done) Kls.Gris else Kls.Texto)
    }
}

/** Formulario genérico: campos, validación de obligatorios y guardado del mapa clave→texto. */
@Composable
fun FormDialog(
    title: String, fields: List<FieldSpec>, onDismiss: () -> Unit,
    saveText: String = "Guardar", onSave: (Map<String, String>) -> Unit
) {
    val valores = remember { mutableStateMapOf<String, String>().apply { fields.forEach { put(it.key, it.initial) } } }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.forEach { f ->
                    FieldInput(f, valores[f.key].orEmpty()) { valores[f.key] = it; error = null }
                }
                error?.let { Text(it, color = Kls.NoTexto, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val falta = fields.firstOrNull { it.required && valores[it.key].isNullOrBlank() }
                val fechaMala = fields.firstOrNull {
                    it.type == FieldType.DATETIME && !valores[it.key].isNullOrBlank() && textToMillis(valores[it.key]!!) == null
                }
                when {
                    falta != null -> error = "Falta: ${falta.label}"
                    fechaMala != null -> error = "Formato de fecha: dd/MM/aaaa HH:mm"
                    else -> { onSave(valores.toMap()); onDismiss() }
                }
            }) { Text(saveText, color = Kls.Azul, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) } }
    )
}
