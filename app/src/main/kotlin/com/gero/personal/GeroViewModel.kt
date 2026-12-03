package com.gero.personal

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.gero.personal.data.CareStore
import com.gero.personal.data.CoachingStore
import com.gero.personal.data.CompletionUndo
import com.gero.personal.data.CustomHabitsStore
import com.gero.personal.data.GeroStorage
import com.gero.personal.data.GeroBackupStore
import com.gero.personal.data.HabitOverview
import com.gero.personal.data.HealthStepStore
import com.gero.personal.data.HealthStepStatus
import com.gero.personal.data.JourneyLogsStore
import com.gero.personal.data.NutritionStore
import com.gero.personal.data.OneTimeReminder
import com.gero.personal.data.OneTimeReminders
import com.gero.personal.data.OutdoorSession
import com.gero.personal.data.PlanSettings
import com.gero.personal.data.ReminderPreferences
import com.gero.personal.data.RoutineInstance
import com.gero.personal.data.RoutineTemplate
import com.gero.personal.data.ScheduledAlert
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.CheckIn
import com.gero.personal.domain.CoachingDay
import com.gero.personal.domain.CoachingDecision
import com.gero.personal.domain.Comfort
import com.gero.personal.domain.DayMode
import com.gero.personal.domain.HabitConfig
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.readStarterPlan
import com.gero.personal.domain.coachingMovementGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

internal sealed interface GeroScreen {
    data object Loading : GeroScreen
    data object LoadFailed : GeroScreen
    data object Welcome : GeroScreen
    data class Setup(val defaults: StarterPlan) : GeroScreen
    data class CheckInPrompt(val plan: TodayPlan, val fromToday: Boolean) : GeroScreen
    data class Today(val plan: TodayPlan) : GeroScreen
}

internal class GeroViewModel(private val application: Application) : AndroidViewModel(application) {
    private val database = GeroStorage.database(application)
    private val habitStore = CustomHabitsStore(database, database.habits())
    private val reminderDao = database.reminders()
    private val reminderStore = OneTimeReminders(database, reminderDao)
    val reminderDelivery = ReminderDelivery(application, reminderDao)
    private val dailyAlerts = DailyAlertDelivery(application)
    val nutrition = NutritionStore(database, database.nutritionDao())
    val care = CareStore(database, database.careDao(), Clock.systemUTC(), nutrition::recordCarePurchase)
    val backup = GeroBackupStore(database, application)
    val healthSteps = HealthStepStore(application, database.healthSteps())
    private var recoveredBackup = false
    val journeyLogs = JourneyLogsStore(database, database.journeyLogs(), application)
    private val coaching = CoachingStore(database, database.coaching(), database.habits())
    private val store = geroDailyStore(application)
    private val lock = Mutex()
    private val _screen = MutableStateFlow<GeroScreen>(GeroScreen.Loading)
    val screen = _screen.asStateFlow()
    private val _problem = MutableStateFlow<Int?>(null)
    val problem = _problem.asStateFlow()
    private val _undo = MutableStateFlow<CompletionUndo?>(null)
    val undo = _undo.asStateFlow()
    private val _habits = MutableStateFlow<List<HabitOverview>>(emptyList())
    val habits = _habits.asStateFlow()
    private val _reminders = MutableStateFlow<List<OneTimeReminder>>(emptyList())
    val reminders = _reminders.asStateFlow()
    private val _reminderPreferences = MutableStateFlow(ReminderPreferences())
    val reminderPreferences = _reminderPreferences.asStateFlow()
    private val _reminderLink = MutableStateFlow<ReminderLink?>(null)
    val reminderLink = _reminderLink.asStateFlow()
    private val _dailyAlert = MutableStateFlow<ScheduledAlert?>(null)
    val dailyAlert = _dailyAlert.asStateFlow()
    private val _outdoor = MutableStateFlow<OutdoorSession?>(null)
    val outdoor = _outdoor.asStateFlow()
    private val _localClock = MutableStateFlow(LocalDateTime.now())
    val localClock = _localClock.asStateFlow()
    private val _profile = MutableStateFlow<PlanSettings?>(null)
    val profile = _profile.asStateFlow()
    private val _widgetOpen = MutableStateFlow(0)
    val widgetOpen = _widgetOpen.asStateFlow()
    private val _stepStatus = MutableStateFlow<HealthStepStatus?>(null)
    val stepStatus = _stepStatus.asStateFlow()
    private var stepsRefresh: Job? = null

