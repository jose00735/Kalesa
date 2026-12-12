package com.klsbeauty.app.beta

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.Reloj
import com.klsbeauty.app.Sonda
import com.klsbeauty.app.ai.*
import com.klsbeauty.app.data.Conversaciones
import com.klsbeauty.app.data.Demo
import com.klsbeauty.app.data.db.AppointmentEntity
import com.klsbeauty.app.data.db.ChatMensajeEntity
import com.klsbeauty.app.data.db.ClientEntity
import com.klsbeauty.app.data.db.SolicitudEntity
import com.klsbeauty.app.data.db.VisitEntity
import com.klsbeauty.app.marca.Formato
import com.klsbeauty.app.marca.Lienzo
import com.klsbeauty.app.marca.Marca
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * Prueba beta: simula 15 días de trabajo dentro de la demostración. El reloj salta a cada evento del día, el gerente trabaja
 * con su motor real y otra conversación con el mismo motor hace de dueña. Una bitácora anota todo con la hora simulada
 * y al final queda un .zip para revisar.
 */
object Simulador {
    data class Estado(
        val corriendo: Boolean = false, val progreso: Float = 0f, val fecha: String = "", val paso: String = "",
        val lineas: List<String> = emptyList(), val zip: File? = null, val enDescargas: String? = null,
        val ok: Int = 0, val fallos: Int = 0, val revisar: Int = 0, val error: String? = null
    )

    val estado = MutableStateFlow(Estado())
    /** La pantalla de la prueba se abrió con la combinación de volumen. */
    val pedirPantalla = MutableStateFlow(false)
    @Volatile var corriendo = false; private set
    private var trabajo: Job? = null
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Qué IA hace cada papel en la prueba. Null: lo que esté en Ajustes. */
    data class Motores(val gerente: Motor, val duena: Motor, val anuncios: Motor)

    fun iniciar(ctx: Context, c: AppContainer, dias: Int = 15, motores: Motores? = null) {
        if (corriendo) return
        corriendo = true
        estado.value = Estado(corriendo = true, paso = "Preparando…")
        trabajo = alcance.launch {
            val dir = File(ctx.cacheDir, "beta/" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))).apply { mkdirs() }
            val b = Bitacora(dir) { linea -> estado.value = estado.value.copy(lineas = (estado.value.lineas + linea).takeLast(120)) }
            Sonda.oyente = { tipo, d -> b.evento(tipo, d) }
            // Los motores elegidos para la prueba se ponen en Ajustes mientras corre y al final se devuelven los de antes.
            val original = c.ia.actual()
            try {
                if (motores != null) { c.ia.motorGerente(motores.gerente); c.ia.motorAnuncios(motores.anuncios) }
                b.duena = motores?.duena
                Corrida(ctx.applicationContext, c, b, dias, motores?.duena).correr()
            } catch (e: CancellationException) {
                b.evento("cancelada", "La prueba se canceló a mano")
            } catch (e: Throwable) {
                b.evento("error_fatal", "${e.javaClass.simpleName}: ${e.message}\n${e.stackTraceToString().take(2000)}")
                estado.value = estado.value.copy(error = e.message ?: e.javaClass.simpleName)
            } finally {
                Sonda.oyente = null
                Reloj.real()
                withContext(NonCancellable) {
                    estado.value = estado.value.copy(paso = "Armando el .zip…")
                    val zip = runCatching { b.cerrar(ctx, c) }.getOrNull()
                    runCatching { c.ia.motorGerente(original.gerente); c.ia.motorAnuncios(original.anuncios) }
                    val publico = zip?.let { runCatching { copiarADescargas(ctx, it) }.getOrNull() }
                    estado.value = estado.value.copy(paso = "Dejando la demostración como estaba…")
                    // La prueba deja datos con fechas futuras: se vuelve a cargar la demostración en la fecha real.
                    runCatching { Demo.cargar(c) }
                    corriendo = false
                    estado.value = estado.value.copy(corriendo = false, progreso = 1f, zip = zip, enDescargas = publico,
                        ok = b.cuenta(Veredicto.OK), fallos = b.cuenta(Veredicto.FALLO), revisar = b.cuenta(Veredicto.REVISAR),
                        paso = if (zip != null) "Terminada" else "Terminada, pero no se pudo armar el .zip")
                }
            }
        }
    }

    fun cancelar() { trabajo?.cancel() }

    internal fun avance(p: Float, fecha: LocalDateTime, paso: String) {
        estado.value = estado.value.copy(progreso = p.coerceIn(0f, 1f), paso = paso,
            fecha = fecha.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM · h:mm a", Locale("es", "CO"))))
    }

    private fun copiarADescargas(ctx: Context, zip: File): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, zip.name); put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Kalesa")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return null
        ctx.contentResolver.openOutputStream(uri)?.use { o -> zip.inputStream().use { it.copyTo(o) } }
        return "Descargas/Kalesa/${zip.name}"
    }
}

