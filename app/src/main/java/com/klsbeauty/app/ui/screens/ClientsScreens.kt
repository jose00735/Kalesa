package com.klsbeauty.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.data.db.ClientEntity
import com.klsbeauty.app.data.db.PhotoEntity
import com.klsbeauty.app.domain.ClientStats
import com.klsbeauty.app.domain.ClientStatus
import com.klsbeauty.app.domain.Fmt
import com.klsbeauty.app.domain.Metrics
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

private val FUENTES = listOf("Instagram", "Referida por clienta", "WhatsApp", "Vecina del barrio", "Volante", "Google Maps", "Otro")
private val FORMAS = listOf("Almendra", "Cuadrada", "Coffin", "Ovalada", "Stiletto", "Natural", "Otra")
private val LARGOS = listOf("Corto", "Medio", "Largo", "Extra largo")
private val ESTILOS = listOf("Minimalista", "Llamativa", "Elegante", "Cambia cada vez")
private val LINEAS = listOf("Uñas", "Color", "Cejas y pestañas", "Varias")

private fun fichaCampos(c: ClientEntity?) = listOf(
    FieldSpec("nombre", "Nombre", c?.name.orEmpty(), required = true),
    FieldSpec("tel", "WhatsApp", c?.phone.orEmpty(), FieldType.PHONE),
    FieldSpec("fuente", "¿Cómo nos conoció?", c?.source.orEmpty().ifEmpty { FUENTES.last() }, FieldType.SELECT, FUENTES),
    FieldSpec("linea", "Línea favorita", c?.favoriteLine ?: LINEAS[0], FieldType.SELECT, LINEAS),
    FieldSpec("forma", "Forma de uñas", c?.nailShape.orEmpty().ifEmpty { FORMAS[0] }, FieldType.SELECT, FORMAS),
    FieldSpec("largo", "Largo", c?.nailLength.orEmpty().ifEmpty { LARGOS[1] }, FieldType.SELECT, LARGOS),
    FieldSpec("colores", "Colores favoritos", c?.colors.orEmpty()),
    FieldSpec("estilo", "Estilo", c?.style.orEmpty().ifEmpty { ESTILOS[0] }, FieldType.SELECT, ESTILOS),
    FieldSpec("cumple", "Cumpleaños (dd/mm)", c?.birthday.orEmpty()),
    FieldSpec("bebida", "Bebida favorita", c?.drink.orEmpty()),
    FieldSpec("atencion", "Cómo le gusta la atención", c?.attentionPref.orEmpty()),
    FieldSpec("notas", "Cuidados y notas", c?.careNotes.orEmpty(), FieldType.MULTILINE),
    FieldSpec("consent", "Autorizó el tratamiento de sus datos (Ley 1581)", (c?.dataConsent ?: false).toString(), FieldType.SWITCH)
)

private fun desdeFicha(base: ClientEntity?, v: Map<String, String>) = (base ?: ClientEntity(name = "")).copy(
    name = v["nombre"].orEmpty().trim(), phone = v["tel"].orEmpty().trim(), source = v["fuente"].orEmpty(),
    favoriteLine = v["linea"].orEmpty(), nailShape = v["forma"].orEmpty(), nailLength = v["largo"].orEmpty(),
    colors = v["colores"].orEmpty(), style = v["estilo"].orEmpty(), birthday = v["cumple"].orEmpty(),
    drink = v["bebida"].orEmpty(), attentionPref = v["atencion"].orEmpty(), careNotes = v["notas"].orEmpty(),
    dataConsent = v["consent"] == "true"
)

@Composable
fun ClientFormDialog(c: AppContainer, cliente: ClientEntity?, onDismiss: () -> Unit, onSaved: (Long) -> Unit = {}) {
    val guardar = rememberGuardar(c, Tablas.clientas) { onSaved(it) }
    FormDialog(if (cliente == null) "Nueva clienta" else "Editar ficha", fichaCampos(cliente), onDismiss) { v ->
        guardar(cliente, desdeFicha(cliente, v))
    }
}

@Composable
fun ClientsScreen(c: AppContainer, nav: NavHostController) {
    val b = rememberBiz(c)
    var q by remember { mutableStateOf("") }
    var filtro by remember { mutableStateOf("Todas") }
    var nueva by remember { mutableStateOf(false) }
    val stats = remember(b.clients, b.visits, b.s) { Metrics.clientStats(b.clients, b.visits, b.s) }
    val cumples = remember(b.clients) { Metrics.birthdays(b.clients).map { it.second.id }.toSet() }
    val lista = stats.filter {
        it.client.name.contains(q, true) && when (filtro) {
            "Cumpleaños" -> it.client.id in cumples
            "En riesgo" -> it.status == ClientStatus.RIESGO
            "Perdidas" -> it.status == ClientStatus.PERDIDA
            "Activas" -> it.status == ClientStatus.ACTIVA
            else -> true
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PageHeader("Tu cartera", "Clientas") }
            item { SearchBox(q, { q = it }, "Buscar clienta") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Todas", "Cumpleaños", "En riesgo", "Perdidas", "Activas")) { f ->
                        FilterChip(selected = filtro == f, onClick = { filtro = f }, label = { Text(f) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Kls.Azul, selectedLabelColor = Kls.OroBrillo))
                    }
                }
            }
            if (lista.isEmpty()) item { EmptyState("Aún no hay clientas aquí") }
            items(lista, key = { it.client.id }) { s -> ClientRow(s, b) { nav.navigate("clienta/${s.client.id}") } }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { AddFab("Nueva clienta") { nueva = true } }
    }
    if (nueva) ClientFormDialog(c, null, { nueva = false }) { nav.navigate("clienta/$it") }
}

