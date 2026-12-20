package com.example.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.data.BlockCycleEntity
import com.example.data.BlockedAppEntity
import com.example.data.CycleAndRewardEngine
import com.example.data.CycleState
import com.example.data.FocusSessionEntity
import com.example.data.FocusTag
import com.example.data.InstalledAppItem
import com.example.data.JournalStats
import com.example.data.SensorReading
import com.example.data.UserSettings

enum class AppDestination(
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    FOCUS(
        labelRes = R.string.nav_focus,
        selectedIcon = Icons.Rounded.RadioButtonChecked,
        unselectedIcon = Icons.Outlined.RadioButtonChecked,
        testTag = "nav_tab_focus"
    ),
    JOURNAL(
        labelRes = R.string.nav_journal,
        selectedIcon = Icons.Rounded.BarChart,
        unselectedIcon = Icons.Outlined.BarChart,
        testTag = "nav_tab_journal"
    ),
    SETTINGS(
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings"
    )
}

sealed interface SessionPhase {
    data object Idle : SessionPhase
    data class WaitingForFlip(val secondsLeft: Int, val fractionLeft: Float) : SessionPhase
    data class HoldingToStart(val progress: Float) : SessionPhase
    data object Running : SessionPhase
    data class GraceWarning(val secondsLeft: Int, val fractionLeft: Float) : SessionPhase
    data object Paused : SessionPhase
    data class Completed(
        val completedMinutes: Int,
        val tag: FocusTag,
        val rewardEarnedSeconds: Int = 0,
        val availableRewardSeconds: Int = 0
    ) : SessionPhase
}

data class FocusUiState(
    val selectedTag: FocusTag = FocusTag.STUDY,
    val selectedDurationMinutes: Int = 25,
    val remainingSeconds: Int = 25 * 60,
    val totalSessionSeconds: Int = 25 * 60,
    val overtimeSeconds: Int = 0,
    val phase: SessionPhase = SessionPhase.Idle,
    val triggeredByFlip: Boolean = false,
    val isZenOverlayVisible: Boolean = false,
    val isDisplayBlackedOut: Boolean = false,
    val sensorReading: SensorReading = SensorReading(),
    val settings: UserSettings = UserSettings(),
    val sessions: List<FocusSessionEntity> = emptyList(),
    val stats: JournalStats = JournalStats(),
    val currentCycle: BlockCycleEntity? = null,
    val blockedApps: List<BlockedAppEntity> = emptyList(),
    val installedApps: List<InstalledAppItem> = emptyList(),
    val cycleRemainingSeconds: Long = 0L,
    val rewardRemainingSeconds: Long = 0L,
    val rewardUsedTodaySeconds: Int = 0,
    val hasUsageStatsAccess: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasDndAccess: Boolean = false,
    val hasLockAdminPermission: Boolean = false,
    val hasWebFilterAccess: Boolean = false,
    val webBlockedTodayCount: Int = 0,
    val showGuideSheet: Boolean = false,
    val isInitialSetupFlow: Boolean = false,
    val showDisclosureSheet: Boolean = false,
    val showAdultFilterScreen: Boolean = false,
    val showWebFilterDisclosureDialog: Boolean = false,
    val showBlockedAppsSheet: Boolean = false,
    val showDurationSheet: Boolean = false,
    val showLiftedConfirmDialog: Boolean = false,
    val liftedCountdownSeconds: Int = 5,
    val liftedCountdownFraction: Float = 1f,
    val showEndEarlyDialog: Boolean = false
) {
    val isSessionActive: Boolean
        get() = phase is SessionPhase.Running ||
            phase is SessionPhase.GraceWarning ||
            phase is SessionPhase.Paused

    val isInOvertime: Boolean
        get() = isSessionActive && remainingSeconds <= 0 &&
            (overtimeSeconds > 0 || settings.continueAfterTargetEnabled)

    val elapsedSeconds: Int
        get() = (totalSessionSeconds - remainingSeconds).coerceAtLeast(0) + overtimeSeconds

    val dialProgress: Float
        get() = when (val p = phase) {
            is SessionPhase.WaitingForFlip -> p.fractionLeft.coerceIn(0f, 1f)
            is SessionPhase.HoldingToStart -> p.progress.coerceIn(0f, 1f)
            is SessionPhase.Completed -> 1f
            is SessionPhase.Idle -> 1f
            else -> if (isInOvertime) 1f else if (totalSessionSeconds > 0) {
                (remainingSeconds.toFloat() / totalSessionSeconds.toFloat()).coerceIn(0f, 1f)
            } else 0f
        }

    val previewSessionRewardSeconds: Int
        get() {
            val focusSec = if (isSessionActive) maxOf(totalSessionSeconds, elapsedSeconds) else totalSessionSeconds
            return CycleAndRewardEngine.computeSessionRewardSeconds(focusSec, settings)
        }

    val isRuleGuardLocked: Boolean
        get() = settings.strictRuleGuardEnabled &&
            (currentCycle?.state ?: CycleState.LOCKED) == CycleState.LOCKED
}

sealed interface FocusEvent {
    data class ShowSnackbar(
        val messageRes: Int,
        val formatArg: String? = null,
        val canUndoDelete: Boolean = false
    ) : FocusEvent
}