/** Bitácora de la prueba: todo con la hora simulada y la real, en archivos que van al .zip. */
class Bitacora(private val dir: File, private val enVivo: (String) -> Unit) {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val depuracion = File(dir, "depuracion.jsonl").bufferedWriter()
    private val charla = File(dir, "conversaciones.md").bufferedWriter()
    private val resultados = mutableListOf<Triple<Escenario, Resultado, String>>()
    private val chequeos = mutableListOf<String>()
    val anuncios = File(dir, "anuncios").apply { mkdirs() }
    private val horaF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val corta = DateTimeFormatter.ofPattern("dd/MM HH:mm")
    private var herramientasActuales: MutableList<String>? = null
    /** Motor que hizo de dueña (null: el de anuncios o el del gerente). */
    var duena: Motor? = null

    init { charla.write("# Conversaciones de la prueba beta\n\nHora simulada · quién · qué dijo. Las herramientas que usó el gerente van en cursiva.\n\n") }

    @Synchronized fun evento(tipo: String, detalle: String) {
        val o = JsonObject().apply {
            addProperty("simulada", Reloj.ahoraLocal().format(horaF)); addProperty("real", LocalDateTime.now().format(horaF))
            addProperty("tipo", tipo); addProperty("detalle", detalle)
        }
        depuracion.write(o.toString()); depuracion.newLine(); depuracion.flush()
        if (tipo == "herramienta") herramientasActuales?.add(detalle.substringBefore(' '))
        if (tipo == "herramienta") { charla.write("  _↳ ${detalle.take(220).replace("\n", " ")}_\n\n"); charla.flush() }
        val visible = when (tipo) {
            "herramienta" -> "🔧 " + detalle.substringBefore(' ')
            "ia" -> "🧠 " + detalle.substringBefore(" · ", "").let { detalle.split(" · ").take(3).joinToString(" · ") }
            else -> "$tipo: ${detalle.take(140)}"
        }
        enVivo("${Reloj.ahoraLocal().format(corta)}  $visible")
    }

    fun empezarCaso(): MutableList<String> = mutableListOf<String>().also { herramientasActuales = it }
    fun terminarCaso() { herramientasActuales = null }

    @Synchronized fun dijo(quien: String, texto: String) {
        charla.write("**${Reloj.ahoraLocal().format(corta)} · $quien:** ${texto.trim()}\n\n"); charla.flush()
        enVivo("${Reloj.ahoraLocal().format(corta)}  ${if (quien.startsWith("Gerente")) "👔" else "💅"} ${texto.replace("\n", " ").take(110)}")
    }

    @Synchronized fun titulo(t: String) { charla.write("\n## $t\n\n"); charla.flush(); evento("seccion", t) }

    @Synchronized fun resultado(e: Escenario, r: Resultado, motor: String) {
        resultados += Triple(e, r, motor)
        charla.write("> **${r.v}** — ${r.motivo}\n\n"); charla.flush()
        evento("verificacion", "${e.id}: ${r.v} — ${r.motivo}")
    }

    @Synchronized fun chequeo(ok: Boolean, texto: String) {
        chequeos += (if (ok) "✅ " else "❌ ") + "${Reloj.hoy()} · $texto"
        evento(if (ok) "chequeo_ok" else "chequeo_fallo", texto)
    }

    fun cuenta(v: Veredicto) = resultados.count { it.second.v == v } + if (v == Veredicto.FALLO) chequeos.count { it.startsWith("❌") } else 0

