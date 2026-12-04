package com.gero.personal

import android.Manifest
import android.content.Intent
import android.os.Build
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gero.personal.data.CareStore
import com.gero.personal.data.HealthStepAccess
import com.gero.personal.data.RoutineInstance
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.DayStatus
import com.gero.personal.domain.JourneyLogKind
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.clockMinutes
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val model by viewModels<GeroViewModel>()
    private var skipResume = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openNotification(intent)
        setContent { GeroApp(model) }
    }

    override fun onResume() {
        super.onResume()
        if (skipResume) skipResume = false else model.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNotification(intent)
    }

    private fun openNotification(intent: Intent) {
        if (intent.action == geroWidgetOpenToday) {
            skipResume = true
            model.showTodayFromWidget()
            return
        }
        if (intent.action == dailyAlertOpen && intent.data?.authority == "alert") {
            val id = intent.data?.lastPathSegment
            if (!id.isNullOrBlank() && id.length <= 130) {
                skipResume = true
                model.openDailyAlert(id)
            }
            return
        }
        if (intent.action != openReminderId || intent.data?.authority != "reminder") return
        val id = intent.data?.lastPathSegment
        if (validReminderId(id)) {
            skipResume = true
            model.openReminder(checkNotNull(id), intent.getBooleanExtra(openReminderEditor, false))
        }
    }
}

@Composable
private fun geroColors() = darkColorScheme(
    primary = colorResource(R.color.gero_primary),
    onPrimary = colorResource(R.color.gero_on_primary),
    primaryContainer = colorResource(R.color.gero_raised),
    onPrimaryContainer = colorResource(R.color.gero_primary),
    secondary = colorResource(R.color.gero_muted),
    onSecondary = colorResource(R.color.gero_background),
    secondaryContainer = colorResource(R.color.gero_raised),
    onSecondaryContainer = colorResource(R.color.gero_primary),
    tertiary = colorResource(R.color.gero_primary),
    onTertiary = colorResource(R.color.gero_on_primary),
    tertiaryContainer = colorResource(R.color.gero_raised),
    onTertiaryContainer = colorResource(R.color.gero_primary),
    background = colorResource(R.color.gero_background),
    onBackground = colorResource(R.color.gero_text),
    surface = colorResource(R.color.gero_surface),
    onSurface = colorResource(R.color.gero_text),
    surfaceVariant = colorResource(R.color.gero_raised),
    onSurfaceVariant = colorResource(R.color.gero_muted),
    surfaceContainer = colorResource(R.color.gero_surface),
    surfaceContainerHigh = colorResource(R.color.gero_raised),
    outline = colorResource(R.color.gero_border),
)
private val indonesian = Locale.forLanguageTag("id-ID")
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", indonesian)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

private enum class GeroTab(val title: Int, val symbol: String) {
    TODAY(R.string.today_title, "✓"),
    NUTRITION(R.string.nutrition_title, "○"),
    JOURNEY(R.string.journey_title, "▦"),
    CARE(R.string.care_tab, "◇"),
    SETTINGS(R.string.settings_tab, "⚙"),
}

