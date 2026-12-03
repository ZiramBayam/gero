package com.gero.personal

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CareProduct
import com.gero.personal.data.CareStore
import com.gero.personal.data.RoutineInstance
import com.gero.personal.domain.CareProductStatus
import com.gero.personal.domain.CareRoutine
import com.gero.personal.domain.activeCareSteps
import kotlinx.coroutines.CancellationException
import org.json.JSONArray

private data class CareArticle(
    val id: String,
    val title: String,
    val tags: List<String>,
    val version: Int,
    val reviewed: String,
    val purpose: String,
    val steps: List<String>,
    val avoid: String,
    val warning: String,
    val sources: List<String>,
) {
    fun matches(query: String): Boolean = listOf(title, purpose, avoid, warning).asSequence()
        .plus(tags).plus(steps).any { it.contains(query, ignoreCase = true) }
}

private fun Context.readCareArticles(): List<CareArticle> {
    val articles = JSONArray(assets.open("care_articles.json").bufferedReader().use { it.readText() })
    return List(articles.length()) { index ->
        val record = articles.getJSONObject(index)
        CareArticle(
            record.getString("id"), record.getString("title"), record.getJSONArray("tags").strings(),
            record.getInt("version"), record.getString("reviewed"), record.getString("purpose"),
            record.getJSONArray("steps").strings(), record.getString("avoid"), record.getString("warning"),
            record.getJSONArray("sources").strings(),
        )
    }
}

private fun JSONArray.strings() = List(length(), ::getString)

@Composable
internal fun CareLibrary(products: List<CareProduct>, openHabits: () -> Unit, openReminders: () -> Unit) {
    val context = LocalContext.current
    val articles = remember(context) { runCatching { context.readCareArticles() }.getOrNull() }
    var selectedArticle by rememberSaveable { mutableStateOf<String?>(null) }
    var routine by rememberSaveable { mutableStateOf<CareRoutine?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val article = articles?.find { it.id == selectedArticle }
    val selection = routine
    BackHandler(article != null || selection != null) {
        if (article != null) selectedArticle = null else routine = null
    }
    if (article != null) {
        TextButton(onClick = { selectedArticle = null }) { Text(stringResource(R.string.back)) }
        CareArticleView(article)
        return
    }
    if (selection != null) {
        TextButton(onClick = { routine = null }) { Text(stringResource(R.string.back)) }
        Text(stringResource(selection.label), style = MaterialTheme.typography.headlineMedium)
        var busy by rememberSaveable { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!busy, { busy = false }, { Text(stringResource(R.string.care_normal)) })
            FilterChip(busy, { busy = true }, { Text(stringResource(R.string.care_busy)) })
        }
        val guide = when (selection) {
            CareRoutine.MORNING -> stringResource(R.string.skin_am_guide)
            CareRoutine.EVENING -> stringResource(R.string.skin_pm_guide)
            CareRoutine.ORAL -> stringResource(R.string.oral_am_guide) + "\n" + stringResource(R.string.oral_pm_guide).lineSequence().first()
        }
        val lines = guide.lineSequence().filter(String::isNotBlank).toList()
        val steps = if (busy && selection == CareRoutine.ORAL) {
            lines.filterNot { it.startsWith("Bersihkan lidah") }
        } else {
            lines
        }
        CareGuideContent(selection, steps, products)
        TextButton(onClick = { selectedArticle = selection.articleId }) { Text(stringResource(R.string.care_read_guide)) }
        return
    }
    CareField(R.string.care_library_search, query, { query = it })
    val term = query.trim()
    val routines = CareRoutine.entries.filter { stringResource(it.label).contains(term, ignoreCase = true) }
    val matches = articles.orEmpty().filter { it.matches(term) }
    if (routines.isNotEmpty()) CareHeading(R.string.care_guides)
    for (item in routines) CareRow(stringResource(item.label)) { routine = item }
    if (term.isEmpty()) {
        CareRow(stringResource(R.string.care_custom_habits), open = openHabits)
        CareRow(stringResource(R.string.care_one_time), open = openReminders)
    }
    if (matches.isNotEmpty()) CareHeading(R.string.care_articles)
    for (match in matches) CareRow(match.title) { selectedArticle = match.id }
    if (articles == null) Text(stringResource(R.string.data_error))
    if (term.isNotEmpty() && routines.isEmpty() && matches.isEmpty()) Text(stringResource(R.string.care_library_empty))
}

