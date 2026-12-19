package com.example.data

import java.util.Calendar
import kotlin.math.floor

/**
 * Pure, deterministic state engine for cumulative ratio-based focus rewards
 * (1/5 to 1/10 of focus time) capped by max cumulative bank, per-pass limit, and daily cap.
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
        val requiredSec = settings.requiredFocusMinutes.coerceIn(5, 120) * 60
        return BlockCycleEntity(
            windowStartMillis = nowMillis,
            windowEndMillis = 0L, // 0 when idle; holds active reward pass startMillis during REWARD_ACTIVE
            requiredFocusSeconds = requiredSec,
            focusedSeconds = 0,
            rewardEarnedSeconds = 0,
            rewardUsedSeconds = 0,
            rewardEndsAtMillis = 0L,
            stateName = CycleState.LOCKED.name
        )
    }

    fun availableRewardSeconds(cycle: BlockCycleEntity?): Int {
        if (cycle == null) return 0
        return (cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds).coerceAtLeast(0)
    }

    /**
     * Calculates reward seconds earned for a single completed focus session using the
     * selected ratio (1/5 .. 1/10).
     */
    fun computeSessionRewardSeconds(
        completedFocusSeconds: Int,
        settings: UserSettings
    ): Int {
        if (completedFocusSeconds <= 0) return 0
        val denominator = settings.rewardRatioDenominator.coerceIn(5, 10)
        return floor(completedFocusSeconds.toDouble() / denominator.toDouble()).toInt()
    }

    /**
     * Computes how many seconds a single reward pass may run right now,
     * bounded by banked reward, max per pass, and remaining daily cap.
     */
    fun computePassDurationSeconds(
        cycle: BlockCycleEntity,
        settings: UserSettings,
        rewardUsedTodaySeconds: Int
    ): Int {
        val available = availableRewardSeconds(cycle)
        val maxPerPassSec = settings.maxRewardPerPassMinutes.coerceIn(1, 120) * 60
        val remainingDailySec = (settings.maxRewardPerDayMinutes.coerceIn(1, 240) * 60 - rewardUsedTodaySeconds)
            .coerceAtLeast(0)
        return minOf(available, maxPerPassSec, remainingDailySec)
    }

    /**
     * Credits a completed focus session into the cumulative reward bank,
     * capped at maxCumulativeRewardMinutes.
     */
    fun applyCompletedFocus(
        cycle: BlockCycleEntity,
        completedFocusSeconds: Int,
        settings: UserSettings,
        rewardUsedTodaySeconds: Int = 0
    ): BlockCycleEntity {
        val newFocused = cycle.focusedSeconds + completedFocusSeconds.coerceAtLeast(0)
        val addedReward = computeSessionRewardSeconds(completedFocusSeconds, settings)
        val currentAvailable = availableRewardSeconds(cycle)
        val maxCumulativeSec = settings.maxCumulativeRewardMinutes.coerceIn(5, 180) * 60
        val newAvailable = (currentAvailable + addedReward).coerceAtMost(maxCumulativeSec)
        val newEarnedTotal = cycle.rewardUsedSeconds + newAvailable
        val remainingDaily = (settings.maxRewardPerDayMinutes.coerceIn(1, 240) * 60 - rewardUsedTodaySeconds)
            .coerceAtLeast(0)

        val nextState = when {
            cycle.state == CycleState.REWARD_ACTIVE -> CycleState.REWARD_ACTIVE
            newAvailable > 0 && remainingDaily > 0 -> CycleState.REWARD_READY
            else -> CycleState.LOCKED
        }

        return cycle.copy(
            focusedSeconds = newFocused,
            requiredFocusSeconds = settings.requiredFocusMinutes.coerceIn(5, 120) * 60,
            rewardEarnedSeconds = newEarnedTotal,
            stateName = nextState.name
        )
    }

    /**
     * Starts a capped reward pass from the cumulative bank.
     * Stores passStartMillis in windowEndMillis so background reconciliation knows
     * the exact pass duration even after process restart (no schema change required).
     */
    fun startRewardPass(
        cycle: BlockCycleEntity,
        settings: UserSettings,
        rewardUsedTodaySeconds: Int,
        nowMillis: Long
    ): BlockCycleEntity? {
        val passSec = computePassDurationSeconds(cycle, settings, rewardUsedTodaySeconds)
        if (passSec <= 0) return null
        return cycle.copy(
            windowEndMillis = nowMillis,
            rewardEndsAtMillis = nowMillis + passSec * 1000L,
            stateName = CycleState.REWARD_ACTIVE.name
        )
    }

    /**
     * Ends an active reward pass early, deducting only the elapsed seconds from the bank.
     */
    fun endRewardPassEarly(
        cycle: BlockCycleEntity,
        nowMillis: Long
    ): Pair<BlockCycleEntity, Int> {
        val available = availableRewardSeconds(cycle)
        val remainingSec = ((cycle.rewardEndsAtMillis - nowMillis) / 1000L).coerceAtLeast(0L).toInt()
        val allocatedSec = if (cycle.windowEndMillis in 1L..<cycle.rewardEndsAtMillis) {
            ((cycle.rewardEndsAtMillis - cycle.windowEndMillis) / 1000L).toInt().coerceIn(0, available)
        } else available
        val consumedSec = (allocatedSec - remainingSec).coerceIn(0, allocatedSec)
        val newUsed = cycle.rewardUsedSeconds + consumedSec
        val leftInBank = (cycle.rewardEarnedSeconds - newUsed).coerceAtLeast(0)
        val updated = cycle.copy(
            windowEndMillis = 0L,
            rewardUsedSeconds = newUsed,
            rewardEndsAtMillis = 0L,
            stateName = if (leftInBank > 0) CycleState.REWARD_READY.name else CycleState.LOCKED.name
        )
        return updated to consumedSec
    }

    /**
     * Reconciles expired active reward passes WITHOUT resetting the cumulative reward bank.
     */
    fun reconcileCycle(
        current: BlockCycleEntity?,
        nowMillis: Long
    ): CycleReconcileResult {
        if (current == null) return CycleReconcileResult.NeedsNewCycle

        if (current.state == CycleState.REWARD_ACTIVE && current.rewardEndsAtMillis > 0L && nowMillis >= current.rewardEndsAtMillis) {
            val available = availableRewardSeconds(current)
            val consumedSec = if (current.windowEndMillis in 1L..<current.rewardEndsAtMillis) {
                ((current.rewardEndsAtMillis - current.windowEndMillis) / 1000L).toInt().coerceIn(0, available)
            } else available
            val newUsed = current.rewardUsedSeconds + consumedSec
            val leftInBank = (current.rewardEarnedSeconds - newUsed).coerceAtLeast(0)
            return CycleReconcileResult.Updated(
                current.copy(
                    windowEndMillis = 0L,
                    rewardUsedSeconds = newUsed,
                    rewardEndsAtMillis = 0L,
                    stateName = if (leftInBank > 0) CycleState.REWARD_READY.name else CycleState.LOCKED.name
                ),
                rewardConsumedSeconds = consumedSec
            )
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
        val remainingRewardSec = availableRewardSeconds(latestCycle)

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
    data class Updated(val cycle: BlockCycleEntity, val rewardConsumedSeconds: Int = 0) : CycleReconcileResult
    data object NeedsNewCycle : CycleReconcileResult
}
