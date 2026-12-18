package com.example.healthcoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.Product
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
private fun ResultRow(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 14.sp)
        Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

/** Searches recent foods, My foods and (after 3+ characters, debounced) Open Food Facts by name. */
@Composable
fun FoodSearchDialog(
    recent: List<Food>, custom: List<CustomFood>, online: Boolean,
    search: suspend (String) -> List<Product>,
    onLogRecent: (Food) -> Unit, onLogCustom: (CustomFood) -> Unit, onPickProduct: (Product) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Product>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        results = emptyList()
        if (q.trim().length < 3 || !online) { loading = false; return@LaunchedEffect }
        loading = true
        delay(500)
        results = search(q.trim())
        loading = false
    }
    val ql = q.trim().lowercase()
    val rec = (if (ql.isEmpty()) recent else recent.filter { it.text.lowercase().contains(ql) }).distinctBy { it.text }.take(5)
    val own = (if (ql.isEmpty()) custom else custom.filter { it.name.lowercase().contains(ql) }).take(5)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Search food") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    q, { q = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Name, e.g. skyr, oats, pizza") }, leadingIcon = { Icon(Icons.Filled.Search, null) }
                )
                if (own.isNotEmpty()) {
                    SectionTitle("My foods")
                    own.forEach { c -> ResultRow(c.name, "${c.kcal} kcal \u00B7 P ${c.protein} \u00B7 C ${c.carbs} \u00B7 F ${c.fat}") { onLogCustom(c) } }
                }
                if (rec.isNotEmpty()) {
                    SectionTitle("Recent")
                    rec.forEach { f -> ResultRow(f.text, "${f.kcal} kcal \u00B7 P ${f.protein} \u00B7 C ${f.carbs} \u00B7 F ${f.fat}") { onLogRecent(f) } }
                }
                SectionTitle("Open Food Facts \u00B7 per 100 g")
                when {
                    !online -> Text("You're offline \u2014 online search needs internet.", color = Muted, fontSize = 13.sp)
                    q.trim().length < 3 -> Text("Type at least 3 letters to search online.", color = Muted, fontSize = 13.sp)
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    results.isEmpty() -> Text("No results.", color = Muted, fontSize = 13.sp)
                    else -> results.forEach { p ->
                        ResultRow(p.name, "${p.kcal100.roundToInt()} kcal \u00B7 P ${p.protein100.roundToInt()} \u00B7 C ${p.carbs100.roundToInt()} \u00B7 F ${p.fat100.roundToInt()}") { onPickProduct(p) }
                    }
                }
            }
        }
    )
}