    init {
        viewModelScope.launch {
            database.invalidationTracker.createFlow(
                "meal_entry", "journey_log", "care_maintenance", "care_product", "coaching_settings",
            ).drop(1).collect { reconcileAlerts() }
        }
    }

    fun loadSteps(date: LocalDate, zone: ZoneId) {
        stepsRefresh?.cancel()
        _stepStatus.value = null
        stepsRefresh = viewModelScope.launch { _stepStatus.value = healthSteps.status(date, zone, refresh = true) }
    }

    fun refresh() = updating(R.string.data_error, load = true) {
        if (_screen.value is GeroScreen.Setup) return@updating
        if (!recoveredBackup) {
            backup.recover()
            recoveredBackup = true
        }
        val today = store.loadToday()
        keepGeroReconciled(application, today != null)
        _profile.value = database.dao().settings()
        if (today != null) {
            loadReminders()
            loadSteps(today.date, planZone())
        }
        val prompt = _screen.value as? GeroScreen.CheckInPrompt
        if (today != null && prompt?.plan?.date == today.date) return@updating
        if (today != null) loadHabits(today)
        _screen.value = if (today == null) GeroScreen.Welcome else today.screen()
        refreshGeroWidgets(application)
    }

    suspend fun alertsBeforeBackupChange(): List<ScheduledAlert> = database.alerts().all()

    fun reloadAfterBackup(previousAlerts: List<ScheduledAlert>) = updating(R.string.data_error, load = true) {
        stepsRefresh?.cancel()
        _stepStatus.value = null
        reminderDelivery.clear(_reminders.value)
        dailyAlerts.clear(previousAlerts)
        _undo.value = null
        _reminderLink.value = null
        _dailyAlert.value = null
        _outdoor.value = null
        _profile.value = database.dao().settings()
        val today = store.loadToday()
        keepGeroReconciled(application, today != null)
        if (today == null) {
            _habits.value = emptyList()
            _reminders.value = emptyList()
            _reminderPreferences.value = ReminderPreferences()
        } else {
            loadReminders()
            loadHabits(today)
        }
        _screen.value = today?.screen() ?: GeroScreen.Welcome
        refreshGeroWidgets(application)
    }

    fun setupDefaults() {
        _problem.value = null
        _screen.value = GeroScreen.Setup(StarterPlan())
    }

    fun returnToWelcome() {
        _screen.value = GeroScreen.Welcome
        _problem.value = null
    }

    fun filePickerUnavailable() {
        _problem.value = R.string.file_picker_unavailable
    }

