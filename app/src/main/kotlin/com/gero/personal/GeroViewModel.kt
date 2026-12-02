package com.gero.personal

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.gero.personal.data.CompletionUndo
import com.gero.personal.data.DailyPlanStore
import com.gero.personal.data.GeroDatabase
import com.gero.personal.data.InitialRoutine
import com.gero.personal.data.RoutineInstance
import com.gero.personal.data.TodayPlan
import com.gero.personal.domain.StarterPlan
import com.gero.personal.domain.readStarterPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

internal sealed interface GeroScreen {
    data object Loading : GeroScreen
    data object LoadFailed : GeroScreen
    data object Welcome : GeroScreen
    data class Setup(val defaults: StarterPlan) : GeroScreen
    data class Today(val plan: TodayPlan) : GeroScreen
}

internal class GeroViewModel(private val application: Application) : AndroidViewModel(application) {
    private val database = Room.databaseBuilder(application, GeroDatabase::class.java, "gero.db").build()
    private val store = DailyPlanStore(
        database,
        listOf(
            initialRoutine("oral_am", R.string.oral_am_title, R.string.oral_am_guide),
            initialRoutine("skin_am", R.string.skin_am_title, R.string.skin_am_guide),
            initialRoutine("skin_pm", R.string.skin_pm_title, R.string.skin_pm_guide),
            initialRoutine("oral_pm", R.string.oral_pm_title, R.string.oral_pm_guide),
        ),
    )
    private val lock = Mutex()
    private val _screen = MutableStateFlow<GeroScreen>(GeroScreen.Loading)
    val screen = _screen.asStateFlow()
    private val _problem = MutableStateFlow<Int?>(null)
    val problem = _problem.asStateFlow()
    private val _undo = MutableStateFlow<CompletionUndo?>(null)
    val undo = _undo.asStateFlow()

    fun refresh() = updating(R.string.data_error, load = true) {
        if (_screen.value is GeroScreen.Setup) return@updating
        val today = store.loadToday()
        _screen.value = if (today == null) GeroScreen.Welcome else GeroScreen.Today(today)
    }

    fun setupDefaults() {
        _problem.value = null
        _screen.value = GeroScreen.Setup(StarterPlan())
    }

    fun returnToWelcome() {
        _screen.value = GeroScreen.Welcome
        _problem.value = null
    }

    fun importPlan(uri: Uri) = updating(R.string.import_error) {
        if (_screen.value != GeroScreen.Welcome) return@updating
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
        if (_screen.value == GeroScreen.Welcome) _screen.value = GeroScreen.Setup(plan)
    }

    fun start(plan: StarterPlan) = updating(R.string.save_error) {
        if (_screen.value is GeroScreen.Setup) {
            _screen.value = GeroScreen.Today(store.start(plan))
        }
    }

    fun markDone(task: RoutineInstance) = updating(R.string.save_error) {
        val displayed = _screen.value as? GeroScreen.Today ?: return@updating
        if (displayed.plan.date.toString() != task.date) return@updating
        val change = store.complete(task.date, task.routineKey)
        _screen.value = GeroScreen.Today(checkNotNull(store.loadToday()))
        if (change != null) _undo.value = change
    }

    fun resolveUndo(change: CompletionUndo, shouldUndo: Boolean) = updating(R.string.save_error) {
        if (shouldUndo && store.undo(change)) {
            _screen.value = GeroScreen.Today(checkNotNull(store.loadToday()))
        }
        if (_undo.value == change) _undo.value = null
    }

    private fun initialRoutine(key: String, @StringRes title: Int, @StringRes guide: Int): InitialRoutine =
        InitialRoutine(key, application.getString(title), application.getString(guide))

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
