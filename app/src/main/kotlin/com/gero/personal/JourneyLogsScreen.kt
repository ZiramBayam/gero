package com.gero.personal

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.JourneyLogDraft
import com.gero.personal.data.JourneyLogEntity
import com.gero.personal.data.JourneyLogsStore
import com.gero.personal.data.JourneyPhotoEntity
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.JourneyLogKind
import com.gero.personal.domain.JourneyLogSource
import com.gero.personal.domain.JourneyMovement
import com.gero.personal.domain.JourneyPhotoCategory
import com.gero.personal.domain.JourneyWeek
import com.gero.personal.domain.journeyInputTime
import com.gero.personal.domain.journeySleepRange
import com.gero.personal.domain.journeyWeeklyStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

internal enum class JourneyLogsSection { RECORDS, TRENDS, PHOTOS }

private val logLocale = Locale.forLanguageTag("id-ID")
private val logDate = DateTimeFormatter.ofPattern("d MMM yyyy", logLocale)
private val logDateTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", logLocale)
private val logTime = DateTimeFormatter.ofPattern("HH:mm", logLocale)

@Composable
internal fun JourneyLogsScreen(
    today: LocalDate,
    zone: ZoneId,
    store: JourneyLogsStore,
    onBack: () -> Unit,
    initialKind: JourneyLogKind? = null,
    initialDate: LocalDate = today,
    initialSection: JourneyLogsSection = JourneyLogsSection.RECORDS,
    showWeight: Boolean = true,
) {
    var section by rememberSaveable { mutableStateOf(initialSection.name) }
    var day by rememberSaveable { mutableStateOf(initialDate.toString()) }
    var recordId by rememberSaveable { mutableStateOf(if (initialKind == null) null else UUID.randomUUID().toString()) }
    var recordKind by rememberSaveable { mutableStateOf(initialKind?.name) }
    var recordNew by rememberSaveable { mutableStateOf(initialKind != null) }
    var photoId by rememberSaveable { mutableStateOf<String?>(null) }
    var photoNew by rememberSaveable { mutableStateOf(false) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val visibleSection = JourneyLogsSection.valueOf(section)
    val selected = runCatching { LocalDate.parse(day) }.getOrNull()?.takeIf { it <= today }
    val originalDate = selected ?: initialDate
    val trendFirst = today.minusDays(55)
    val records by produceState<Result<List<JourneyLogEntity>>?>(null, section, selected, revision, today) {
        value = null
        value = journeyLoad {
            if (visibleSection == JourneyLogsSection.PHOTOS) emptyList()
            else if (visibleSection == JourneyLogsSection.TRENDS) store.records(trendFirst, today)
            else if (selected != null) store.records(selected, selected)
            else emptyList()
        }
    }
    val photos by produceState<Result<List<JourneyPhotoEntity>>?>(null, section, revision) {
        if (visibleSection == JourneyLogsSection.PHOTOS) {
            value = null
            value = journeyLoad { store.photos() }
        }
    }

    fun back() {
        if (saving) return
        error = false
        when {
            initialKind != null -> onBack()
            photoId != null -> photoId = null
            recordKind != null -> {
                recordKind = null
                recordId = null
            }
            else -> onBack()
        }
    }

    fun mutate(after: () -> Unit = {}, operation: suspend () -> Unit) {
        if (saving) return
        saving = true
        error = false
        scope.launch {
            try {
                operation()
                revision++
                if (photoId != null) photoId = null
                if (recordKind != null) {
                    if (initialKind != null) onBack()
                    recordKind = null
                    recordId = null
                }
                after()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            } finally {
                saving = false
            }
        }
    }

    if (error) Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error)

    val editingRecord = recordId
    val editingKind = recordKind?.let(JourneyLogKind::valueOf)
    if (editingRecord != null && editingKind != null) {
        val existing = records?.getOrNull()?.firstOrNull { it.id == editingRecord }
        if (!recordNew && existing == null) {
            BackHandler { back() }
            TextButton(onClick = { back() }) { Text(stringResource(R.string.back)) }
            JourneyLoadStatus(records != null) { revision++ }
            return
        }
        if (!showWeight && editingKind == JourneyLogKind.WEIGHT) {
            BackHandler { back() }
            TextButton(onClick = { back() }) { Text(stringResource(R.string.back)) }
            return
        }
        val draft = existing?.draft() ?: JourneyLogDraft(
            editingRecord, editingKind, originalDate, zone, LocalTime.now(zone),
            movement = JourneyMovement.WALK.takeIf { editingKind == JourneyLogKind.ACTIVITY },
        )
        key(editingRecord) {
            JourneyRecordEditor(draft, existing != null, today, saving, { back() },
                onSave = { data -> mutate { store.save(data) } },
                onDelete = { mutate { store.delete(editingRecord) } },
            )
        }
        return
    }

    val editingPhoto = photoId
    if (editingPhoto != null) {
        val photo = photos?.getOrNull()?.firstOrNull { it.id == editingPhoto }
        if (!photoNew && photo == null) {
            BackHandler { back() }
            TextButton(onClick = { back() }) { Text(stringResource(R.string.back)) }
            JourneyLoadStatus(photos != null) { revision++ }
            return
        }
        key(editingPhoto) {
            JourneyPhotoEditor(
                photo, originalDate, today, store, saving, { back() },
                onSave = { date, category, note, uri, release ->
                    mutate(release) { store.savePhoto(editingPhoto, date, category, note, uri) }
                },
                onDelete = { mutate { store.deletePhoto(editingPhoto) } },
            )
        }
        return
    }

    BackHandler { back() }
    TextButton(onClick = { back() }) { Text(stringResource(R.string.back)) }
    JourneyChoice(
        stringResource(visibleSection.label), JourneyLogsSection.entries,
        { stringResource(it.label) },
    ) { section = it.name }
    Text(stringResource(visibleSection.label), style = MaterialTheme.typography.displaySmall)
    when (visibleSection) {
        JourneyLogsSection.RECORDS -> {
            JourneyField(day, { day = it.take(10) }, R.string.journey_logs_day)
            val data = records?.getOrNull()
            when {
                selected == null -> Text(stringResource(R.string.journey_logs_invalid))
                data == null -> JourneyLoadStatus(records?.isFailure == true) { revision++ }
                else -> {
                    val visible = data.filter { showWeight || it.kind != JourneyLogKind.WEIGHT.name }
                    if (visible.isEmpty()) Text(stringResource(R.string.journey_logs_empty))
                    visible.forEach { item ->
                        JourneyLogCard {
                            JourneyRecordText(item)
                            TextButton(onClick = { recordId = item.id; recordKind = item.kind; recordNew = false }) {
                                Text(stringResource(R.string.journey_logs_edit))
                            }
                        }
                    }
                    JourneyLogKind.entries.filter { showWeight || it != JourneyLogKind.WEIGHT }.forEach { kind ->
                        OutlinedButton(onClick = { recordId = UUID.randomUUID().toString(); recordKind = kind.name; recordNew = true }) {
                            Text(stringResource(kind.label))
                        }
                    }
                }
            }
        }
        JourneyLogsSection.TRENDS -> {
            val data = records?.getOrNull()
            if (data == null) JourneyLoadStatus(records?.isFailure == true) { revision++ }
            else JourneyLogsTrends(data, trendFirst, today, showWeight)
        }
        JourneyLogsSection.PHOTOS -> {
            val data = photos?.getOrNull()
            if (data == null) JourneyLoadStatus(photos?.isFailure == true) { revision++ }
            else {
                var limit by rememberSaveable { mutableIntStateOf(24) }
                Text(stringResource(R.string.journey_logs_photo_privacy))
                Button(onClick = { photoId = UUID.randomUUID().toString(); photoNew = true }) {
                    Text(stringResource(R.string.journey_logs_photo_add))
                }
                if (data.isEmpty()) Text(stringResource(R.string.journey_logs_photo_empty))
                data.take(limit).forEach { photo ->
                    JourneyLogCard {
                        JourneyPhotoPreview(store, photo)
                        Text(LocalDate.parse(photo.localDate).format(logDate), style = MaterialTheme.typography.titleMedium)
                        if (photo.note.isNotBlank()) Text(photo.note)
                        TextButton(onClick = { photoId = photo.id; photoNew = false }) { Text(stringResource(R.string.journey_logs_edit)) }
                    }
                }
                if (limit < data.size) OutlinedButton(onClick = { limit += 24 }) { Text(stringResource(R.string.journey_logs_show_more)) }
            }
        }
    }
}

