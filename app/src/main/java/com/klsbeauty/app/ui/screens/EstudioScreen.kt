package com.klsbeauty.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.ai.IaConfig
import com.klsbeauty.app.data.db.ServiceEntity
import com.klsbeauty.app.marca.*
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EstudioScreen(c: AppContainer, nav: NavHostController, promoId: Long? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val cfg by c.ia.config.collectAsState(initial = IaConfig())
    val contacto by c.ia.contacto.collectAsState(initial = "" to "")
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

    val final = remember(pieza, contacto) { Marca.ajustar(pieza, contacto.first, contacto.second) }
    val vista by produceState<android.graphics.Bitmap?>(null, final.first, formato) { value = withContext(Dispatchers.Default) { lienzo.dibujar(final.first, formato, .5f) } }
    val fotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        if (u != null) scope.launch {
            val bm = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
            if (bm != null) pieza = pieza.copy(plantilla = Plantilla.FOTO, foto = bm)
        }
    }

    fun revisarDescuento(sv: ServiceEntity?, pct: Int?) { revision = if (sv != null && pct != null && pct > 0) Marca.revisar(sv, pct, b.s) else null }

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
    }

    suspend fun generarFinal(): android.graphics.Bitmap = withContext(Dispatchers.Default) { lienzo.dibujar(final.first, formato) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader("Siempre con la marca", "Estudio de marca")

        KlsCard {
            Text("¿Qué quieres anunciar?", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
            OutlinedTextField(pedido, { pedido = it }, placeholder = { Text("Ej: anuncia que hoy hay 40 % en uñas") }, colors = klsFieldColors(), modifier = Modifier.fillMaxWidth(), minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = pedido.isNotBlank() && !trabajando, onClick = {
                    trabajando = true
                    scope.launch {
                        val r = if (cfg.listo(cfg.anuncios)) Marca.redactar(ctx, cfg, pedido, b.services) else Marca.plantillaFija(pedido, b.services).copy(ajustes = listOf("${cfg.anuncios.titulo} no está configurada; usé la plantilla fija"))
                        pieza = r.pieza.copy(foto = pieza.foto); caption = r.caption; ajustes = r.ajustes; motorUsado = r.motor
                        revisarDescuento(r.servicio, r.descuento)
                        trabajando = false
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text(if (trabajando) "Redactando…" else "Crear con IA") }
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

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            vista?.let {
                Image(it.asImageBitmap(), "Vista previa", Modifier.fillMaxWidth(if (formato == Formato.POST) .85f else .62f)
                    .aspectRatio(formato.w.toFloat() / formato.h).clip(RoundedCornerShape(8.dp)).border(1.dp, Kls.Linea, RoundedCornerShape(8.dp)))
            } ?: CircularProgressIndicator(color = Kls.Oro)
        }
        if (pieza.plantilla == Plantilla.FOTO) OutlinedButton(onClick = { fotoPicker.launch("image/*") }) { Text(if (pieza.foto == null) "Elegir foto del trabajo" else "Cambiar foto", color = Kls.Azul) }
        if (pieza.plantilla == Plantilla.FOTO) Text("Usa solo fotos de clientas que autorizaron sus datos e imagen.", color = Kls.Gris, fontSize = 11.sp)

        SectionTitle("Textos")
        KlsCard {
            @Composable fun campo(et: String, v: String, lim: Int, f: (String) -> Unit) =
                OutlinedTextField(v, f, label = { Text(et) }, supportingText = { Text("${v.length}/$lim", color = if (v.length > lim) Kls.NoTexto else Kls.Gris) },
                    colors = klsFieldColors(), modifier = Modifier.fillMaxWidth())
            campo("Rótulo (arriba, en mayúsculas)", pieza.etiqueta, Marca.LIM_ETIQUETA) { pieza = pieza.copy(etiqueta = it) }
            campo(if (pieza.plantilla == Plantilla.LEMA) "Frase" else "Título", pieza.titulo, Marca.LIM_TITULO) { pieza = pieza.copy(titulo = it) }
            campo("Subtítulo", pieza.subtitulo, Marca.LIM_SUB) { pieza = pieza.copy(subtitulo = it) }
            campo("Detalle", pieza.detalle, Marca.LIM_DETALLE) { pieza = pieza.copy(detalle = it) }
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
        Text("Los diseños usan el logo, la corona, los fondos, los colores y las letras del Kit Gráfico de Kalesa.", color = Kls.Gris, fontSize = 11.sp)
    }
}