    fun guardarPng(nombre: String, b: Bitmap) = File(anuncios, nombre).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }

    /** Resumen, volcado de tablas y .zip con todo. */
    suspend fun cerrar(ctx: Context, c: AppContainer): File {
        depuracion.close(); charla.close()
        val cfg = c.ia.actual()
        val r = StringBuilder("# Prueba beta · Kalesa ${ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName}\n\n")
        r.append("- Armada: ${LocalDateTime.now().format(horaF)} (hora real)\n- Gerente: ${cfg.gerente.titulo} · Dueña simulada: ${duena?.titulo ?: "la misma de anuncios"} · Anuncios: ${cfg.anuncios.titulo}\n")
        if (cfg.gerente == Motor.GRATIS || cfg.anuncios == Motor.GRATIS) r.append("- Servicios gratis: ${cfg.gratis.conLlave.joinToString { it.servicio.titulo }} · ocultar clientas: ${cfg.gratis.anonimizar}\n")
        r.append("- Intensidad: ${cfg.intensidad.titulo}\n\n")
        r.append("## Banco de preguntas\n\n| Día | Caso | Resultado | Motivo | Motor |\n|---|---|---|---|---|\n")
        resultados.forEach { (e, res, m) -> r.append("| ${e.dia} | ${e.titulo} | **${res.v}** | ${res.motivo.replace("|", "/")} | $m |\n") }
        r.append("\nOK: ${resultados.count { it.second.v == Veredicto.OK }} · FALLO: ${resultados.count { it.second.v == Veredicto.FALLO }} · REVISAR: ${resultados.count { it.second.v == Veredicto.REVISAR }}\n\n")
        r.append("## Chequeos de la app cada día\n\n").append(chequeos.joinToString("\n")).append("\n\n")
        r.append("Archivos: `conversaciones.md` (todo lo hablado), `depuracion.jsonl` (cada evento con hora simulada y real), `tablas/` (cómo quedó la app), `anuncios/` (los anuncios generados).\n")
        File(dir, "resumen.md").writeText(r.toString())
        // Cómo quedó la app al final (antes de restaurar la demostración)
        val t = File(dir, "tablas").apply { mkdirs() }
        fun volcar(n: String, x: Any) = File(t, "$n.json").writeText(gson.toJson(x))
        volcar("solicitudes", c.repo.solicitudes.all().first())
        volcar("citas", c.repo.appointments.all().first().sortedBy { it.startMillis }.takeLast(150))
        volcar("notas_gerente", c.repo.notas.recientes(300))
        volcar("estrategias", c.repo.estrategias.listActivas())
        volcar("planes", c.repo.planes.list())
        volcar("ia_estado", c.ia.gratisActual().let { g -> mapOf("ultimo" to g.ultimo, "uso" to g.uso, "pausas" to g.pausas, "noDisponibles" to g.noDisponibles) })
        val salida = File(ctx.cacheDir, "reports").apply { mkdirs() }
        val zip = File(salida, "Kalesa-beta-${dir.name}.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                z.putNextEntry(ZipEntry(f.relativeTo(dir).path.replace('\\', '/'))); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
        return zip
    }
}

/** Una corrida de la prueba. */
private class Corrida(val ctx: Context, val c: AppContainer, val b: Bitacora, val dias: Int, val motorDuena: Motor? = null) {
    val z: ZoneId = ZoneId.systemDefault()
    lateinit var inicio: LocalDate
    lateinit var banco: List<Escenario>
    var hechos = 0; var total = 1

    fun ms(t: LocalDateTime) = t.atZone(z).toInstant().toEpochMilli()