@Composable
internal fun CareArticleById(id: String) {
    val context = LocalContext.current
    val article = remember(context, id) { runCatching { context.readCareArticles().find { it.id == id } }.getOrNull() }
    if (article == null) Text(stringResource(R.string.data_error)) else CareArticleView(article)
}

@Composable
private fun CareArticleView(article: CareArticle) {
    Text(article.title, style = MaterialTheme.typography.headlineMedium)
    CareHeading(R.string.care_purpose)
    Text(article.purpose)
    CareHeading(R.string.care_steps)
    CareNumberedSteps(article.steps)
    CareHeading(R.string.care_avoid)
    Text(article.avoid)
    CareHeading(R.string.care_warning)
    Text(article.warning)
    Text(stringResource(R.string.care_reviewed, article.reviewed.careDate(), article.version), style = MaterialTheme.typography.bodySmall)
    val browser = LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    for ((index, source) in article.sources.withIndex()) {
        TextButton(onClick = {
            try {
                browser.openUri(source)
                linkError = false
            } catch (_: ActivityNotFoundException) {
                linkError = true
            } catch (_: IllegalArgumentException) {
                linkError = true
            }
        }) { Text(stringResource(R.string.care_source_label, index + 1, source.substringAfter("https://").substringBefore('/'))) }
    }
    if (linkError) Text(stringResource(R.string.care_source_unavailable), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun CareRoutineSteps(task: RoutineInstance, store: CareStore) {
    val routine = CareRoutine.entries.find { task.routineKey in it.keys }
    val lines = task.guide.lineSequence().filter(String::isNotBlank).toList()
    if (routine == null) {
        CareNumberedSteps(lines)
        return
    }
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<CareProduct>>?>(null, store, retry) {
        try {
            store.products.collect { value = Result.success(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        }
    }
    var reading by rememberSaveable(task.date, task.routineKey) { mutableStateOf(false) }
    val products = result?.getOrNull()
    if (products != null) {
        CareGuideContent(routine, lines, products)
        TextButton(onClick = { reading = true }) { Text(stringResource(R.string.care_read_guide)) }
    } else if (result?.isFailure == true) {
        Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { retry++ }) { Text(stringResource(R.string.try_again)) }
    } else {
        CircularProgressIndicator()
    }
    if (reading) {
        CareForm(R.string.care_guides, { reading = false }, confirmLabel = android.R.string.ok, save = { reading = false }) {
            CareArticleById(routine.articleId)
        }
    }
}

@Composable
private fun CareGuideContent(routine: CareRoutine, guide: List<String>, products: List<CareProduct>) {
    val linked = products.filter { it.routineMask and routine.mask != 0 }
    val statusByRole = linked.groupBy({ it.role }, { it.status })
    val paused = linked.filter { it.status == CareProductStatus.PAUSED }
    val visible = activeCareSteps(routine, guide, statusByRole)
    if (paused.isNotEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CareHeading(R.string.care_adjusted)
                Text(stringResource(R.string.care_paused_description))
            }
        }
    }
    if (visible.isEmpty()) Text(stringResource(R.string.care_no_steps)) else CareNumberedSteps(visible)
    val active = linked.filter { it.status.active }
    if (active.isNotEmpty()) {
        CareHeading(R.string.care_linked_products)
        for (product in active) Text(stringResource(R.string.care_history_entry, product.name, stringResource(product.status.label)))
    }
    var productId by rememberSaveable { mutableStateOf<Long?>(null) }
    for (product in paused) {
        TextButton(onClick = { productId = product.id }) { Text(stringResource(R.string.care_open_paused_named, product.name)) }
    }
    val detail = paused.find { it.id == productId }
    if (detail != null) {
        AlertDialog(
            onDismissRequest = { productId = null },
            title = { Text(detail.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InventoryDetails(detail)
                }
            },
            confirmButton = { TextButton(onClick = { productId = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

@Composable
private fun CareNumberedSteps(lines: List<String>) {
    lines.forEachIndexed { index, part ->
        Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text((index + 1).toString(), color = MaterialTheme.colorScheme.primary)
                Text(part, modifier = Modifier.weight(1f))
            }
        }
    }
}
