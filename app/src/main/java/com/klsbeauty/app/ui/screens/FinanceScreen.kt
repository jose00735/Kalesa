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
import com.klsbeauty.app.data.db.ExpenseEntity
import com.klsbeauty.app.data.db.FixedCostEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

private val TIPOS_FIJO = listOf("Operación", "Servicios públicos", "Mercadeo", "Legal", "Ahorro", "Otro")
private val CATS_GASTO = listOf("Compra de equipos", "Legal y trámites", "Capacitación", "Mercadeo", "Mantenimiento", "Otros")

@Composable
fun FinanceScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val ym = java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())
    val m = b.month(ym)
    val mc = b.mcPct(m)
    val fijos = Metrics.fixedTotal(b.fixed)
    val pe = Metrics.breakEven(fijos, mc)
    val meta = Metrics.salesForGoal(fijos, b.s.profitGoal, mc)
    val ticket = if (m.ticket > 0) m.ticket else b.services.map { it.price }.average().takeIf { !it.isNaN() } ?: 1.0
    val dias = b.s.workDaysMonth.coerceAtLeast(1)
    var sdia by remember { mutableStateOf("3") }
    val simVentas = (sdia.toDoubleOrNull() ?: 0.0) * ticket * dias
    val simUtil = simVentas * mc - fijos
    var fijoForm by remember { mutableStateOf(false) }
    var fijoEdit by remember { mutableStateOf<FixedCostEntity?>(null) }
    var gastoForm by remember { mutableStateOf(false) }
    var gastoEdit by remember { mutableStateOf<ExpenseEntity?>(null) }
    var borrarF by remember { mutableStateOf<FixedCostEntity?>(null) }
    var borrarG by remember { mutableStateOf<ExpenseEntity?>(null) }
    val gF = rememberGuardar(c, Tablas.gastosFijos)
    val gG = rememberGuardar(c, Tablas.gastos)
    val gastosMes = b.expenses.filter { YearMonth.from(LocalDate.ofEpochDay(it.day)) == ym }.sortedByDescending { it.day }
    val ultimos = Metrics.lastMonthsSales(b.visits, 12).map { (mes, _) -> mes to b.month(mes).utilidad }
    val excedente = (m.utilidad - b.s.profitGoal).coerceAtLeast(0)

    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageHeader("Tu dinero", "Finanzas") }
        item {
            Text("Gastos fijos: ${Fmt.money(fijos)} al mes (${Fmt.money(fijos.toDouble() / dias)} por día trabajado). Margen de contribución (${Fmt.pct(mc)})", color = Kls.Gris, fontSize = 13.sp)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Punto de equilibrio", Fmt.money(pe), Modifier.weight(1f), sub = "≈ ${Fmt.num(pe / ticket / dias, 1)} servicios por día")
                StatCard("Meta de utilidad", Fmt.money(b.s.profitGoal), Modifier.weight(1f), sub = "vende ${Fmt.money(meta)} (${Fmt.num(meta / ticket / dias, 1)} al día)")
            }
        }
        item { SectionTitle("Estado de resultados del mes") }
        item {
            KlsCard {
                KeyValue("Ventas (${m.servicios} servicios)", Fmt.money(m.ventas))
                KeyValue("(–) Materiales", Fmt.money(m.insumos))
                KeyValue("(–) Descuentos y otros (${b.s.variableCostPct} %)", Fmt.money(m.variables))
                KeyValue("= Margen de contribución", Fmt.money(m.contribucion))
                KeyValue("(–) Gastos fijos", Fmt.money(m.fijos))
                KeyValue("(–) Otros gastos del mes", Fmt.money(m.otrosGastos))
                HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 4.dp))
                KeyValue("Te queda (utilidad = tu sueldo)", Fmt.money(m.utilidad), if (m.utilidad >= 0) Kls.OkTexto else Kls.NoTexto)
                KeyValue("Propinas (aparte)", Fmt.money(m.propinas))
            }
        }
        item { SectionTitle("Cómo repartir la utilidad") }
        item {
            KlsCard {
                Text("1. Tu sueldo (el mismo día cada mes)", color = Kls.Azul)
                KeyValue("Excedente sobre la meta", Fmt.money(excedente))
                Text("   50 % reinversión (fase B, cursos): ${Fmt.money(excedente * 0.5)}", fontSize = 13.sp)
                Text("   30 % reserva (hasta 3 meses de fijos): ${Fmt.money(excedente * 0.3)}", fontSize = 13.sp)
                Text("   20 % impuestos y legales: ${Fmt.money(excedente * 0.2)}", fontSize = 13.sp)
            }
        }
        item { InfoBox(BoxKind.NOTA, "No mezcles las platas", "Una cuenta (o Nequi/Daviplata) solo para Kalesa. Todo lo del salón entra y sale de ahí; tú te pagas un sueldo fijo.") }
        item { SectionTitle("Simulador") }
        item {
            KlsCard {
                OutlinedTextField(sdia, { sdia = it }, label = { Text("Servicios al día") }, singleLine = true, colors = klsFieldColors())
                Text("Si haces ${sdia.ifBlank { "0" }} servicios al día con un ticket de ${Fmt.money(ticket)}", fontSize = 13.sp, color = Kls.Gris)
                KeyValue("Ventas del mes", Fmt.money(simVentas))
                KeyValue("Te quedaría", Fmt.money(simUtil), if (simUtil >= b.s.profitGoal) Kls.OkTexto else Kls.Texto)
                Text(if (simUtil >= b.s.profitGoal) "✓ Cumples la meta" else "Aún no llegas a la meta de ${Fmt.money(b.s.profitGoal)}", fontSize = 13.sp)
            }
        }
        item { SectionTitle("Utilidad de los últimos 12 meses") }
        item { BarChart(ultimos.map { (mes, u) -> Bar(mes.monthValue.toString(), u.coerceAtLeast(0).toFloat(), if (u >= 0) Kls.Azul else Kls.NoTexto) }) }
        item { SectionTitle("Gastos fijos mensuales") }
        items(b.fixed, key = { "f${it.id}" }) { f ->
            KlsCard {
                Row { Text(f.concept, Modifier.weight(1f), color = Kls.Azul); Text(Fmt.money(f.monthly)) }
                Text(f.type, color = Kls.Gris, fontSize = 12.sp)
                Row {
                    TextButton(onClick = { fijoEdit = f }) { Text("Editar", color = Kls.Azul) }
                    TextButton(onClick = { borrarF = f }) { Text("Borrar", color = Kls.NoTexto) }
                }
            }
        }
        item { KeyValue("Total gastos fijos", Fmt.money(fijos)) }
        item { Button(onClick = { fijoForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Nuevo gasto fijo") } }
        item { SectionTitle("Otros gastos de ${Fmt.month(ym)}") }
        item { Text("Gastos puntuales que no son materiales de servicios ni gastos fijos (pauta extra, una reparación, un curso…).", color = Kls.Gris, fontSize = 12.sp) }
        items(gastosMes, key = { "g${it.id}" }) { g ->
            KlsCard {
                Row { Text(g.concept, Modifier.weight(1f), color = Kls.Azul); Text(Fmt.money(g.amount)) }
                Text("${g.category} · ${Fmt.day(g.day)}", color = Kls.Gris, fontSize = 12.sp)
                Row {
                    TextButton(onClick = { gastoEdit = g }) { Text("Editar", color = Kls.Azul) }
                    TextButton(onClick = { borrarG = g }) { Text("Borrar", color = Kls.NoTexto) }
                }
            }
        }
        item { Button(onClick = { gastoForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Nuevo gasto") } }
    }

    if (fijoForm || fijoEdit != null) {
        val f = fijoEdit
        FormDialog(if (f == null) "Nuevo gasto fijo" else "Editar gasto fijo", listOf(
            FieldSpec("concepto", "Concepto", f?.concept.orEmpty(), required = true),
            FieldSpec("monto", "Valor mensual", (f?.monthly ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("tipo", "Tipo", f?.type ?: TIPOS_FIJO[0], FieldType.SELECT, TIPOS_FIJO),
            FieldSpec("notas", "Notas", f?.notes.orEmpty(), FieldType.MULTILINE)
        ), { fijoForm = false; fijoEdit = null }) { v ->
            gF(f, (f ?: FixedCostEntity(concept = "", monthly = 0)).copy(
                concept = v["concepto"].orEmpty().trim(), monthly = Fmt.parseLong(v["monto"].orEmpty()),
                type = v["tipo"].orEmpty(), notes = v["notas"].orEmpty()))
        }
    }
    if (gastoForm || gastoEdit != null) {
        val g = gastoEdit
        FormDialog(if (g == null) "Nuevo gasto" else "Editar gasto", listOf(
            FieldSpec("concepto", "Concepto", g?.concept.orEmpty(), required = true),
            FieldSpec("monto", "Valor", (g?.amount ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("cat", "Categoría", g?.category ?: CATS_GASTO.last(), FieldType.SELECT, CATS_GASTO),
            FieldSpec("fecha", "Fecha", Fmt.day(g?.day ?: com.klsbeauty.app.Reloj.hoy().toEpochDay()), FieldType.DATE)
        ), { gastoForm = false; gastoEdit = null }) { v ->
            gG(g, (g ?: ExpenseEntity(day = 0, concept = "", amount = 0)).copy(
                concept = v["concepto"].orEmpty().trim(), amount = Fmt.parseLong(v["monto"].orEmpty()),
                category = v["cat"].orEmpty(), day = Fmt.parseDay(v["fecha"].orEmpty()) ?: com.klsbeauty.app.Reloj.hoy().toEpochDay()))
        }
    }
    borrarF?.let { f -> BorrarDialog("este gasto fijo", { borrarF = null }) { mo -> scope.launch { c.repo.borrar(Tablas.gastosFijos, f, mo) } } }
    borrarG?.let { g -> BorrarDialog("este gasto", { borrarG = null }) { mo -> scope.launch { c.repo.borrar(Tablas.gastos, g, mo) } } }
}
