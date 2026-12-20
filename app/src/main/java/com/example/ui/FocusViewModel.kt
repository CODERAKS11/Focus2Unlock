package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.blocker.AppLockMonitorService
import com.example.blocker.FocusDeviceAdminReceiver
import com.example.blocker.FocusSessionAlarmReceiver
import com.example.blocker.PermissionHelper
import com.example.blocker.AdultContentFilter
import com.example.blocker.WebBlockReason
import com.example.blocker.WebFilterAccessibilityService
import com.example.data.ActiveSessionStore
import com.example.data.BlockCycleEntity
import com.example.data.CycleAndRewardEngine
import com.example.data.CycleState
import com.example.data.FocusRepository
import com.example.data.FocusSessionEntity
import com.example.data.FocusStatus
import com.example.data.FocusTag
import com.example.data.SensorReading
import com.example.data.SocialAppCatalog
import com.example.data.ThemeMode
import com.example.data.UserPreferencesRepository
import com.example.sensor.FeedbackManager
import com.example.sensor.FlipSensorMonitor
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class FocusViewModel(
    private val appContext: Application,
    private val focusRepository: FocusRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val activeSessionStore: ActiveSessionStore,
    private val sensorMonitor: FlipSensorMonitor,
    private val feedbackManager: FeedbackManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FocusUiState(
            hasDndAccess = feedbackManager.hasDndAccess(),
            hasUsageStatsAccess = PermissionHelper.hasUsageStatsAccess(appContext),
            hasOverlayPermission = PermissionHelper.hasOverlayPermission(appContext),
            hasLockAdminPermission = FocusDeviceAdminReceiver.isLockAdminActive(appContext),
            hasWebFilterAccess = WebFilterAccessibilityService.isEnabled(appContext)
        )
    )
    val uiState: StateFlow<FocusUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<FocusEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<FocusEvent> = _events.asSharedFlow()

    private var timerJob: Job? = null
    private var waitForFlipJob: Job? = null
    private var liftConfirmTimerJob: Job? = null
    private var holdJob: Job? = null
    private var cycleClockJob: Job? = null

    private var sessionStartedAtMillis: Long = 0L
    private var sessionEndAtWallMillis: Long = 0L
    private var hasSyncedDefaultDuration = false
    private var hasCheckedInitialGuide = false
    private var suppressLiftUntilElapsed: Long = 0L
    @Volatile private var isActivityForeground: Boolean = false

    init {
        viewModelScope.launch {
            preferencesRepository.settings.collect { settings ->
                _uiState.update { state ->
                    val shouldApplyDefault = !hasSyncedDefaultDuration && state.phase is SessionPhase.Idle
                    val shouldShowGuide = !hasCheckedInitialGuide && !settings.hasSeenGuide
                    hasSyncedDefaultDuration = true
                    hasCheckedInitialGuide = true

                    val newDuration = if (shouldApplyDefault) settings.defaultDurationMinutes else state.selectedDurationMinutes
                    val newTotal = if (shouldApplyDefault) newDuration * 60 else state.totalSessionSeconds
                    val newRemaining = if (shouldApplyDefault) newDuration * 60 else state.remainingSeconds

                    state.copy(
                        settings = settings,
                        selectedDurationMinutes = newDuration,
                        totalSessionSeconds = newTotal,
                        remainingSeconds = newRemaining,
                        showGuideSheet = state.showGuideSheet || shouldShowGuide,
                        isInitialSetupFlow = if (shouldShowGuide) true else state.isInitialSetupFlow
                    )
                }
                focusRepository.ensureCurrentCycle(settings)
                refreshWidgets()
            }
        }

        viewModelScope.launch {
            combine(
                focusRepository.allSessions,
                focusRepository.allCycles
            ) { sessions, cycles -> sessions to cycles }
                .collect { (sessions, cycles) ->
                    val stats = FocusRepository.computeStats(sessions, cycles)
                    val usedToday = focusRepository.getRewardUsedTodaySeconds()
                    _uiState.update {
                        it.copy(
                            sessions = sessions,
                            stats = stats.copy(rewardUsedTodayMinutes = (usedToday + 30) / 60),
                            rewardUsedTodaySeconds = usedToday
                        )
                    }
                }
        }

        viewModelScope.launch {
            focusRepository.latestCycle.collect { cycle ->
                _uiState.update { it.copy(currentCycle = cycle) }
                syncMonitorService()
            }
        }

        viewModelScope.launch {
            focusRepository.blockedApps.collect { blocked ->
                val blockedSet = blocked.filter { it.isBlocked }.map { it.packageName }.toSet()
                _uiState.update { state ->
                    state.copy(
                        blockedApps = blocked,
                        installedApps = state.installedApps.map { it.copy(isBlocked = blockedSet.contains(it.packageName)) }
                    )
                }
                syncMonitorService()
            }
        }

        viewModelScope.launch {
            sensorMonitor.reading.collect { reading ->
                onSensorUpdate(reading)
            }
        }

        viewModelScope.launch {
            preferencesRepository.webBlockedTodayCount.collect { count ->
                _uiState.update { it.copy(webBlockedTodayCount = count) }
            }
        }

        viewModelScope.launch { reconcileActiveSession() }
        startCycleClock()
        loadInstalledAppsAsync(seedIfEmpty = true)
    }

    private suspend fun reconcileActiveSession() {
        val active = activeSessionStore.getOnce()
        if (!active.isActive) return

        val now = System.currentTimeMillis()
        val tag = FocusTag.fromName(active.tagName)
        if (active.isPaused) {
            if (_uiState.value.phase is SessionPhase.Paused && _uiState.value.showLiftedConfirmDialog) {
                return
            }
            _uiState.update {
                it.copy(
                    selectedTag = tag,
                    selectedDurationMinutes = (active.totalSeconds / 60).coerceAtLeast(1),
                    totalSessionSeconds = active.totalSeconds,
                    remainingSeconds = if (active.pausedOvertimeSeconds > 0) 0 else active.remainingWhenPausedSeconds.coerceAtLeast(0),
                    overtimeSeconds = active.pausedOvertimeSeconds.coerceAtLeast(0),
                    triggeredByFlip = active.triggeredByFlip,
                    phase = SessionPhase.Paused,
                    isDisplayBlackedOut = false,
                    isZenOverlayVisible = false
                )
            }
            return
        }

        if (now >= active.endAtMillis) {
            val settings = preferencesRepository.getSettingsOnce()
            if (settings.continueAfterTargetEnabled) {
                val overtimeSec = ((now - active.endAtMillis) / 1000L).toInt().coerceAtLeast(0)
                sessionStartedAtMillis = active.startedAtMillis
                sessionEndAtWallMillis = active.endAtMillis
                _uiState.update {
                    it.copy(
                        selectedTag = tag,
                        selectedDurationMinutes = (active.totalSeconds / 60).coerceAtLeast(1),
                        totalSessionSeconds = active.totalSeconds,
                        remainingSeconds = 0,
                        overtimeSeconds = overtimeSec,
                        triggeredByFlip = active.triggeredByFlip,
                        phase = SessionPhase.Running
                    )
                }
                startTimerLoop()
            } else {
                // Session finished while screen was off / phone was locked — finalize cleanly!
                sessionStartedAtMillis = active.startedAtMillis
                _uiState.update {
                    it.copy(
                        selectedTag = tag,
                        selectedDurationMinutes = (active.totalSeconds / 60).coerceAtLeast(1),
                        totalSessionSeconds = active.totalSeconds,
                        remainingSeconds = 0,
                        overtimeSeconds = 0,
                        triggeredByFlip = active.triggeredByFlip
                    )
                }
                completeSession()
            }
        } else {
            val remainingSec = ((active.endAtMillis - now + 999L) / 1000L).toInt()
            sessionStartedAtMillis = active.startedAtMillis
            sessionEndAtWallMillis = active.endAtMillis
            _uiState.update {
                it.copy(
                    selectedTag = tag,
                    selectedDurationMinutes = (active.totalSeconds / 60).coerceAtLeast(1),
                    totalSessionSeconds = active.totalSeconds,
                    remainingSeconds = remainingSec,
                    overtimeSeconds = 0,
                    triggeredByFlip = active.triggeredByFlip,
                    phase = SessionPhase.Running
                )
            }
            startTimerLoop()
        }
    }

    private fun startCycleClock() {
        cycleClockJob?.cancel()
        cycleClockJob = viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val settings = _uiState.value.settings
                val prev = _uiState.value.currentCycle
                val current = focusRepository.ensureCurrentCycle(settings, now)
                val usedToday = focusRepository.getRewardUsedTodaySeconds(now)

                val rewardRemaining = if (current.state == CycleState.REWARD_ACTIVE && current.rewardEndsAtMillis > 0L) {
                    ((current.rewardEndsAtMillis - now) / 1000L).coerceAtLeast(0L)
                } else 0L

                _uiState.update {
                    it.copy(
                        currentCycle = current,
                        cycleRemainingSeconds = 0L,
                        rewardRemainingSeconds = rewardRemaining,
                        rewardUsedTodaySeconds = usedToday
                    )
                }

                if (prev?.stateName != current.stateName || prev?.id != current.id || prev?.rewardEarnedSeconds != current.rewardEarnedSeconds) {
                    refreshWidgets()
                    syncMonitorService()
                }
                delay(1000L)
            }
        }
    }

    private fun syncMonitorService() {
        val state = _uiState.value
        val hasBlocked = state.blockedApps.any { it.isBlocked }
        val shouldRun = (hasBlocked && state.hasUsageStatsAccess) || state.phase is SessionPhase.Running
        if (shouldRun && !isActivityForeground && !AppLockMonitorService.isRunning()) return
        AppLockMonitorService.sync(appContext, shouldRun)
    }

    private fun refreshWidgets() {
        viewModelScope.launch(Dispatchers.IO) { WidgetUpdater.refreshAll(appContext) }
    }

    fun loadInstalledAppsAsync(seedIfEmpty: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val existingBlocked = focusRepository.getActiveBlockedAppsOnce().map { it.packageName }.toSet()
            val apps = SocialAppCatalog.loadInstalledApps(appContext, existingBlocked)
            if (seedIfEmpty && existingBlocked.isEmpty() && apps.any { it.isRecommendedSocial }) {
                focusRepository.seedRecommendedAppsIfEmpty(apps)
            }
            val updatedBlocked = focusRepository.getActiveBlockedAppsOnce().map { it.packageName }.toSet()
            _uiState.update {
                it.copy(installedApps = apps.map { item -> item.copy(isBlocked = updatedBlocked.contains(item.packageName)) })
            }
        }
    }

    fun startSensorListening() {
        isActivityForeground = true
        refreshPermissions()
        viewModelScope.launch {
            // Reconcile wall-clock elapsed/overtime BEFORE listening to tilt events
            // so waking a locked phone after 25m never pauses with stale pre-sleep seconds.
            reconcileActiveSession()
            if (isActivityForeground) {
                sensorMonitor.start()
            }
        }
    }

    fun stopSensorListening() {
        isActivityForeground = false
        // Screen locked/paused -> clear temporary Keep Going suppression so next unlock re-prompts cleanly.
        suppressLiftUntilElapsed = 0L
        sensorMonitor.stop()
    }

    fun refreshPermissions() {
        _uiState.update {
            it.copy(
                hasDndAccess = feedbackManager.hasDndAccess(),
                hasUsageStatsAccess = PermissionHelper.hasUsageStatsAccess(appContext),
                hasOverlayPermission = PermissionHelper.hasOverlayPermission(appContext),
                hasLockAdminPermission = FocusDeviceAdminReceiver.isLockAdminActive(appContext),
                hasWebFilterAccess = WebFilterAccessibilityService.isEnabled(appContext)
            )
        }
        syncMonitorService()
    }

    private fun onSensorUpdate(reading: SensorReading) {
        _uiState.update { it.copy(sensorReading = reading) }
        val state = _uiState.value
        val settings = state.settings
        val satisfiesProximity = !settings.proximityCheckEnabled || !reading.hasProximity || reading.isNear
        val effectivelyFaceDown = reading.isFaceDown && satisfiesProximity

        when (state.phase) {
            is SessionPhase.Idle -> {
                if (settings.flipToStartEnabled && effectivelyFaceDown) {
                    beginHoldToStart()
                }
            }
            is SessionPhase.WaitingForFlip -> {
                if (effectivelyFaceDown) {
                    waitForFlipJob?.cancel()
                    waitForFlipJob = null
                    startSession(byFlip = true)
                }
            }
            is SessionPhase.HoldingToStart -> {
                if (!settings.flipToStartEnabled || !effectivelyFaceDown) cancelHoldToStart()
            }
            is SessionPhase.Running -> {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (state.triggeredByFlip && reading.isFaceDown) {
                    suppressLiftUntilElapsed = 0L
                    if (settings.zenDimEnabled && !state.isDisplayBlackedOut) {
                        _uiState.update { it.copy(isDisplayBlackedOut = true, isZenOverlayVisible = true) }
                    }
                } else if (state.triggeredByFlip && !reading.isFaceDown && nowElapsed >= suppressLiftUntilElapsed) {
                    // Phone lifted mid-focus: show remaining time & 5s auto-end prompt.
                    promptLiftedConfirmation()
                }
            }
            is SessionPhase.Paused -> {
                // If user puts phone back face down while the "Phone lifted" dialog is open, auto-resume cleanly!
                if (state.showLiftedConfirmDialog && reading.isFaceDown) {
                    keepFocusingFromLift()
                }
            }
            is SessionPhase.Completed, is SessionPhase.GraceWarning -> Unit
        }
    }

    /**
     * Clicking Focus starts a 5-second flip-wait countdown when flip-to-start is enabled.
     * If the phone is not flipped within 5 seconds, focus automatically ends.
     */
    fun onStartFocusClicked() {
        val state = _uiState.value
        if (state.settings.flipToStartEnabled && state.sensorReading.hasAccelerometer) {
            startWaitingForFlipCountdown()
        } else {
            startSession(byFlip = false)
        }
    }

    private fun startWaitingForFlipCountdown() {
        waitForFlipJob?.cancel()
        holdJob?.cancel()
        val totalMs = FLIP_WAIT_MS
        _uiState.update {
            it.copy(phase = SessionPhase.WaitingForFlip(secondsLeft = 5, fractionLeft = 1f))
        }
        waitForFlipJob = viewModelScope.launch {
            val start = SystemClock.elapsedRealtime()
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                val remainingMs = (totalMs - elapsed).coerceAtLeast(0L)
                val secLeft = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
                val frac = remainingMs.toFloat() / totalMs.toFloat()
                _uiState.update {
                    if (it.phase is SessionPhase.WaitingForFlip) {
                        it.copy(phase = SessionPhase.WaitingForFlip(secLeft, frac))
                    } else it
                }
                if (remainingMs <= 0L) {
                    cancelWaitingForFlip(timedOut = true)
                    break
                }
                delay(50L)
            }
        }
    }

    fun cancelWaitingForFlip(timedOut: Boolean = false) {
        waitForFlipJob?.cancel()
        waitForFlipJob = null
        _uiState.update {
            if (it.phase is SessionPhase.WaitingForFlip) it.copy(phase = SessionPhase.Idle) else it
        }
        if (timedOut) {
            if (_uiState.value.settings.hapticsEnabled) feedbackManager.vibrateWarning()
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_not_flipped_cancelled))
        }
    }

    private fun beginHoldToStart() {
        if (holdJob?.isActive == true) return
        holdJob = viewModelScope.launch {
            val holdDurationMs = 1200L
            val start = SystemClock.elapsedRealtime()
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                val progress = (elapsed.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                _uiState.update { it.copy(phase = SessionPhase.HoldingToStart(progress)) }
                if (progress >= 1f) {
                    startSession(byFlip = true)
                    break
                }
                delay(32L)
            }
        }
    }

    private fun cancelHoldToStart() {
        holdJob?.cancel()
        holdJob = null
        _uiState.update { if (it.phase is SessionPhase.HoldingToStart) it.copy(phase = SessionPhase.Idle) else it }
    }

    private fun computeWallClockTiming(state: FocusUiState, nowMillis: Long): Pair<Int, Int> {
        if (state.phase is SessionPhase.Running && sessionEndAtWallMillis > 0L) {
            val diffMs = sessionEndAtWallMillis - nowMillis
            return if (diffMs > 0L) {
                ((diffMs + 999L) / 1000L).toInt().coerceAtLeast(0) to 0
            } else if (state.settings.continueAfterTargetEnabled) {
                0 to ((-diffMs) / 1000L).toInt().coerceAtLeast(0)
            } else {
                0 to 0
            }
        }
        return state.remainingSeconds.coerceAtLeast(0) to state.overtimeSeconds.coerceAtLeast(0)
    }

    private fun computeWallClockElapsedSeconds(state: FocusUiState, nowMillis: Long): Int {
        val (remaining, overtime) = computeWallClockTiming(state, nowMillis)
        return (state.totalSessionSeconds - remaining).coerceAtLeast(0) + overtime
    }

    private fun formatMmSs(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    private fun promptLiftedConfirmation() {
        timerJob?.cancel()
        timerJob = null
        liftConfirmTimerJob?.cancel()
        FocusSessionAlarmReceiver.cancel(appContext)
        val now = System.currentTimeMillis()
        val (remaining, overtime) = computeWallClockTiming(_uiState.value, now)
        viewModelScope.launch { activeSessionStore.savePaused(remaining, overtime) }
        if (_uiState.value.settings.hapticsEnabled) feedbackManager.vibrateWarning()
        _uiState.update {
            it.copy(
                phase = SessionPhase.Paused,
                remainingSeconds = remaining,
                overtimeSeconds = overtime,
                isZenOverlayVisible = false,
                isDisplayBlackedOut = false,
                showLiftedConfirmDialog = true,
                liftedCountdownSeconds = 5,
                liftedCountdownFraction = 1f
            )
        }
        liftConfirmTimerJob = viewModelScope.launch {
            val totalMs = LIFT_CONFIRM_WAIT_MS
            val start = SystemClock.elapsedRealtime()
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                val remainingMs = (totalMs - elapsed).coerceAtLeast(0L)
                val secLeft = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(0)
                val frac = remainingMs.toFloat() / totalMs.toFloat()
                _uiState.update {
                    if (it.showLiftedConfirmDialog) {
                        it.copy(
                            liftedCountdownSeconds = secLeft,
                            liftedCountdownFraction = frac
                        )
                    } else it
                }
                if (remainingMs <= 0L) {
                    if (_uiState.value.showLiftedConfirmDialog) {
                        if (_uiState.value.settings.hapticsEnabled) feedbackManager.vibrateWarning()
                        _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_lift_timeout_ended))
                        finishSessionEarly()
                    }
                    break
                }
                delay(50L)
            }
        }
    }

    fun keepFocusingFromLift() {
        liftConfirmTimerJob?.cancel()
        liftConfirmTimerJob = null
        val state = _uiState.value
        val now = System.currentTimeMillis()
        val inOvertime = state.overtimeSeconds > 0 ||
            (state.remainingSeconds <= 0 && state.settings.continueAfterTargetEnabled)
        val endAt = if (inOvertime) {
            now - state.overtimeSeconds * 1000L
        } else {
            now + state.remainingSeconds * 1000L
        }
        val shouldLock = state.settings.lockScreenOnFlipEnabled
        // Short grace so the dialog doesn't flicker back open before dpm.lockNow() sleeps the display.
        suppressLiftUntilElapsed = SystemClock.elapsedRealtime() + 3_000L
        sessionEndAtWallMillis = endAt
        _uiState.update {
            it.copy(
                showLiftedConfirmDialog = false,
                liftedCountdownSeconds = 5,
                liftedCountdownFraction = 1f,
                phase = SessionPhase.Running,
                isZenOverlayVisible = shouldLock || it.settings.zenDimEnabled,
                isDisplayBlackedOut = shouldLock
            )
        }
        viewModelScope.launch {
            activeSessionStore.saveRunning(
                tagName = state.selectedTag.name,
                totalSeconds = state.totalSessionSeconds,
                startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: now,
                endAtMillis = endAt,
                triggeredByFlip = state.triggeredByFlip,
                cycleId = state.currentCycle?.id ?: 0L
            )
        }
        if (!state.settings.continueAfterTargetEnabled && endAt > now) {
            FocusSessionAlarmReceiver.schedule(appContext, endAt)
        } else {
            FocusSessionAlarmReceiver.cancel(appContext)
        }
        startTimerLoop()
        syncMonitorService()
        if (shouldLock) {
            FocusDeviceAdminReceiver.lockScreenIfPermitted(appContext)
        }
    }

    fun selectTag(tag: FocusTag) {
        if (!_uiState.value.isSessionActive && _uiState.value.phase !is SessionPhase.WaitingForFlip) {
            _uiState.update { it.copy(selectedTag = tag) }
        }
    }

    fun selectDuration(minutes: Int) {
        if (_uiState.value.isSessionActive || _uiState.value.phase is SessionPhase.WaitingForFlip) return
        val clamped = minutes.coerceIn(5, 120)
        _uiState.update {
            it.copy(
                selectedDurationMinutes = clamped,
                totalSessionSeconds = clamped * 60,
                remainingSeconds = clamped * 60,
                overtimeSeconds = 0,
                phase = SessionPhase.Idle
            )
        }
    }

    fun startSession(byFlip: Boolean = false) {
        waitForFlipJob?.cancel()
        waitForFlipJob = null
        liftConfirmTimerJob?.cancel()
        liftConfirmTimerJob = null
        holdJob?.cancel()
        holdJob = null
        suppressLiftUntilElapsed = 0L

        val state = _uiState.value
        val totalSecs = state.selectedDurationMinutes * 60
        val now = System.currentTimeMillis()
        val endAt = now + totalSecs * 1000L
        sessionStartedAtMillis = now
        sessionEndAtWallMillis = endAt

        _uiState.update {
            it.copy(
                phase = SessionPhase.Running,
                triggeredByFlip = byFlip,
                totalSessionSeconds = totalSecs,
                remainingSeconds = totalSecs,
                overtimeSeconds = 0,
                showLiftedConfirmDialog = false,
                isZenOverlayVisible = byFlip && it.settings.zenDimEnabled,
                isDisplayBlackedOut = byFlip && it.settings.lockScreenOnFlipEnabled
            )
        }

        viewModelScope.launch {
            activeSessionStore.saveRunning(
                tagName = state.selectedTag.name,
                totalSeconds = totalSecs,
                startedAtMillis = now,
                endAtMillis = endAt,
                triggeredByFlip = byFlip,
                cycleId = state.currentCycle?.id ?: 0L
            )
        }
        if (!state.settings.continueAfterTargetEnabled) {
            FocusSessionAlarmReceiver.schedule(appContext, endAt)
        } else {
            FocusSessionAlarmReceiver.cancel(appContext)
        }
        syncMonitorService()

        if (state.settings.autoDndEnabled && feedbackManager.hasDndAccess()) feedbackManager.enterFocusDnd()
        if (state.settings.hapticsEnabled) feedbackManager.vibrateStart()
        if (state.settings.chimeEnabled) viewModelScope.launch { feedbackManager.playChime(isCompletion = false) }
        startTimerLoop()

        // Lock phone & turn off display immediately after flip (when opt-in screen-lock permission is active).
        if (byFlip && state.settings.lockScreenOnFlipEnabled) {
            FocusDeviceAdminReceiver.lockScreenIfPermitted(appContext)
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val diffMs = sessionEndAtWallMillis - now
                if (diffMs > 0L) {
                    _uiState.update {
                        it.copy(
                            remainingSeconds = ((diffMs + 999L) / 1000L).toInt(),
                            overtimeSeconds = 0
                        )
                    }
                } else if (_uiState.value.settings.continueAfterTargetEnabled) {
                    // Silently overcount past target duration with no sound or interruption.
                    val overSec = ((-diffMs) / 1000L).toInt().coerceAtLeast(0)
                    _uiState.update {
                        it.copy(
                            remainingSeconds = 0,
                            overtimeSeconds = overSec
                        )
                    }
                } else {
                    _uiState.update { it.copy(remainingSeconds = 0, overtimeSeconds = 0) }
                    completeSession()
                    break
                }
                delay(250L)
            }
        }
    }

    fun pauseSession() {
        if (_uiState.value.phase !is SessionPhase.Running) return
        timerJob?.cancel()
        timerJob = null
        FocusSessionAlarmReceiver.cancel(appContext)
        val remaining = _uiState.value.remainingSeconds
        val overtime = _uiState.value.overtimeSeconds
        viewModelScope.launch { activeSessionStore.savePaused(remaining, overtime) }
        _uiState.update {
            it.copy(phase = SessionPhase.Paused, isZenOverlayVisible = false, isDisplayBlackedOut = false)
        }
    }

    fun resumeSession() {
        if (_uiState.value.phase !is SessionPhase.Paused) return
        keepFocusingFromLift()
    }

    fun requestEndEarly() { _uiState.update { it.copy(showEndEarlyDialog = true) } }
    fun dismissEndEarlyDialog() { _uiState.update { it.copy(showEndEarlyDialog = false) } }

    fun finishSessionEarly() {
        timerJob?.cancel()
        timerJob = null
        waitForFlipJob?.cancel()
        waitForFlipJob = null
        liftConfirmTimerJob?.cancel()
        liftConfirmTimerJob = null
        holdJob?.cancel()
        holdJob = null
        suppressLiftUntilElapsed = 0L
        FocusSessionAlarmReceiver.cancel(appContext)

        val state = _uiState.value
        val settings = state.settings
        val endedAt = System.currentTimeMillis()
        val elapsed = computeWallClockElapsedSeconds(state, endedAt)
        val reachedTarget = state.totalSessionSeconds > 0 && elapsed >= state.totalSessionSeconds
        feedbackManager.exitFocusDnd()

        val estimatedRewardSec = if (reachedTarget) {
            CycleAndRewardEngine.computeSessionRewardSeconds(elapsed, settings)
        } else 0

        viewModelScope.launch {
            activeSessionStore.clear()
            if (state.phase !is SessionPhase.Completed && state.phase !is SessionPhase.Idle) {
                if (reachedTarget) {
                    val credit = focusRepository.creditCompletedFocus(
                        completedFocusSeconds = elapsed,
                        settings = settings,
                        nowMillis = endedAt
                    )

                    val entity = FocusSessionEntity(
                        tagName = state.selectedTag.name,
                        targetDurationSeconds = state.totalSessionSeconds,
                        actualDurationSeconds = elapsed,
                        startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: (endedAt - elapsed * 1000L),
                        endedAtMillis = endedAt,
                        statusName = FocusStatus.COMPLETED.name,
                        triggeredByFlip = state.triggeredByFlip,
                        cycleId = credit.cycle.id
                    )
                    focusRepository.insert(entity)
                    _uiState.update { current ->
                        val updatedPhase = if (current.phase is SessionPhase.Completed) {
                            current.phase.copy(
                                rewardEarnedSeconds = credit.addedRewardSeconds,
                                availableRewardSeconds = credit.availableRewardSeconds
                            )
                        } else current.phase
                        current.copy(
                            currentCycle = credit.cycle,
                            rewardUsedTodaySeconds = credit.cycle.rewardUsedSeconds,
                            phase = updatedPhase
                        )
                    }
                    if (credit.addedRewardSeconds > 0) {
                        _events.tryEmit(
                            FocusEvent.ShowSnackbar(
                                messageRes = R.string.snackbar_reward_earned,
                                formatArg = formatMmSs(credit.addedRewardSeconds)
                            )
                        )
                    } else if (credit.rawRewardSeconds > 0) {
                        _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_reward_capped))
                    }
                    refreshWidgets()
                } else if (elapsed >= 30) {
                    val entity = FocusSessionEntity(
                        tagName = state.selectedTag.name,
                        targetDurationSeconds = state.totalSessionSeconds,
                        actualDurationSeconds = elapsed,
                        startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: (endedAt - elapsed * 1000L),
                        endedAtMillis = endedAt,
                        statusName = FocusStatus.INTERRUPTED.name,
                        triggeredByFlip = state.triggeredByFlip,
                        cycleId = state.currentCycle?.id ?: 0L
                    )
                    focusRepository.insert(entity)
                    refreshWidgets()
                }
            }
        }

        _uiState.update {
            if (reachedTarget) {
                val previewAvail = CycleAndRewardEngine.availableRewardSeconds(it.currentCycle) + estimatedRewardSec
                it.copy(
                    phase = SessionPhase.Completed(
                        completedMinutes = (elapsed / 60).coerceAtLeast(1),
                        tag = it.selectedTag,
                        rewardEarnedSeconds = estimatedRewardSec,
                        availableRewardSeconds = previewAvail.coerceAtMost(settings.maxCumulativeRewardMinutes * 60)
                    ),
                    remainingSeconds = 0,
                    overtimeSeconds = 0,
                    triggeredByFlip = false,
                    isZenOverlayVisible = false,
                    isDisplayBlackedOut = false,
                    showLiftedConfirmDialog = false,
                    showEndEarlyDialog = false
                )
            } else {
                it.copy(
                    phase = SessionPhase.Idle,
                    remainingSeconds = it.selectedDurationMinutes * 60,
                    totalSessionSeconds = it.selectedDurationMinutes * 60,
                    overtimeSeconds = 0,
                    triggeredByFlip = false,
                    isZenOverlayVisible = false,
                    isDisplayBlackedOut = false,
                    showLiftedConfirmDialog = false,
                    showEndEarlyDialog = false
                )
            }
        }
        syncMonitorService()
    }

    private fun completeSession() {
        timerJob?.cancel()
        timerJob = null
        waitForFlipJob?.cancel()
        liftConfirmTimerJob?.cancel()
        liftConfirmTimerJob = null
        suppressLiftUntilElapsed = 0L
        FocusSessionAlarmReceiver.cancel(appContext)

        val state = _uiState.value
        val settings = state.settings
        val endedAt = System.currentTimeMillis()
        feedbackManager.exitFocusDnd()

        val estimatedRewardSec = CycleAndRewardEngine.computeSessionRewardSeconds(state.totalSessionSeconds, settings)

        viewModelScope.launch {
            // Guard against double-saving if FocusSessionAlarmReceiver already completed this session.
            val stillActive = activeSessionStore.getOnce().isActive
            if (stillActive) {
                activeSessionStore.clear()
                val credit = focusRepository.creditCompletedFocus(
                    completedFocusSeconds = state.totalSessionSeconds,
                    settings = settings,
                    nowMillis = endedAt
                )

                val entity = FocusSessionEntity(
                    tagName = state.selectedTag.name,
                    targetDurationSeconds = state.totalSessionSeconds,
                    actualDurationSeconds = state.totalSessionSeconds,
                    startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: (endedAt - state.totalSessionSeconds * 1000L),
                    endedAtMillis = endedAt,
                    statusName = FocusStatus.COMPLETED.name,
                    triggeredByFlip = state.triggeredByFlip,
                    cycleId = credit.cycle.id
                )
                focusRepository.insert(entity)
                _uiState.update { current ->
                    val updatedPhase = if (current.phase is SessionPhase.Completed) {
                        current.phase.copy(
                            rewardEarnedSeconds = credit.addedRewardSeconds,
                            availableRewardSeconds = credit.availableRewardSeconds
                        )
                    } else current.phase
                    current.copy(
                        currentCycle = credit.cycle,
                        rewardUsedTodaySeconds = credit.cycle.rewardUsedSeconds,
                        phase = updatedPhase
                    )
                }
                if (credit.addedRewardSeconds > 0) {
                    _events.tryEmit(
                        FocusEvent.ShowSnackbar(
                            messageRes = R.string.snackbar_reward_earned,
                            formatArg = formatMmSs(credit.addedRewardSeconds)
                        )
                    )
                } else if (credit.rawRewardSeconds > 0) {
                    _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_reward_capped))
                }
                refreshWidgets()
            } else {
                // Alarm receiver already committed the cycle; sync latest DB balance immediately.
                val latest = focusRepository.getLatestCycleOnce()
                val usedToday = focusRepository.getRewardUsedTodaySeconds(endedAt)
                if (latest != null) {
                    val avail = CycleAndRewardEngine.availableRewardSeconds(latest)
                    _uiState.update { current ->
                        val updatedPhase = if (current.phase is SessionPhase.Completed) {
                            current.phase.copy(availableRewardSeconds = avail)
                        } else current.phase
                        current.copy(
                            currentCycle = latest,
                            rewardUsedTodaySeconds = usedToday,
                            phase = updatedPhase
                        )
                    }
                }
            }
        }

        if (settings.hapticsEnabled) feedbackManager.vibrateComplete()
        if (settings.chimeEnabled) viewModelScope.launch { feedbackManager.playChime(isCompletion = true) }
        if (settings.notificationsEnabled) {
            feedbackManager.showCompletionNotification(
                durationMinutes = state.selectedDurationMinutes,
                tagLabel = appContext.getString(state.selectedTag.labelRes)
            )
        }

        _uiState.update {
            val previewAvail = CycleAndRewardEngine.availableRewardSeconds(it.currentCycle) + estimatedRewardSec
            it.copy(
                phase = SessionPhase.Completed(
                    completedMinutes = it.selectedDurationMinutes,
                    tag = it.selectedTag,
                    rewardEarnedSeconds = estimatedRewardSec,
                    availableRewardSeconds = previewAvail.coerceAtMost(settings.maxCumulativeRewardMinutes * 60)
                ),
                remainingSeconds = 0,
                overtimeSeconds = 0,
                isZenOverlayVisible = false,
                isDisplayBlackedOut = false,
                showLiftedConfirmDialog = false,
                showEndEarlyDialog = false
            )
        }
        syncMonitorService()
    }

    fun startRewardPass() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val settings = _uiState.value.settings
            val updated = focusRepository.startRewardPassAtomically(settings, now) ?: return@launch
            _uiState.update {
                it.copy(
                    currentCycle = updated,
                    rewardUsedTodaySeconds = updated.rewardUsedSeconds
                )
            }
            refreshWidgets()
            syncMonitorService()
        }
    }

    fun endRewardNow() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val result = focusRepository.endRewardPassEarlyAtomically(now) ?: return@launch
            val (updated, _) = result
            _uiState.update {
                it.copy(
                    currentCycle = updated,
                    rewardUsedTodaySeconds = updated.rewardUsedSeconds
                )
            }
            refreshWidgets()
            syncMonitorService()
        }
    }

    fun resetAfterComplete() {
        suppressLiftUntilElapsed = 0L
        _uiState.update {
            it.copy(
                phase = SessionPhase.Idle,
                remainingSeconds = it.selectedDurationMinutes * 60,
                totalSessionSeconds = it.selectedDurationMinutes * 60,
                overtimeSeconds = 0,
                triggeredByFlip = false,
                isZenOverlayVisible = false,
                isDisplayBlackedOut = false
            )
        }
    }

    fun enterZenOverlay() {
        if (_uiState.value.phase is SessionPhase.Running) {
            _uiState.update {
                it.copy(
                    isZenOverlayVisible = true,
                    isDisplayBlackedOut = it.settings.lockScreenOnFlipEnabled
                )
            }
            if (_uiState.value.settings.lockScreenOnFlipEnabled) {
                FocusDeviceAdminReceiver.lockScreenIfPermitted(appContext)
            }
        }
    }
    fun exitZenOverlay() {
        _uiState.update { it.copy(isZenOverlayVisible = false, isDisplayBlackedOut = false) }
    }

    fun openGuideSheet() { _uiState.update { it.copy(showGuideSheet = true, isInitialSetupFlow = false) } }
    fun dismissGuideSheet() {
        _uiState.update { it.copy(showGuideSheet = false, isInitialSetupFlow = false) }
        viewModelScope.launch {
            preferencesRepository.markGuideSeen()
            preferencesRepository.markDisclosureSeen()
        }
    }

    fun openDisclosureSheet() { _uiState.update { it.copy(showDisclosureSheet = true) } }
    fun dismissDisclosureSheet() {
        _uiState.update { it.copy(showDisclosureSheet = false) }
        viewModelScope.launch { preferencesRepository.markDisclosureSeen() }
    }

    fun openAdultFilterScreen() { _uiState.update { it.copy(showAdultFilterScreen = true) } }
    fun closeAdultFilterScreen() { _uiState.update { it.copy(showAdultFilterScreen = false) } }

    fun notifyDnsCopied() {
        _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_dns_copied))
    }

    fun openWebFilterDisclosure() { _uiState.update { it.copy(showWebFilterDisclosureDialog = true) } }
    fun dismissWebFilterDisclosure() { _uiState.update { it.copy(showWebFilterDisclosureDialog = false) } }

    fun addCustomBlockedSite(rawSites: String) {
        val parsed = AdultContentFilter.parseSitesList(rawSites)
        if (parsed.isEmpty()) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_site_invalid))
            return
        }
        viewModelScope.launch {
            preferencesRepository.addCustomBlockedSites(parsed)
            _events.emit(
                FocusEvent.ShowSnackbar(
                    if (parsed.size > 1) R.string.snackbar_sites_added else R.string.snackbar_site_added
                )
            )
        }
    }

    fun addCustomBlockedKeyword(rawKeywords: String) {
        val parsed = AdultContentFilter.parseKeywordsList(rawKeywords)
        if (parsed.isEmpty()) return
        viewModelScope.launch {
            preferencesRepository.addCustomBlockedKeywords(parsed)
            _events.emit(
                FocusEvent.ShowSnackbar(
                    if (parsed.size > 1) R.string.snackbar_keywords_added else R.string.snackbar_keyword_added
                )
            )
        }
    }

    fun notifyWebBlockedRedirect(reasonName: String?) {
        val msgRes = when (reasonName) {
            WebBlockReason.CUSTOM_SITE.name -> R.string.snackbar_web_blocked_site
            WebBlockReason.CUSTOM_KEYWORD.name -> R.string.snackbar_web_blocked_keyword
            else -> R.string.snackbar_web_blocked_adult
        }
        _events.tryEmit(FocusEvent.ShowSnackbar(msgRes))
    }

    fun openBlockedAppsSheet() {
        loadInstalledAppsAsync()
        _uiState.update { it.copy(showBlockedAppsSheet = true) }
    }
    fun dismissBlockedAppsSheet() { _uiState.update { it.copy(showBlockedAppsSheet = false) } }

    fun toggleBlockedApp(packageName: String, label: String, currentlyBlocked: Boolean) {
        if (currentlyBlocked && _uiState.value.isRuleGuardLocked && !_uiState.value.isInitialSetupFlow) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch {
            focusRepository.toggleBlockedApp(packageName, label, !currentlyBlocked)
        }
    }

    fun openDurationSheet() { if (!_uiState.value.isSessionActive) _uiState.update { it.copy(showDurationSheet = true) } }
    fun dismissDurationSheet() { _uiState.update { it.copy(showDurationSheet = false) } }

    // Rule setters with strict rule guard while reward bank is locked (skipped during initial setup).
    fun setMaxCumulativeReward(minutes: Int) {
        if (minutes > _uiState.value.settings.maxCumulativeRewardMinutes &&
            _uiState.value.isRuleGuardLocked && !_uiState.value.isInitialSetupFlow
        ) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setMaxCumulativeRewardMinutes(minutes) }
    }
    fun setRequiredFocus(minutes: Int) {
        if (minutes < _uiState.value.settings.requiredFocusMinutes &&
            _uiState.value.isRuleGuardLocked && !_uiState.value.isInitialSetupFlow
        ) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setRequiredFocusMinutes(minutes) }
    }
    fun setRewardRatioDenominator(denominator: Int) {
        // Smaller denominator gives MORE reward (e.g. 1/5 > 1/10), so block lowering while locked.
        if (denominator < _uiState.value.settings.rewardRatioDenominator &&
            _uiState.value.isRuleGuardLocked && !_uiState.value.isInitialSetupFlow
        ) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setRewardRatioDenominator(denominator) }
    }
    fun setMaxRewardPerPass(minutes: Int) {
        if (minutes > _uiState.value.settings.maxRewardPerPassMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setMaxRewardPerPassMinutes(minutes) }
    }
    fun setMaxRewardPerDay(minutes: Int) {
        if (minutes > _uiState.value.settings.maxRewardPerDayMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setMaxRewardPerDayMinutes(minutes) }
    }
    fun setStrictRuleGuard(enabled: Boolean) {
        if (!enabled && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active)); return
        }
        viewModelScope.launch { preferencesRepository.setStrictRuleGuard(enabled) }
    }

    fun setLockScreenOnFlip(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setLockScreenOnFlip(enabled)
    }

    fun removeLockAdminPermission() {
        FocusDeviceAdminReceiver.revokeAdmin(appContext)
        refreshPermissions()
    }

    fun setFlipToStart(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setFlipToStart(enabled)
        if (!enabled) {
            cancelHoldToStart()
            cancelWaitingForFlip(timedOut = false)
        }
    }
    fun setProximityCheck(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setProximityCheck(enabled) }
    fun setGracePeriodSeconds(seconds: Int) = viewModelScope.launch { preferencesRepository.setGracePeriodSeconds(seconds) }
    fun setHaptics(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setHaptics(enabled)
        if (enabled) feedbackManager.vibrateStart()
    }
    fun setChime(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setChime(enabled)
        if (enabled) feedbackManager.playChime(isCompletion = false)
    }
    fun setZenDim(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setZenDim(enabled) }
    fun setAutoDnd(enabled: Boolean) = viewModelScope.launch { preferencesRepository.setAutoDnd(enabled) }
    fun setNotifications(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setNotifications(enabled)
        if (enabled) _events.emit(FocusEvent.ShowSnackbar(R.string.snackbar_notifications_enabled))
    }
    fun notifyNotificationsDenied() = viewModelScope.launch {
        preferencesRepository.setNotifications(false)
        _events.emit(FocusEvent.ShowSnackbar(R.string.snackbar_notifications_denied))
    }
    fun setContinueAfterTarget(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setContinueAfterTarget(enabled)
        if (_uiState.value.phase is SessionPhase.Running) {
            if (enabled) {
                FocusSessionAlarmReceiver.cancel(appContext)
            } else if (sessionEndAtWallMillis > System.currentTimeMillis()) {
                FocusSessionAlarmReceiver.schedule(appContext, sessionEndAtWallMillis)
            }
        }
    }
    fun setDefaultDuration(minutes: Int) = viewModelScope.launch {
        preferencesRepository.setDefaultDurationMinutes(minutes)
        if (_uiState.value.phase is SessionPhase.Idle) selectDuration(minutes)
    }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch {
        preferencesRepository.setThemeMode(mode)
        refreshWidgets()
    }

    fun notifyWidgetPinResult(requested: Boolean) {
        _events.tryEmit(
            FocusEvent.ShowSnackbar(
                if (requested) R.string.snackbar_widget_pin_requested
                else R.string.snackbar_widget_pin_unsupported
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        waitForFlipJob?.cancel()
        liftConfirmTimerJob?.cancel()
        holdJob?.cancel()
        cycleClockJob?.cancel()
        sensorMonitor.stop()
    }

    companion object {
        const val FLIP_WAIT_MS = 5_000L
        const val LIFT_CONFIRM_WAIT_MS = 5_000L
    }

    class Factory(
        private val application: Application,
        private val focusRepository: FocusRepository,
        private val preferencesRepository: UserPreferencesRepository,
        private val activeSessionStore: ActiveSessionStore,
        private val sensorMonitor: FlipSensorMonitor,
        private val feedbackManager: FeedbackManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FocusViewModel(
                appContext = application,
                focusRepository = focusRepository,
                preferencesRepository = preferencesRepository,
                activeSessionStore = activeSessionStore,
                sensorMonitor = sensorMonitor,
                feedbackManager = feedbackManager
            ) as T
        }
    }
}
