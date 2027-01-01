package com.example.healthcoach.ui

import java.util.Locale

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthcoach.R
import com.example.healthcoach.data.CustomFood
import com.example.healthcoach.data.Food
import com.example.healthcoach.data.Product
import com.example.healthcoach.data.fmt1
import com.example.healthcoach.data.foodSearchKey
import com.example.healthcoach.data.foodSearchRank
import com.example.healthcoach.data.historyFoodMatches
import com.example.healthcoach.data.per100
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Lower-case text without accents or umlauts so "müsli" finds "Muesli" and "müsli". */
internal fun searchKey(s: String): String = foodSearchKey(s)

@Composable
private fun ResultRow(title: String, sub: String, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 6.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 14.sp)
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        trailing?.invoke()
    }
}

/** Searches the local history, recent foods, My foods and (after 3+ characters, debounced) Open Food Facts by name. */
@Composable
fun FoodSearchDialog(
    recent: List<Food>, custom: List<CustomFood>, online: Boolean,
    search: suspend (String) -> List<Product>,
    onLogRecent: (Food) -> Unit, onLogCustom: (CustomFood) -> Unit, onFavoriteRecent: (Food) -> Unit,
    onPickProduct: (Product) -> Unit, onAiDescribe: (String) -> Unit = {},
    history: List<Food> = emptyList(), onDismiss: () -> Unit
) {
    var q by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Product>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(q, attempt) {
        results = emptyList()
        failed = false
        if (q.trim().length < 3 || !online) { loading = false; return@LaunchedEffect }
        loading = true
        delay(500)
        try {
            results = search(q.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
        loading = false
    }
    val ql = searchKey(q)
    val rec = (if (ql.isEmpty()) recent else recent.filter { searchKey(it.text).contains(ql) }
        .sortedBy { foodSearchRank(it.text, ql) }).distinctBy { it.text }.take(5)
    val own = (if (ql.isEmpty()) custom else custom.filter { searchKey(it.name).contains(ql) }
        .sortedBy { foodSearchRank(it.name, ql) }).take(5)
    val hist = remember(history, q) { historyFoodMatches(history, q, 8) }
        .filter { h -> rec.none { it.text.equals(h.text, ignoreCase = true) } && own.none { it.name.equals(h.text, ignoreCase = true) } }
        .take(5)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
        title = { Text(stringResource(R.string.nut_search_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    q, { q = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.nut_search_label)) }, leadingIcon = { Icon(Icons.Filled.Search, null) }
                )
                if (own.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.nut_my_foods))
                    own.forEach { c ->
                        ResultRow(c.name, stringResource(R.string.n2_macros_full, c.kcal.fmt1(), c.protein.fmt1(), c.carbs.fmt1(), c.fat.fmt1()), onClick = { onLogCustom(c) })
                    }
                }
                if (rec.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.nut_recent))
                    rec.forEach { f ->
                        val isFav = custom.any { it.name.equals(f.text, ignoreCase = true) }
                        ResultRow(
                            f.text, stringResource(R.string.n2_macros_full, f.kcal.fmt1(), f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1()),
                            onClick = { onLogRecent(f) }
                        ) {
                            IconButton(onClick = { onFavoriteRecent(f) }) {
                                Icon(
                                    if (isFav) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    stringResource(if (isFav) R.string.nut_favorite_remove else R.string.nut_favorite_add),
                                    tint = if (isFav) com.example.healthcoach.ui.Orange else Muted
                                )
                            }
                        }
                    }
                }
                if (hist.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.fn_search_history))
                    hist.forEach { f ->
                        val p = per100(f)
                        val sub = if (p != null)
                            stringResource(R.string.n2_food_detail_per100, p.kcal.fmt1(), p.protein.fmt1(), p.carbs.fmt1(), p.fat.fmt1())
                        else stringResource(R.string.n2_macros_full, f.kcal.fmt1(), f.protein.fmt1(), f.carbs.fmt1(), f.fat.fmt1())
                        ResultRow(f.text, sub, onClick = { onLogRecent(f) })
                    }
                }
                SectionTitle(stringResource(R.string.nut_off_title))
                when {
                    !online -> Text(stringResource(R.string.nut_search_offline), color = Muted, fontSize = 13.sp)
                    q.trim().length < 3 -> Text(stringResource(R.string.nut_search_min_chars), color = Muted, fontSize = 13.sp)
                    loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    failed -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(stringResource(R.string.fn_search_error), Modifier.weight(1f), color = Warn, fontSize = 13.sp)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.common_retry), fontSize = 12.sp) }
                    }
                    results.isEmpty() -> Text(stringResource(R.string.nut_search_no_results), color = Muted, fontSize = 13.sp)
                    else -> results.forEach { p ->
                        val quality = listOfNotNull(
                            p.nutriscore.takeIf { it.isNotBlank() }?.let { stringResource(R.string.r2_off_nutriscore, it.uppercase(Locale.ROOT)) },
                            p.novaGroup?.let { stringResource(R.string.r2_off_nova, it) }
                        ).joinToString(" · ")
                        ResultRow(
                            p.name,
                            stringResource(
                                R.string.fn_search_per100,
                                p.kcal100.fmt1(), p.protein100.fmt1(), p.carbs100.fmt1(), p.fat100.fmt1()
                            ) + if (quality.isNotBlank()) " · $quality" else "",
                            onClick = { onPickProduct(p) }
                        )
                    }
                }
                HorizontalDivider(color = Line.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 6.dp))
                // Generic or homemade foods are often not in Open Food Facts; the AI can estimate them from a description.
                TextButton(
                    onClick = { onAiDescribe(q.trim()) }, modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.AutoAwesome, null, tint = Pink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.nut_ai_log_search), fontSize = 13.sp)
                }
            }
        }
    )
}