@Composable
private fun ClientRow(s: ClientStats, b: Biz, onClick: () -> Unit) {
    KlsCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.client.name, style = MaterialTheme.typography.titleMedium, color = Kls.Azul, modifier = Modifier.weight(1f))
            Tag(s.status.label, when (s.status) {
                ClientStatus.ACTIVA -> TagKind.OK; ClientStatus.RIESGO -> TagKind.ALERTA
                ClientStatus.PERDIDA -> TagKind.NO; else -> TagKind.NUEVA
            })
        }
        Text("${s.visits} visitas · ${Fmt.money(s.total)} · última ${Fmt.day(s.lastDay)}", color = Kls.Gris, fontSize = 13.sp)
        s.favoriteServiceId?.let { id -> b.serviceMap[id]?.let { Text("Favorito: ${it.name}", color = Kls.Gris, fontSize = 13.sp) } }
    }
}

@Composable
fun ClientDetailScreen(c: AppContainer, id: Long, nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val cliente by rememberFlow<ClientEntity?>(null, id) { c.repo.clients.byId(id) }
    val fotos by rememberFlow(emptyList<PhotoEntity>(), id) { c.repo.photos.byClient(id) }
    var editar by remember { mutableStateOf(false) }
    var borrar by remember { mutableStateOf(false) }
    var fotoBorrar by remember { mutableStateOf<PhotoEntity?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val rel = "photos/client_${id}_${com.klsbeauty.app.Reloj.ms()}.jpg"
            withContext(Dispatchers.IO) {
                val f = File(ctx.filesDir, rel).also { it.parentFile?.mkdirs() }
                ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            }
            c.repo.guardar(Tablas.fotos, PhotoEntity(clientId = id, path = rel))
        }
    }
    val cl = cliente ?: run { Text("Cargando ficha…", Modifier.padding(24.dp), color = Kls.Gris); return }
    val st = Metrics.clientStats(listOf(cl), b.visits, b.s).first()
    val suyas = b.visits.filter { it.clientId == id }.sortedByDescending { it.day }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader(cl.favoriteLine, cl.name)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Visitas", st.visits.toString(), Modifier.weight(1f))
            StatCard("Total", Fmt.money(st.total), Modifier.weight(1f))
            StatCard("Estado", st.status.label, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openWhatsApp(ctx, cl.phone, "Hola ${firstName(cl.name)} 💛") },
                colors = ButtonDefaults.buttonColors(containerColor = Kls.Azul)) { Text("WhatsApp") }
            OutlinedButton(onClick = { editar = true }) { Text("Editar ficha", color = Kls.Azul) }
            OutlinedButton(onClick = { borrar = true }) { Text("Borrar", color = Kls.NoTexto) }
        }
        SectionTitle("Ficha")
        KlsCard {
            KeyValue("WhatsApp", cl.phone.ifEmpty { "—" }); KeyValue("Nos conoció por", cl.source.ifEmpty { "—" })
            KeyValue("Forma · largo", "${cl.nailShape} · ${cl.nailLength}"); KeyValue("Colores", cl.colors.ifEmpty { "—" })
            KeyValue("Estilo", cl.style.ifEmpty { "—" }); KeyValue("Cumpleaños", cl.birthday.ifEmpty { "—" })
            KeyValue("Bebida", cl.drink.ifEmpty { "—" }); KeyValue("Atención", cl.attentionPref.ifEmpty { "—" })
            if (cl.careNotes.isNotBlank()) Text(cl.careNotes, color = Kls.Gris, fontSize = 13.sp)
            if (!cl.dataConsent) Tag("Sin autorización de datos", TagKind.ALERTA)
        }
        SectionTitle("Fotos de trabajos")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(fotos, key = { it.id }) { f ->
                AsyncImage(File(ctx.filesDir, f.path), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(110.dp).clip(RoundedCornerShape(10.dp)).clickable { fotoBorrar = f })
            }
        }
        OutlinedButton(onClick = { picker.launch("image/*") }) { Text("Agregar foto", color = Kls.Azul) }
        SectionTitle("Historial de visitas")
        if (suyas.isEmpty()) EmptyState("Sin visitas registradas")
        suyas.forEach { v ->
            KlsCard {
                Row { Text(b.serviceMap[v.serviceId]?.name ?: "Servicio", Modifier.weight(1f), color = Kls.Azul)
                    Text(Fmt.money(v.price), color = Kls.Texto) }
                Text(Fmt.day(v.day), color = Kls.Gris, fontSize = 12.sp)
            }
        }
    }
    if (editar) ClientFormDialog(c, cl, { editar = false })
    if (borrar) BorrarDialog("a ${cl.name} (con sus ventas y fotos)", { borrar = false }) { m ->
        scope.launch { c.repo.borrarClienta(cl, m); nav.popBackStack() }
    }
    fotoBorrar?.let { f ->
        BorrarDialog("esta foto", { fotoBorrar = null }) { m ->
            scope.launch { withContext(Dispatchers.IO) { File(ctx.filesDir, f.path).delete() }; c.repo.borrar(Tablas.fotos, f, m) }
        }
    }
}
