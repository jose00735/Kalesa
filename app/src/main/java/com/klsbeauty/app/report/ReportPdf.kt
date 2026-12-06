package com.klsbeauty.app.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.klsbeauty.app.R
import com.klsbeauty.app.data.Accion
import com.klsbeauty.app.data.db.*
import com.klsbeauty.app.domain.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** Informes en PDF (hojas carta-A4 de 595×842 pt) con la identidad de Kalesa. */
object ReportPdf {
    private const val W = 595
    private const val H = 842
    private const val M = 40f

    private val ARENA = Color.parseColor("#F1E9DF")
    private val LINEA = Color.parseColor("#E6DACB")
    private val ORO_CLARO = Color.parseColor("#BC8743")
    private val ORO = Color.parseColor("#8A6324")
    private val ORO_BRILLO = Color.parseColor("#F2D68F")
    private val AZUL = Color.parseColor("#133551")
    private val BEIGE = Color.parseColor("#E3D0BF")
    private val TEXTO = Color.parseColor("#1E2A3C")
    private val GRIS = Color.parseColor("#6E6458")
    private val OK = Color.parseColor("#2F6540")

    /** Dónde se dibuja cada hoja: un PDF real o mapas de bits (vista previa). */
    interface Hojas {
        fun empezar(numero: Int): Canvas
        fun terminar()
    }

