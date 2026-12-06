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
import com.klsbeauty.app.data.db.LaborRefEntity
import com.klsbeauty.app.data.db.MarketPriceEntity
import com.klsbeauty.app.data.db.StaffEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

private val MODELOS = listOf("Comisión", "Salario", "Salario + comisión", "Arriendo de puesto")

@Composable
fun TeamScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var nuevo by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<StaffEntity?>(null) }
    var borrar by remember { mutableStateOf<StaffEntity?>(null) }
    val guardar = rememberGuardar(c, Tablas.equipo)
    val ym = java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())
    val m = b.month(ym)
    val costo = Metrics.employeeCost(b.s)
    val ticketPromedio = if (m.ticket > 0) m.ticket else 100_000.0

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Cuando crezcas", "Equipo") }
            item { SectionTitle("Tu equipo") }
            if (b.staff.isEmpty()) item { EmptyState("Por ahora trabajas tú sola. Cuando contrates, agrégala aquí para calcular sus comisiones.") }
            items(b.staff, key = { it.id }) { p ->
                val suyas = b.visits.filter { it.staffId == p.id && java.time.YearMonth.from(LocalDate.ofEpochDay(it.day)) == ym }
                val ventas = suyas.sumOf { it.price }
                val pagar = when (p.model) {
                    "Comisión" -> ventas * p.commissionPct / 100
                    "Salario" -> p.baseSalary
                    "Salario + comisión" -> p.baseSalary + ventas * p.commissionPct / 100
                    else -> 0L
                }
                KlsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Tag(if (p.active) "Activa" else "Inactiva", if (p.active) TagKind.OK else TagKind.NEUTRA)
                    }
                    Text(p.model + if (p.model.contains("omisión")) " · ${p.commissionPct} %" else "", color = Kls.Gris, fontSize = 13.sp)
                    Text("Este mes: ${suyas.size} servicios · ${Fmt.money(ventas)}", fontSize = 13.sp)
                    if (p.model == "Arriendo de puesto") Text("Te paga de arriendo: ${Fmt.money(p.chairRentWeekly * 4)}", fontSize = 13.sp)
                    else Text("A pagarle: ${Fmt.money(pagar)}", fontSize = 13.sp)
                    Row {
                        TextButton(onClick = { editando = p }) { Text("Editar", color = Kls.Azul) }
                        TextButton(onClick = { borrar = p }) { Text("Borrar", color = Kls.NoTexto) }
                    }
                }
            }
            item { InfoBox(BoxKind.NOTA, "Contrato realidad", "Si una persona trabaja con horario, órdenes y pago periódico, la ley lo considera empleo aunque el papel diga otra cosa. Habla con un contador o abogado antes de escoger el modelo.") }
            item { SectionTitle("Costo real de una empleada (salario mínimo ${Fmt.money(b.s.smmlv)})") }
            item {
                KlsCard {
                    costo.forEach { (k, v) -> KeyValue(k, Fmt.money(v)) }
                    HorizontalDivider(color = Kls.Linea, modifier = Modifier.padding(vertical = 4.dp))
                    KeyValue("Costo mensual total", Fmt.money(costo.sumOf { it.second }))
                    Text("Salud: el empleador suele estar exonerado si cumple requisitos (consúltalo).", color = Kls.Gris, fontSize = 12.sp)
                }
            }
            item {
                val pct = b.s.commissionPct
                Text("A comisión del $pct %: en un servicio de ${Fmt.money(ticketPromedio)} ella gana ${Fmt.money(ticketPromedio * pct / 100)} y a Kalesa le quedan ${Fmt.money(ticketPromedio * (100 - pct) / 100)}.", color = Kls.Gris, fontSize = 13.sp)
            }
            item { Text("Contrata cuando la ocupación pase del 80 % dos meses seguidos (este mes: ${Fmt.pct(m.ocupacion)}). Una empleada de salario mínimo cuesta en realidad ${Fmt.money(costo.sumOf { it.second })} al mes.", color = Kls.Gris, fontSize = 13.sp) }
            item { SectionTitle("Cómo escoger y entrenar") }
            item {
                KlsCard {
                    listOf("Prueba técnica cronometrada (semipermanente y polygel).", "Que conozca y firme el manual de bioseguridad.",
                        "Estándar Kalesa: bienvenida, ficha, foto y próxima cita.", "Periodo de prueba por escrito.",
                        "Metas claras: servicios por día, calificación y retorno de clientas.").forEach { Text("• $it", fontSize = 13.sp) }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Nueva persona") { nuevo = true } }
    }
    if (nuevo || editando != null) {
        val p = editando
        FormDialog(if (p == null) "Nueva persona" else "Editar", listOf(
            FieldSpec("nombre", "Nombre", p?.name.orEmpty(), required = true),
            FieldSpec("tel", "Teléfono", p?.phone.orEmpty(), FieldType.PHONE),
            FieldSpec("modelo", "Modelo de pago", p?.model ?: MODELOS[0], FieldType.SELECT, MODELOS),
            FieldSpec("pct", "% de comisión", (p?.commissionPct ?: b.s.commissionPct).toString(), FieldType.INT),
            FieldSpec("salario", "Salario base mensual", (p?.baseSalary ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("arriendo", "Arriendo de puesto (semanal)", (p?.chairRentWeekly ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("inicio", "Fecha de ingreso", p?.startDay?.let { Fmt.day(it) }.orEmpty(), FieldType.DATE),
            FieldSpec("activa", "Activa", (p?.active ?: true).toString(), FieldType.SWITCH),
            FieldSpec("notas", "Notas", p?.notes.orEmpty(), FieldType.MULTILINE)
        ), { nuevo = false; editando = null }) { f ->
            guardar(p, (p ?: StaffEntity(name = "")).copy(
                name = f["nombre"].orEmpty().trim(), phone = f["tel"].orEmpty(), model = f["modelo"].orEmpty(),
                commissionPct = f["pct"]?.toIntOrNull() ?: 0, baseSalary = Fmt.parseLong(f["salario"].orEmpty()),
                chairRentWeekly = Fmt.parseLong(f["arriendo"].orEmpty()), startDay = Fmt.parseDay(f["inicio"].orEmpty()),
                active = f["activa"] == "true", notes = f["notas"].orEmpty()))
        }
    }
    borrar?.let { p -> BorrarDialog("a esta persona", { borrar = null }) { mo -> scope.launch { c.repo.borrar(Tablas.equipo, p, mo) } } }
}

@Composable
fun MarketScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val precios by rememberFlow(emptyList<MarketPriceEntity>()) { c.repo.market.prices() }
    val sueldos by rememberFlow(emptyList<LaborRefEntity>()) { c.repo.market.labor() }
    var precioForm by remember { mutableStateOf(false) }
    var precioEdit by remember { mutableStateOf<MarketPriceEntity?>(null) }
    var borrarP by remember { mutableStateOf<MarketPriceEntity?>(null) }
    var sueldoForm by remember { mutableStateOf(false) }
    var sueldoEdit by remember { mutableStateOf<LaborRefEntity?>(null) }
    var borrarS by remember { mutableStateOf<LaborRefEntity?>(null) }
    val gP = rememberGuardar(c, Tablas.precios)
    val gS = rememberGuardar(c, Tablas.sueldos)
    val OTRO = "— Otro —"

    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageHeader("Tu entorno", "Mercado") }
        item { Text("Cada 3 meses visita o escribe a 5 salones como cliente incógnito (${"mercado"}).", color = Kls.Gris, fontSize = 13.sp) }
        item { Text("Anota aquí cada precio que veas: la app lo compara con tu precio.", color = Kls.Gris, fontSize = 13.sp) }
        item { Text("Las referencias iniciales son de listados públicos de otras ciudades (oct. 2026); Santa Marta puede estar un poco por debajo.", color = Kls.Gris, fontSize = 12.sp) }
        item { SectionTitle("Precios de la competencia") }
        items(precios, key = { "p${it.id}" }) { p ->
            val mio = b.serviceMap[p.serviceId]
            KlsCard {
                Row { Text(p.observed, Modifier.weight(1f), color = Kls.Azul); Text(Fmt.money(p.price)) }
                Text("${p.source} · ${p.city} · ${p.date}", color = Kls.Gris, fontSize = 12.sp)
                if (mio != null) Text("Tu ${mio.name}: ${Fmt.money(mio.price)}", color = Kls.Gris, fontSize = 12.sp)
                Row {
                    TextButton(onClick = { precioEdit = p }) { Text("Editar", color = Kls.Azul) }
                    TextButton(onClick = { borrarP = p }) { Text("Borrar", color = Kls.NoTexto) }
                }
            }
        }
        item { Button(onClick = { precioForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Precio observado") } }
        item { SectionTitle("Sueldos de referencia (mano de obra)") }
        item { Text("Salario mínimo 2026: ${Fmt.money(b.s.smmlv)} + ${Fmt.money(b.s.transportAid)} de auxilio de transporte.", color = Kls.Gris, fontSize = 13.sp) }
        items(sueldos, key = { "s${it.id}" }) { s ->
            KlsCard {
                Row { Text(s.role, Modifier.weight(1f), color = Kls.Azul); Text("${Fmt.money(s.payMin)} – ${Fmt.money(s.payMax)}") }
                Text("${s.mode} · ${s.city} · ${s.year} · ${s.source}", color = Kls.Gris, fontSize = 12.sp)
                Row {
                    TextButton(onClick = { sueldoEdit = s }) { Text("Editar", color = Kls.Azul) }
                    TextButton(onClick = { borrarS = s }) { Text("Borrar", color = Kls.NoTexto) }
                }
            }
        }
        item { Button(onClick = { sueldoForm = true }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Referencia de sueldo") } }
    }
    if (precioForm || precioEdit != null) {
        val p = precioEdit
        val nombres = listOf(OTRO) + b.services.map { it.name }
        FormDialog(if (p == null) "Precio observado" else "Editar precio", listOf(
            FieldSpec("servicio", "Equivale a mi servicio", b.serviceMap[p?.serviceId]?.name ?: OTRO, FieldType.SELECT, nombres),
            FieldSpec("obs", "Servicio tal como lo vi", p?.observed.orEmpty(), required = true),
            FieldSpec("precio", "Precio", (p?.price ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("fuente", "Salón o fuente", p?.source.orEmpty()),
            FieldSpec("ciudad", "Ciudad / barrio", p?.city ?: "Santa Marta"),
            FieldSpec("fecha", "Fecha (AAAA-MM)", p?.date ?: java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy()).toString())
        ), { precioForm = false; precioEdit = null }) { f ->
            gP(p, (p ?: MarketPriceEntity(date = "", city = "", source = "", observed = "", price = 0)).copy(
                serviceId = b.services.firstOrNull { it.name == f["servicio"] }?.id, observed = f["obs"].orEmpty().trim(),
                price = Fmt.parseLong(f["precio"].orEmpty()), source = f["fuente"].orEmpty(), city = f["ciudad"].orEmpty(), date = f["fecha"].orEmpty()))
        }
    }
    if (sueldoForm || sueldoEdit != null) {
        val s = sueldoEdit
        FormDialog(if (s == null) "Referencia de sueldo" else "Editar referencia", listOf(
            FieldSpec("cargo", "Cargo", s?.role ?: "Manicurista", required = true),
            FieldSpec("ciudad", "Ciudad", s?.city ?: "Santa Marta"),
            FieldSpec("modo", "Modalidad", s?.mode ?: "Tiempo completo"),
            FieldSpec("min", "Pago mínimo", (s?.payMin ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("max", "Pago máximo", (s?.payMax ?: 0L).toString(), FieldType.MONEY),
            FieldSpec("anio", "Año", s?.year ?: com.klsbeauty.app.Reloj.hoy().year.toString()),
            FieldSpec("fuente", "Fuente", s?.source.orEmpty())
        ), { sueldoForm = false; sueldoEdit = null }) { f ->
            gS(s, (s ?: LaborRefEntity(year = "", city = "", role = "", mode = "", payMin = 0, payMax = 0, source = "")).copy(
                role = f["cargo"].orEmpty().trim(), city = f["ciudad"].orEmpty(), mode = f["modo"].orEmpty(),
                payMin = Fmt.parseLong(f["min"].orEmpty()), payMax = Fmt.parseLong(f["max"].orEmpty()),
                year = f["anio"].orEmpty(), source = f["fuente"].orEmpty()))
        }
    }
    borrarP?.let { p -> BorrarDialog("este precio", { borrarP = null }) { m -> scope.launch { c.repo.borrar(Tablas.precios, p, m) } } }
    borrarS?.let { s -> BorrarDialog("esta referencia", { borrarS = null }) { m -> scope.launch { c.repo.borrar(Tablas.sueldos, s, m) } } }
}