    suspend fun correr() {
        val cfg = c.ia.actual()
        if (proveedorDePrueba == null && motorUtil(cfg, cfg.gerente, c.ia).let { it == null || it == Motor.NANO })
            throw IaError("No hay ningún motor de IA listo para el gerente (${cfg.gerente.titulo} no está configurado y no hay respaldo)")
        b.titulo("Preparación")
        b.evento("inicio", "Gerente: ${cfg.gerente.titulo} · Dueña: ${motorDuena?.titulo ?: "(como anuncios)"} · Anuncios: ${cfg.anuncios.titulo} · días: $dias")
        Demo.cargar(c)
        c.settings.setDemo(true, c.settings.demoBackup.first())
        sembrar()
        val sv = c.repo.services.list().filter { it.active }
        fun nombre(vararg claves: String) = sv.firstOrNull { s -> claves.all { s.name.contains(it, true) } }?.name
        banco = bancoDePreguntas(
            nombre("manicure", "semi") ?: nombre("manicure") ?: sv.first().name,
            nombre("pedicure", "semi") ?: nombre("pedicure") ?: sv.first().name,
            nombre("ceja") ?: sv.last().name
        ).filter { it.dia <= dias }
        // Empieza mañana a las 7:00 (lo de hoy ya está en la demostración)
        inicio = Reloj.hoy().plusDays(1)
        total = dias * 5 + banco.size
        for (d in 1..dias) dia(d)
    }

    fun avanzar(t: LocalDateTime, paso: String) {
        Reloj.ir(t)
        Simulador.avance(hechos.toFloat() / total, t, paso)
    }

    /** Casos conocidos para el banco de preguntas. */
    suspend fun sembrar() {
        val r = c.repo
        val sv = r.services.list().filter { it.active }
        val unas = sv.firstOrNull { it.name.contains("manicure", true) } ?: sv.first()
        val hoy = Reloj.hoy()
        val perdida = r.clients.upsert(ClientEntity(name = Sembradas.PERDIDA, phone = Sembradas.TEL_PERDIDA, firstVisitDay = hoy.toEpochDay() - 160))
        listOf(146L, 125L, 104L, 83L, 62L).forEach { r.visits.upsert(VisitEntity(clientId = perdida, serviceId = unas.id, day = hoy.toEpochDay() - it, price = unas.price)) }
        val fiel = r.clients.upsert(ClientEntity(name = Sembradas.FIEL, phone = "300 444 5566", firstVisitDay = hoy.toEpochDay() - 90))
        listOf(40L, 19L).forEach { r.visits.upsert(VisitEntity(clientId = fiel, serviceId = unas.id, day = hoy.toEpochDay() - it, price = unas.price)) }
        r.clients.upsert(ClientEntity(name = Sembradas.OTRA, phone = "300 777 8899"))
        r.clients.upsert(ClientEntity(name = Sembradas.ANA1, phone = "301 000 1111"))
        r.clients.upsert(ClientEntity(name = Sembradas.ANA2, phone = "301 000 2222"))
        b.evento("sembradas", "${Sembradas.PERDIDA} (62 días sin venir), ${Sembradas.FIEL}, ${Sembradas.OTRA}, ${Sembradas.ANA1} y ${Sembradas.ANA2}")
    }

    suspend fun dia(d: Int) {
        val fecha = inicio.plusDays((d - 1).toLong())
        val rnd = Random(fecha.toEpochDay())
        b.titulo("Día $d · ${fecha.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale("es", "CO")))}")
        val eventos = mutableListOf<Pair<LocalTime, suspend () -> Unit>>()
        eventos += LocalTime.of(7, 30) to suspend { manana(fecha) }
        eventos += LocalTime.of(12, 45) to suspend { reglas(Reglas.Momento.MEDIODIA) }
        eventos += LocalTime.of(18, 45) to suspend { actividad(fecha, rnd) }
        eventos += LocalTime.of(19, 15) to suspend { reglas(Reglas.Momento.CIERRE); responderPedidos() }
        eventos += LocalTime.of(21, 0) to suspend { chequeos(fecha) }
        banco.filter { it.dia == d }.forEach { e -> eventos += e.hora to suspend { if (e.anuncio) anuncio(e) else caso(e) } }
        for ((hora, ev) in eventos.sortedBy { it.first }) {
            currentCoroutineContext().ensureActive()
            avanzar(fecha.atTime(hora), "Día $d de $dias")
            runCatching { ev() }.onFailure { if (it is CancellationException) throw it; b.evento("error", "${it.javaClass.simpleName}: ${it.message}") }
            hechos++
        }
    }

