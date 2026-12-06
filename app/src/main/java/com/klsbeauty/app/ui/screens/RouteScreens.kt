package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.klsbeauty.app.AppContainer
import com.klsbeauty.app.data.Etapas
import com.klsbeauty.app.data.Tablas
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls
import kotlinx.coroutines.launch

@Composable
fun RouteScreen(c: AppContainer, nav: NavHostController) {
    val b = rememberBiz(c)
    val hechas = b.checklist.count { it.done }
    val total = b.checklist.size.coerceAtLeast(1)
    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PageHeader("De la idea a la apertura", "Ruta del negocio") }
        item {
            KlsCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProgressRing(hechas.toFloat() / total, "${hechas * 100 / total} %")
                    Column {
                        Text("$hechas de ${b.checklist.size} tareas", style = MaterialTheme.typography.titleMedium, color = Kls.Azul)
                        Text("Quedan ${b.checklist.size - hechas} tareas de las 11 etapas", color = Kls.Gris, fontSize = 13.sp)
                    }
                }
            }
        }
        item { InfoBox(BoxKind.NOTA, "El gerente sigue esta ruta", "Con la IA encendida, el Gerente sabe en qué etapa vas y empuja las tareas pendientes de la etapa actual.") }
        items(Etapas.todas, key = { it.numero }) { e ->
            val l = b.checklist.filter { it.stage == e.numero }
            val ok = l.count { it.done }
            KlsCard(onClick = { nav.navigate("ruta/${e.numero}") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${e.numero}", color = Kls.Oro, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(36.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.nombre, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                        Text("${e.cuando} · ${e.objetivo}", color = Kls.Gris, fontSize = 12.sp)
                    }
                    if (l.isNotEmpty() && ok == l.size) Tag("Lista", TagKind.OK) else Text("$ok/${l.size}", color = Kls.Gris)
                }
                if (l.isNotEmpty()) LinearProgressIndicator(progress = { ok.toFloat() / l.size }, color = Kls.OroClaro, trackColor = Kls.Arena,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp))
            }
        }
    }
}

@Composable
fun EtapaScreen(c: AppContainer, n: Int) {
    val scope = rememberCoroutineScope()
    val b = rememberBiz(c)
    val e = Etapas.todas.firstOrNull { it.numero == n } ?: return
    val items = b.checklist.filter { it.stage == n }.sortedBy { it.sortOrder }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageHeader("Etapa $n · ${e.cuando}", e.nombre)
        Text(e.objetivo, color = Kls.Oro, style = MaterialTheme.typography.titleMedium)
        ResumenBox(e.resumen)
        SectionTitle("Lista de chequeo")
        KlsCard {
            items.forEach { it0 ->
                ChecklistRow(it0.text, it0.done) { marcado ->
                    scope.launch { c.repo.guardar(Tablas.ruta, it0.copy(done = marcado)) }
                }
            }
            if (items.isEmpty()) Text("Esta lista de chequeo está vacía", color = Kls.Gris)
        }
        Text("Módulo relacionado: ${e.moduloNombre}", color = Kls.Gris, fontSize = 12.sp)
    }
}
