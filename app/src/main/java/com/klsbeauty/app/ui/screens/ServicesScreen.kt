package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

private val CATEGORIAS_SERVICIO = listOf("Uñas", "Color", "Belleza integral")

@Composable
fun ServicesScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var nuevo by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<ServiceEntity?>(null) }
    var borrar by remember { mutableStateOf<ServiceEntity?>(null) }
    var calc by remember { mutableStateOf(false) }
    val guardar = rememberGuardar(c, Tablas.servicios)
    val activos = b.services.filter { it.active }
    val v = b.s.variableCostPct
    val mejores = activos.sortedByDescending { Metrics.marginPerHour(it, v) }.take(3)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Tu catálogo", "Servicios y precios") }
            item {
                ResumenBox(listOf(
                    "${activos.size} servicios activos en uñas, color y belleza integral.",
                    "Lo que importa es cuánto te deja cada hora de tu tiempo, no solo el precio.",
                    "Sube precios una vez al año, en enero, avisando con 2 semanas."
                ))
            }
            item { SectionTitle("Lo que más te deja por hora") }
            items(mejores, key = { "m${it.id}" }) { s ->
                KlsCard {
                    Text(s.name, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                    Text("${Fmt.money(Metrics.marginPerHour(s, v))}/h · precio ${Fmt.money(s.price)}, materiales ${Fmt.money(s.supplyCost)}, te quedan ${Fmt.money(Metrics.margin(s, v))} (${Fmt.pct(Metrics.marginPct(s, v))}).", color = Kls.Gris, fontSize = 13.sp)
                }
            }
            item { InfoBox(BoxKind.IDEA, "Úsalo para promocionar", "Los servicios rápidos con buena ganancia por hora (cejas, spa de manos, retoques) son ideales para sumar al final de un servicio de uñas.") }
            CATEGORIAS_SERVICIO.forEach { cat ->
                val l = b.services.filter { it.category == cat }
                if (l.isNotEmpty()) {
                    item { SectionTitle(cat) }
                    items(l, key = { it.id }) { s ->
                        KlsCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.name, Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                                Text(Fmt.money(s.price), color = Kls.Texto, style = MaterialTheme.typography.titleMedium)
                            }
                            Text("${s.durationMin} min · materiales ${Fmt.money(s.supplyCost)}" + if (s.rangeMax > 0) " · mercado ${Fmt.money(s.rangeMin)}–${Fmt.money(s.rangeMax)}" else "", color = Kls.Gris, fontSize = 12.sp)
                            Text("Te deja ${Fmt.money(Metrics.margin(s, v))} · ${Fmt.money(Metrics.marginPerHour(s, v))} por hora", color = Kls.Gris, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!s.active) Tag("Inactivo")
                                if (s.rangeMin > 0 && s.price < s.rangeMin) Tag("Bajo el mercado", TagKind.ALERTA)
                                if (s.rangeMax > 0 && s.price > s.rangeMax) Tag("Sobre el mercado", TagKind.NUEVA)
                            }
                            Row {
                                TextButton(onClick = { editando = s }) { Text("Editar", color = Kls.Azul) }
                                TextButton(onClick = { borrar = s }) { Text("Borrar", color = Kls.NoTexto) }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Nuevo servicio") { nuevo = true } }
    }

    if (nuevo || editando != null) {
        val s = editando
        FormDialog(if (s == null) "Nuevo servicio" else "Editar servicio", listOf(
            FieldSpec("nombre", "Nombre", s?.name.orEmpty(), required = true),
            FieldSpec("cat", "Categoría", s?.category ?: CATEGORIAS_SERVICIO[0], FieldType.SELECT, CATEGORIAS_SERVICIO),
            FieldSpec("code", "Código corto", s?.code ?: "U%02d".format(b.services.size + 1)),
            FieldSpec("precio", "Precio Kalesa", (s?.price ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("insumos", "Costo de materiales por servicio", (s?.supplyCost ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("dur", "Duración (minutos)", (s?.durationMin ?: 60).toString(), FieldType.INT),
            FieldSpec("min", "Precio mínimo en el mercado", (s?.rangeMin ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("max", "Precio máximo en el mercado", (s?.rangeMax ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("recompra", "Cada cuántos días vuelve la clienta", (s?.rebuyDays ?: 21).toString(), FieldType.INT),
            FieldSpec("notas", "Notas", s?.notes.orEmpty(), FieldType.MULTILINE),
            FieldSpec("activo", "Activo (se ofrece)", (s?.active ?: true).toString(), FieldType.SWITCH)
        ), { nuevo = false; editando = null }) { f ->
            guardar(s, (s ?: ServiceEntity(code = "", category = "", name = "", price = 0)).copy(
                name = f["nombre"].orEmpty().trim(), category = f["cat"].orEmpty(), code = f["code"].orEmpty(),
                price = Fmt.parseLong(f["precio"].orEmpty()), supplyCost = Fmt.parseLong(f["insumos"].orEmpty()),
                durationMin = f["dur"]?.toIntOrNull() ?: 60, rangeMin = Fmt.parseLong(f["min"].orEmpty()),
                rangeMax = Fmt.parseLong(f["max"].orEmpty()), rebuyDays = f["recompra"]?.toIntOrNull() ?: 21,
                notes = f["notas"].orEmpty(), active = f["activo"] == "true"))
        }
    }
    borrar?.let { s -> BorrarDialog("este servicio", { borrar = null }) { m -> scope.launch { c.repo.borrar(Tablas.servicios, s, m) } } }
    if (calc) {
        var precio by remember { mutableStateOf("") }; var rinde by remember { mutableStateOf("") }
        val costo = Fmt.parseLong(precio).toDouble() / (rinde.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0001)
        AlertDialog(onDismissRequest = { calc = false }, containerColor = Kls.Tarjeta,
            title = { Text("Costo de materiales") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldInput(FieldSpec("p", "Precio del producto", help = "Ej: una base de $ 28.000 rinde unos 60 servicios", type = FieldType.MONEY), precio) { precio = it }
                    FieldInput(FieldSpec("r", "¿Cuántos servicios rinde?", type = FieldType.INT), rinde) { rinde = it }
                    Text(if (rinde.isBlank()) "Escribe cuántos servicios rinde" else "Cuesta ${Fmt.money(costo)} por servicio. Suma esto con los demás productos del servicio.")
                }
            }, confirmButton = { TextButton(onClick = { calc = false }) { Text("Cerrar") } })
    }
}
