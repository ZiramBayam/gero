package com.gero.personal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.RoutineInstance
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.clockMinutes
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model by viewModels<GeroViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GeroApp(model) }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }
}

private val geroColors = darkColorScheme(
    primary = Color(0xFFD8F28D),
    onPrimary = Color(0xFF202E20),
    background = Color(0xFF121B17),
    onBackground = Color(0xFFF5F3E7),
    surface = Color(0xFF1C2A23),
    onSurface = Color(0xFFF5F3E7),
    surfaceVariant = Color(0xFF26372D),
    onSurfaceVariant = Color(0xFFB7C6B8),
    outline = Color(0xFF768778),
)
private val ivory = Color(0xFFEEF1DB)
private val forest = Color(0xFF202E20)
private val indonesian = Locale.forLanguageTag("id-ID")
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", indonesian)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
private fun GeroApp(model: GeroViewModel) {
    val screen by model.screen.collectAsState()
    val problem by model.problem.collectAsState()
    val undo by model.undo.collectAsState()
    var openGuide by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::importPlan)
    }
    val completed = stringResource(R.string.finished_routine)
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(undo) {
        val change = undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(completed, actionLabel = undoLabel)
        model.resolveUndo(change, result == SnackbarResult.ActionPerformed)
    }
    BackHandler(enabled = openGuide != null || screen is GeroScreen.Setup) {
        if (openGuide != null) openGuide = null else model.returnToWelcome()
    }

    MaterialTheme(colorScheme = geroColors) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                when (val current = screen) {
                    GeroScreen.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    GeroScreen.LoadFailed -> Button(onClick = model::refresh) {
                        Text(stringResource(R.string.try_again))
                    }
                    GeroScreen.Welcome -> Welcome(
                        onStart = model::setupDefaults,
                        onImport = { picker.launch(arrayOf("*/*")) },
                    )
                    is GeroScreen.Setup -> Setup(current.defaults, model::returnToWelcome, model::start)
                    is GeroScreen.Today -> {
                        val guide = current.plan.items.firstOrNull { it.routineKey == openGuide }
                        if (guide == null) {
                            Today(current.plan, model::markDone) { openGuide = it.routineKey }
                        } else {
                            RoutineGuide(guide, { openGuide = null }) {
                                model.markDone(guide)
                                openGuide = null
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Welcome(onStart: () -> Unit, onImport: () -> Unit) {
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayLarge)
    Text(stringResource(R.string.welcome_summary), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.extraLarge) {
        Box(Modifier.fillMaxWidth().height(298.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.gero_mascot), null, Modifier.size(250.dp))
        }
    }
    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.start_with_defaults))
    }
    OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.import_plan))
    }
}

@Composable
private fun Setup(plan: StarterPlan, back: () -> Unit, save: (StarterPlan) -> Unit) {
    var wake by rememberSaveable(plan.wakeMinutes) { mutableStateOf(asClock(plan.wakeMinutes)) }
    var bed by rememberSaveable(plan.bedtimeMinutes) { mutableStateOf(asClock(plan.bedtimeMinutes)) }
    var food by rememberSaveable(plan.dailyFoodBudget) { mutableStateOf(plan.dailyFoodBudget.toString()) }
    var reminders by rememberSaveable(plan.remindersEnabled) { mutableStateOf(plan.remindersEnabled) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val wakeMinutes = clockMinutes(wake)
    val bedMinutes = clockMinutes(bed)
    val budget = food.trim().toLongOrNull()?.takeIf { it in 0..StarterPlan.MAX_BUDGET }

    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.setup_summary), color = MaterialTheme.colorScheme.onSurfaceVariant)
    SetupField(wake, { wake = it }, R.string.wake_time, submitted && wakeMinutes == null, R.string.invalid_time)
    SetupField(bed, { bed = it }, R.string.bedtime, submitted && bedMinutes == null, R.string.invalid_time)
    SetupField(food, { food = it }, R.string.food_budget, submitted && budget == null, R.string.invalid_budget, KeyboardType.Number)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.setup_reminders))
            Text(stringResource(R.string.setup_reminders_hint), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = reminders, onCheckedChange = { reminders = it })
    }
    Button(
        onClick = {
            submitted = true
            if (wakeMinutes != null && bedMinutes != null && budget != null) {
                save(StarterPlan(wakeMinutes, bedMinutes, budget, reminders))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.start_my_plan))
    }
}

