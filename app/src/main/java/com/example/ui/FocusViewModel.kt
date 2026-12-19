package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.blocker.AppLockMonitorService
import com.example.blocker.PermissionHelper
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
    private val sensorMonitor: FlipSensorMonitor,
    private val feedbackManager: FeedbackManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FocusUiState(
            hasDndAccess = feedbackManager.hasDndAccess(),
            hasUsageStatsAccess = PermissionHelper.hasUsageStatsAccess(appContext),
            hasOverlayPermission = PermissionHelper.hasOverlayPermission(appContext)
        )
    )
    val uiState: StateFlow<FocusUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<FocusEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<FocusEvent> = _events.asSharedFlow()

    private var timerJob: Job? = null
    private var holdJob: Job? = null
    private var graceJob: Job? = null
    private var cycleClockJob: Job? = null

    private var sessionStartedAtMillis: Long = 0L
    private var sessionEndElapsedRealtime: Long = 0L
    private var lastDeletedSession: FocusSessionEntity? = null
    private var hasSyncedDefaultDuration = false
    private var hasCheckedInitialGuide = false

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
                        showGuideSheet = state.showGuideSheet || shouldShowGuide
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
            ) { sessions, cycles ->
                sessions to cycles
            }.collect { (sessions, cycles) ->
                val stats = FocusRepository.computeStats(sessions, cycles)
                val usedToday = focusRepository.getRewardUsedTodaySeconds()
                _uiState.update {
                    it.copy(
                        sessions = sessions,
                        stats = stats,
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

        startCycleClock()
        loadInstalledAppsAsync(seedIfEmpty = true)
    }

    private fun startCycleClock() {
        cycleClockJob?.cancel()
        cycleClockJob = viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val settings = _uiState.value.settings
                val prev = _uiState.value.currentCycle
                val current = focusRepository.ensureCurrentCycle(settings, now)

                val cycleRemaining = ((current.windowEndMillis - now) / 1000L).coerceAtLeast(0L)
                val rewardRemaining = if (current.state == CycleState.REWARD_ACTIVE && current.rewardEndsAtMillis > 0L) {
                    ((current.rewardEndsAtMillis - now) / 1000L).coerceAtLeast(0L)
                } else 0L

                _uiState.update {
                    it.copy(
                        currentCycle = current,
                        cycleRemainingSeconds = cycleRemaining,
                        rewardRemainingSeconds = rewardRemaining
                    )
                }

                if (prev?.stateName != current.stateName || prev?.id != current.id) {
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
        val shouldRun = hasBlocked && state.hasUsageStatsAccess
        AppLockMonitorService.sync(appContext, shouldRun)
    }

    private fun refreshWidgets() {
        viewModelScope.launch(Dispatchers.IO) {
            WidgetUpdater.refreshAll(appContext)
        }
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
                it.copy(
                    installedApps = apps.map { item -> item.copy(isBlocked = updatedBlocked.contains(item.packageName)) }
                )
            }
        }
    }

    fun startSensorListening() {
        sensorMonitor.start()
        refreshPermissions()
    }

    fun stopSensorListening() {
        sensorMonitor.stop()
    }

    fun refreshPermissions() {
        _uiState.update {
            it.copy(
                hasDndAccess = feedbackManager.hasDndAccess(),
                hasUsageStatsAccess = PermissionHelper.hasUsageStatsAccess(appContext),
                hasOverlayPermission = PermissionHelper.hasOverlayPermission(appContext)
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
            is SessionPhase.HoldingToStart -> {
                if (!settings.flipToStartEnabled || !effectivelyFaceDown) cancelHoldToStart()
            }
            is SessionPhase.Running -> {
                if (state.triggeredByFlip && !reading.isFaceDown) {
                    handlePickupDuringFocus()
                } else if (reading.isFaceDown && settings.zenDimEnabled && !state.isZenOverlayVisible) {
                    _uiState.update { it.copy(isZenOverlayVisible = true) }
                }
            }
            is SessionPhase.GraceWarning -> {
                if (reading.isFaceDown) {
                    cancelGraceWarning()
                    _uiState.update {
                        it.copy(phase = SessionPhase.Running, isZenOverlayVisible = settings.zenDimEnabled)
                    }
                    startTimerLoop()
                }
            }
            is SessionPhase.Completed, is SessionPhase.Paused -> Unit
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

    private fun handlePickupDuringFocus() {
        val graceSeconds = _uiState.value.settings.gracePeriodSeconds
        if (graceSeconds <= 0) {
            finishSessionEarly()
            return
        }
        timerJob?.cancel()
        timerJob = null
        if (_uiState.value.settings.hapticsEnabled) feedbackManager.vibrateWarning()
        _uiState.update {
            it.copy(
                isZenOverlayVisible = false,
                phase = SessionPhase.GraceWarning(secondsLeft = graceSeconds, fractionLeft = 1f)
            )
        }
        graceJob?.cancel()
        graceJob = viewModelScope.launch {
            val totalMs = graceSeconds * 1000L
            val start = SystemClock.elapsedRealtime()
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                val remainingMs = (totalMs - elapsed).coerceAtLeast(0L)
                val secLeft = ((remainingMs + 999L) / 1000L).toInt()
                val frac = remainingMs.toFloat() / totalMs.toFloat()
                _uiState.update {
                    if (it.phase is SessionPhase.GraceWarning) it.copy(phase = SessionPhase.GraceWarning(secLeft, frac)) else it
                }
                if (remainingMs <= 0L) {
                    finishSessionEarly()
                    break
                }
                delay(80L)
            }
        }
    }

    private fun cancelGraceWarning() {
        graceJob?.cancel()
        graceJob = null
    }

    fun selectTag(tag: FocusTag) {
        if (!_uiState.value.isSessionActive) _uiState.update { it.copy(selectedTag = tag) }
    }

    fun selectDuration(minutes: Int) {
        if (_uiState.value.isSessionActive) return
        val clamped = minutes.coerceIn(5, 120)
        _uiState.update {
            it.copy(
                selectedDurationMinutes = clamped,
                totalSessionSeconds = clamped * 60,
                remainingSeconds = clamped * 60,
                phase = SessionPhase.Idle
            )
        }
    }

    fun startSession(byFlip: Boolean = false) {
        holdJob?.cancel()
        cancelGraceWarning()
        val state = _uiState.value
        val totalSecs = state.selectedDurationMinutes * 60
        sessionStartedAtMillis = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                phase = SessionPhase.Running,
                triggeredByFlip = byFlip,
                totalSessionSeconds = totalSecs,
                remainingSeconds = totalSecs,
                isZenOverlayVisible = byFlip && it.settings.zenDimEnabled
            )
        }
        if (state.settings.autoDndEnabled && feedbackManager.hasDndAccess()) feedbackManager.enterFocusDnd()
        if (state.settings.hapticsEnabled) feedbackManager.vibrateStart()
        if (state.settings.chimeEnabled) viewModelScope.launch { feedbackManager.playChime(isCompletion = false) }
        startTimerLoop()
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        sessionEndElapsedRealtime = SystemClock.elapsedRealtime() + _uiState.value.remainingSeconds * 1000L
        timerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = (sessionEndElapsedRealtime - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                _uiState.update { it.copy(remainingSeconds = ((remainingMs + 999L) / 1000L).toInt()) }
                if (remainingMs <= 0L) {
                    completeSession()
                    break
                }
                delay(200L)
            }
        }
    }

    fun pauseSession() {
        if (_uiState.value.phase !is SessionPhase.Running) return
        timerJob?.cancel()
        timerJob = null
        cancelGraceWarning()
        _uiState.update { it.copy(phase = SessionPhase.Paused, isZenOverlayVisible = false) }
    }

    fun resumeSession() {
        if (_uiState.value.phase !is SessionPhase.Paused && _uiState.value.phase !is SessionPhase.GraceWarning) return
        cancelGraceWarning()
        _uiState.update { it.copy(phase = SessionPhase.Running) }
        startTimerLoop()
    }

    fun requestEndEarly() { _uiState.update { it.copy(showEndEarlyDialog = true) } }
    fun dismissEndEarlyDialog() { _uiState.update { it.copy(showEndEarlyDialog = false) } }

    fun finishSessionEarly() {
        timerJob?.cancel()
        timerJob = null
        holdJob?.cancel()
        cancelGraceWarning()

        val state = _uiState.value
        val elapsed = state.elapsedSeconds
        feedbackManager.exitFocusDnd()

        if (elapsed >= 30 && state.phase !is SessionPhase.Completed && state.phase !is SessionPhase.Idle) {
            val cycleId = state.currentCycle?.id ?: 0L
            val entity = FocusSessionEntity(
                tagName = state.selectedTag.name,
                targetDurationSeconds = state.totalSessionSeconds,
                actualDurationSeconds = elapsed,
                startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: (System.currentTimeMillis() - elapsed * 1000L),
                endedAtMillis = System.currentTimeMillis(),
                statusName = FocusStatus.INTERRUPTED.name,
                triggeredByFlip = state.triggeredByFlip,
                cycleId = cycleId
            )
            viewModelScope.launch {
                focusRepository.insert(entity)
                refreshWidgets()
            }
        }

        _uiState.update {
            it.copy(
                phase = SessionPhase.Idle,
                remainingSeconds = it.selectedDurationMinutes * 60,
                totalSessionSeconds = it.selectedDurationMinutes * 60,
                triggeredByFlip = false,
                isZenOverlayVisible = false,
                showEndEarlyDialog = false
            )
        }
    }

    private fun completeSession() {
        timerJob?.cancel()
        timerJob = null
        cancelGraceWarning()

        val state = _uiState.value
        val settings = state.settings
        val endedAt = System.currentTimeMillis()
        feedbackManager.exitFocusDnd()

        viewModelScope.launch {
            val cycle = focusRepository.ensureCurrentCycle(settings, endedAt)
            val usedToday = focusRepository.getRewardUsedTodaySeconds(endedAt)
            val updatedCycle: BlockCycleEntity = CycleAndRewardEngine.applyCompletedFocus(
                cycle = cycle,
                completedFocusSeconds = state.totalSessionSeconds,
                settings = settings,
                rewardUsedTodaySeconds = usedToday
            )
            focusRepository.updateCycle(updatedCycle)

            val entity = FocusSessionEntity(
                tagName = state.selectedTag.name,
                targetDurationSeconds = state.totalSessionSeconds,
                actualDurationSeconds = state.totalSessionSeconds,
                startedAtMillis = sessionStartedAtMillis.takeIf { it > 0 } ?: (endedAt - state.totalSessionSeconds * 1000L),
                endedAtMillis = endedAt,
                statusName = FocusStatus.COMPLETED.name,
                triggeredByFlip = state.triggeredByFlip,
                cycleId = cycle.id
            )
            focusRepository.insert(entity)
            refreshWidgets()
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
            it.copy(
                phase = SessionPhase.Completed(
                    completedMinutes = it.selectedDurationMinutes,
                    tag = it.selectedTag
                ),
                remainingSeconds = 0,
                isZenOverlayVisible = false,
                showEndEarlyDialog = false
            )
        }
    }

    fun startRewardPass() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val cycle = focusRepository.ensureCurrentCycle(_uiState.value.settings, now)
            val remainingRewardSec = (cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds).coerceAtLeast(0)
            if (cycle.state != CycleState.REWARD_READY || remainingRewardSec <= 0) return@launch

            val updated = cycle.copy(
                rewardEndsAtMillis = now + remainingRewardSec * 1000L,
                stateName = CycleState.REWARD_ACTIVE.name
            )
            focusRepository.updateCycle(updated)
            refreshWidgets()
            syncMonitorService()
        }
    }

    fun endRewardNow() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val cycle = _uiState.value.currentCycle ?: return@launch
            if (cycle.state != CycleState.REWARD_ACTIVE) return@launch

            val remainingSec = ((cycle.rewardEndsAtMillis - now) / 1000L).coerceAtLeast(0L).toInt()
            val consumedSec = (cycle.rewardEarnedSeconds - remainingSec).coerceAtLeast(cycle.rewardUsedSeconds)
            val updated = cycle.copy(
                rewardUsedSeconds = consumedSec,
                rewardEndsAtMillis = 0L,
                stateName = CycleState.LOCKED.name
            )
            focusRepository.updateCycle(updated)
            refreshWidgets()
            syncMonitorService()
        }
    }

    fun resetAfterComplete() {
        _uiState.update {
            it.copy(
                phase = SessionPhase.Idle,
                remainingSeconds = it.selectedDurationMinutes * 60,
                totalSessionSeconds = it.selectedDurationMinutes * 60,
                triggeredByFlip = false,
                isZenOverlayVisible = false
            )
        }
    }

    fun enterZenOverlay() {
        if (_uiState.value.phase is SessionPhase.Running) _uiState.update { it.copy(isZenOverlayVisible = true) }
    }
    fun exitZenOverlay() { _uiState.update { it.copy(isZenOverlayVisible = false) } }

    fun openGuideSheet() { _uiState.update { it.copy(showGuideSheet = true) } }
    fun dismissGuideSheet() {
        _uiState.update { it.copy(showGuideSheet = false) }
        viewModelScope.launch { preferencesRepository.markGuideSeen() }
    }

    fun openDisclosureSheet() { _uiState.update { it.copy(showDisclosureSheet = true) } }
    fun dismissDisclosureSheet() {
        _uiState.update { it.copy(showDisclosureSheet = false) }
        viewModelScope.launch { preferencesRepository.markDisclosureSeen() }
    }

    fun openBlockedAppsSheet() {
        loadInstalledAppsAsync()
        _uiState.update { it.copy(showBlockedAppsSheet = true) }
    }
    fun dismissBlockedAppsSheet() { _uiState.update { it.copy(showBlockedAppsSheet = false) } }

    fun toggleBlockedApp(packageName: String, label: String, currentlyBlocked: Boolean) {
        if (currentlyBlocked && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch {
            focusRepository.toggleBlockedApp(packageName, label, !currentlyBlocked)
        }
    }

    fun openDurationSheet() { if (!_uiState.value.isSessionActive) _uiState.update { it.copy(showDurationSheet = true) } }
    fun dismissDurationSheet() { _uiState.update { it.copy(showDurationSheet = false) } }

    fun deleteSession(session: FocusSessionEntity) {
        lastDeletedSession = session
        viewModelScope.launch {
            focusRepository.deleteById(session.id)
            refreshWidgets()
            _events.emit(FocusEvent.ShowSnackbar(R.string.snackbar_session_deleted, canUndoDelete = true))
        }
    }

    fun undoDeleteSession() {
        val toRestore = lastDeletedSession ?: return
        lastDeletedSession = null
        viewModelScope.launch {
            focusRepository.insert(toRestore.copy(id = 0))
            refreshWidgets()
        }
    }

    fun requestClearHistory() { _uiState.update { it.copy(showClearHistoryDialog = true) } }
    fun dismissClearHistoryDialog() { _uiState.update { it.copy(showClearHistoryDialog = false) } }
    fun confirmClearHistory() {
        _uiState.update { it.copy(showClearHistoryDialog = false) }
        viewModelScope.launch {
            focusRepository.clearAll()
            focusRepository.ensureCurrentCycle(_uiState.value.settings)
            refreshWidgets()
            _events.emit(FocusEvent.ShowSnackbar(R.string.snackbar_history_cleared))
        }
    }

    // Settings updates with strict rule guard protecting loosening edits while LOCKED.
    fun setCycleDuration(minutes: Int) {
        if (minutes < _uiState.value.settings.cycleDurationMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setCycleDurationMinutes(minutes) }
    }

    fun setRequiredFocus(minutes: Int) {
        if (minutes < _uiState.value.settings.requiredFocusMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setRequiredFocusMinutes(minutes) }
    }

    fun setRewardPerBlock(minutes: Int) {
        if (minutes > _uiState.value.settings.rewardMinutesPerFocusBlock && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setRewardMinutesPerBlock(minutes) }
    }

    fun setMaxRewardPerPass(minutes: Int) {
        if (minutes > _uiState.value.settings.maxRewardPerPassMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setMaxRewardPerPassMinutes(minutes) }
    }

    fun setMaxRewardPerDay(minutes: Int) {
        if (minutes > _uiState.value.settings.maxRewardPerDayMinutes && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setMaxRewardPerDayMinutes(minutes) }
    }

    fun setStrictRuleGuard(enabled: Boolean) {
        if (!enabled && _uiState.value.isRuleGuardLocked) {
            _events.tryEmit(FocusEvent.ShowSnackbar(R.string.snackbar_rule_guard_active))
            return
        }
        viewModelScope.launch { preferencesRepository.setStrictRuleGuard(enabled) }
    }

    fun setFlipToStart(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setFlipToStart(enabled)
        if (!enabled) cancelHoldToStart()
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
        holdJob?.cancel()
        graceJob?.cancel()
        cycleClockJob?.cancel()
        feedbackManager.exitFocusDnd()
        sensorMonitor.stop()
    }

    class Factory(
        private val application: Application,
        private val focusRepository: FocusRepository,
        private val preferencesRepository: UserPreferencesRepository,
        private val sensorMonitor: FlipSensorMonitor,
        private val feedbackManager: FeedbackManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FocusViewModel(
                appContext = application,
                focusRepository = focusRepository,
                preferencesRepository = preferencesRepository,
                sensorMonitor = sensorMonitor,
                feedbackManager = feedbackManager
            ) as T
        }
    }
}
