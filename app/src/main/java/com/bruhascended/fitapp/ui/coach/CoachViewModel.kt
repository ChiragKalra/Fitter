package com.bruhascended.fitapp.ui.coach

import android.app.Application
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bruhascended.fitapp.R
import com.bruhascended.fitapp.cloud.CloudSync
import com.bruhascended.fitapp.coach.CoachBackgroundAccess
import com.bruhascended.fitapp.coach.CoachTime
import com.bruhascended.fitapp.repository.CoachRepository
import com.bruhascended.fitapp.repository.PreferencesKeys
import com.bruhascended.fitapp.repository.PreferencesRepository
import com.bruhascended.fitapp.widget.CoachWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single source of truth for the Coach tab.
 *
 * [com.bruhascended.fitapp.repository.PreferencesRepository] reads DataStore with `runBlocking`, so
 * the snapshot (which reads the targets) is always built on [Dispatchers.Default], never in
 * composition.
 */
class CoachViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        const val TAG = "CoachViewModel"
        const val TICK_MILLIS = 60_000L

        /** The launcher binds a pinned widget a moment after its dialog closes. */
        const val PIN_SETTLE_MILLIS = 1_500L
    }

    private val repo = CoachRepository.getInstance(app)

    private val selectedWeek = MutableStateFlow(CoachTime.weekStart(System.currentTimeMillis()))
    private val refreshing = MutableStateFlow(false)
    private val problem = MutableStateFlow<String?>(null)

    /** Bumped after settings may have changed (returning from settings), to re-read them. */
    private val settingsVersion = MutableStateFlow(0)

    private val widgetPrompt = MutableStateFlow<WidgetPrompt?>(null)

    /** Keeps "days left" and "read 5 minutes ago" honest while the tab stays open. */
    private val minuteTick = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(TICK_MILLIS)
        }
    }

    private data class Local(
        val week: Long,
        val refreshing: Boolean,
        val problem: String?,
        val widgetPrompt: WidgetPrompt?,
    )

    private val local = combine(selectedWeek, refreshing, problem, settingsVersion, widgetPrompt) { w, r, p, _, wp ->
        Local(w, r, p, wp)
    }

    internal val uiState: StateFlow<CoachUiState> =
        combine(repo.sessionsFlow(), local, minuteTick) { sessions, l, now ->
            val snap = repo.snapshotOf(sessions, now)
            CoachUiMapper.map(getApplication(), snap, l.week, l.refreshing, l.problem)
                .copy(widgetPrompt = l.widgetPrompt)
        }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachUiState())

    internal fun onEvent(event: CoachEvent) {
        when (event) {
            CoachEvent.Refresh -> refresh()
            CoachEvent.PrevWeek -> selectedWeek.value = CoachTime.addWeeks(selectedWeek.value, -1)
            CoachEvent.NextWeek -> {
                val next = CoachTime.addWeeks(selectedWeek.value, 1)
                if (next <= CoachTime.weekStart(System.currentTimeMillis())) selectedWeek.value = next
            }
            is CoachEvent.SelectWeek -> selectedWeek.value = event.weekStartMillis
            CoachEvent.DismissWidgetPrompt -> dismissWidgetPrompt()
            // Navigation, pinning and permission requests need the Fragment.
            CoachEvent.OpenSettings, CoachEvent.AllowHeartRate, is CoachEvent.WidgetPromptAction -> Unit
        }
    }

    /** Called on resume: settings may have changed, and opening the tab is a good moment to read. */
    fun onResume() {
        settingsVersion.value++
        refresh()
        checkWidgetPrompt()
    }

    /** After the launcher's pin dialog: look again once the new widget has had time to bind. */
    fun onPinRequested() {
        viewModelScope.launch {
            delay(PIN_SETTLE_MILLIS)
            checkWidgetPrompt()
        }
    }

    fun checkWidgetPrompt() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            widgetPrompt.value = withContext(Dispatchers.IO) { widgetPromptFor(app) }
        }
    }

    /**
     * First get the widget onto the home screen; once it is there, get it the background reads it
     * needs to stay current. Each card goes for good after "Not now".
     */
    private suspend fun widgetPromptFor(app: Application): WidgetPrompt? {
        if (!repo.isEnabledBlocking()) return null
        val prefs = PreferencesRepository(app)
        val placed = CoachWidgetUpdater.hasWidgets(app)
        if (placed) CoachWidgetUpdater.ensurePeriodic(app)
        return when {
            !placed ->
                WidgetPrompt.ADD.takeIf {
                    CoachWidgetUpdater.canPin(app) &&
                        prefs.getPreference(PreferencesKeys.COACH_WIDGET_ADD_DISMISSED) != true
                }
            prefs.getPreference(PreferencesKeys.COACH_WIDGET_BG_DISMISSED) == true -> null
            CoachBackgroundAccess.status(app) == CoachBackgroundAccess.Status.NOT_GRANTED -> WidgetPrompt.BACKGROUND
            else -> null
        }
    }

    private fun dismissWidgetPrompt() {
        val prompt = widgetPrompt.value ?: return
        widgetPrompt.value = null
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            PreferencesRepository(app).updatePreference(
                when (prompt) {
                    WidgetPrompt.ADD -> PreferencesKeys.COACH_WIDGET_ADD_DISMISSED
                    WidgetPrompt.BACKGROUND -> PreferencesKeys.COACH_WIDGET_BG_DISMISSED
                },
                true,
            )
        }
    }

    fun onHeartRateDenied() {
        problem.value = getApplication<Application>().getString(R.string.coach_hr_denied)
    }

    /**
     * Opening the tab and pulling down are the reads. A null from the repository means "could not
     * look", which is said as such; nothing on screen changes on a failed read.
     */
    fun refresh() {
        if (refreshing.value) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            refreshing.value = true
            try {
                problem.value = withContext(Dispatchers.IO) {
                    if (HealthConnectClient.getSdkStatus(app) != HealthConnectClient.SDK_AVAILABLE) {
                        return@withContext app.getString(R.string.coach_hc_unavailable)
                    }
                    val snap = repo.refreshFromHealthConnect(HealthConnectClient.getOrCreate(app))
                    if (snap == null) app.getString(R.string.coach_read_failed) else null
                }
                if (problem.value == null) {
                    CoachWidgetUpdater.refresh(app)
                    CloudSync.requestSync(app)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Coach refresh failed; keeping the saved weeks", e)
                problem.value = app.getString(R.string.coach_read_failed)
            } finally {
                refreshing.value = false
            }
        }
    }
}