@Composable
private fun GeroApp(model: GeroViewModel) {
    val screen by model.screen.collectAsState()
    val problem by model.problem.collectAsState()
    val undo by model.undo.collectAsState()
    val habits by model.habits.collectAsState()
    val reminders by model.reminders.collectAsState()
    val reminderPreferences by model.reminderPreferences.collectAsState()
    val reminderLink by model.reminderLink.collectAsState()
    val localClock by model.localClock.collectAsState()
    val profile by model.profile.collectAsState()
    val widgetOpen by model.widgetOpen.collectAsState()
    val stepStatus by model.stepStatus.collectAsState()
    val dailyAlert by model.dailyAlert.collectAsState()
    val outdoor by model.outdoor.collectAsState()
    val context = LocalContext.current
    var openGuide by rememberSaveable { mutableStateOf<String?>(null) }
    var openHabit by rememberSaveable { mutableStateOf<String?>(null) }
    var habitAlertTime by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingHabit by rememberSaveable { mutableStateOf(false) }
    var newHabitId by rememberSaveable { mutableStateOf<String?>(null) }
    var showHabits by rememberSaveable { mutableStateOf(false) }
    var showReminders by rememberSaveable { mutableStateOf(false) }
    var showReview by rememberSaveable { mutableStateOf(false) }
    var showDayEdit by rememberSaveable { mutableStateOf(false) }
    var showTemplates by rememberSaveable { mutableStateOf(false) }
    var routineHistory by rememberSaveable { mutableStateOf<String?>(null) }
    var logSection by rememberSaveable { mutableStateOf<JourneyLogsSection?>(null) }
    var logKind by rememberSaveable { mutableStateOf<JourneyLogKind?>(null) }
    var logDate by rememberSaveable { mutableStateOf<String?>(null) }
    var showBackup by rememberSaveable { mutableStateOf(false) }
    var showHealth by rememberSaveable { mutableStateOf(false) }
    var showOutdoor by rememberSaveable { mutableStateOf(false) }
    var nutritionLaunch by rememberSaveable { mutableStateOf(NutritionLaunch.Dashboard) }
    var tab by rememberSaveable { mutableStateOf(GeroTab.TODAY) }
    val tabState = rememberSaveableStateHolder()
    val todayScroll = rememberScrollState()
    val nutritionScroll = rememberScrollState()
    val journeyScroll = rememberScrollState()
    val careScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val detailScroll = key(
        screen::class, openGuide, openHabit, editingHabit, showHabits, showReminders,
        showReview, showDayEdit, showTemplates, routineHistory, logSection, showBackup, showHealth, showOutdoor,
    ) {
        rememberScrollState()
    }
    val mainPage = screen is GeroScreen.Today && openGuide == null && openHabit == null &&
        !editingHabit && !showHabits && !showReminders && !showReview && !showDayEdit &&
        !showTemplates && routineHistory == null && logSection == null && !showBackup && !showHealth && !showOutdoor
    val scroll = when {
        !mainPage -> detailScroll
        tab == GeroTab.NUTRITION -> nutritionScroll
        tab == GeroTab.JOURNEY -> journeyScroll
        tab == GeroTab.CARE -> careScroll
        tab == GeroTab.SETTINGS -> settingsScroll
        else -> todayScroll
    }
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::importPlan)
    }
    fun importPreset(types: Array<String>) = picker.launchFilePicker(types, model::filePickerUnavailable)
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.refreshReminderMetadata()
    }
    fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationPermission(context)) {
            permissionRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(reminderLink) {
        if (reminderLink != null) {
            openGuide = null
            openHabit = null
            editingHabit = false
            showReview = false
            showHabits = false
            showDayEdit = false
            showTemplates = false
            routineHistory = null
            showReminders = true
        }
    }
    fun closeReminders() {
        showReminders = false
        model.clearReminderLink()
    }
    fun openLogs(section: JourneyLogsSection, kind: JourneyLogKind? = null, date: LocalDate? = null) {
        logKind = kind
        logDate = date?.toString()
        logSection = section
    }
    LaunchedEffect(widgetOpen) {
        if (widgetOpen > 0) {
            tab = GeroTab.TODAY
            openGuide = null
            openHabit = null
            editingHabit = false
            showHabits = false
            closeReminders()
            showReview = false
            showDayEdit = false
            showTemplates = false
            routineHistory = null
            logSection = null
            showBackup = false
            showHealth = false
            showOutdoor = false
        }
    }
    LaunchedEffect(dailyAlert) {
        val alert = dailyAlert ?: return@LaunchedEffect
        tab = GeroTab.TODAY
        openGuide = null
        openHabit = null
        editingHabit = false
        showHabits = false
        closeReminders()
        showReview = false
        showDayEdit = false
        showTemplates = false
        routineHistory = null
        logSection = null
        showHealth = false
        showBackup = false
        showOutdoor = false
        when (alert.group) {
            "meal" -> {
                nutritionLaunch = NutritionLaunch.AddMeal
                tab = GeroTab.NUTRITION
            }
            "habit" -> {
                openHabit = alert.target?.takeIf { target -> habits.any { it.id == target } }
                habitAlertTime = alert.millis.takeIf { openHabit != null }
            }
            "movement", "break" -> openLogs(JourneyLogsSection.RECORDS, JourneyLogKind.ACTIVITY)
            "maintenance", "stock" -> tab = GeroTab.CARE
            "review" -> { tab = GeroTab.JOURNEY; showReview = true }
            "spf" -> showOutdoor = true
            else -> todayScroll.scrollTo(0)
        }
        model.clearDailyAlert()
    }
    val completed = stringResource(R.string.finished_routine)
    val revised = stringResource(R.string.routine_change_saved)
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(undo) {
        val change = undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(if (change.newStatus == "DONE") completed else revised, actionLabel = undoLabel)
        model.resolveUndo(change, result == SnackbarResult.ActionPerformed)
    }
    val editingCheckIn = (screen as? GeroScreen.CheckInPrompt)?.fromToday == true
    val canReturn = openGuide != null || openHabit != null || editingHabit || showHabits || showReminders || showReview ||
        showDayEdit || showTemplates || routineHistory != null || logSection != null || showBackup || showHealth || showOutdoor ||
        screen is GeroScreen.Setup || editingCheckIn || (mainPage && tab != GeroTab.TODAY)
    BackHandler(enabled = canReturn) {
        when {
            editingCheckIn -> model.dismissCheckIn()
            showReminders -> closeReminders()
            showReview -> showReview = false
            showDayEdit -> showDayEdit = false
            showTemplates -> showTemplates = false
            routineHistory != null -> routineHistory = null
            logSection != null -> logSection = null
            showBackup -> showBackup = false
            showHealth -> showHealth = false
            showOutdoor -> showOutdoor = false
            editingHabit -> editingHabit = false
            openHabit != null -> {
                openHabit = null
                habitAlertTime = null
            }
            showHabits -> showHabits = false
            openGuide != null -> openGuide = null
            mainPage -> tab = GeroTab.TODAY
            else -> model.returnToWelcome()
        }
    }

    MaterialTheme(colorScheme = geroColors()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (mainPage) {
                    NavigationBar {
                        GeroTab.entries.forEach { destination ->
                            NavigationBarItem(
                                selected = tab == destination,
                                onClick = {
                                    tab = destination
                                    if (destination == GeroTab.NUTRITION) nutritionLaunch = NutritionLaunch.Dashboard
                                },
                                icon = { Text(destination.symbol) },
                                label = { Text(stringResource(destination.title)) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                problem?.let {
                    Text(stringResource(it), color = if (it == R.string.import_saved) {
                        MaterialTheme.colorScheme.primary
                    } else MaterialTheme.colorScheme.error)
                }
                when (val current = screen) {
                    GeroScreen.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    GeroScreen.LoadFailed -> Button(onClick = model::refresh) {
                        Text(stringResource(R.string.try_again))
                    }
                    GeroScreen.Welcome -> Welcome(
                        onStart = model::setupDefaults,
                        onImport = { importPreset(arrayOf("*/*")) },
                    )
                    is GeroScreen.Setup -> Setup(current.defaults, model::returnToWelcome) { plan ->
                        model.start(plan)
                        if (plan.remindersEnabled) askForNotifications()
                    }
                    is GeroScreen.CheckInPrompt -> key(current.plan.date) {
                        CheckInScreen(current.plan.checkIn, current.fromToday, model::dismissCheckIn, model::submitCheckIn)
                    }
                    is GeroScreen.Today -> {
                        val zone = profile?.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
                        LaunchedEffect(current.plan.date, zone, tab, showHealth) {
                            if (!showHealth && (tab == GeroTab.TODAY || tab == GeroTab.JOURNEY)) {
                                model.loadSteps(current.plan.date, zone)
                            }
                        }
                        val guide = current.plan.items.firstOrNull { "${it.date}/${it.routineKey}" == openGuide }
                        val habit = habits.firstOrNull { it.id == openHabit }
                        LaunchedEffect(openGuide, guide) {
                            if (guide == null && openGuide != null) openGuide = null
                        }
                        val logs = logSection
                        if (showOutdoor) {
                            TextButton(onClick = { showOutdoor = false }) { Text(stringResource(R.string.back)) }
                            Text(stringResource(R.string.outdoor_title), style = MaterialTheme.typography.headlineMedium)
                            Text(stringResource(R.string.outdoor_step))
                            val session = outdoor
                            if (session == null) {
                                Text(stringResource(R.string.outdoor_inactive))
                                Button(onClick = { model.setOutdoor(true); askForNotifications() }) {
                                    Text(stringResource(R.string.outdoor_start))
                                }
                            } else {
                                val next = Instant.ofEpochMilli(session.nextAtMillis).atZone(zone).format(clockFormat)
                                Text(stringResource(R.string.outdoor_next, next))
                                Button(onClick = { model.setOutdoor(true) }) { Text(stringResource(R.string.outdoor_repeat)) }
                                TextButton(onClick = { model.setOutdoor(false) }) { Text(stringResource(R.string.outdoor_stop)) }
                            }
                        } else if (showHealth) {
                            TextButton(onClick = { showHealth = false }) { Text(stringResource(R.string.back)) }
                            HealthConnectScreen(current.plan.date, zone, model.healthSteps)
                        } else if (showBackup) {
                            GeroBackupScreen(current.plan.date, model.backup, model::alertsBeforeBackupChange, onChanged = { alerts ->
                                showBackup = false
                                tab = GeroTab.TODAY
                                model.reloadAfterBackup(alerts)
                            }, back = { showBackup = false })
                        } else if (logs != null) {
                            JourneyLogsScreen(
                                current.plan.date, zone,
                                model.journeyLogs, onBack = { logSection = null }, initialKind = logKind,
                                initialDate = logDate?.let(LocalDate::parse) ?: current.plan.date,
                                initialSection = logs, showWeight = profile?.weightVisible != false,
                            )
                        } else if (showDayEdit) {
                            EditDayScreen(current.plan, { showDayEdit = false }) { required, protection ->
                                model.editDay(current.plan.date, required, protection) { showDayEdit = false }
                            }
                        } else if (showTemplates) {
                            RoutineTemplateScreen(current.plan.date, model::routineTemplates, { showTemplates = false }, model::saveRoutineTemplate)
                        } else if (routineHistory != null) {
                            RoutineHistoryScreen(
                                LocalDate.parse(routineHistory), model::routineHistory, model::correctRoutine,
                                onBack = { routineHistory = null },
                            )
                        } else if (showReview) {
                            WeeklyReviewScreen(
                                current.plan.date, model::loadCoaching, model::decideCoaching, model::finishCoaching,
                                model::extendCalibration, model::skipCalibration, model::saveWalkingTarget, model::setCoachingTime,
                                onBack = { showReview = false },
                            )
                        } else if (showReminders) {
                            RemindersScreen(
                                reminders, localClock, reminderPreferences, reminderLink?.id,
                                openEditor = reminderLink?.edit == true,
                                back = ::closeReminders,
                                save = model::saveReminder,
                                finish = model::finishReminder,
                                snooze = model::snoozeReminder,
                            )
                        } else if (editingHabit) {
                            HabitEditor(current.plan.date, habit?.next, { editingHabit = false }) { config ->
                                val target = habit?.id ?: newHabitId ?: UUID.randomUUID().toString().also { newHabitId = it }
                                model.saveHabit(target, config) { id ->
                                    openHabit = id
                                    editingHabit = false
                                    newHabitId = null
                                }
                            }
                        } else if (habit != null) {
                            HabitDetail(
                                habit, current.plan.date,
                                onBack = { openHabit = null; habitAlertTime = null },
                                onEdit = { editingHabit = true },
                                onArchive = { model.saveHabit(habit.id, habit.next.copy(archived = !habit.next.archived)) {} },
                                onLog = { event, date, amount, note -> model.logHabit(event, habit.id, date, amount, note) },
                                onSkip = { date -> model.skipHabit(habit.id, date) },
                                onEditSession = model::editHabitSession,
                                onRemove = model::removeHabitSession,
                                notificationLog = habitAlertTime,
                                onNotificationLogHandled = { habitAlertTime = null },
                            )
                        } else if (showHabits) {
                            TextButton(onClick = { showHabits = false }) { Text(stringResource(R.string.back)) }
                            HabitsList(habits, todayOnly = false, { editingHabit = true }, { openHabit = it })
                        } else if (guide == null) {
                            tabState.SaveableStateProvider(tab.name) {
                                when (tab) {
                                    GeroTab.TODAY -> {
                                        Today(current.plan, model::markDone, model::editCheckIn, { showDayEdit = true }) {
                                            openGuide = "${it.date}/${it.routineKey}"
                                        }
                                        Text(stringResource(R.string.today_quick_log), style = MaterialTheme.typography.titleLarge)
                                        TextButton(onClick = {
                                            nutritionLaunch = NutritionLaunch.AddMeal
                                            tab = GeroTab.NUTRITION
                                        }) { Text(stringResource(R.string.today_add_meal)) }
                                        TextButton(onClick = {
                                            nutritionLaunch = NutritionLaunch.AddExpense
                                            tab = GeroTab.NUTRITION
                                        }) { Text(stringResource(R.string.today_add_expense)) }
                                        TextButton(onClick = { showOutdoor = true }) { Text(stringResource(R.string.outdoor_title)) }
                                        val steps = stepStatus?.takeIf { it.access == HealthStepAccess.READY }?.day
                                            ?.takeIf { it.zoneId == zone.id && it.date == current.plan.date.toString() }
                                        steps?.count?.let { Text(stringResource(R.string.health_step_count, it)) }
                                        TextButton(onClick = { openLogs(JourneyLogsSection.RECORDS, JourneyLogKind.ACTIVITY) }) {
                                            Text(stringResource(R.string.today_add_walk))
                                        }
                                        TextButton(onClick = { openLogs(JourneyLogsSection.RECORDS, JourneyLogKind.SLEEP) }) {
                                            Text(stringResource(R.string.today_add_sleep))
                                        }
                                        if (profile?.weightVisible != false) {
                                            TextButton(onClick = { openLogs(JourneyLogsSection.RECORDS, JourneyLogKind.WEIGHT) }) {
                                                Text(stringResource(R.string.today_add_weight))
                                            }
                                        }
                                        HabitsList(habits, todayOnly = true, { editingHabit = true }, { openHabit = it })
                                        val pending = reminders.count { it.status == "PENDING" && it.localTime() <= localClock }
                                        if (pending > 0) TextButton(onClick = { showReminders = true }) {
                                            Text(stringResource(R.string.reminder_in_today, pending))
                                        }
                                    }
                                    GeroTab.NUTRITION -> NutritionScreen(current.plan.date, model.nutrition, nutritionLaunch) {
                                        tab = GeroTab.TODAY
                                    }
                                    GeroTab.JOURNEY -> {
                                        JourneyScreen(
                                            current.plan.date, journeyScroll, model::loadJourney, { routineHistory = it.toString() },
                                            { openLogs(JourneyLogsSection.RECORDS, date = it) },
                                        )
                                        TextButton(onClick = { openLogs(JourneyLogsSection.TRENDS) }) {
                                            Text(stringResource(R.string.journey_logs_trends))
                                        }
                                        TextButton(onClick = { openLogs(JourneyLogsSection.PHOTOS) }) {
                                            Text(stringResource(R.string.journey_logs_photos))
                                        }
                                        TextButton(onClick = { showReview = true }) { Text(stringResource(R.string.coaching_review)) }
                                    }
                                    GeroTab.CARE -> {
                                        CareScreen(
                                            current.plan.date, model.care,
                                            openHabits = { showHabits = true }, openReminders = { showReminders = true },
                                        )
                                        TextButton(onClick = { showTemplates = true }) { Text(stringResource(R.string.routine_templates)) }
                                    }
                                    GeroTab.SETTINGS -> {
                                        profile?.let { ProfileSettings(it, model::saveProfile) }
                                        NotificationSettings(
                                            reminderPreferences, model.reminderDelivery.enabled(), ::askForNotifications,
                                            model.reminderDelivery::sendTest, model::saveReminderPreferences,
                                        )
                                        TextButton(onClick = { showBackup = true }) { Text(stringResource(R.string.backup_title)) }
                                        TextButton(onClick = { showHealth = true }) { Text(stringResource(R.string.health_title)) }
                                        TextButton(onClick = { importPreset(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                                            Text(stringResource(R.string.import_plan))
                                        }
                                    }
                                }
                            }
                        } else {
                            RoutineGuide(
                                guide, model.care, { openGuide = null },
                                done = { model.markDone(guide); openGuide = null },
                                skip = { model.skipRoutine(guide); openGuide = null },
                                reschedule = { model.rescheduleRoutine(guide, it) },
                            )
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
    ClockField(wake, { wake = it }, R.string.wake_time, submitted && wakeMinutes == null)
    ClockField(bed, { bed = it }, R.string.bedtime, submitted && bedMinutes == null)
    SetupField(food, { food = it }, R.string.food_budget, submitted && budget == null, R.string.invalid_budget, KeyboardType.Number)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
                save(plan.copy(
                    wakeMinutes = wakeMinutes, bedtimeMinutes = bedMinutes,
                    dailyFoodBudget = budget, remindersEnabled = reminders,
                ))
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
private fun Today(
    plan: TodayPlan,
    done: (RoutineInstance) -> Unit,
    editCheckIn: () -> Unit,
    editDay: () -> Unit,
    guide: (RoutineInstance) -> Unit,
) {
    val complete = plan.items.count { it.required && it.status == "DONE" }
    val required = plan.items.count { it.required }
    val finished = required > 0 && complete == required
    val recovery = plan.mode == DayMode.RECOVERY || plan.protection == "PROTECTED"
    val next = plan.items.firstOrNull { it.required && it.status == "PENDING" }
    val mascot = when {
        recovery -> R.drawable.gero_recovery
        finished -> R.drawable.gero_complete
        plan.mode == DayMode.BUSY -> R.drawable.gero_busy
        else -> R.drawable.gero_mascot
    }
    Text(plan.date.format(dateFormat), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.today_title), style = MaterialTheme.typography.displaySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(plan.mode.label), modifier = Modifier.weight(1f))
        TextButton(onClick = editCheckIn) { Text(stringResource(R.string.check_in_open)) }
    }
    TextButton(onClick = editDay) { Text(stringResource(R.string.edit_day)) }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.extraLarge) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (next != null) Text(stringResource(R.string.next_up), style = MaterialTheme.typography.labelMedium)
                val title = when {
                    recovery -> stringResource(R.string.recovery_title)
                    finished -> stringResource(R.string.all_done_title)
                    else -> next?.title ?: stringResource(R.string.busy_today_title)
                }
                val detail = when {
                    recovery -> stringResource(R.string.mode_recovery_detail)
                    required == 0 -> stringResource(R.string.routine_no_required)
                    finished -> stringResource(R.string.all_done_summary)
                    else -> next?.guide?.lineSequence()?.firstOrNull() ?: stringResource(R.string.busy_today_summary)
                }
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(detail)
                if (next != null) {
                    Button(onClick = { done(next) }) {
                        Text(stringResource(R.string.mark_done))
                    }
                }
            }
            Image(
                painterResource(mascot),
                null,
                Modifier.size(96.dp),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            stringResource(
                when {
                    recovery -> R.string.recovery_optional
                    required == 0 -> R.string.routine_no_required
                    else -> R.string.required_routines
                },
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        if (required > 0) Text(stringResource(R.string.routine_progress, complete, required))
    }
    if (required > 0) {
        LinearProgressIndicator(progress = { complete.toFloat() / required }, modifier = Modifier.fillMaxWidth())
    }
    plan.items.forEach { task ->
        Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleMedium)
                if (!task.required && !recovery) Text(
                    stringResource(R.string.routine_optional_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { guide(task) }) { Text(stringResource(R.string.guide)) }
                    if (task.status == "DONE") {
                        Text(stringResource(R.string.routine_done), color = MaterialTheme.colorScheme.primary)
                    } else {
                        if (task.status == "SKIPPED") Text(stringResource(R.string.routine_skipped))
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
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            when (state) {
                                DayStatus.EARNED -> "✓"
                                DayStatus.PROTECTED -> "◇"
                                DayStatus.NEUTRAL -> "○"
                                DayStatus.MISSED -> "×"
                                else -> "·"
                            },
                            color = if (state == DayStatus.EARNED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineGuide(
    task: RoutineInstance,
    care: CareStore,
    back: () -> Unit,
    done: () -> Unit,
    skip: () -> Unit,
    reschedule: (Int?) -> Unit,
) {
    var setTime by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = back) { Text(stringResource(R.string.back)) }
    Text(task.title, style = MaterialTheme.typography.headlineMedium)
    CareRoutineSteps(task, care)
    if (task.status != "DONE") {
        Button(onClick = done, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.mark_done)) }
        if (task.status == "PENDING") {
            TextButton(onClick = skip) { Text(stringResource(R.string.routine_skip)) }
            TextButton(onClick = { setTime = true }) { Text(stringResource(R.string.reminder_reschedule)) }
        }
    }
    if (setTime) RoutineRescheduleDialog(task, { setTime = false }) {
        reschedule(it)
        setTime = false
    }
}