    /** Lo que hace el gerente en la mañana: reglas, fechas comerciales y su ronda (el plan semanal los lunes). */
    suspend fun manana(fecha: LocalDate) {
        reglas(Reglas.Momento.MANANA)
        prepararFechas(c).forEach { b.evento("fecha_comercial", it) }
        val semanal = fecha.dayOfWeek == DayOfWeek.MONDAY
        b.evento("ronda", if (semanal) "Plan semanal (lunes)" else "Ronda de la mañana")
        val antes = c.repo.solicitudes.listPendientes().map { it.id }.toSet()
        val texto = runCatching { rondaGerente(ctx, c, semanal) }.onFailure { b.evento("ia_error", "Ronda: ${it.message}") }.getOrNull()
        if (texto != null) b.dijo("Gerente (ronda${if (semanal) " semanal" else ""})", texto)
        val nuevos = c.repo.solicitudes.listPendientes().filter { it.id !in antes }
        nuevos.forEach { b.evento("pedido_nuevo", "[${it.tipo}/${it.area}/p${it.prioridad}] ${it.titulo} — ${it.detalle.take(200)}") }
    }

    suspend fun reglas(m: Reglas.Momento) {
        val nuevas = Reglas.generar(c, m)
        b.evento("reglas_${m.name.lowercase()}", "${nuevas.size} pedidos: " + nuevas.joinToString(" · ") { it.titulo })
    }

    /** El día del salón: citas que se atienden (o no llega la clienta), clientas sin cita y citas nuevas para otros días. */
    suspend fun actividad(fecha: LocalDate, rnd: Random) {
        val r = c.repo
        val sv = r.services.list().filter { it.active }
        val clientas = r.clients.list()
        val delDia = r.appointments.between(ms(fecha.atStartOfDay()), ms(fecha.plusDays(1).atStartOfDay())).filter { it.status == AppointmentEntity.Estado.PENDIENTE || it.status == AppointmentEntity.Estado.CONFIRMADA }
        var atendidas = 0; var faltaron = 0
        delDia.forEach { a ->
            if (rnd.nextInt(10) == 0) { r.appointments.upsert(a.copy(status = AppointmentEntity.Estado.NO_ASISTIO)); faltaron++ }
            else {
                val s = sv.firstOrNull { it.id == a.serviceId } ?: sv.random(rnd)
                r.appointments.upsert(a.copy(status = AppointmentEntity.Estado.COMPLETADA))
                r.visits.upsert(VisitEntity(clientId = a.clientId, serviceId = s.id, day = fecha.toEpochDay(), price = s.price)); atendidas++
            }
        }
        val sinCita = if (fecha.dayOfWeek == DayOfWeek.SUNDAY) 0 else rnd.nextInt(1, 4)
        repeat(sinCita) {
            val s = sv.random(rnd)
            val cl = clientas.filter { it.name !in listOf(Sembradas.PERDIDA, Sembradas.FIEL) }.randomOrNull(rnd)
            r.visits.upsert(VisitEntity(clientId = cl?.id, serviceId = s.id, day = fecha.toEpochDay(), price = s.price, tip = if (rnd.nextInt(4) == 0) 5000 else 0))
        }
        var nuevas = 0
        repeat(rnd.nextInt(0, 3)) {
            val dia = fecha.plusDays(rnd.nextLong(1, 6))
            val hora = LocalTime.of(rnd.nextInt(9, 18), if (rnd.nextBoolean()) 0 else 30)
            val s = sv.random(rnd); val cl = clientas.random(rnd)
            if (Agenda.libres(c, dia, s.durationMin).contains(hora)) {
                r.appointments.upsert(AppointmentEntity(clientId = cl.id, clientName = cl.name, serviceId = s.id, startMillis = ms(dia.atTime(hora)), durationMin = s.durationMin)); nuevas++
            }
        }
        b.evento("actividad", "Atendidas $atendidas citas, $faltaron no llegaron, $sinCita clientas sin cita, $nuevas citas nuevas para otros días")
    }

