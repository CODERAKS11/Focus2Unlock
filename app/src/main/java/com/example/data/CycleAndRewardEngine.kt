package com.example.data

import java.util.Calendar
import kotlin.math.floor

/**
 * Pure, deterministic state engine for recurring 2-hour focus-to-unlock cycles,
 * ratio-based capped reward calculations, and home-screen widget snapshots.
 */
object CycleAndRewardEngine {

    fun dayStartMillis(nowMillis: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun nextMidnightMillis(nowMillis: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = dayStartMillis(nowMillis)
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
    }

    fun createNewCycle(settings: UserSettings, nowMillis: Long): BlockCycleEntity {
        val windowMs = settings.cycleDurationMinutes.coerceIn(30, 240) * 60_000L
        val requiredSec = settings.requiredFocusMinutes.coerceIn(5, 120) * 60
        return BlockCycleEntity(
            windowStartMillis = nowMillis,
            windowEndMillis = nowMillis + windowMs,
            requiredFocusSeconds = requiredSec,
            focusedSeconds = 0,
            rewardEarnedSeconds = 0,
            rewardUsedSeconds = 0,
            rewardEndsAtMillis = 0L,
            stateName = CycleState.LOCKED.name
        )
    }

    /**
     * Calculates reward seconds earned for a given cycle focus total using ratio math,
     * capped by both the per-reward pass limit and remaining daily allowance.
     */
    fun computeRewardSeconds(
        cycleFocusedSeconds: Int,
        settings: UserSettings,
        rewardUsedTodaySeconds: Int
    ): Int {
        val blockSeconds = (settings.requiredFocusMinutes.coerceAtLeast(5)) * 60
        val rewardPerBlockSeconds = (settings.rewardMinutesPerFocusBlock.coerceAtLeast(1)) * 60
        val maxPerPassSeconds = (settings.maxRewardPerPassMinutes.coerceAtLeast(1)) * 60
        val maxPerDaySeconds = (settings.maxRewardPerDayMinutes.coerceAtLeast(1)) * 60

        val remainingDaily = (maxPerDaySeconds - rewardUsedTodaySeconds).coerceAtLeast(0)
        val blocksEarned = floor(cycleFocusedSeconds.toDouble() / blockSeconds.toDouble()).toInt()
        if (blocksEarned <= 0) return 0

        val rawReward = blocksEarned * rewardPerBlockSeconds
        return rawReward.coerceAtMost(maxPerPassSeconds).coerceAtMost(remainingDaily)
    }

    /**
     * Credits a completed focus session to the current cycle and unlocks reward if requirement met.
     */
    fun applyCompletedFocus(
        cycle: BlockCycleEntity,
        completedFocusSeconds: Int,
        settings: UserSettings,
        rewardUsedTodaySeconds: Int
    ): BlockCycleEntity {
        val newFocused = cycle.focusedSeconds + completedFocusSeconds
        val newReward = computeRewardSeconds(
            cycleFocusedSeconds = newFocused,
            settings = settings,
            rewardUsedTodaySeconds = rewardUsedTodaySeconds
        )
        val qualifiesForUnlock = newFocused >= cycle.requiredFocusSeconds

        val nextState = when {
            cycle.state == CycleState.REWARD_ACTIVE -> CycleState.REWARD_ACTIVE
            qualifiesForUnlock && newReward > cycle.rewardUsedSeconds -> CycleState.REWARD_READY
            else -> cycle.state
        }

        return cycle.copy(
            focusedSeconds = newFocused,
            rewardEarnedSeconds = maxOf(cycle.rewardEarnedSeconds, newReward),
            stateName = nextState.name
        )
    }

    /**
     * Reconciles expired reward windows and expired recurring cycle windows.
     * Returns either the updated cycle (or null if a fresh cycle should be inserted).
     */
    fun reconcileCycle(
        current: BlockCycleEntity?,
        nowMillis: Long
    ): CycleReconcileResult {
        if (current == null) return CycleReconcileResult.NeedsNewCycle

        // If reward was actively running and time ran out, immediately lock again.
        if (current.state == CycleState.REWARD_ACTIVE && current.rewardEndsAtMillis > 0L && nowMillis >= current.rewardEndsAtMillis) {
            val usedAll = current.rewardEarnedSeconds.coerceAtLeast(current.rewardUsedSeconds)
            val lockedOrExpired = if (nowMillis >= current.windowEndMillis) {
                return CycleReconcileResult.NeedsNewCycle
            } else {
                current.copy(
                    rewardUsedSeconds = usedAll,
                    rewardEndsAtMillis = 0L,
                    stateName = CycleState.LOCKED.name
                )
            }
            return CycleReconcileResult.Updated(lockedOrExpired)
        }

        // If the recurring 2-hour cycle window rolled over and no reward is active, start fresh locked cycle.
        if (nowMillis >= current.windowEndMillis && current.state != CycleState.REWARD_ACTIVE) {
            return CycleReconcileResult.NeedsNewCycle
        }

        return CycleReconcileResult.Unchanged(current)
    }

    fun computeWidgetSnapshot(
        sessions: List<FocusSessionEntity>,
        latestCycle: BlockCycleEntity?,
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): WidgetSnapshot {
        val stats = FocusRepository.computeStats(sessions, nowMillis)
        val remainingRewardSec = if (latestCycle != null) {
            (latestCycle.rewardEarnedSeconds - latestCycle.rewardUsedSeconds).coerceAtLeast(0)
        } else 0

        return WidgetSnapshot(
            streakDays = stats.currentStreakDays,
            isStreakProtectedToday = stats.isStreakProtectedToday,
            focusedTodayMinutes = stats.focusedTodayMinutes,
            sessionsTodayCount = stats.sessionsTodayCount,
            targetFocusMinutes = settings.requiredFocusMinutes,
            cycleState = latestCycle?.state ?: CycleState.LOCKED,
            rewardEarnedMinutes = remainingRewardSec / 60,
            themeMode = settings.themeMode
        )
    }
}

sealed interface CycleReconcileResult {
    data class Unchanged(val cycle: BlockCycleEntity) : CycleReconcileResult
    data class Updated(val cycle: BlockCycleEntity) : CycleReconcileResult
    data object NeedsNewCycle : CycleReconcileResult
}