    fun importPlan(uri: Uri) = updating(R.string.import_error) {
        val starting = _screen.value == GeroScreen.Welcome
        val plan = withContext(Dispatchers.IO) {
            val json = application.contentResolver.openInputStream(uri)?.use { input ->
                val content = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    require(content.size() + size <= 256 * 1024)
                    content.write(buffer, 0, size)
                }
                content.toString(Charsets.UTF_8.name())
            }
            readStarterPlan(requireNotNull(json))
        }
        if (starting) {
            _screen.value = GeroScreen.Setup(plan)
        } else {
            store.installPreset(plan)
            dailyAlerts.reconcile()
            _problem.value = R.string.import_saved
        }
    }

    fun start(plan: StarterPlan) = updating(R.string.save_error) {
        if (_screen.value is GeroScreen.Setup) {
            val today = store.start(plan)
            keepGeroReconciled(application, true)
            _profile.value = database.dao().settings()
            loadReminders()
            loadHabits(today)
            _screen.value = today.screen()
            refreshGeroWidgets(application)
        }
    }

    fun editCheckIn() {
        val current = _screen.value as? GeroScreen.Today ?: return
        _screen.value = GeroScreen.CheckInPrompt(current.plan, fromToday = true)
    }

    suspend fun loadJourney(month: YearMonth) = store.journey(month)

    fun showTodayFromWidget() = updating(R.string.data_error, load = true) {
        val today = store.loadToday()
        _profile.value = database.dao().settings()
        if (today == null) {
            _screen.value = GeroScreen.Welcome
        } else {
            loadHabits(today)
            loadReminders()
            _screen.value = GeroScreen.Today(today)
        }
        _widgetOpen.value++
    }

    fun saveProfile(value: PlanSettings) = updating(R.string.save_error) {
        ZoneId.of(value.zoneId)
        database.dao().updateProfile(
            value.wakeMinutes, value.bedtimeMinutes, value.dailyFoodBudget,
            value.remindersEnabled, value.zoneId, value.weightVisible,
        )
        _profile.value = database.dao().settings()
        val today = checkNotNull(store.loadToday())
        loadReminders()
        loadHabits(today)
        _screen.value = today.screen()
        refreshGeroWidgets(application)
    }

    suspend fun loadCoaching() = coaching.load(planStart(), LocalDateTime.now(planZone()), ::coachingObservations)

    suspend fun decideCoaching(id: String, decision: CoachingDecision) {
        val date = LocalDate.now(planZone())
        val guard = coachingMovementGuard(coachingObservations(date.minusDays(6), date))
        coaching.decide(id, decision, date, movementGuard = guard)
        store.loadToday()?.let { loadHabits(it) }
    }

    suspend fun finishCoaching(id: String) = coaching.finish(id)

    suspend fun extendCalibration() = coaching.extendCalibration(planStart(), LocalDate.now(planZone()))

    suspend fun skipCalibration() = coaching.skipCalibration()

    suspend fun saveWalkingTarget(target: Int) = coaching.saveWalkingTarget(target, LocalDate.now(planZone()))

    suspend fun setCoachingTime(day: DayOfWeek, time: LocalTime) = coaching.setReviewSchedule(day, time)

    private suspend fun planStart(): LocalDate =
        LocalDate.parse(checkNotNull(database.dao().settings()).startDate)

    private suspend fun coachingObservations(first: LocalDate, through: LocalDate): List<CoachingDay> =
        database.withTransaction {
            val from = first.toString()
            val to = through.toString()
            val days = database.dao().days(from, to).associateBy { it.date }
            val checkIns = database.dao().checkIns(from, to).associateBy { it.date }
            val logs = journeyLogs.daily(first, through)
            val requirements = database.dao().requiredProgress(to).associateBy { it.date }
            val meals = database.nutritionDao().journeyMeals(from, to).map { it.date }.toSet()
            val spend = database.nutritionDao().expenses(from, to).filter { it.category == "FOOD" }
                .groupBy { it.date }.mapValues { (_, entries) -> entries.sumOf { it.amount } }
            generateSequence(first) { it.plusDays(1) }.takeWhile { it <= through }.map { date ->
                val key = date.toString()
                val mode = days[key]?.mode
                val checkIn = checkIns[key]
                val daily = logs[date]
                val recovery = mode == DayMode.RECOVERY.name
                CoachingDay(
                    date = date,
                    sleepMinutes = daily?.sleepMinutes ?: checkIn?.sleepMinutes,
                    walksMinutes = daily?.walksMinutes.orEmpty(),
                    mealsLogged = key in meals,
                    foodSpend = spend[key],
                    careCompleted = requirements[key]?.takeUnless { recovery || it.required == 0 }?.let { it.required == it.completed },
                    recovery = recovery,
                    busy = mode == DayMode.BUSY.name,
                    painOrIllness = checkIn?.discomfort == true || checkIn?.comfort == Comfort.LOW.name ||
                        daily?.movementComfortable == false,
                    movementComfortable = daily?.movementComfortable
                        ?: checkIn?.let { entry -> entry.comfort?.let { it != Comfort.LOW.name && !entry.discomfort } },
                )
            }.toList()
        }

    fun refreshReminderMetadata() = updating(R.string.data_error) { loadReminders() }

    fun saveReminder(value: OneTimeReminder, onSaved: () -> Unit) = updating(R.string.save_error) {
        check(reminderStore.save(value))
        loadReminders()
        onSaved()
    }

    fun finishReminder(value: OneTimeReminder, complete: Boolean) = updating(R.string.save_error) {
        reminderStore.finish(value.id, value.revision, complete)
        loadReminders()
    }

    fun snoozeReminder(value: OneTimeReminder, minutes: Int) = updating(R.string.save_error) {
        reminderStore.snooze(value.id, value.revision, minutes, planZone())
        loadReminders()
    }

    fun saveReminderPreferences(value: ReminderPreferences) = updating(R.string.save_error) {
        reminderDao.savePreferences(value)
        loadReminders()
    }

    fun openReminder(id: String, edit: Boolean) = updating(R.string.data_error) {
        val today = store.loadToday() ?: return@updating
        loadReminders()
        loadHabits(today)
        _screen.value = GeroScreen.Today(today)
        val entry = reminderDao.reminder(id)
        if (entry?.status == "PENDING") {
            _reminderLink.value = ReminderLink(id, edit)
        } else {
            _problem.value = R.string.reminder_stale
        }
    }

    fun clearReminderLink() {
        _reminderLink.value = null
    }

    fun openDailyAlert(id: String) = updating(R.string.data_error, load = true) {
        val today = store.loadToday() ?: run {
            _screen.value = GeroScreen.Welcome
            return@updating
        }
        _profile.value = database.dao().settings()
        val alert = database.alerts().find(id)?.takeIf { it.date == today.date.toString() && it.delivered }
        _screen.value = GeroScreen.Today(today)
        loadHabits(today)
        loadReminders()
        _dailyAlert.value = alert
        if (alert == null) _problem.value = R.string.reminder_stale
    }

    fun clearDailyAlert() { _dailyAlert.value = null }

    fun setOutdoor(active: Boolean) = updating(R.string.save_error) {
        if (active) dailyAlerts.startOutdoor() else dailyAlerts.stopOutdoor()
        loadReminders()
    }

    fun reconcileAlerts() = updating(R.string.data_error) { loadReminders() }

    private suspend fun planZone(): ZoneId =
        database.dao().settings()?.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()

    private suspend fun loadReminders() {
        _localClock.value = LocalDateTime.now(planZone())
        _reminderPreferences.value = reminderDao.preferences() ?: ReminderPreferences()
        _reminders.value = reminderStore.all()
        _outdoor.value = database.alerts().outdoor()?.takeIf { it.endsAtMillis > System.currentTimeMillis() }
        reminderDelivery.reconcile()
        dailyAlerts.reconcile()
    }

    fun saveHabit(id: String?, config: HabitConfig, onSaved: (String) -> Unit) = changeHabit {
        val key = id ?: UUID.randomUUID().toString()
        habitStore.save(key, it.date, config)
        onSaved(key)
    }

    fun logHabit(sessionId: String, habitId: String, day: LocalDate, amount: Int, note: String) = changeHabit {
        habitStore.addSession(sessionId, habitId, day, it.date, amount, note)
    }

    fun editHabitSession(sessionId: String, amount: Int, note: String) = changeHabit {
        habitStore.editSession(sessionId, amount, note)
    }

    fun removeHabitSession(sessionId: String) = changeHabit { habitStore.removeSession(sessionId) }

    fun skipHabit(id: String, date: LocalDate) = changeHabit { habitStore.skip(id, date, it.date) }

    private fun changeHabit(action: suspend (TodayPlan) -> Unit) = updating(R.string.save_error) {
        val today = checkNotNull(store.loadToday())
        action(today)
        loadHabits(today)
        dailyAlerts.reconcile()
    }

    private suspend fun loadHabits(today: TodayPlan) {
        _habits.value = habitStore.overview(today.date, today.mode)
    }

    fun dismissCheckIn() {
        val current = _screen.value as? GeroScreen.CheckInPrompt ?: return
        if (current.fromToday) {
            _screen.value = GeroScreen.Today(current.plan)
        } else {
            submitCheckIn(null)
        }
    }

    fun submitCheckIn(value: CheckIn?) = updating(R.string.save_error) {
        val current = _screen.value as? GeroScreen.CheckInPrompt ?: return@updating
        val today = store.checkIn(current.plan.date, value)
        loadHabits(today)
        _screen.value = today.screen()
        dailyAlerts.reconcile()
        refreshGeroWidgets(application)
    }

    fun markDone(task: RoutineInstance) = updating(R.string.save_error) {
        val displayed = _screen.value as? GeroScreen.Today ?: return@updating
        if (displayed.plan.date.toString() != task.date) return@updating
        val change = store.complete(task.date, task.routineKey)
        _screen.value = checkNotNull(store.loadToday()).screen()
        if (change != null) _undo.value = change
        dailyAlerts.reconcile()
        refreshGeroWidgets(application)
    }

    fun skipRoutine(task: RoutineInstance) = updating(R.string.save_error) {
        val change = store.skip(task.date, task.routineKey)
        _screen.value = checkNotNull(store.loadToday()).screen()
        if (change != null) _undo.value = change
        dailyAlerts.reconcile()
        refreshGeroWidgets(application)
    }

    fun rescheduleRoutine(task: RoutineInstance, minute: Int?) = updating(R.string.save_error) {
        store.reschedule(task, minute)
        _screen.value = checkNotNull(store.loadToday()).screen()
        dailyAlerts.reconcile()
    }

    fun editDay(date: LocalDate, keys: Set<String>, protection: String?, onSaved: () -> Unit) = updating(R.string.save_error) {
        store.editDay(date, keys, protection)
        val today = checkNotNull(store.loadToday())
        loadHabits(today)
        _screen.value = today.screen()
        dailyAlerts.reconcile()
        refreshGeroWidgets(application)
        onSaved()
    }

    suspend fun routineTemplates(date: LocalDate) = store.templates(date)

    fun saveRoutineTemplate(template: RoutineTemplate, onSaved: () -> Unit) = updating(R.string.save_error) {
        store.saveTemplate(template)
        dailyAlerts.reconcile()
        onSaved()
    }

    suspend fun routineHistory(date: LocalDate) = store.history(date)

    suspend fun correctRoutine(date: LocalDate, key: String, done: Boolean) {
        lock.withLock {
            val change = store.correct(date, key, done)
            _screen.value = checkNotNull(store.loadToday()).screen()
            if (change != null) _undo.value = change
            dailyAlerts.reconcile()
            refreshGeroWidgets(application)
        }
    }

    fun resolveUndo(change: CompletionUndo, shouldUndo: Boolean) = updating(R.string.save_error) {
        if (shouldUndo && store.undo(change)) {
            val today = checkNotNull(store.loadToday())
            val prompt = _screen.value as? GeroScreen.CheckInPrompt
            _screen.value = if (prompt?.plan?.date == today.date) prompt.copy(plan = today) else today.screen()
            dailyAlerts.reconcile()
            refreshGeroWidgets(application)
        }
        if (_undo.value == change) _undo.value = null
    }

    private fun TodayPlan.screen(): GeroScreen =
        if (shouldCheckIn) GeroScreen.CheckInPrompt(this, fromToday = false) else GeroScreen.Today(this)

    private fun updating(@StringRes error: Int, load: Boolean = false, action: suspend () -> Unit) {
        viewModelScope.launch {
            lock.withLock {
                _problem.value = null
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (load && _screen.value == GeroScreen.Loading) _screen.value = GeroScreen.LoadFailed
                    _problem.value = error
                }
            }
        }
    }
}

internal data class ReminderLink(val id: String, val edit: Boolean)