    class HojasPdf(val doc: PdfDocument) : Hojas {
        private var page: PdfDocument.Page? = null
        override fun empezar(numero: Int): Canvas {
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W, H, numero).create())
            page = p
            return p.canvas
        }
        override fun terminar() {
            page?.let { doc.finishPage(it) }
            page = null
        }
    }

    class HojasBitmap(private val k: Float = 1.5f) : Hojas {
        val paginas = ArrayList<Bitmap>()
        override fun empezar(numero: Int): Canvas {
            val b = Bitmap.createBitmap((W * k).toInt(), (H * k).toInt(), Bitmap.Config.ARGB_8888)
            paginas.add(b)
            return Canvas(b).also { it.scale(k, k) }
        }
        override fun terminar() {}
    }

    class InformeData(
        val base: ReportData,
        val appointments: List<AppointmentEntity>,
        val investment: List<InvestmentEntity>,
        val staff: List<StaffEntity>,
        val cambios: List<ChangeEntity>,
        val areaDe: (String) -> String,
        val backup: String,
        val generado: Long
    )

    private class Ctx(val hojas: Hojas, val ctx: Context, val title: String) {
        var abierta = false
        lateinit var c: Canvas
        var y = 0f
        var n = 0
        val lora: Typeface = ResourcesCompat.getFont(ctx, R.font.cormorant_bold) ?: Typeface.SERIF
        val poppins: Typeface = ResourcesCompat.getFont(ctx, R.font.jost_regular) ?: Typeface.SANS_SERIF
        val poppinsBold: Typeface = ResourcesCompat.getFont(ctx, R.font.jost_semibold) ?: Typeface.DEFAULT_BOLD
        val firma: Typeface = ResourcesCompat.getFont(ctx, R.font.pinyon_script) ?: Typeface.SERIF
    }

    private fun paint(color: Int, size: Float, tf: Typeface, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = tf
            textAlign = align
        }

    private fun corona(c: Canvas, cx: Float, cy: Float, k: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        c.save()
        c.translate(cx, cy)
        c.scale(k, k)
        val path = Path().apply {
            moveTo(-60f, 26f); lineTo(-70f, -30f); lineTo(-34f, -2f); lineTo(0f, -46f)
            lineTo(34f, -2f); lineTo(70f, -30f); lineTo(60f, 26f); close()
        }
        c.drawPath(path, p)
        c.drawRoundRect(RectF(-62f, 34f, 62f, 48f), 7f, 7f, p)
        c.drawCircle(-70f, -38f, 9f, p)
        c.drawCircle(0f, -56f, 10f, p)
        c.drawCircle(70f, -38f, 9f, p)
        c.restore()
    }

    private fun oroShader(x0: Float, y0: Float, x1: Float, y1: Float) = LinearGradient(
        x0, y0, x1, y1,
        intArrayOf(
            Color.parseColor("#8A5F22"), Color.parseColor("#C9963F"), Color.parseColor("#F2D68F"),
            Color.parseColor("#BC8743"), Color.parseColor("#7A531B")
        ),
        floatArrayOf(0f, 0.32f, 0.52f, 0.76f, 1f), Shader.TileMode.CLAMP
    )

    private fun newPage(x: Ctx) {
        if (x.abierta) x.hojas.terminar()
        x.n++
        x.c = x.hojas.empezar(x.n)
        x.abierta = true
        val c = x.c
        c.drawColor(-1)
        c.drawRect(0f, 0f, 595f, 76f, Paint().apply {
            shader = RadialGradient(
                178.5f, 10f, 476f,
                intArrayOf(Color.parseColor("#2C5078"), AZUL, Color.parseColor("#0A1D31")),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        })
        c.drawRect(0f, 76f, 595f, 78f, Paint().apply { shader = oroShader(0f, 0f, 595f, 0f) })
        corona(c, 44f, 36f, 0.2f, ORO_BRILLO)
        c.drawText("Kalesa", 62f, 44f, paint(ORO_BRILLO, 30f, x.firma).apply { shader = oroShader(62f, 14f, 160f, 46f) })
        c.drawText("BELLEZA INTEGRAL", 64f, 60f, paint(BEIGE, 6.5f, x.lora).apply { letterSpacing = 0.35f })
        c.drawText(x.title.uppercase(Locale.ROOT), 555f, 44f, paint(BEIGE, 9f, x.poppins, Paint.Align.RIGHT).apply { letterSpacing = 0.18f })
        c.drawLine(M, 810f, 555f, 810f, Paint().apply { color = LINEA; strokeWidth = 0.8f })
        c.drawText(x.n.toString(), 555f, 824f, paint(ORO, 9f, x.poppinsBold, Paint.Align.RIGHT))
        c.drawText("Informe generado con la app Kalesa · Belleza Integral", M, 824f, paint(GRIS, 8f, x.poppins))
        x.y = 100f
    }

    private fun ensure(x: Ctx, space: Float) {
        if (x.y + space > 792f) newPage(x)
    }

    private fun section(x: Ctx, t: String) {
        ensure(x, 60f)
        x.y += 10f
        x.c.drawRect(M, x.y - 5f, 52f, x.y - 4f, Paint().apply { color = ORO_CLARO })
        x.c.drawText(t, 58f, x.y, paint(AZUL, 16f, x.lora))
        x.y += 6f
        x.c.drawRect(M, x.y, 555f, x.y + 2f, Paint().apply { color = LINEA })
        x.y += 18f
    }

    private fun row(x: Ctx, k: String, v: String, bold: Boolean = false, color: Int = TEXTO) {
        ensure(x, 18f)
        x.c.drawText(k, 46f, x.y, paint(if (bold) AZUL else TEXTO, 10.5f, if (bold) x.poppinsBold else x.poppins))
        x.c.drawText(v, 549f, x.y, paint(color, 10.5f, if (bold) x.poppinsBold else x.poppins, Paint.Align.RIGHT))
        x.y += 17f
    }

    private fun text(x: Ctx, t: String, color: Int = GRIS, size: Float = 9.5f) {
        val p = paint(color, size, x.poppins)
        var linea = ""
        for (palabra in t.split(" ")) {
            val prueba = if (linea.isEmpty()) palabra else "$linea $palabra"
            if (p.measureText(prueba) > 503f) {
                ensure(x, 14f)
                x.c.drawText(linea, 46f, x.y, p)
                x.y += 13f
                linea = palabra
            } else linea = prueba
        }
        if (linea.isNotEmpty()) {
            ensure(x, 14f)
            x.c.drawText(linea, 46f, x.y, p)
            x.y += 13f
        }
    }

    private fun kpis(x: Ctx, items: List<Pair<String, String>>) {
        ensure(x, 70f)
        val w = (515f - (items.size - 1) * 8f) / items.size
        items.forEachIndexed { i, (k, v) ->
            val l = i * (w + 8f) + M
            val r = RectF(l, x.y, l + w, x.y + 56f)
            x.c.drawRoundRect(r, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ARENA })
            x.c.drawRoundRect(r, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = LINEA; style = Paint.Style.STROKE; strokeWidth = 1f
            })
            x.c.drawText(k, l + 8f, x.y + 18f, paint(GRIS, 8.5f, x.poppins))
            x.c.drawText(v, l + 8f, x.y + 42f, paint(AZUL, 15f, x.lora))
        }
        x.y += 70f
    }

    private fun bars(x: Ctx, data: List<Pair<String, Double>>, goal: Double) {
        ensure(x, 150f)
        val y0 = x.y
        val tope = maxOf(data.maxOfOrNull { it.second } ?: 0.0, goal) * 1.15
        val ancho = 515f / data.size
        data.forEachIndexed { i, (nombre, valor) ->
            val alto = if (tope > 0.0) (110f * (valor.coerceAtLeast(0.0) / tope)).toFloat() else 0f
            val l = i * ancho + M + 0.2f * ancho
            val base = y0 + 110f
            x.c.drawRoundRect(
                RectF(l, base - alto, l + 0.6f * ancho, base), 6f, 6f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (valor >= goal) OK else ORO }
            )
            x.c.drawText(nombre, l + 0.3f * ancho, base + 14f, paint(GRIS, 8f, x.poppins, Paint.Align.CENTER))
        }
        if (tope > 0.0) {
            val yMeta = ((y0 + 110f) - 110f * (goal / tope)).toFloat()
            x.c.drawLine(M, yMeta, 555f, yMeta, Paint().apply {
                color = AZUL; strokeWidth = 1f; pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
            })
        }
        x.y = y0 + 110f + 30f
    }

    private fun drawCell(x: Ctx, s: String, l: Float, r: Float, y: Float, p: Paint, derecha: Boolean) {
        val max = (r - l) - 6f
        var t = s
        if (p.measureText(t) > max) {
            while (t.isNotEmpty() && p.measureText("$t…") > max) t = t.dropLast(1)
            t = "$t…"
        }
        if (derecha) x.c.drawText(t, r - 3f, y, Paint(p).apply { textAlign = Paint.Align.RIGHT })
        else x.c.drawText(t, l + 3f, y, p)
    }

    private fun tablaCabecera(x: Ctx, headers: List<String>, cols: List<Float>, p: Paint, derecha: Set<Int>) {
        ensure(x, M)
        x.c.drawRect(M, x.y - 11f, 555f, x.y + 5f, Paint().apply { color = ORO })
        headers.forEachIndexed { i, h -> drawCell(x, h, cols[i], cols[i + 1], x.y, p, i in derecha) }
        x.y += 16f
    }

    private fun tabla(x: Ctx, headers: List<String>, widths: List<Float>, derecha: Set<Int>, rows: List<List<String>>) {
        val cols = widths.runningFold(M) { acc, w -> acc + w * 515f }
        val pCab = paint(-1, 8f, x.poppinsBold)
        val pCel = paint(TEXTO, 8.2f, x.poppins)
        tablaCabecera(x, headers, cols, pCab, derecha)
        rows.forEachIndexed { i, fila ->
            if (x.y + 14f > 792f) {
                newPage(x)
                tablaCabecera(x, headers, cols, pCab, derecha)
            }
            if (i % 2 == 1) x.c.drawRect(M, x.y - 10f, 555f, x.y + 4f, Paint().apply { color = Color.parseColor("#FAF6F0") })
            fila.forEachIndexed { j, celda -> drawCell(x, celda, cols[j], cols[j + 1], x.y, pCel, j in derecha) }
            x.y += 14f
        }
        if (rows.isEmpty()) text(x, "Sin registros.")
        x.y += 6f
    }

    /** Cierre del mes: estado de resultados, tendencia, servicios, retención y pendientes. */
    fun generate(ctx: Context, d: ReportData, ym: YearMonth): File {
        val doc = PdfDocument()
        val x = Ctx(HojasPdf(doc), ctx, "CIERRE DE ${Fmt.month(ym).uppercase(Locale.ROOT)}")
        val servicios = d.services.associateBy { it.id }
        val mes = Metrics.month(ym, d.visits, servicios, d.fixed, d.expenses, d.s, d.activeStaff)
        val mcPct = if (mes.ventas > 0) mes.mcPct else Metrics.catalogMarginPct(d.services, d.s.variableCostPct)
        val fijos = mes.fijos + mes.otrosGastos
        val hoy = if (ym == java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())) com.klsbeauty.app.Reloj.hoy() else ym.atEndOfMonth()
        newPage(x)
        x.c.drawText("Cierre de ${Fmt.month(ym)}", 297.5f, x.y + 6f, paint(AZUL, 24f, x.lora, Paint.Align.CENTER))
        x.y += 34f
        kpis(x, listOf("Ventas" to Fmt.money(mes.ventas), "Te quedó" to Fmt.money(mes.utilidad), "Servicios" to mes.servicios.toString()))
        kpis(x, listOf("Ticket promedio" to Fmt.money(mes.ticket), "Ocupación" to Fmt.pct(mes.ocupacion), "Clientas nuevas" to mes.clientasNuevas.toString()))
        section(x, "Estado de resultados")
        row(x, "Ventas", Fmt.money(mes.ventas), true)
        row(x, "(–) Materiales", Fmt.money(-mes.insumos))
        row(x, "(–) Descuentos y otros (${d.s.variableCostPct} %)", Fmt.money(-mes.variables))
        row(x, "(–) Gastos fijos", Fmt.money(-mes.fijos))
        row(x, "(–) Otros gastos", Fmt.money(-mes.otrosGastos))
        row(x, "Utilidad (tu sueldo)", Fmt.money(mes.utilidad), true, if (mes.utilidad >= d.s.profitGoal) OK else ORO)
        row(x, "Meta de utilidad", Fmt.money(d.s.profitGoal))
        row(x, "Punto de equilibrio", Fmt.money(Metrics.breakEven(fijos, mcPct)))
        row(x, "Ventas necesarias para la meta", Fmt.money(Metrics.salesForGoal(fijos, d.s.profitGoal, mcPct)))
        section(x, "Utilidad de los últimos 6 meses")
        bars(x, (5 downTo 0).map { k ->
            val m = ym.minusMonths(k.toLong())
            m.month.getDisplayName(TextStyle.SHORT, Locale("es", "CO")) to
                Metrics.month(m, d.visits, servicios, d.fixed, d.expenses, d.s, d.activeStaff).utilidad.toDouble()
        }, d.s.profitGoal.toDouble())
        section(x, "Servicios más vendidos")
        val ini = ym.atDay(1).toEpochDay()
        val fin = ym.atEndOfMonth().toEpochDay()
        d.visits.filter { it.day in ini..fin }.groupBy { it.serviceId }
            .map { (id, v) -> (servicios[id]?.name ?: "—") to v }
            .sortedByDescending { (_, v) -> v.sumOf { it.price } }
            .take(8)
            .forEach { (n, v) -> row(x, "$n (${v.size})", Fmt.money(v.sumOf { it.price })) }
        val ret = Metrics.retention(d.clients, d.visits, d.s.retentionMonths, hoy)
        section(x, "Retención (${d.s.retentionMonths} meses vs. ${d.s.retentionMonths} anteriores)")
        if (ret.base > 0) {
            row(x, "GRR (meta 75 %)", Fmt.pct(ret.grr), true)
            row(x, "NRR (meta 100 %)", Fmt.pct(ret.nrr), true)
            row(x, "Clientas que no volvieron", "${ret.nLost} de ${ret.nBase}")
            row(x, "Expansión / contracción", "${Fmt.money(ret.expansion)} / ${Fmt.money(-ret.contraction)}")
        } else text(x, "Todavía no hay datos suficientes para calcular GRR y NRR.")
        val stats = Metrics.clientStats(d.clients, d.visits, d.s, hoy)
        section(x, "Clientas para contactar")
        val riesgo = stats.filter { it.status == ClientStatus.RIESGO }
        if (riesgo.isEmpty()) text(x, "No hay clientas en riesgo.")
        riesgo.take(15).forEach { row(x, it.client.name, "${it.daysSince} días sin venir") }
        val cumples = Metrics.birthdays(d.clients, 31, hoy)
        if (cumples.isNotEmpty()) {
            section(x, "Cumpleaños próximos")
            cumples.forEach { (f, c) -> row(x, c.name, "${f.dayOfMonth}/${f.monthValue}") }
        }
        section(x, "Inventario por pedir")
        val pedir = d.products.filter { Metrics.stockStatus(it) != StockStatus.OK }
        if (pedir.isEmpty()) text(x, "Todo el inventario está por encima del mínimo.")
        pedir.forEach {
            row(x, it.name, "${Fmt.num(Metrics.suggestedOrder(it), 1)} ${it.unit} · ${Fmt.money(Metrics.suggestedOrder(it) * it.unitCost)}")
        }
        section(x, "Ruta del negocio")
        row(x, "Tareas completadas", "${d.checklist.count { it.done }} de ${d.checklist.size}")
        text(x, "Escoge una sola mejora para el próximo mes y mídela. Lo que no se mide no mejora.", AZUL, 10f)
        x.hojas.terminar()
        val dir = File(ctx.cacheDir, "reports").also { it.mkdirs() }
        val out = File(dir, "Kalesa_cierre_$ym.pdf")
        FileOutputStream(out).use { doc.writeTo(it) }
        doc.close()
        return out
    }

    /** Informe íntegro del negocio: acompaña a cada backup para ver cómo estaba todo en ese momento. */
    fun informe(ctx: Context, d: InformeData, hojas: Hojas) {
        val base = d.base
        val x = Ctx(hojas, ctx, "INFORME ÍNTEGRO DEL NEGOCIO")
        val servicios = base.services.associateBy { it.id }
        val ym = java.time.YearMonth.from(com.klsbeauty.app.Reloj.hoy())
        val hoy = com.klsbeauty.app.Reloj.hoy()
        val mes = Metrics.month(ym, base.visits, servicios, base.fixed, base.expenses, base.s, base.activeStaff)
        val fmtFecha = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
        val stats = Metrics.clientStats(base.clients, base.visits, base.s, hoy)
        newPage(x)
        x.c.drawText("Estado de ${base.s.businessName}", 297.5f, x.y + 6f, paint(AZUL, 22f, x.lora, Paint.Align.CENTER))
        x.y += 24f
        x.c.drawText(
            "Generado el ${fmtFecha.format(Date(d.generado))} · backup ${d.backup}",
            297.5f, x.y, paint(GRIS, 9f, x.poppins, Paint.Align.CENTER)
        )
        x.y += 22f
        val valorInv = base.products.sumOf { it.stock * it.unitCost }
        kpis(x, listOf(
            "Ventas del mes" to Fmt.money(mes.ventas),
            "Utilidad del mes" to Fmt.money(mes.utilidad),
            "Valor del inventario" to Fmt.money(valorInv)
        ))
        val activas = stats.count { it.status == ClientStatus.ACTIVA }
        val proximas = d.appointments.count { it.startMillis >= d.generado && it.startMillis < d.generado + 1_209_600_000L }
        kpis(x, listOf(
            "Clientas activas" to "$activas de ${base.clients.size}",
            "Citas próximas (14 días)" to proximas.toString(),
            "Cambios (7 días)" to d.cambios.size.toString()
        ))
        text(x, "Este informe acompaña al backup y muestra cómo estaba todo en este momento. Para recuperar los datos se usa el archivo .zip (Ajustes → Restaurar desde un backup).", AZUL, 9f)

        section(x, "Datos del negocio")
        row(x, "Ciudad", base.s.city)
        row(x, "Capital inicial", Fmt.money(base.s.capital))
        row(x, "Meta de utilidad mensual", Fmt.money(base.s.profitGoal))
        row(x, "Costos variables", "${base.s.variableCostPct} % de las ventas")
        row(x, "Salario mínimo / auxilio", "${Fmt.money(base.s.smmlv)} / ${Fmt.money(base.s.transportAid)}")
        row(x, "Días de trabajo · horas productivas", "${base.s.workDaysMonth} · ${base.s.productiveHoursDay} h")
        row(x, "Comisión por defecto", "${base.s.commissionPct} %")

        section(x, "Estado de resultados de ${Fmt.month(ym)} (hasta hoy)")
        row(x, "Ventas (${mes.servicios} servicios)", Fmt.money(mes.ventas), true)
        row(x, "(–) Materiales", Fmt.money(-mes.insumos))
        row(x, "(–) Descuentos y otros", Fmt.money(-mes.variables))
        row(x, "(–) Gastos fijos", Fmt.money(-mes.fijos))
        row(x, "(–) Otros gastos", Fmt.money(-mes.otrosGastos))
        row(x, "Utilidad", Fmt.money(mes.utilidad), true, if (mes.utilidad >= base.s.profitGoal) OK else ORO)

        section(x, "Agenda: próximas citas")
        tabla(
            x, listOf("Fecha y hora", "Clienta", "Servicio", "Estado"), listOf(0.2f, 0.3f, 0.32f, 0.18f), emptySet(),
            d.appointments.filter { it.startMillis >= d.generado - 10_800_000L }.sortedBy { it.startMillis }.take(40).map {
                listOf(
                    fmtFecha.format(Date(it.startMillis)),
                    it.clientName.ifBlank { "Sin nombre" },
                    servicios[it.serviceId]?.name ?: "—",
                    it.status
                )
            }
        )

        section(x, "Clientas (${base.clients.size})")
        tabla(
            x, listOf("Clienta", "WhatsApp", "Visitas", "Ha gastado", "Última", "Estado"),
            listOf(0.27f, 0.17f, 0.09f, 0.16f, 0.15f, 0.16f), setOf(2, 3),
            stats.sortedBy { it.client.name.lowercase(Locale.ROOT) }.map {
                listOf(it.client.name, it.client.phone, it.visits.toString(), Fmt.money(it.total), Fmt.day(it.lastDay), it.status.label)
            }
        )

        section(x, "Ventas de ${Fmt.month(ym)}")
        val inicioMes = ym.atDay(1).toEpochDay()
        val nombres = base.clients.associate { it.id to it.name }
        tabla(
            x, listOf("Fecha", "Servicio", "Clienta", "Precio", "Propina"),
            listOf(0.13f, 0.35f, 0.26f, 0.13f, 0.13f), setOf(3, 4),
            base.visits.filter { it.day >= inicioMes }.sortedBy { it.day }.map {
                listOf(
                    Fmt.day(it.day), servicios[it.serviceId]?.name ?: "—",
                    it.clientId?.let { id -> nombres[id] } ?: "Sin registrar",
                    Fmt.money(it.price), Fmt.money(it.tip)
                )
            }
        )

        section(x, "Servicios y precios")
        tabla(
            x, listOf("Código", "Servicio", "Precio", "Materiales", "Margen", "Min"),
            listOf(0.1f, 0.4f, 0.14f, 0.14f, 0.12f, 0.1f), setOf(2, 3, 4, 5),
            base.services.filter { it.active }.map {
                listOf(
                    it.code, it.name, Fmt.money(it.price), Fmt.money(it.supplyCost),
                    Fmt.pct(Metrics.marginPct(it, base.s.variableCostPct)), it.durationMin.toString()
                )
            }
        )

        section(x, "Inventario completo (valor ${Fmt.money(valorInv)})")
        tabla(
            x, listOf("Código", "Producto", "Stock / mín.", "Costo c/u", "Valor", "Estado"),
            listOf(0.11f, 0.35f, 0.14f, 0.13f, 0.13f, 0.14f), setOf(2, 3, 4),
            base.products.sortedBy { it.code }.map {
                listOf(
                    it.code, it.name, "${Fmt.num(it.stock, 1)} / ${Fmt.num(it.minStock, 1)}",
                    Fmt.money(it.unitCost), Fmt.money(it.stock * it.unitCost), Metrics.stockStatus(it).label
                )
            }
        )

        section(x, "Gastos fijos (${Fmt.money(base.fixed.sumOf { it.monthly })} al mes)")
        tabla(
            x, listOf("Concepto", "Tipo", "Mensual"), listOf(0.55f, 0.25f, 0.2f), setOf(2),
            base.fixed.map { listOf(it.concept, it.type, Fmt.money(it.monthly)) }
        )
        val gastosMes = base.expenses.filter { it.day >= inicioMes }
        if (gastosMes.isNotEmpty()) {
            text(x, "Otros gastos de ${Fmt.month(ym)}:", AZUL, 9.5f)
            tabla(
                x, listOf("Fecha", "Concepto", "Categoría", "Valor"), listOf(0.15f, 0.45f, 0.22f, 0.18f), setOf(3),
                gastosMes.map { listOf(Fmt.day(it.day), it.concept, it.category, Fmt.money(it.amount)) }
            )
        }

        section(x, "Inversión")
        val porComprar = d.investment.filter { !it.alreadyHave }
        row(x, "Comprado", Fmt.money(porComprar.filter { it.purchased }.sumOf { it.unitCost * it.quantity }))
        row(x, "Falta comprar (fase A)", Fmt.money(porComprar.filter { !it.purchased && it.phase == "A" }.sumOf { it.unitCost * it.quantity }))
        row(x, "Fase B (después)", Fmt.money(porComprar.filter { !it.purchased && it.phase == "B" }.sumOf { it.unitCost * it.quantity }))

        if (d.staff.isNotEmpty()) {
            section(x, "Equipo")
            tabla(
                x, listOf("Nombre", "Modelo", "Comisión", "Estado"), listOf(0.4f, 0.3f, 0.15f, 0.15f), setOf(2),
                d.staff.map { listOf(it.name, it.model, "${it.commissionPct} %", if (it.active) "Activa" else "Inactiva") }
            )
        }

        section(x, "Ruta del negocio")
        row(x, "Tareas completadas", "${base.checklist.count { it.done }} de ${base.checklist.size}")
        base.checklist.groupBy { it.stage }.toSortedMap().forEach { (etapa, tareas) ->
            row(x, "Etapa $etapa", "${tareas.count { it.done }} de ${tareas.size}")
        }

        section(x, "Cambios de los últimos 7 días (${d.cambios.size})")
        tabla(
            x, listOf("Fecha", "Área", "Acción", "Qué cambió", "Nota"), listOf(0.17f, 0.14f, 0.12f, 0.33f, 0.24f), emptySet(),
            d.cambios.sortedByDescending { it.at }.map { ch ->
                val nota = ch.nota.ifBlank { if (ch.factura != null) "con factura" else "—" }
                listOf(
                    fmtFecha.format(Date(ch.at)), d.areaDe(ch.tabla), Accion.etiqueta(ch.accion),
                    ch.titulo + (if (ch.deshechoPor != null) " (deshecho)" else ""),
                    nota + (if (ch.factura != null && ch.nota.isNotBlank()) " · con factura" else "")
                )
            }
        )
        hojas.terminar()
    }

    fun informePdf(ctx: Context, d: InformeData, out: File): File {
        val doc = PdfDocument()
        try {
            informe(ctx, d, HojasPdf(doc))
            FileOutputStream(out).use { doc.writeTo(it) }
            return out
        } finally {
            doc.close()
        }
    }
}