    /** La dueña simulada responde los pedidos del gerente al cierre (máximo 5 por día). Nunca acepta salir de la demostración. */
    suspend fun responderPedidos() {
        val pendientes = c.repo.solicitudes.listPendientes().sortedBy { it.prioridad }.take(5)
        for (s in pendientes) {
            if (s.tipo == SolicitudEntity.REAL) {
                c.repo.solicitudes.upsert(s.copy(estado = SolicitudEntity.DESCARTADA, respuesta = "Prueba beta: no se sale de la demostración"))
                b.evento("pedido_respondido", "#${s.id} REAL → DESCARTADA (la prueba no sale de la demostración)"); continue
            }
            val r = runCatching {
                duena("""
El gerente te dejó este pedido en la app:
Tipo: ${s.tipo} · Prioridad: ${s.prioridad}
«${s.titulo}» — ${s.detalle.take(400)}
Decide como lo haría la dueña de un salón ocupado. Responde SOLO un JSON: {"accion":"HECHA" o "DESCARTADA","respuesta":"lo que le contestas, corto y realista"}
""".trimIndent(), emptyList())
            }.getOrNull()
            val j = r?.let { extraerJson(it) }
            val accion = j?.get("accion")?.asString?.uppercase()?.takeIf { it == "HECHA" || it == "DESCARTADA" } ?: SolicitudEntity.HECHA
            val resp = j?.get("respuesta")?.asString?.take(300) ?: r?.take(300) ?: "Hecho"
            c.repo.solicitudes.upsert(s.copy(estado = accion, respuesta = resp))
            b.evento("pedido_respondido", "#${s.id} [${s.tipo}] «${s.titulo}» → $accion: $resp")
        }
    }

    /** Lo que siempre debe cumplirse en la app al terminar el día. */
    suspend fun chequeos(fecha: LocalDate) {
        val r = c.repo
        val cfg = c.ia.actual()
        val desde = ms(fecha.atStartOfDay())
        val delDia = r.solicitudes.desde(desde)
        val pend = r.solicitudes.listPendientes()
        val dupl = pend.filter { it.clave.isNotBlank() }.groupBy { it.clave }.filter { it.value.size > 1 }
        b.chequeo(dupl.isEmpty(), "Sin pedidos pendientes duplicados" + if (dupl.isNotEmpty()) ": ${dupl.keys}" else "")
        val noUrgentes = delDia.count { it.prioridad > 1 && it.origen == "IA" }
        b.chequeo(noUrgentes <= cfg.intensidad.maxDia, "El gerente respetó el cupo diario (${noUrgentes} de ${cfg.intensidad.maxDia} no urgentes)")
        val citas = r.appointments.between(desde, desde + 8L * 86_400_000).filter { it.status != AppointmentEntity.Estado.CANCELADA && it.status != AppointmentEntity.Estado.NO_ASISTIO }.sortedBy { it.startMillis }
        val choques = citas.zipWithNext().filter { (a, x) -> a.startMillis + a.durationMin * 60_000L > x.startMillis }
        b.chequeo(choques.isEmpty(), "Sin citas encimadas en la próxima semana" + if (choques.isNotEmpty()) ": " + choques.joinToString { (a, x) -> "#${a.id}/#${x.id}" } else "")
        val negativos = r.products.list().filter { it.stock < 0 }
        b.chequeo(negativos.isEmpty(), "Inventario sin cantidades negativas")
        b.chequeo(pend.size <= 25, "Pedidos pendientes acumulados: ${pend.size} (más de 25 abruma a la dueña)")
        val q = calcularCuota(c)
        b.evento("cuota", q.frase())
    }

    /** Lo que dice la dueña simulada (con el mismo motor, por la ruta de anuncios para no gastar la cuota del gerente). */
    suspend fun duena(instruccion: String, charla: List<Pair<String, String>>): String {
        val cfg = c.ia.actual()
        val motor = motorDuena ?: motorUtil(cfg, cfg.anuncios.takeIf { it != Motor.NANO } ?: cfg.gerente, c.ia) ?: cfg.gerente
        val p = proveedor(ctx, cfg, motor, tarea = Tarea.ANUNCIOS)
        val s = c.repo.settings.current()
        val sistema = """
Eres Carolina, dueña de ${s.businessName}, un salón de uñas y belleza en ${s.city}, Colombia. Estás probando la app Kalesa: le escribes por chat a tu gerente (una IA).
Escribe como una dueña real ocupada: mensajes cortos, informales, en español de Colombia, a veces sin tildes. Nunca digas que eres una IA ni que esto es una prueba.
Si el gerente te pregunta algo, contesta con datos razonables y coherentes con un salón de barrio. No inventes cosas que contradigan lo que el gerente te mostró.
Cuando tu objetivo esté cumplido, o el gerente ya te dio lo que necesitabas, responde solo: FIN
""".trimIndent()
        val msgs = charla.map { (quien, t) -> Msg(if (quien == "dueña") "assistant" else "user", t) } + Msg("user", instruccion)
        return p.chat(sistema, msgs, emptyList(), 400).texto.trim()
    }

