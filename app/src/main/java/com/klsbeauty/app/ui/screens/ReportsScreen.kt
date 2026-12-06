package com.klsbeauty.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.report.ReportData
import com.klsbeauty.app.report.ReportPdf
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun csv(vararg c: Any?) = c.joinToString(",") { "\"" + (it?.toString() ?: "").replace("\"", "\"\"") + "\"" }

@Composable
fun ReportsScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    var ym by remember { mutableStateOf(java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())) }
    var trabajando by remember { mutableStateOf(false) }
    val m = b.month(ym)

    fun abrir(f: File, tipo: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) { toast(ctx, "Instala un lector de PDF para ver el informe") }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeader("Para guardar y compartir", "Reportes PDF")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ym = ym.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, "Anterior") }
            Text(Fmt.month(ym), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
            IconButton(onClick = { ym = ym.plusMonths(1) }) { Icon(Icons.Filled.ChevronRight, "Siguiente") }
        }
        KlsCard {
            Text("Cierre del mes", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
            KeyValue("Ventas", Fmt.money(m.ventas)); KeyValue("Utilidad", Fmt.money(m.utilidad))
            KeyValue("Servicios", m.servicios.toString()); KeyValue("Clientas atendidas", m.clientasAtendidas.toString())
            Button(enabled = !trabajando, onClick = {
                trabajando = true
                scope.launch {
                    val f = withContext(Dispatchers.IO) {
                        ReportPdf.generate(ctx, ReportData(b.s, b.services, b.visits, b.clients, b.fixed, b.expenses, b.products, b.checklist, b.activeStaff), ym)
                    }
                    trabajando = false
                    abrir(f, "application/pdf")
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul), modifier = Modifier.padding(top = 8.dp)) {
                Text(if (trabajando) "Generando…" else "Generar cierre en PDF")
            }
        }
        KlsCard {
            Text("Datos en CSV", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
            Text("Servicios, inventario, clientas y ventas en archivos CSV dentro de un zip, para abrir en Excel.", color = Kls.Gris, fontSize = 13.sp)
            OutlinedButton(onClick = {
                scope.launch {
                    val f = withContext(Dispatchers.IO) {
                        val out = File(File(ctx.cacheDir, "reports").also { it.mkdirs() }, "Kalesa_datos_csv.zip")
                        ZipOutputStream(out.outputStream()).use { z ->
                            fun add(nombre: String, lineas: List<String>) { z.putNextEntry(ZipEntry(nombre)); z.write(("﻿" + lineas.joinToString("\n")).toByteArray()); z.closeEntry() }
                            add("servicios.csv", listOf("id,categoria,servicio,precio_kls,rango_min,rango_max,duracion_min,costo_insumos,recompra_dias,notas") +
                                b.services.map { csv(it.code, it.category, it.name, it.price, it.rangeMin, it.rangeMax, it.durationMin, it.supplyCost, it.rebuyDays, it.notes) })
                            add("inventario.csv", listOf("codigo,producto,categoria,presentacion,unidad,stock_actual,stock_minimo,costo_unitario,rinde_servicios,proveedor,fecha_compra,vence,notas") +
                                b.products.map { csv(it.code, it.name, it.category, it.presentation, it.unit, it.stock, it.minStock, it.unitCost, it.yieldServices, it.supplier, Fmt.day(it.purchaseDay), Fmt.day(it.expiryDay), it.notes) })
                            add("clientes.csv", listOf("id,nombre,whatsapp,primera_visita,como_nos_conocio,linea_favorita,forma_unas,largo,colores_favoritos,estilo,cumpleanos_dd_mm,bebida,preferencia_atencion,cuidados_y_notas,autoriza_datos") +
                                b.clients.map { csv("CL-%03d".format(it.id), it.name, it.phone, Fmt.day(it.firstVisitDay), it.source, it.favoriteLine, it.nailShape, it.nailLength, it.colors, it.style, it.birthday, it.drink, it.attentionPref, it.careNotes, if (it.dataConsent) "si" else "no") })
                            add("ventas.csv", listOf("fecha,cliente_id,servicio_id,precio_cobrado,propina,calificacion,notas") +
                                b.visits.map { csv(Fmt.day(it.day), it.clientId?.let { id -> "CL-%03d".format(id) }, it.serviceId, it.price, it.tip, it.rating, it.notes) })
                        }
                        out
                    }
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip")
                        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir datos").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text("Exportar CSV", color = Kls.Azul) }
        }
    }
}
