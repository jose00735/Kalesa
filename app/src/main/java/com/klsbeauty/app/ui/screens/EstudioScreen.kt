package com.klsbeauty.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.IaConfig
import com.klsbeauty.app.data.Membresias
import com.klsbeauty.app.data.db.PlanEntity
import com.klsbeauty.app.data.db.PlanItemEntity
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.marca.*
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Una idea lista para aplicar: arma la pieza con un toque. */
private data class Idea(val titulo: String, val detalle: String, val aplicar: () -> Unit)

private const val MAX_CARTA = 8

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EstudioScreen(c: AppContainer, nav: NavHostController, promoId: Long? = null, auto: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    val contacto by c.ia.contacto.collectAsState(initial = "" to "")
    val planes by rememberFlow(emptyList<PlanEntity>()) { c.repo.planes.all() }
    val planItems by rememberFlow(emptyList<PlanItemEntity>()) { c.repo.planes.items() }
    val lienzo = remember { Lienzo(ctx) }
    var pedido by remember { mutableStateOf("") }
    var pieza by remember { mutableStateOf(Pieza(titulo = "40 % en uñas", subtitulo = "Manicure semipermanente", detalle = "Cupos limitados · aparta tu cita")) }
    var formato by remember { mutableStateOf(Formato.POST) }
    var caption by remember { mutableStateOf("") }
    var ajustes by remember { mutableStateOf(emptyList<String>()) }
    var revision by remember { mutableStateOf<Revision?>(null) }
    var motorUsado by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    var tel by remember(contacto) { mutableStateOf(contacto.first) }
    var ig by remember(contacto) { mutableStateOf(contacto.second) }

    // Servicios y plan que alimentan la carta, el servicio destacado y la membresía
    var seleccion by remember { mutableStateOf(listOf<Long>()) }
    var destacado by remember { mutableStateOf<Long?>(null) }
    var planSel by remember { mutableStateOf<Long?>(null) }
    var conDesde by remember { mutableStateOf(true) }
    var versionFotos by remember { mutableIntStateOf(0) }
    var fotoPara by remember { mutableStateOf<Long?>(null) }

    // Imagen del anuncio: fotos libres de internet (o una propia) que muestran el servicio
    var incluirImagen by remember { mutableStateOf(false) }
    var fotoWeb by remember { mutableStateOf<Bitmap?>(null) }
    var elegida by remember { mutableStateOf<FotosWeb.Foto?>(null) }
    var consulta by remember { mutableStateOf("") }
    var resultados by remember { mutableStateOf(emptyList<FotosWeb.Foto>()) }
    var sugeridas by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var buscando by remember { mutableStateOf<String?>(null) }
    var descargando by remember { mutableStateOf<String?>(null) }
    var pedirLlave by remember { mutableStateOf(false) }
    val llavePexels by c.ia.pexels.collectAsState(initial = "")

    val activos = b.services.filter { it.active }
    val porId = b.serviceMap
    val idsConFoto: List<Long> = when (pieza.plantilla) {
        Plantilla.CARTA -> seleccion
        Plantilla.SERVICIO -> listOfNotNull(destacado)
        Plantilla.MEMBRESIA -> planItems.filter { it.planId == planSel }.map { it.serviceId }
        else -> emptyList()
    }
    val fotos by produceState(emptyMap<Long, Bitmap?>(), idsConFoto, versionFotos) {
        value = idsConFoto.associateWith { FotosServicio.cargar(ctx, it) }
    }

    fun item(sv: ServiceEntity, nombre: String = sv.name, precio: Long = sv.price) =
        ItemCarta(nombre, precio, conDesde, fotos[sv.id], Icono.para(sv.category, sv.name))

    /** La pieza con los datos vivos (servicios, fotos, plan) puestos encima de los textos editables. */
    val conDatos = remember(pieza, seleccion, destacado, planSel, conDesde, fotos, b.services, planes, planItems) {
        when (pieza.plantilla) {
            Plantilla.CARTA -> pieza.copy(items = seleccion.mapNotNull { porId[it] }.map { item(it) })
            Plantilla.SERVICIO -> porId[destacado]?.let { sv ->
                pieza.copy(items = listOf(item(sv)), precio = Fmt.money(sv.price), precioNota = if (conDesde) "desde" else "")
            } ?: pieza
            Plantilla.MEMBRESIA -> planes.firstOrNull { it.id == planSel }?.let { pl ->
                val its = planItems.filter { it.planId == pl.id }
                pieza.copy(
                    items = its.mapNotNull { i -> porId[i.serviceId]?.let { item(it, "${i.cantidad} × ${it.name}", 0L) } },
                    precio = Fmt.money(pl.precio), precioNota = if (pl.vigenciaDias == 30) "al mes" else "cada ${pl.vigenciaDias} días"
                )
            } ?: pieza
            else -> pieza
        }
    }
    // Con «Incluir imagen» la foto elegida entra en la pieza (y en el servicio destacado manda sobre su foto guardada);
    // sin él, la promoción, el aviso y la frase salen sin foto, como siempre.
    val conFoto = remember(conDatos, incluirImagen, fotoWeb, elegida) {
        val fw = fotoWeb
        when {
            incluirImagen && fw != null -> conDatos.copy(foto = fw, credito = elegida?.credito.orEmpty(),
                items = if (conDatos.plantilla == Plantilla.SERVICIO) conDatos.items.map { it.copy(foto = fw) } else conDatos.items)
            conDatos.plantilla in setOf(Plantilla.PROMO, Plantilla.AVISO, Plantilla.LEMA) -> conDatos.copy(foto = null)
            else -> conDatos
        }
    }
    val final = remember(conFoto, contacto) { Marca.ajustar(conFoto, contacto.first, contacto.second) }
    val vista by produceState<Bitmap?>(null, final.first, formato) { value = withContext(Dispatchers.Default) { lienzo.dibujar(final.first, formato, .5f) } }
    val fotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        if (u != null) scope.launch {
            val bm = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
            if (bm != null) pieza = pieza.copy(plantilla = Plantilla.FOTO, foto = bm)
        }
    }
    val fotoServicio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        val id = fotoPara
        if (u != null && id != null) scope.launch {
            if (FotosServicio.guardar(ctx, id, u)) { versionFotos++; toast(ctx, "Foto guardada para ${porId[id]?.name ?: "el servicio"} ✓") }
            else toast(ctx, "No se pudo leer esa foto")
        }
    }

    val fotoPropia = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        if (u != null) scope.launch {
            val bm = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
            if (bm != null) { fotoWeb = bm; elegida = null }
        }
    }

    /** Lo que describe el anuncio, para sugerir búsquedas. */
    fun queAnuncia() = listOf(pieza.titulo, pieza.subtitulo, porId[destacado]?.name.orEmpty(), pedido).filter { it.isNotBlank() }.joinToString(" · ")

    fun buscarFotos(q: String) {
        if (q.isBlank()) return
        consulta = q; buscando = q
        scope.launch {
            runCatching { FotosWeb.buscar(q, llavePexels) }
                .onSuccess { resultados = it; if (it.isEmpty()) toast(ctx, "Sin fotos para «$q». Prueba otra búsqueda.") }
                .onFailure { toast(ctx, it.message ?: "No se pudo buscar") }
            buscando = null
        }
    }

    fun elegir(f: FotosWeb.Foto) {
        descargando = f.id
        scope.launch {
            val bm = FotosWeb.descargar(f.url) ?: FotosWeb.descargar(f.miniatura)
            descargando = null
            if (bm == null) { toast(ctx, "No se pudo descargar esa foto; elige otra"); return@launch }
            fotoWeb = bm; elegida = f
            // El crédito (cuando la licencia lo pide) también va en el texto de la publicación.
            if (f.pideCredito && !caption.contains(f.credito)) caption = caption.trimEnd() + "\n\n📷 ${f.credito}"
        }
    }

    fun revisarDescuento(sv: ServiceEntity?, pct: Int?) { revision = if (sv != null && pct != null && pct > 0) Marca.revisar(sv, pct, b.s) else null }

    /** Los servicios más vendidos en 60 días; si aún no hay ventas, los de mayor precio. */
    fun masVendidos(lista: List<ServiceEntity>, n: Int): List<Long> {
        val desde = com.klsbeauty.app.Reloj.hoy().minusDays(60).toEpochDay()
        val cuenta = b.visits.filter { it.day >= desde }.groupingBy { it.serviceId }.eachCount()
        return lista.sortedWith(compareByDescending<ServiceEntity> { cuenta[it.id] ?: 0 }.thenByDescending { it.price }).take(n).map { it.id }
    }

    fun usarCarta(ids: List<Long>, titulo: String, etiqueta: String) {
        seleccion = ids; revision = null
        pieza = pieza.copy(plantilla = Plantilla.CARTA, titulo = titulo, etiqueta = etiqueta, subtitulo = "", detalle = "")
        caption = "$titulo en Kalesa Belleza Integral. Escríbenos y aparta tu cita.\n\n${Marca.HASHTAGS}"
    }
    fun usarServicio(sv: ServiceEntity) {
        destacado = sv.id; revision = null
        pieza = pieza.copy(plantilla = Plantilla.SERVICIO, titulo = sv.name, etiqueta = sv.category, subtitulo = sv.notes.take(Marca.LIM_SUB), detalle = "")
        caption = "${sv.name} en Kalesa Belleza Integral. Agenda tu cita por WhatsApp.\n\n${Marca.HASHTAGS}"
    }
    fun usarPlan(pl: PlanEntity) {
        planSel = pl.id; revision = null
        val its = planItems.filter { it.planId == pl.id }
        val lista = its.sumOf { (porId[it.serviceId]?.price ?: 0L) * it.cantidad }
        val ahorro = lista - pl.precio
        pieza = pieza.copy(plantilla = Plantilla.MEMBRESIA, titulo = pl.nombre, etiqueta = "Membresía Kalesa", subtitulo = pl.beneficio.take(Marca.LIM_SUB),
            detalle = if (ahorro > 0) "Ahorras ${Fmt.money(ahorro)} frente al precio de cada servicio" else "")
        caption = "Nueva membresía ${pl.nombre}: tus servicios fijos cada mes, con prioridad en la agenda. Pregúntanos por WhatsApp.\n\n${Marca.HASHTAGS}"
    }

    fun crearConIa(): kotlinx.coroutines.Job? {
        if (pedido.isBlank() || trabajando) return null
        trabajando = true
        return scope.launch {
            try {
                val r = if (cfg.listo(cfg.anuncios)) Marca.redactar(ctx, cfg, pedido, b.services) else Marca.plantillaFija(pedido, b.services).copy(ajustes = listOf("${cfg.anuncios.titulo} no está configurada; usé la plantilla fija"))
                pieza = r.pieza.copy(foto = pieza.foto); caption = r.caption; ajustes = r.ajustes; motorUsado = r.motor
                when (r.pieza.plantilla) {
                    Plantilla.SERVICIO -> r.servicio?.let { destacado = it.id }
                    Plantilla.CARTA -> {
                        val cat = r.servicio?.category
                        seleccion = masVendidos(if (cat != null) activos.filter { it.category == cat } else activos, MAX_CARTA)
                    }
                    else -> Unit
                }
                revisarDescuento(r.servicio, r.descuento)
            } finally { trabajando = false }
        }
    }

    // Para mostrar el anuncio creándose cuando llega del chat: dónde están el pedido y la vista previa.
    val desplazo = rememberScrollState()
    var yPedido by remember { mutableIntStateOf(0) }
    var yVista by remember { mutableIntStateOf(0) }
    var autoHecho by androidx.compose.runtime.saveable.rememberSaveable(promoId) { mutableStateOf(false) }
    var desdeElChat by remember { mutableStateOf(false) }

    // Promoción aprobada desde el Gerente: arma el anuncio con el servicio, el descuento y la vigencia
    LaunchedEffect(promoId, b.services.size) {
        val id = promoId ?: return@LaunchedEffect
        if (b.services.isEmpty()) return@LaunchedEffect
        val sol = c.repo.solicitudes.get(id) ?: return@LaunchedEffect
        val j = runCatching { com.google.gson.JsonParser.parseString(sol.datos).asJsonObject }.getOrNull() ?: return@LaunchedEffect
        val sv = b.services.firstOrNull { it.id == j.get("servicioId")?.asLong } ?: return@LaunchedEffect
        val pct = j.get("descuento")?.asInt ?: 0
        val vig = j.get("vigencia")?.asString.orEmpty()
        pedido = "$pct % en ${sv.name} ${vig}".trim()
        val r = Marca.plantillaFija(pedido, b.services)
        pieza = r.pieza.copy(etiqueta = vig.ifBlank { r.pieza.etiqueta }.replaceFirstChar { it.uppercase() }, foto = pieza.foto)
        caption = r.caption; motorUsado = "Promoción aprobada del Gerente"
        revisarDescuento(sv, pct)
        // Llegó del chat: el pedido se escribe a la vista y la IA arma el anuncio mientras lo miras.
        if (auto && !autoHecho) {
            autoHecho = true
            desdeElChat = true
            val obj = j.get("objetivo")?.asString.orEmpty()
            // En el scope de la pantalla: si la lista de servicios cambia, este efecto se reinicia y no debe cortar la animación.
            scope.launch {
            kotlinx.coroutines.delay(350) // que la pantalla termine de acomodarse
            desplazo.animateScrollTo(yPedido)
            val completo = ("Promoción: " + pedido + (if (obj.isNotBlank()) ". Objetivo: $obj" else "")).trim()
            pedido = ""
            for (i in 1..completo.length) { pedido = completo.take(i); kotlinx.coroutines.delay(18) }
            crearConIa()?.join()
            kotlinx.coroutines.delay(250)
            desplazo.animateScrollTo(yVista)
            }
        }
    }

    val ideas = remember(activos, planes, b.visits.size) {
        buildList {
            if (activos.isNotEmpty()) add(Idea("Carta de los más pedidos", "Tus ${minOf(MAX_CARTA, activos.size)} servicios que más salen, con precio") {
                usarCarta(masVendidos(activos, MAX_CARTA), "Nuestros servicios", "Resalta tu belleza") })
            activos.groupBy { it.category }.filter { it.value.size >= 2 }.forEach { (cat, l) ->
                add(Idea("Carta de ${cat.lowercase()}", "${minOf(MAX_CARTA, l.size)} servicios de $cat") { usarCarta(masVendidos(l, MAX_CARTA), cat, "Lista de precios") })
            }
            masVendidos(activos, 1).firstOrNull()?.let { porId[it] }?.let { sv ->
                add(Idea("Destaca: ${sv.name}", "Tu servicio más pedido, en el arco del kit") { usarServicio(sv) })
            }
            planes.filter { it.activo }.forEach { pl -> add(Idea("Membresía ${pl.nombre}", "Lo que incluye y el precio por periodo") { usarPlan(pl) }) }
            add(Idea("Foto del trabajo", "Antes y después con tu foto (con permiso de la clienta)") { pieza = pieza.copy(plantilla = Plantilla.FOTO) })
            add(Idea("Frase de marca", "Para días sin promoción: presencia y estilo") {
                pieza = pieza.copy(plantilla = Plantilla.LEMA, titulo = "Tu belleza, nuestra pasión", etiqueta = "Belleza · Bienestar · Confianza") })
        }
    }

    suspend fun generarFinal(): Bitmap = withContext(Dispatchers.Default) { lienzo.dibujar(final.first, formato) }

    Column(Modifier.fillMaxSize().verticalScroll(desplazo).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader("Siempre con la marca", "Estudio de marca")

        SectionTitle("Ideas para tu próximo anuncio")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ideas) { idea ->
                Surface(onClick = idea.aplicar, shape = RoundedCornerShape(14.dp), color = Kls.Tarjeta, border = androidx.compose.foundation.BorderStroke(1.dp, Kls.Linea),
                    modifier = Modifier.width(190.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(idea.titulo, color = Kls.Azul, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2)
                        Text(idea.detalle, color = Kls.Gris, fontSize = 12.sp, maxLines = 3)
                    }
                }
            }
        }

        if (desdeElChat) InfoBox(BoxKind.IDEA, "Promoción del chat", if (trabajando) "El gerente la propuso y quedó aprobada. Creando el anuncio…" else "Listo: revísalo, cámbiale lo que quieras y compártelo.")
        KlsCard(Modifier.onGloballyPositioned { yPedido = it.positionInParent().y.toInt() }) {
            Text("¿Qué quieres anunciar?", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
            OutlinedTextField(pedido, { pedido = it }, placeholder = { Text("Ej: anuncia que hoy hay 40 % en uñas, o «carta con los precios de cejas y pestañas»") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth(), minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = pedido.isNotBlank() && !trabajando, onClick = { crearConIa() }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text(if (trabajando) "Redactando…" else "Crear con IA") }
                TextButton(onClick = { val r = Marca.plantillaFija(pedido, b.services); pieza = r.pieza.copy(foto = pieza.foto); caption = r.caption; motorUsado = r.motor; ajustes = emptyList(); revisarDescuento(r.servicio, r.descuento) },
                    enabled = pedido.isNotBlank()) { Text("Sin IA", color = Kls.Oro) }
            }
            Text("Redacta: ${cfg.anuncios.titulo}" + (motorUsado?.let { " · última vez: $it" } ?: ""), color = Kls.Gris, fontSize = 11.sp)
        }

        revision?.let { InfoBox(when (it.nivel) { 0 -> BoxKind.IDEA; 1 -> BoxKind.NOTA; else -> BoxKind.ALERTA }, "Revisión del descuento", it.texto) }
        (ajustes + final.second).distinct().takeIf { it.isNotEmpty() }?.let { InfoBox(BoxKind.NOTA, "Ajustado a la marca", it.joinToString("\n") { "• $it" }) }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Plantilla.entries) { p -> FilterChip(selected = pieza.plantilla == p, onClick = { pieza = pieza.copy(plantilla = p) }, label = { Text(p.titulo) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo)) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Formato.entries) { f -> FilterChip(selected = formato == f, onClick = { formato = f }, label = { Text(f.titulo) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo)) }
        }

        Box(Modifier.fillMaxWidth().onGloballyPositioned { yVista = it.positionInParent().y.toInt() }, contentAlignment = Alignment.Center) {
            vista?.let {
                Image(it.asImageBitmap(), "Vista previa", Modifier.fillMaxWidth(if (formato == Formato.POST) .85f else .62f)
                    .aspectRatio(formato.w.toFloat() / formato.h).clip(RoundedCornerShape(8.dp)).border(1.dp, Kls.Linea, RoundedCornerShape(8.dp)))
            } ?: CircularProgressIndicator(color = Kls.Oro)
        }
        if (pieza.plantilla == Plantilla.FOTO) OutlinedButton(onClick = { fotoPicker.launch("image/*") }) { Text(if (pieza.foto == null) "Elegir foto del trabajo" else "Cambiar foto", color = Kls.Azul) }
        if (pieza.plantilla == Plantilla.FOTO) Text("Usa solo fotos de clientas que autorizaron sus datos e imagen.", color = Kls.Gris, fontSize = 11.sp)

        // ── Imagen del anuncio ──
        KlsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Incluir imagen", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                    Text("Que el anuncio muestre el servicio, no solo lo nombre.", color = Kls.Gris, fontSize = 12.sp)
                }
                Switch(incluirImagen, { on ->
                    incluirImagen = on
                    if (on && sugeridas.isEmpty()) scope.launch {
                        sugeridas = FotosWeb.sugerencias(queAnuncia(), porId[destacado]?.category.orEmpty())
                        sugeridas.firstOrNull()?.let { if (resultados.isEmpty()) buscarFotos(it.second) }
                    }
                }, colors = SwitchDefaults.colors(checkedTrackColor = Kls.Azul))
            }
            if (incluirImagen) {
                if (pieza.plantilla in setOf(Plantilla.CARTA, Plantilla.MEMBRESIA))
                    InfoBox(BoxKind.NOTA, "Esta plantilla usa la foto de cada servicio", "Cámbiate a Promoción, Aviso, Frase, Servicio o Foto para poner una imagen grande, o guarda fotos por servicio más abajo.")
                Text("Búsquedas sugeridas", fontWeight = FontWeight.Medium, color = Kls.Azul, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    sugeridas.forEach { (et, q) ->
                        FilterChip(selected = consulta == q, onClick = { buscarFotos(q) }, label = { Text(et, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo))
                    }
                    AssistChip(onClick = {
                        buscando = "ideas"
                        scope.launch { sugeridas = Marca.sugerirBusquedas(ctx, cfg, queAnuncia(), porId[destacado]?.category.orEmpty()); buscando = null }
                    }, enabled = buscando == null, label = { Text(if (buscando == "ideas") "Pensando…" else "✨ Ideas de la IA", fontSize = 12.sp, color = Kls.Oro) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(consulta, { consulta = it }, label = { Text("Buscar (mejor en inglés)") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.weight(1f))
                    Button(enabled = consulta.isNotBlank() && buscando == null, onClick = { buscarFotos(consulta) }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) {
                        Text(if (buscando != null && buscando != "ideas") "…" else "Buscar")
                    }
                }
                if (resultados.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(resultados, key = { it.id }) { f ->
                        val sel = elegida?.id == f.id
                        Box(Modifier.size(width = 118.dp, height = 148.dp).clip(RoundedCornerShape(10.dp))
                            .border(if (sel) 3.dp else 1.dp, if (sel) Kls.Oro else Kls.Linea, RoundedCornerShape(10.dp))
                            .clickable(enabled = descargando == null) { elegir(f) }) {
                            coil.compose.AsyncImage(model = f.miniatura, contentDescription = "Foto de ${f.autor.ifBlank { f.fuente }}",
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (descargando == f.id) Box(Modifier.fillMaxSize().background(Kls.Azul.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Kls.OroBrillo, strokeWidth = 2.dp)
                            }
                            if (sel) Text("✓", color = Kls.OroBrillo, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd)
                                .padding(6.dp).clip(RoundedCornerShape(50)).background(Kls.Azul).padding(horizontal = 7.dp, vertical = 2.dp))
                        }
                    }
                }
                elegida?.let { f ->
                    Text("${f.fuente} · ${f.licenciaTexto}" + if (f.autor.isNotBlank()) " · ${f.autor}" else "", color = Kls.Gris, fontSize = 11.sp)
                    if (f.pideCredito) Text("Esta licencia pide nombrar al autor: va pequeño en el anuncio y en el texto de la publicación.", color = Kls.Gris, fontSize = 11.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { fotoPropia.launch("image/*") }) { Text("Usar una foto mía", color = Kls.Azul) }
                    if (fotoWeb != null) TextButton(onClick = { fotoWeb = null; elegida = null }) { Text("Quitar foto", color = Kls.NoTexto) }
                }
                Text("Son fotos de referencia: no muestran tu trabajo. Para mostrar resultados de tu salón usa fotos tuyas.", color = Kls.Gris, fontSize = 11.sp)
                TextButton(onClick = { pedirLlave = true }) {
                    Text(if (llavePexels.isBlank()) "¿Fotos de mejor calidad? Conecta Pexels (gratis)" else "Buscando en Pexels · cambiar llave", color = Kls.Oro, fontSize = 12.sp)
                }
            }
        }

        // ── Servicios de la carta / servicio destacado / plan ──
        when (pieza.plantilla) {
            Plantilla.CARTA -> {
                SectionTitle("Servicios en la carta (${seleccion.size}/$MAX_CARTA)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activos.forEach { sv ->
                        val on = sv.id in seleccion
                        FilterChip(selected = on, onClick = {
                            seleccion = if (on) seleccion - sv.id else if (seleccion.size >= MAX_CARTA) { toast(ctx, "Máximo $MAX_CARTA servicios: así se leen bien"); seleccion } else seleccion + sv.id
                        }, label = { Text(sv.name, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo))
                    }
                }
            }
            Plantilla.SERVICIO -> {
                SectionTitle("Servicio a destacar")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activos.forEach { sv -> FilterChip(selected = destacado == sv.id, onClick = { usarServicio(sv) }, label = { Text(sv.name, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo)) }
                }
            }
            Plantilla.MEMBRESIA -> {
                SectionTitle("Plan a anunciar")
                if (planes.isEmpty()) InfoBox(BoxKind.NOTA, "Aún no hay planes", "Crea uno en Membresías (o pídeselo al gerente en el chat) y vuelve aquí para anunciarlo.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    planes.forEach { pl -> FilterChip(selected = planSel == pl.id, onClick = { usarPlan(pl) }, label = { Text(pl.nombre, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo)) }
                }
            }
            else -> Unit
        }
        if (pieza.plantilla in setOf(Plantilla.CARTA, Plantilla.SERVICIO)) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mostrar «desde» junto al precio", color = Kls.Texto, modifier = Modifier.weight(1f))
            Switch(conDesde, { conDesde = it }, colors = SwitchDefaults.colors(checkedTrackColor = Kls.Azul))
        }
        if (idsConFoto.isNotEmpty()) {
            SectionTitle("Fotos de los servicios")
            Text("Sin foto, el diseño usa una ilustración dorada del servicio. Usa fotos de tu trabajo real, con permiso de la clienta.", color = Kls.Gris, fontSize = 12.sp)
            KlsCard {
                idsConFoto.mapNotNull { porId[it] }.forEach { sv ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val f = fotos[sv.id]
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Kls.Arena).border(1.dp, Kls.OroClaro, CircleShape), contentAlignment = Alignment.Center) {
                            if (f != null) Image(f.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Text(Icono.para(sv.category, sv.name).titulo.take(1), color = Kls.Oro, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(sv.name, color = Kls.Texto, fontSize = 14.sp, maxLines = 1)
                            Text(if (f != null) "Con foto" else "Ilustración: ${Icono.para(sv.category, sv.name).titulo.lowercase()}", color = Kls.Gris, fontSize = 11.sp)
                        }
                        TextButton(onClick = { fotoPara = sv.id; fotoServicio.launch("image/*") }) { Text(if (f != null) "Cambiar" else "Foto", color = Kls.Azul) }
                        if (f != null) TextButton(onClick = { FotosServicio.borrar(ctx, sv.id); versionFotos++ }) { Text("Quitar", color = Kls.Gris) }
                    }
                }
            }
        }

        SectionTitle("Textos")
        KlsCard {
            @Composable fun campo(et: String, v: String, lim: Int, f: (String) -> Unit) =
                OutlinedTextField(v, f, label = { Text(et) }, supportingText = { Text("${v.length}/$lim", color = if (v.length > lim) Kls.NoTexto else Kls.Gris) },
                    colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            val p = pieza.plantilla
            campo(when (p) { Plantilla.CARTA -> "Frase bajo el título"; else -> "Rótulo (arriba, en mayúsculas)" }, pieza.etiqueta, Marca.LIM_ETIQUETA) { pieza = pieza.copy(etiqueta = it) }
            campo(when (p) { Plantilla.LEMA -> "Frase"; Plantilla.CARTA -> "Título (en letra de firma)"; Plantilla.SERVICIO -> "Nombre del servicio"; Plantilla.MEMBRESIA -> "Nombre del plan"; else -> "Título" },
                pieza.titulo, Marca.LIM_TITULO) { pieza = pieza.copy(titulo = it) }
            if (p != Plantilla.CARTA) {
                campo(if (p == Plantilla.MEMBRESIA) "Beneficio" else "Subtítulo", pieza.subtitulo, Marca.LIM_SUB) { pieza = pieza.copy(subtitulo = it) }
                campo("Detalle", pieza.detalle, Marca.LIM_DETALLE) { pieza = pieza.copy(detalle = it) }
            }
        }

        SectionTitle("Texto para la publicación")
        OutlinedTextField(caption, { caption = it }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth(), minLines = 3,
            placeholder = { Text("Se llena al crear con IA. Puedes escribirlo tú.") })

        SectionTitle("Publicar")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(modifier = Modifier.weight(1f), onClick = {
                scope.launch {
                    val f = Compartir.png(ctx, generarFinal()); Compartir.copiar(ctx, caption)
                    if (!Compartir.enviar(ctx, f, "image/png", caption, listOf("com.instagram.android"))) toast(ctx, "Instagram no está instalado")
                    else toast(ctx, "Texto copiado: pégalo en la publicación")
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("Instagram") }
            Button(modifier = Modifier.weight(1f), onClick = {
                scope.launch {
                    val f = Compartir.png(ctx, generarFinal())
                    if (!Compartir.enviar(ctx, f, "image/png", caption, listOf("com.whatsapp.w4b", "com.whatsapp"))) toast(ctx, "WhatsApp no está instalado")
                    else toast(ctx, "Elige «Mi estado» para subirlo como estado")
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("WhatsApp") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                scope.launch {
                    val bm = generarFinal()
                    if (formato == Formato.AFICHE) Compartir.enviar(ctx, Compartir.pdfA5(ctx, bm), "application/pdf", caption)
                    else Compartir.enviar(ctx, Compartir.png(ctx, bm), "image/png", caption)
                }
            }) { Text(if (formato == Formato.AFICHE) "PDF para imprimir" else "Otras apps", color = Kls.Azul) }
            OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                scope.launch { toast(ctx, if (Compartir.aGaleria(ctx, generarFinal())) "Guardado en Galería › Kalesa ✓" else "No se pudo guardar en este teléfono") }
            }) { Text("Guardar en galería", color = Kls.Azul) }
        }

        SectionTitle("Datos de contacto en los anuncios")
        KlsCard {
            OutlinedTextField(tel, { tel = it }, label = { Text("WhatsApp del salón") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ig, { ig = it }, label = { Text("Instagram (ej: @kalesa.belleza)") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            TextButton(enabled = tel != contacto.first || ig != contacto.second, onClick = { scope.launch { c.ia.contacto(tel, ig); toast(ctx, "Guardado ✓") } }) {
                Text("Guardar", color = Kls.Azul, fontWeight = FontWeight.Bold)
            }
        }
        Text("Los diseños usan el logo, la corona, los fondos, el arco, los colores y las letras del Kit Gráfico de Kalesa.", color = Kls.Gris, fontSize = 11.sp)
    }
    if (pedirLlave) LlavePexelsDialog(llavePexels, onDismiss = { pedirLlave = false }) { k ->
        scope.launch { c.ia.pexels(k); resultados = emptyList(); if (consulta.isNotBlank()) buscarFotos(consulta) }
    }
}

@Composable
private fun LlavePexelsDialog(actual: String, onDismiss: () -> Unit, onGuardar: (String) -> Unit) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(actual) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Kls.Tarjeta,
        title = { Text("Fotos de Pexels", style = MaterialTheme.typography.titleLarge, color = Kls.Azul) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pexels tiene muchas fotos profesionales de belleza, gratis y para uso comercial sin crédito obligatorio. Crea una cuenta, pide tu llave de API y pégala aquí.")
                OutlinedButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://www.pexels.com/api/")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {
                    Text("Abrir pexels.com/api", color = Kls.Azul)
                }
                OutlinedTextField(key, { key = it.trim() }, label = { Text("Llave de Pexels") }, singleLine = true, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
                Text("Sin llave se busca en Openverse (fotos libres de Flickr y otros).", color = Kls.Gris, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onGuardar(key); onDismiss() }) { Text("Guardar", color = Kls.Azul, fontWeight = FontWeight.Bold) } },
        dismissButton = {
            if (actual.isNotBlank()) TextButton(onClick = { onGuardar(""); onDismiss() }) { Text("Quitar llave", color = Kls.NoTexto) }
            else TextButton(onClick = onDismiss) { Text("Cancelar", color = Kls.Gris) }
        }
    )
}