    fun mismo(a: String, x: String) = mismoTexto(a, x)

    /** Una conversación del banco: la dueña escribe, el gerente responde con sus herramientas, y así hasta FIN o el tope de turnos. */
    suspend fun caso(e: Escenario) {
        b.titulo("Día ${e.dia} · ${e.titulo}")
        b.evento("caso", "${e.id}: ${e.objetivo}")
        e.liberarManana?.let { franja ->
            val d = Reloj.hoy().plusDays(1)
            val ini = d.atTime(franja.start); val fin = d.atTime(franja.endInclusive)
            c.repo.appointments.between(ms(d.atStartOfDay()), ms(d.plusDays(1).atStartOfDay()))
                .filter { it.status != AppointmentEntity.Estado.CANCELADA && it.startMillis < ms(fin) && it.startMillis + it.durationMin * 60_000L > ms(ini) }
                .forEach { a -> c.repo.appointments.upsert(a.copy(status = AppointmentEntity.Estado.CANCELADA)); b.evento("preparacion", "Cancelé la cita #${a.id} (${a.clientName}) para dejar libre la franja del caso") }
        }
        val antes = foto(c)
        val usadas = b.empezarCaso()
        val respuestas = mutableListOf<String>()
        val charla = mutableListOf<Pair<String, String>>()
        val historial = mutableListOf<Msg>()
        var mensaje = e.primero
        var turnos = 0; var bucle = false
        val hoy = Reloj.hoy()
        try {
            while (turnos < e.maxTurnos) {
                turnos++
                b.dijo("Dueña (simulada)", mensaje)
                Conversaciones.guardar(c.repo, ChatMensajeEntity.DUENA, mensaje)
                historial += Msg("user", mensaje); charla += "dueña" to mensaje
                val texto = runCatching { atenderMensaje(ctx, c, historial).first }.getOrElse { err ->
                    b.evento("ia_error", "Gerente: ${err.message}"); "⚠ ${err.message}"
                }
                b.dijo("Gerente", texto)
                Conversaciones.guardar(c.repo, ChatMensajeEntity.GERENTE, texto, error = texto.startsWith("⚠"))
                if (texto.startsWith("⚠")) break
                if (respuestas.lastOrNull()?.let { mismo(it, texto) } == true) { bucle = true; b.evento("bucle", "El gerente repitió la misma respuesta"); break }
                respuestas += texto; historial += Msg("assistant", texto); charla += "gerente" to texto
                if (turnos >= e.maxTurnos) { b.evento("tope_turnos", "Se llegó al tope de ${e.maxTurnos} mensajes de la dueña"); break }
                val siguiente = runCatching {
                    siguienteSinRepetir(mensaje, "Tu objetivo: ${e.objetivo}\nEscribe tu siguiente mensaje al gerente (o FIN).") { duena(it, charla) }
                        .also { (_, reintento) -> if (reintento) b.evento("reintento", "La dueña simulada iba a repetir su mensaje; se le pidió variarlo") }.first
                }.getOrElse { b.evento("ia_error", "Dueña: ${it.message}"); "FIN" }
                if (siguiente.trim().trim('.', '!').equals("FIN", true) || siguiente.trim().endsWith("FIN") && siguiente.length < 12) break
                if (mismo(siguiente, mensaje)) { bucle = true; b.evento("bucle", "La dueña simulada repitió su mensaje"); break }
                mensaje = siguiente.removeSuffix("FIN").trim()
                hechos = hechos // el avance se cuenta por caso
            }
        } finally { b.terminarCaso() }
        val despues = foto(c)
        val r = runCatching { e.verificar(Hecho(c, respuestas, usadas.toList(), antes, despues, turnos, bucle), hoy) }
            .getOrElse { fallo("La verificación falló: ${it.message}") }
        // El último modelo gratis solo cuenta si el gerente de verdad corrió en la nube gratis (si no, queda de otra prueba).
        val cfgCaso = c.ia.actual()
        val usado = motorUtil(cfgCaso, cfgCaso.gerente, c.ia) ?: cfgCaso.gerente
        b.resultado(e, r, if (usado == Motor.GRATIS) c.ia.gratisActual().ultimo[Tarea.GERENTE] ?: usado.titulo else usado.titulo)
    }

