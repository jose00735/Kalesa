package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.ProductEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.domain.StockStatus
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

private val CATEGORIAS = listOf("Uñas - semipermanente", "Uñas - extensiones", "Uñas - desechables", "Color", "Belleza integral", "Bioseguridad")

@Composable
fun InventoryScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var q by remember { mutableStateOf("") }
    var filtro by remember { mutableStateOf("Todas") }
    var nuevo by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<ProductEntity?>(null) }
    var borrar by remember { mutableStateOf<ProductEntity?>(null) }
    var pedido by remember { mutableStateOf(false) }
    val guardar = rememberGuardar(c, Tablas.inventario)
    val valor = b.products.sumOf { (it.stock * it.unitCost).toLong() }
    val alertas = b.products.filter { Metrics.stockStatus(it) != StockStatus.OK }
    val aPedir = alertas.sumOf { (Metrics.suggestedOrder(it) * it.unitCost).toLong() }
    val lista = b.products.filter {
        (it.name.contains(q, true) || it.code.contains(q, true)) &&
            (filtro == "Todas" || (filtro == "Por pedir" && Metrics.stockStatus(it) != StockStatus.OK) || it.category == filtro)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Tus materiales", "Inventario") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Producto", b.products.size.toString(), Modifier.weight(1f), sub = "${alertas.size} por pedir")
                    StatCard("Valor del inventario", Fmt.money(valor), Modifier.weight(1.2f))
                    StatCard("Pedido sugerido", Fmt.money(aPedir), Modifier.weight(1.2f), onClick = { pedido = true })
                }
            }
            item { SearchBox(q, { q = it }, "Buscar producto o código") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Todas", "Por pedir") + CATEGORIAS) { f ->
                        FilterChip(selected = filtro == f, onClick = { filtro = f }, label = { Text(f) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo))
                    }
                }
            }
            items(lista, key = { it.id }) { p ->
                val est = Metrics.stockStatus(p)
                KlsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Tag(est.label, when (est) { StockStatus.OK -> TagKind.OK; StockStatus.PEDIR -> TagKind.ALERTA; else -> TagKind.NO })
                    }
                    Text("${p.code} · ${p.category}", color = Kls.Gris, fontSize = 12.sp)
                    Text("${Fmt.num(p.stock, 1)} ${p.unit} · mín ${Fmt.num(p.minStock, 1)} · ${Fmt.money(p.unitCost)} c/u", fontSize = 13.sp)
                    if (p.yieldServices > 0) Text("≈ ${Fmt.money(Metrics.costPerService(p))} por servicio", color = Kls.Gris, fontSize = 12.sp)
                    p.expiryDay?.let { Text("Vence ${Fmt.day(it)}", color = if (Metrics.expiresSoon(p, b.s.expiryAlertDays)) Kls.NoTexto else Kls.Gris, fontSize = 12.sp) }
                    Row {
                        TextButton(onClick = { scope.launch { c.repo.ajustarStock(p, -1.0) } }) { Text("−1", color = Kls.Azul) }
                        TextButton(onClick = { scope.launch { c.repo.ajustarStock(p, 1.0) } }) { Text("+1", color = Kls.Azul) }
                        TextButton(onClick = { editando = p }) { Text("Editar", color = Kls.Azul) }
                        TextButton(onClick = { borrar = p }) { Text("Borrar", color = Kls.NoTexto) }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Nuevo producto") { nuevo = true } }
    }
    if (pedido) AlertDialog(
        onDismissRequest = { pedido = false }, containerColor = Kls.Tarjeta,
        title = { Text("Lista de pedido", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column {
                if (alertas.isEmpty()) Text("Todo el inventario está al día.")
                alertas.forEach { Text("• ${it.name}: ${Fmt.num(Metrics.suggestedOrder(it), 1)} ${it.unit}") }
            }
        },
        confirmButton = { TextButton(onClick = { pedido = false }) { Text("Cerrar", color = Kls.Azul) } }
    )
    if (nuevo || editando != null) {
        val p = editando
        FormDialog(if (p == null) "Nuevo producto" else "Editar producto", listOf(
            FieldSpec("nombre", "Nombre", p?.name.orEmpty(), required = true),
            FieldSpec("code", "Código", p?.code ?: "P-%02d".format(b.products.size + 1)),
            FieldSpec("cat", "Categoría", p?.category ?: CATEGORIAS[0], FieldType.SELECT, CATEGORIAS),
            FieldSpec("pres", "Presentación", p?.presentation.orEmpty()),
            FieldSpec("unidad", "Unidad de conteo", p?.unit ?: "unidad", help = "frasco, caja, tubo…"),
            FieldSpec("stock", "Stock actual", Fmt.num(p?.stock ?: 0.0, 1), FieldType.DECIMAL),
            FieldSpec("min", "Stock mínimo", Fmt.num(p?.minStock ?: 1.0, 1), FieldType.DECIMAL),
            FieldSpec("costo", "Costo por unidad", (p?.unitCost ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("rinde", "¿Cuántos servicios rinde una unidad?", (p?.yieldServices ?: 0).toString(), FieldType.INT),
            FieldSpec("prov", "Proveedor", p?.supplier.orEmpty()),
            FieldSpec("compra", "Fecha de compra", p?.purchaseDay?.let { Fmt.day(it) }.orEmpty(), FieldType.DATE),
            FieldSpec("vence", "Vence", p?.expiryDay?.let { Fmt.day(it) }.orEmpty(), FieldType.DATE),
            FieldSpec("notas", "Notas", p?.notes.orEmpty(), FieldType.MULTILINE)
        ), { nuevo = false; editando = null }) { v ->
            guardar(p, (p ?: ProductEntity(code = "", name = "", category = "")).copy(
                name = v["nombre"].orEmpty().trim(), code = v["code"].orEmpty(), category = v["cat"].orEmpty(),
                presentation = v["pres"].orEmpty(), unit = v["unidad"].orEmpty().ifBlank { "unidad" },
                stock = Fmt.parseDouble(v["stock"].orEmpty()), minStock = Fmt.parseDouble(v["min"].orEmpty()),
                unitCost = Fmt.parseLong(v["costo"].orEmpty()), yieldServices = v["rinde"]?.toIntOrNull() ?: 0,
                supplier = v["prov"].orEmpty(), purchaseDay = Fmt.parseDay(v["compra"].orEmpty()),
                expiryDay = Fmt.parseDay(v["vence"].orEmpty()), notes = v["notas"].orEmpty()
            ))
        }
    }
    borrar?.let { p -> BorrarDialog("este producto", { borrar = null }) { m -> scope.launch { c.repo.borrar(Tablas.inventario, p, m) } } }
}
