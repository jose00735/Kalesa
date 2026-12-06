package com.klsbeauty.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.klsbeauty.app.data.Glosario
import com.klsbeauty.app.ui.components.*
import com.klsbeauty.app.ui.theme.Kls

@Composable
fun GlossaryScreen() {
    var q by remember { mutableStateOf("") }
    val l = Glosario.terminos.filter { it.second.contains(q, true) || it.third.contains(q, true) }
    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PageHeader("Palabras del negocio", "Glosario") }
        item { SearchBox(q, { q = it }, "Buscar término") }
        l.groupBy { it.first }.forEach { (grupo, termino) ->
            item { SectionTitle(grupo) }
            items(termino, key = { it.second }) { t ->
                KlsCard {
                    Text(t.second, color = Kls.Azul, style = MaterialTheme.typography.titleMedium)
                    Text(t.third, color = Kls.Texto, fontSize = 13.sp)
                }
            }
        }
    }
}