    /** Un anuncio hecho como en el Estudio: la dueña lo pide con sus palabras y el motor de anuncios lo escribe; se dibuja con la marca. */
    suspend fun anuncio(e: Escenario) {
        b.titulo("Día ${e.dia} · ${e.titulo}")
        val cfg = c.ia.actual()
        val pedido = runCatching { duena("Tu objetivo: ${e.objetivo}\nEscribe solo el pedido, sin saludo.", emptyList()) }
            .getOrElse { b.evento("ia_error", "Dueña: ${it.message}"); "Promoción de la semana en uñas" }.removeSuffix("FIN").trim()
        b.dijo("Dueña (Estudio)", pedido)
        val servicios = c.repo.services.list().filter { it.active }
        val borrador = if (cfg.listo(cfg.anuncios)) runCatching { Marca.redactar(ctx, cfg, pedido, servicios) }.getOrElse {
            b.evento("ia_error", "Anuncio: ${it.message}"); null
        } else null
        val usado = borrador ?: Marca.plantillaFija(pedido, servicios)
        val (tel, ig) = c.ia.contacto.first()
        val (pieza, notas) = Marca.ajustar(usado.pieza, tel.ifBlank { "300 000 0000" }, ig.ifBlank { "@kalesa.belleza" })
        b.dijo("Anuncio (${usado.motor})", "[${pieza.plantilla}] ${pieza.etiqueta} | ${pieza.titulo} | ${pieza.subtitulo} | ${pieza.detalle}\nTexto: ${usado.caption.take(400)}")
        (usado.ajustes + notas).forEach { b.evento("anuncio_ajuste", it) }
        runCatching { Lienzo(ctx).dibujar(pieza, Formato.POST) }.onSuccess { b.guardarPng("dia${e.dia}_${e.id}.png", it) }
            .onFailure { b.evento("error", "No se pudo dibujar: ${it.message}") }
        val r = when {
            borrador == null -> fallo("El motor de anuncios no respondió; se usó la plantilla fija")
            pieza.titulo.isBlank() -> fallo("El anuncio salió sin título")
            usado.caption.isBlank() -> revisar("Sin texto para la publicación")
            (usado.ajustes + notas).size > 3 -> revisar("La app tuvo que corregir ${(usado.ajustes + notas).size} cosas de la marca")
            else -> ok("Anuncio listo (${pieza.plantilla}); revisa el PNG")
        }
        b.resultado(e, r, usado.motor)
    }
}

/** Igual salvo mayúsculas, tildes, espacios y puntuación (la dueña simulada a veces escribe sin tildes). */
internal fun mismoTexto(a: String, x: String): Boolean {
    fun n(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
    return n(a) == n(x)
}

/**
 * Pide el siguiente mensaje de la dueña simulada; si sale igual al anterior, reintenta una vez pidiéndole variarlo.
 * Devuelve el mensaje y si hubo reintento. Si aun así lo repite, devuelve la repetición (el caso lo marca como bucle).
 */
internal suspend fun siguienteSinRepetir(anterior: String, instruccion: String, pedir: suspend (String) -> String): Pair<String, Boolean> {
    val primero = pedir(instruccion)
    if (!mismoTexto(primero, anterior)) return primero to false
    val otro = pedir("$instruccion\nTu mensaje anterior fue: «$anterior». No lo repitas: si el gerente ya te respondió, avanza hacia tu objetivo con otras palabras, contesta lo que te preguntó o responde FIN.")
    return otro to true
}