private suspend fun <T> journeyLoad(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

private val JourneyLogsSection.label: Int
    get() = when (this) {
        JourneyLogsSection.RECORDS -> R.string.journey_logs_title
        JourneyLogsSection.TRENDS -> R.string.journey_logs_trends
        JourneyLogsSection.PHOTOS -> R.string.journey_logs_photos
    }

private val JourneyLogKind.label: Int
    get() = when (this) {
        JourneyLogKind.ACTIVITY -> R.string.journey_logs_activity
        JourneyLogKind.SLEEP -> R.string.journey_logs_sleep
        JourneyLogKind.WEIGHT -> R.string.journey_logs_weight
    }

private val JourneyMovement.label: Int
    get() = when (this) {
        JourneyMovement.WALK -> R.string.journey_logs_walk
        JourneyMovement.STRENGTH -> R.string.journey_logs_strength
        JourneyMovement.CYCLING -> R.string.journey_logs_cycling
        JourneyMovement.OTHER -> R.string.journey_logs_other
    }

private val Comfort.label: Int
    get() = when (this) {
        Comfort.GOOD -> R.string.journey_logs_good
        Comfort.OKAY -> R.string.journey_logs_okay
        Comfort.LOW -> R.string.journey_logs_low
    }

private val JourneyPhotoCategory.label: Int
    get() = when (this) {
        JourneyPhotoCategory.GENERAL -> R.string.journey_logs_category_general
        JourneyPhotoCategory.SKIN -> R.string.journey_logs_category_skin
        JourneyPhotoCategory.BODY -> R.string.journey_logs_category_body
    }

@Composable
private fun JourneyRecordEditor(
    draft: JourneyLogDraft,
    existing: Boolean,
    today: LocalDate,
    saving: Boolean,
    onBack: () -> Unit,
    onSave: (JourneyLogDraft) -> Unit,
    onDelete: () -> Unit,
) {
    var date by rememberSaveable { mutableStateOf(draft.date.toString()) }
    var time by rememberSaveable { mutableStateOf(draft.time.format(logTime)) }
    var length by rememberSaveable { mutableStateOf(draft.durationMinutes?.toString().orEmpty()) }
    var first by rememberSaveable { mutableStateOf(draft.sleepStart?.format(logTime).orEmpty()) }
    var last by rememberSaveable { mutableStateOf(draft.sleepEnd?.format(logTime).orEmpty()) }
    var byClock by rememberSaveable { mutableStateOf(draft.sleepStart != null) }
    var category by rememberSaveable { mutableStateOf((draft.movement ?: JourneyMovement.WALK).name) }
    var comfort by rememberSaveable { mutableStateOf(draft.comfort?.name) }
    var distance by rememberSaveable { mutableStateOf(draft.distanceMeters?.toString().orEmpty()) }
    var steps by rememberSaveable { mutableStateOf(draft.steps?.toString().orEmpty()) }
    var weight by rememberSaveable {
        mutableStateOf(draft.weightGrams?.toBigDecimal()?.movePointLeft(3)?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    var note by rememberSaveable { mutableStateOf(draft.note) }
    var invalid by rememberSaveable { mutableIntStateOf(0) }
    val day = runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { it <= today }
    val userTime = journeyInputTime(time)
    val duration = length.toIntOrNull()?.takeIf { it in 1..1440 }
    val start = journeyInputTime(first)
    val wake = journeyInputTime(last)
    val measured = if (day != null && start != null && wake != null) journeySleepRange(day, start, wake, draft.zone) else null
    val distanceMeters = distance.toIntOrNull()?.takeIf { it in 1..1_000_000 }
    val stepCount = steps.toIntOrNull()?.takeIf { it in 1..1_000_000 }
    val grams = runCatching { weight.replace(',', '.').toBigDecimal().movePointRight(3).intValueExact() }
        .getOrNull()?.takeIf { it in 1..1_000_000 }

    BackHandler { onBack() }
    TextButton(onClick = onBack, enabled = !saving) { Text(stringResource(R.string.back)) }
    Text(stringResource(draft.kind.label), style = MaterialTheme.typography.displaySmall)
    when (draft.kind) {
        JourneyLogKind.ACTIVITY -> {
            JourneyChoice(stringResource(JourneyMovement.valueOf(category).label), JourneyMovement.entries, { stringResource(it.label) }) {
                category = it.name
            }
            JourneyField(length, { length = it.take(4) }, R.string.journey_logs_duration, KeyboardType.Number)
            JourneyField(distance, { distance = it.take(7) }, R.string.journey_logs_distance, KeyboardType.Number)
            JourneyField(steps, { steps = it.take(7) }, R.string.journey_logs_steps, KeyboardType.Number)
            Text(stringResource(R.string.journey_logs_comfort), style = MaterialTheme.typography.titleMedium)
            JourneyChoice(
                stringResource(comfort?.let { Comfort.valueOf(it).label } ?: R.string.journey_logs_empty_value),
                listOf(null) + Comfort.entries, { stringResource(it?.label ?: R.string.journey_logs_empty_value) },
            ) { comfort = it?.name }
        }
        JourneyLogKind.SLEEP -> {
            JourneyChoice(
                stringResource(if (byClock) R.string.journey_logs_sleep_times else R.string.journey_logs_sleep_duration),
                listOf(false, true), { stringResource(if (it) R.string.journey_logs_sleep_times else R.string.journey_logs_sleep_duration) },
            ) { byClock = it }
            if (byClock) {
                JourneyField(first, { first = it.take(5) }, R.string.journey_logs_sleep_start)
                JourneyField(last, { last = it.take(5) }, R.string.journey_logs_sleep_end)
                measured?.let { Text(stringResource(R.string.journey_logs_minutes, it.minutes)) }
            } else JourneyField(length, { length = it.take(4) }, R.string.journey_logs_duration, KeyboardType.Number)
            Text(stringResource(R.string.journey_logs_sleep_note))
        }
        JourneyLogKind.WEIGHT -> {
            JourneyField(weight, { weight = it.take(12) }, R.string.journey_logs_kg, KeyboardType.Decimal)
            Text(stringResource(R.string.journey_logs_weight_note))
        }
    }
    JourneyField(
        date, { date = it.take(10) },
        if (draft.kind == JourneyLogKind.SLEEP) R.string.journey_logs_wake_date else R.string.journey_logs_day,
    )
    if (draft.kind != JourneyLogKind.SLEEP) JourneyField(time, { time = it.take(5) }, R.string.journey_logs_clock)
    JourneyField(note, { note = it.take(500) }, R.string.journey_logs_note, singleLine = false)
    if (invalid != 0) Text(stringResource(invalid), color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        invalid = when {
            day == null || (draft.kind != JourneyLogKind.SLEEP && userTime == null) -> R.string.journey_logs_invalid
            draft.kind == JourneyLogKind.ACTIVITY && duration == null -> R.string.journey_logs_invalid_duration
            draft.kind == JourneyLogKind.ACTIVITY && ((distance.isNotBlank() && distanceMeters == null) ||
                (steps.isNotBlank() && stepCount == null)) -> R.string.journey_logs_invalid
            draft.kind == JourneyLogKind.SLEEP && byClock && measured == null -> R.string.journey_logs_invalid
            draft.kind == JourneyLogKind.SLEEP && !byClock && duration == null -> R.string.journey_logs_invalid_duration
            draft.kind == JourneyLogKind.WEIGHT && ((weight.isNotBlank() && grams == null) || (grams == null && note.isBlank())) ->
                R.string.journey_logs_invalid
            else -> 0
        }
        if (invalid == 0 && day != null) {
            onSave(draft.copy(
                date = day, time = userTime ?: draft.time, durationMinutes = duration,
                sleepStart = start.takeIf { byClock }, sleepEnd = wake.takeIf { byClock },
                movement = JourneyMovement.valueOf(category), distanceMeters = distanceMeters, steps = stepCount,
                comfort = comfort?.let(Comfort::valueOf), weightGrams = grams, note = note,
            ))
        }
    }, enabled = !saving) { Text(stringResource(R.string.journey_logs_save)) }
    if (existing) JourneyDelete(R.string.journey_logs_delete_record, saving, onDelete)
}

@Composable
private fun JourneyRecordText(item: JourneyLogEntity) {
    val title = item.movement?.let { JourneyMovement.valueOf(it).label } ?: JourneyLogKind.valueOf(item.kind).label
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    item.durationMinutes?.let { Text(stringResource(R.string.journey_logs_minutes, it)) }
    item.weightGrams?.let { Text(stringResource(R.string.journey_logs_weight_value, journeyNumber(it / 1000.0))) }
    item.distanceMeters?.let { Text(stringResource(R.string.journey_logs_meters, it)) }
    item.steps?.let { Text(stringResource(R.string.journey_logs_step_count, it)) }
    item.comfort?.let { Text(stringResource(Comfort.valueOf(it).label)) }
    val zone = ZoneId.of(item.zoneId)
    Text(Instant.ofEpochMilli(item.timestamp).atZone(zone).format(logDateTime))
    Text(stringResource(if (item.source == JourneyLogSource.HEALTH_CONNECT.name) R.string.journey_logs_source_health else R.string.journey_logs_source_manual))
    if (item.note.isNotBlank()) Text(item.note)
    if (item.changedAt != item.createdAt) {
        Text(
            stringResource(R.string.journey_logs_changed, Instant.ofEpochMilli(item.changedAt).atZone(zone).format(logDateTime)),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun JourneyLogsTrends(records: List<JourneyLogEntity>, first: LocalDate, today: LocalDate, showWeight: Boolean) {
    val sleep = records.filter { it.kind == JourneyLogKind.SLEEP.name }.groupBy { LocalDate.parse(it.localDate) }
        .mapValues { (_, entries) -> listOfNotNull(entries.mapNotNull { it.durationMinutes }.maxOrNull()?.toDouble()) }
    val movement = records.filter { it.kind == JourneyLogKind.ACTIVITY.name }.groupBy { LocalDate.parse(it.localDate) }
        .mapValues { (_, entries) -> entries.mapNotNull { it.durationMinutes?.toDouble() } }
    JourneyTrend(R.string.journey_logs_sleep_trend, journeyWeeklyStats(first, today, sleep), { it.mean }) {
        stringResource(R.string.journey_logs_minutes, requireNotNull(it.mean).roundToInt()) + " · " +
            stringResource(R.string.journey_logs_sleep_count, it.count)
    }
    JourneyTrend(R.string.journey_logs_movement_trend, journeyWeeklyStats(first, today, movement), { it.total }) {
        stringResource(R.string.journey_logs_minutes, requireNotNull(it.total).roundToInt()) + " · " +
            stringResource(R.string.journey_logs_movement_count, it.count)
    }
    if (showWeight) {
        val weight = records.filter { it.kind == JourneyLogKind.WEIGHT.name }.groupBy { LocalDate.parse(it.localDate) }
            .mapValues { (_, entries) -> entries.mapNotNull { it.weightGrams?.div(1000.0) } }
        JourneyTrend(R.string.journey_logs_weight_trend, journeyWeeklyStats(first, today, weight), { it.mean }) {
            stringResource(R.string.journey_logs_weight_summary, journeyNumber(requireNotNull(it.mean)), journeyNumber(requireNotNull(it.median))) +
                " · " + stringResource(R.string.journey_logs_weight_count, it.count)
        }
    }
}

@Composable
private fun JourneyTrend(
    label: Int,
    weeks: List<JourneyWeek>,
    point: (JourneyWeek) -> Double?,
    detail: @Composable (JourneyWeek) -> String,
) = JourneyLogCard {
    Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
    val values = weeks.map(point)
    val color = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.journey_logs_chart)
    if (values.any { it != null }) Canvas(
        Modifier.fillMaxWidth().height(84.dp).padding(8.dp).semantics { contentDescription = description },
    ) {
        val known = values.filterNotNull()
        val floor = known.min()
        val spread = known.max() - floor
        var previous: Offset? = null
        values.forEachIndexed { index, value ->
            val next = value?.let {
                Offset(
                    if (values.size < 2) size.width / 2 else size.width * index / (values.size - 1),
                    if (spread == 0.0) size.height / 2 else size.height * (1f - ((it - floor) / spread).toFloat()),
                )
            }
            if (next != null) {
                previous?.let { drawLine(color, it, next, strokeWidth = 2.dp.toPx()) }
                drawCircle(color, radius = 4.dp.toPx(), center = next)
            }
            previous = next
        }
    }
    if (values.all { it == null }) Text(stringResource(R.string.journey_logs_no_week))
    else weeks.asReversed().forEach { week ->
        Text(stringResource(R.string.journey_logs_week, week.monday.format(logDate)), style = MaterialTheme.typography.titleSmall)
        Text(if (week.count == 0) stringResource(R.string.journey_logs_no_week) else detail(week))
    }
}

@Composable
private fun JourneyPhotoEditor(
    photo: JourneyPhotoEntity?,
    initialDate: LocalDate,
    today: LocalDate,
    store: JourneyLogsStore,
    saving: Boolean,
    onBack: () -> Unit,
    onSave: (LocalDate, JourneyPhotoCategory, String, Uri?, () -> Unit) -> Unit,
    onDelete: () -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var uriText by rememberSaveable { mutableStateOf<String?>(null) }
    var date by rememberSaveable { mutableStateOf(photo?.localDate ?: initialDate.toString()) }
    var category by rememberSaveable { mutableStateOf(photo?.category ?: JourneyPhotoCategory.GENERAL.name) }
    var note by rememberSaveable { mutableStateOf(photo?.note.orEmpty()) }
    var invalid by rememberSaveable { mutableIntStateOf(0) }

    fun release() {
        uriText?.let {
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        uriText = null
    }

    fun back() {
        if (saving) return
        release()
        onBack()
    }

    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && uri.toString() != uriText) {
            if (invalid == R.string.file_picker_unavailable) invalid = 0
            release()
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            uriText = uri.toString()
        }
    }
    BackHandler { back() }
    TextButton(onClick = { back() }, enabled = !saving) { Text(stringResource(R.string.back)) }
    Text(stringResource(if (photo == null) R.string.journey_logs_photo_add else R.string.journey_logs_photo_title),
        style = MaterialTheme.typography.displaySmall)
    Text(stringResource(R.string.journey_logs_photo_privacy))
    if (photo == null) {
        OutlinedButton(onClick = {
            choose.launchFilePicker(arrayOf("image/*")) { invalid = R.string.file_picker_unavailable }
        }, enabled = !saving) {
            Text(stringResource(if (uriText == null) R.string.journey_logs_photo_choose else R.string.journey_logs_photo_selected))
        }
    } else JourneyPhotoPreview(store, photo)
    JourneyField(date, { date = it.take(10) }, R.string.journey_logs_photo_date)
    JourneyChoice(
        stringResource(JourneyPhotoCategory.valueOf(category).label), JourneyPhotoCategory.entries,
        { stringResource(it.label) },
    ) { category = it.name }
    JourneyField(note, { note = it.take(500) }, R.string.journey_logs_note, singleLine = false)
    if (invalid != 0) Text(stringResource(invalid), color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        val chosen = runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { it <= today }
        invalid = when {
            chosen == null -> R.string.journey_logs_invalid
            photo == null && uriText == null -> R.string.journey_logs_photo_required
            else -> 0
        }
        if (invalid == 0 && chosen != null) onSave(
            chosen, JourneyPhotoCategory.valueOf(category), note, uriText?.let(Uri::parse), { release() },
        )
    }, enabled = !saving) { Text(stringResource(R.string.journey_logs_save)) }
    if (photo != null) JourneyDelete(R.string.journey_logs_delete_photo, saving, onDelete)
}

@Composable
private fun JourneyPhotoPreview(store: JourneyLogsStore, photo: JourneyPhotoEntity) {
    val result by produceState<Result<Bitmap?>?>(null, photo.fileName, photo.changedAt) {
        value = journeyLoad {
            withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(store.photoFile(photo).path, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
    }
    result?.getOrNull()?.let {
        Image(
            it.asImageBitmap(), contentDescription = stringResource(R.string.journey_logs_photo_title),
            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp), contentScale = ContentScale.Fit,
        )
    } ?: if (result != null) Text(stringResource(R.string.journey_logs_photo_missing)) else Unit
}

@Composable
private fun JourneyDelete(title: Int, busy: Boolean, onDelete: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { confirm = true }, enabled = !busy) { Text(stringResource(R.string.journey_logs_delete)) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(title)) },
        confirmButton = {
            TextButton(onClick = { confirm = false; onDelete() }) { Text(stringResource(R.string.journey_logs_delete)) }
        },
        dismissButton = {
            TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.journey_logs_cancel)) }
        },
    )
}

@Composable
private fun JourneyField(
    value: String,
    change: (String) -> Unit,
    label: Int,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value, change, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), singleLine = singleLine,
    )
}

@Composable
private fun <T> JourneyChoice(
    selected: String,
    options: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { expanded = true }) { Text(selected) }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        options.forEach {
            DropdownMenuItem(text = { Text(label(it)) }, onClick = { expanded = false; onSelect(it) })
        }
    }
}

@Composable
private fun JourneyLogCard(content: @Composable () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun JourneyLoadStatus(error: Boolean, retry: () -> Unit) {
    if (error) {
        Text(stringResource(R.string.data_error), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = retry) { Text(stringResource(R.string.try_again)) }
    } else CircularProgressIndicator()
}

private fun journeyNumber(value: Double): String =
    NumberFormat.getNumberInstance(logLocale).apply { maximumFractionDigits = 3 }.format(value)
