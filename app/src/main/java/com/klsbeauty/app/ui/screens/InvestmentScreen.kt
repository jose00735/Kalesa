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
import com.klsbeauty.app.data.db.InvestmentEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

private val CATS_INV = listOf("Reserva de caja", "Legal y seguridad", "Mobiliario", "Equipos", "Adecuación del garaje", "Insumos de apertura", "Mercadeo")
private val PRIOS = listOf("Imprescindible", "Importante", "Puede esperar")
private const val FASE_A = "A · para abrir"
private const val FASE_B = "B · después"

private fun total(i: InvestmentEntity) = if (i.alreadyHave) 0L else i.quantity * i.unitCost

@Composable
fun InvestmentScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var nuevo by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<InvestmentEntity?>(null) }
    var borrar by remember { mutableStateOf<InvestmentEntity?>(null) }
    val guardar = rememberGuardar(c, Tablas.inversion)
    val faseA = b.investment.filter { it.phase == "A" }
    val faseB = b.investment.filter { it.phase != "A" }
    val totalA = faseA.sumOf { total(it) }
    val ahorro = faseA.filter { it.alreadyHave }.sumOf { it.quantity * it.unitCost }
    val comprado = faseA.filter { it.purchased }.sumOf { total(it) }
    val reserva = faseA.filter { it.category == "Reserva de caja" }.sumOf { total(it) }
    val fijos = Metrics.fixedTotal(b.fixed).coerceAtLeast(1)
    val exceso = totalA - b.s.capital

    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageHeader("Tu capital", "Inversión") }
        item {
            ResumenBox(listOf(
                "Capital: ${Fmt.money(b.s.capital)}. Para abrir (fase A): ${Fmt.money(totalA)}",
                "Lo que ya tienes de las prácticas te ahorra ${Fmt.money(ahorro)}",
                "Reserva de caja (${Fmt.money(reserva)}) ≈ ${Fmt.num(reserva.toDouble() / fijos, 1)} meses de gastos fijos."
            ))
        }
        if (exceso > 0) item { InfoBox(BoxKind.ALERTA, "Te pasaste del capital", "La fase A supera el capital en ${Fmt.money(exceso)}. Pasa algo a fase B o busca otra cotización.") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Ya comprado", Fmt.money(comprado), Modifier.weight(1f))
                StatCard("Falta comprar", Fmt.money(totalA - comprado), Modifier.weight(1f))
            }
        }
        item { SectionTitle("Distribución del capital") }
        item {
            val porCat = faseA.groupBy { it.category }.map { (k, l) -> Bar(k, l.sumOf { total(it) }.toFloat(), Kls.OroClaro, Fmt.money(l.sumOf { total(it) })) }
            HBarChart(porCat, b.s.capital.toFloat())
        }
        item { Text("Marca la casilla cuando lo compres. Toca para editar precio o cotización.", color = Kls.Gris, fontSize = 12.sp) }
        listOf("Fase A · para abrir" to faseA, "Fase B: se compra después, con utilidades." to faseB).forEach { (titulo, lista) ->
            item { SectionTitle(titulo) }
            items(lista, key = { it.id }) { i ->
                KlsCard(onClick = { editando = i }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = i.purchased, onCheckedChange = { scope.launch { c.repo.guardar(Tablas.inversion, i.copy(purchased = it)) } },
                            colors = CheckboxDefaults.colors(checkedColor = Kls.Azul))
                        Column(Modifier.weight(1f)) {
                            Text(if (i.quantity > 1) "${i.quantity} × ${i.item}" else i.item, color = Kls.Azul)
                            Text("${i.category} · ${i.priority}", color = Kls.Gris, fontSize = 12.sp)
                            if (i.notes.isNotBlank()) Text(i.notes, color = Kls.Gris, fontSize = 12.sp)
                        }
                        if (i.alreadyHave) Tag("Ya lo tienes", TagKind.OK) else Text(Fmt.money(total(i)))
                    }
                    Row { TextButton(onClick = { borrar = i }) { Text("Borrar", color = Kls.NoTexto) } }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize()) { Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Compra") { nuevo = true } } }
    if (nuevo || editando != null) {
        val i = editando
        FormDialog(if (i == null) "Nueva compra" else "Editar compra", listOf(
            FieldSpec("item", "Qué comprar o pagar", i?.item.orEmpty(), required = true),
            FieldSpec("fase", "Fase", if (i?.phase == "B") FASE_B else FASE_A, FieldType.SELECT, listOf(FASE_A, FASE_B)),
            FieldSpec("cat", "Categoría", i?.category ?: CATS_INV[0], FieldType.SELECT, CATS_INV),
            FieldSpec("cant", "Cantidad", (i?.quantity ?: 1).toString(), FieldType.INT),
            FieldSpec("costo", "Costo unitario (cotización)", (i?.unitCost ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("prio", "Prioridad", i?.priority ?: PRIOS[0], FieldType.SELECT, PRIOS),
            FieldSpec("tengo", "Ya lo tengo (no se cuenta en la inversión)", (i?.alreadyHave ?: false).toString(), FieldType.SWITCH),
            FieldSpec("comprado", "Ya lo compré", (i?.purchased ?: false).toString(), FieldType.SWITCH),
            FieldSpec("notas", "Nota / dónde cotizaste", i?.notes.orEmpty(), FieldType.MULTILINE)
        ), { nuevo = false; editando = null }) { f ->
            guardar(i, (i ?: InvestmentEntity(category = "", item = "")).copy(
                item = f["item"].orEmpty().trim(), phase = if (f["fase"] == FASE_B) "B" else "A", category = f["cat"].orEmpty(),
                quantity = f["cant"]?.toIntOrNull() ?: 1, unitCost = Fmt.parseLong(f["costo"].orEmpty()), priority = f["prio"].orEmpty(),
                alreadyHave = f["tengo"] == "true", purchased = f["comprado"] == "true", notes = f["notas"].orEmpty()))
        }
    }
    borrar?.let { i -> BorrarDialog("esta compra", { borrar = null }) { m -> scope.launch { c.repo.borrar(Tablas.inversion, i, m) } } }
}