@Composable
private fun SetupField(
    value: String,
    change: (String) -> Unit,
    label: Int,
    invalid: Boolean,
    error: Int,
    keyboard: KeyboardType = KeyboardType.Ascii,
) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        label = { Text(stringResource(label)) },
        isError = invalid,
        supportingText = if (invalid) ({ Text(stringResource(error)) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun asClock(minutes: Int): String =
    LocalTime.of(minutes / 60, minutes % 60).format(clockFormat)

@Composable
private fun Today(plan: TodayPlan, done: (RoutineInstance) -> Unit, guide: (RoutineInstance) -> Unit) {
    val complete = plan.items.count { it.required && it.status == "DONE" }
    val required = plan.items.count { it.required }
    val next = plan.items.firstOrNull { it.status == "PENDING" }
    Text(plan.date.format(dateFormat), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.today_title), style = MaterialTheme.typography.displaySmall)
    Surface(color = ivory, contentColor = forest, shape = MaterialTheme.shapes.extraLarge) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (next != null) Text(stringResource(R.string.next_up), style = MaterialTheme.typography.labelMedium)
                Text(next?.title ?: stringResource(R.string.all_done_title), style = MaterialTheme.typography.headlineSmall)
                Text(next?.guide?.lineSequence()?.firstOrNull() ?: stringResource(R.string.all_done_summary))
                if (next != null) {
                    Button(onClick = { done(next) }, colors = ButtonDefaults.buttonColors(containerColor = forest, contentColor = ivory)) {
                        Text(stringResource(R.string.mark_done))
                    }
                }
            }
            Image(
                painterResource(if (next == null) R.drawable.gero_complete else R.drawable.gero_mascot),
                null,
                Modifier.size(96.dp),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.required_routines), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.routine_progress, complete, required))
    }
    if (required > 0) {
        LinearProgressIndicator(progress = { complete.toFloat() / required }, modifier = Modifier.fillMaxWidth())
    }
    plan.items.forEach { task ->
        Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { guide(task) }) { Text(stringResource(R.string.guide)) }
                    if (task.status == "DONE") {
                        Text(stringResource(R.string.routine_done), color = MaterialTheme.colorScheme.primary)
                    } else {
                        TextButton(onClick = { done(task) }) { Text(stringResource(R.string.mark_done)) }
                    }
                }
            }
        }
    }
    StreakCard(plan)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun StreakCard(plan: TodayPlan) {
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.streak_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.streak_days, plan.streak.current), color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                plan.week.forEachIndexed { index, state ->
                    val day = DayOfWeek.of(index + 1).getDisplayName(TextStyle.SHORT, indonesian)
                    val meaning = stringResource(
                        when (state) {
                            DayStatus.EARNED -> R.string.day_streak_earned
                            DayStatus.OPEN -> R.string.day_streak_open
                            DayStatus.MISSED -> R.string.day_streak_missed
                            DayStatus.NOT_STARTED -> R.string.day_streak_not_started
                            DayStatus.PROTECTED -> R.string.day_streak_protected
                            DayStatus.NEUTRAL -> R.string.day_streak_neutral
                        },
                    )
                    val description = stringResource(R.string.day_streak_semantics, day, meaning)
                    Column(
                        modifier = Modifier.semantics { contentDescription = description },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(day, style = MaterialTheme.typography.labelMedium)
                        Text(
                            if (state == DayStatus.EARNED) "✓" else "·",
                            color = if (state == DayStatus.EARNED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineGuide(task: RoutineInstance, back: () -> Unit, done: () -> Unit) {
    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(task.title, style = MaterialTheme.typography.headlineMedium)
    task.guide.lineSequence().filter(String::isNotBlank).forEachIndexed { index, part ->
        Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((index + 1).toString(), color = MaterialTheme.colorScheme.primary)
                Text(part, modifier = Modifier.weight(1f))
            }
        }
    }
    if (task.status != "DONE") {
        Button(onClick = done, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.mark_done)) }
    }
}
