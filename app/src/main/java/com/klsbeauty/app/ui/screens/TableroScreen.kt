package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.Area
import com.klsbeauty.app.ai.Calendario
import com.klsbeauty.app.ai.Playbook
import com.klsbeauty.app.data.db.EstrategiaEntity
import com.klsbeauty.app.data.db.EstrategiaEntity.Companion.EN_CURSO
import com.klsbeauty.app.data.db.EstrategiaEntity.Companion.HECHA
import com.klsbeauty.app.data.db.EstrategiaEntity.Companion.IDEA
import com.klsbeauty.app.data.db.NotaGerente
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

@Composable
fun TableroScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val todas by rememberFlow(emptyList<EstrategiaEntity>()) { c.repo.estrategias.activas() }
    var abierta by remember { mutableStateOf<EstrategiaEntity?>(null) }
    var nueva by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    val fechas = remember { Calendario.proximas(dias = 75) }

    suspend fun mover(e: EstrategiaEntity, col: String, resultado: String = e.resultado) {
        val ahora = com.klsbeauty.app.Reloj.ms()
        c.repo.estrategias.upsert(e.copy(columna = col, actualizada = ahora, resultado = resultado,
            inicio = if (col == EN_CURSO && e.inicio == null) ahora else e.inicio, fin = if (col == HECHA) ahora else e.fin))
        c.repo.notas.upsert(NotaGerente(tipo = if (col == HECHA) "RESULTADO" else "DECISION", area = e.area,
            texto = "La dueña movió «${e.titulo}» a ${EstrategiaEntity.nombre(col)}" + if (resultado.isNotBlank() && resultado != e.resultado) ": $resultado" else ""))
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageHeader("Lo que estamos haciendo", "Estrategias")
            Text("Las ideas pasan a En curso cuando arrancan y a Hechas cuando terminan, con su resultado. El gerente lo revisa cada lunes.", color = Kls.Gris, fontSize = 13.sp)
            if (fechas.isNotEmpty()) KlsCard {
                Text("Se viene", fontWeight = FontWeight.SemiBold, color = Kls.Azul)
                fechas.take(3).forEach { f -> Text("📅 ${f.nombre} · ${f.dia.dayOfMonth}/${f.dia.monthValue} — preparar desde ${f.desde.dayOfMonth}/${f.desde.monthValue}", fontSize = 13.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { nueva = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Nueva idea") }
                OutlinedButton(onClick = { manual = true }) { Text("Ideas del manual", color = Kls.Azul) }
            }
        }
        Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EstrategiaEntity.COLUMNAS.forEach { col ->
                val lista = todas.filter { it.columna == col }
                Column(Modifier.width(290.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(Kls.Arena).padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(EstrategiaEntity.nombre(col), style = MaterialTheme.typography.titleMedium, color = Kls.Azul, modifier = Modifier.weight(1f))
                        Tag(lista.size.toString(), if (col == HECHA) TagKind.OK else if (col == EN_CURSO) TagKind.ALERTA else TagKind.NEUTRA)
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (lista.isEmpty()) item { Text("Vacío", color = Kls.Gris, fontSize = 12.sp) }
                        items(lista, key = { it.id }) { e ->
                            KlsCard(onClick = { abierta = e }) {
                                Text(e.titulo, color = Kls.Azul, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Area.entries.firstOrNull { it.name == e.area }?.let { Tag(it.titulo) }
                                    Tag(when (e.origen) { "IA" -> "Gerente"; "CALENDARIO" -> "Calendario"; "PLAYBOOK" -> "Manual"; else -> "Dueña" }, TagKind.NUEVA)
                                }
                                if (e.resultado.isNotBlank()) Text("↳ ${e.resultado}", fontSize = 12.sp, color = Kls.Texto, maxLines = 2)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    val i = EstrategiaEntity.COLUMNAS.indexOf(col)
                                    IconButton(enabled = i > 0, onClick = { scope.launch { mover(e, EstrategiaEntity.COLUMNAS[i - 1]) } }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = Kls.Gris) }
                                    IconButton(enabled = i < 2, onClick = { if (i + 1 == 2) abierta = e else scope.launch { mover(e, EstrategiaEntity.COLUMNAS[i + 1]) } }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Avanzar", tint = Kls.Azul) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    abierta?.let { e ->
        var titulo by remember(e.id) { mutableStateOf(e.titulo) }
        var desc by remember(e.id) { mutableStateOf(e.descripcion) }
        var medir by remember(e.id) { mutableStateOf(e.medir) }
        var res by remember(e.id) { mutableStateOf(e.resultado) }
        AlertDialog(onDismissRequest = { abierta = null }, containerColor = Kls.Tarjeta,
            title = { Text(EstrategiaEntity.nombre(e.columna), color = Kls.Oro, fontSize = 13.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(titulo, { titulo = it }, label = { Text("Estrategia") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(desc, { desc = it }, label = { Text("Qué se hará") }, minLines = 3, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(medir, { medir = it }, label = { Text("Cómo se mide") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(res, { res = it }, label = { Text("Resultado") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                    e.inicio?.let { Text("Arrancó: ${millisToText(it)}", color = Kls.Gris, fontSize = 12.sp) }
                    e.fin?.let { Text("Terminó: ${millisToText(it)}", color = Kls.Gris, fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EstrategiaEntity.COLUMNAS.filter { it != e.columna }.forEach { col ->
                            OutlinedButton(onClick = { scope.launch {
                                c.repo.estrategias.upsert(e.copy(titulo = titulo, descripcion = desc, medir = medir))
                                mover(c.repo.estrategias.get(e.id)!!, col, res); abierta = null
                            } }) { Text(EstrategiaEntity.nombre(col), fontSize = 12.sp, color = Kls.Azul) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { c.repo.estrategias.upsert(e.copy(titulo = titulo, descripcion = desc, medir = medir, resultado = res, actualizada = com.klsbeauty.app.Reloj.ms())); abierta = null } }) { Text("Guardar", color = Kls.Azul) } },
            dismissButton = { TextButton(onClick = { scope.launch { mover(e, EstrategiaEntity.DESCARTADA, res.ifBlank { "Descartada" }); abierta = null } }) { Text("Descartar", color = Kls.NoTexto) } })
    }

    if (nueva) FormDialog("Nueva idea", listOf(
        FieldSpec("titulo", "Estrategia", required = true),
        FieldSpec("desc", "Qué se hará", type = FieldType.MULTILINE),
        FieldSpec("area", "Área", Area.MARKETING.titulo, FieldType.SELECT, Area.entries.map { it.titulo }),
        FieldSpec("medir", "Cómo se mide")
    ), { nueva = false }) { v ->
        scope.launch { c.repo.estrategias.upsert(EstrategiaEntity(titulo = v["titulo"].orEmpty().trim(), descripcion = v["desc"].orEmpty(),
            area = Area.entries.firstOrNull { it.titulo == v["area"] }?.name ?: "MARKETING", medir = v["medir"].orEmpty())) }
    }

    if (manual) AlertDialog(onDismissRequest = { manual = false }, containerColor = Kls.Tarjeta,
        title = { Text("Estrategias probadas para salones", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Playbook.jugadas) { j ->
                    val ya = todas.any { it.clave == "pb-${j.titulo}" }
                    KlsCard {
                        Text(j.titulo, fontWeight = FontWeight.SemiBold, color = Kls.Azul)
                        Text("Cuándo: ${j.cuando}", fontSize = 12.sp, color = Kls.Gris)
                        Text(j.como, fontSize = 13.sp)
                        TextButton(enabled = !ya, onClick = { scope.launch {
                            c.repo.estrategias.upsert(EstrategiaEntity(titulo = j.titulo, descripcion = "${j.como}\nCuándo: ${j.cuando}", area = j.area.name, origen = "PLAYBOOK", clave = "pb-${j.titulo}", medir = j.medir))
                            toast(ctx, "Agregada a Ideas")
                        } }) { Text(if (ya) "Ya está en el tablero" else "Agregar a Ideas", color = Kls.Oro) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { manual = false }) { Text("Cerrar", color = Kls.Azul) } })
}
