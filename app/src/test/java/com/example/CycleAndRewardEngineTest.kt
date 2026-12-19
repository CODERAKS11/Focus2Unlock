package com.example

import com.example.data.CycleAndRewardEngine
import com.example.data.CycleReconcileResult
import com.example.data.CycleState
import com.example.data.FocusSessionEntity
import com.example.data.FocusStatus
import com.example.data.FocusTag
import com.example.data.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleAndRewardEngineTest {

    private val defaultSettings = UserSettings(
        cycleDurationMinutes = 120,
        requiredFocusMinutes = 25,
        rewardMinutesPerFocusBlock = 5,
        maxRewardPerPassMinutes = 15,
        maxRewardPerDayMinutes = 45
    )

    @Test
    fun computeRewardSeconds_respectsRatioAndPerPassCap() {
        // 1 block (25m) -> 5m reward
        assertEquals(
            5 * 60,
            CycleAndRewardEngine.computeRewardSeconds(25 * 60, defaultSettings, 0)
        )
        // Below required block -> 0m reward
        assertEquals(
            0,
            CycleAndRewardEngine.computeRewardSeconds(24 * 60, defaultSettings, 0)
        )
        // 4 blocks (100m) -> raw 20m, capped at 15m per pass
        assertEquals(
            15 * 60,
            CycleAndRewardEngine.computeRewardSeconds(100 * 60, defaultSettings, 0)
        )
    }

    @Test
    fun computeRewardSeconds_respectsDailyCap() {
        // 40m already used out of 45m -> 5m remaining
        assertEquals(
            5 * 60,
            CycleAndRewardEngine.computeRewardSeconds(75 * 60, defaultSettings, 40 * 60)
        )
        // Daily cap exhausted -> 0m
        assertEquals(
            0,
            CycleAndRewardEngine.computeRewardSeconds(50 * 60, defaultSettings, 45 * 60)
        )
    }

    @Test
    fun applyCompletedFocus_unlocksRewardReadyWhenTargetMet() {
        val start = 1_700_000_000_000L
        val cycle = CycleAndRewardEngine.createNewCycle(defaultSettings, start)
        val updated = CycleAndRewardEngine.applyCompletedFocus(cycle, 25 * 60, defaultSettings, 0)

        assertEquals(CycleState.REWARD_READY, updated.state)
        assertEquals(5 * 60, updated.rewardEarnedSeconds)
        assertEquals(25 * 60, updated.focusedSeconds)
    }

    @Test
    fun reconcileCycle_relocksWhenRewardExpiresAndRollsOverAfter2Hours() {
        val start = 1_700_000_000_000L
        val activeRewardCycle = CycleAndRewardEngine.createNewCycle(defaultSettings, start).copy(
            focusedSeconds = 25 * 60,
            rewardEarnedSeconds = 5 * 60,
            rewardEndsAtMillis = start + 10 * 60_000L,
            stateName = CycleState.REWARD_ACTIVE.name
        )

        // Reward expired inside same 2-hour window -> immediately locks again
        val afterReward = CycleAndRewardEngine.reconcileCycle(activeRewardCycle, start + 11 * 60_000L)
        assertTrue(afterReward is CycleReconcileResult.Updated)
        val relocked = (afterReward as CycleReconcileResult.Updated).cycle
        assertEquals(CycleState.LOCKED, relocked.state)
        assertEquals(5 * 60, relocked.rewardUsedSeconds)

        // Window expired (> 2 hours) -> needs fresh locked cycle
        val afterWindow = CycleAndRewardEngine.reconcileCycle(relocked, start + 121 * 60_000L)
        assertTrue(afterWindow is CycleReconcileResult.NeedsNewCycle)
    }

    @Test
    fun computeWidgetSnapshot_tracksTodayTotalAndStreakProtection() {
        val now = 1_766_174_400_000L
        val todayStart = CycleAndRewardEngine.dayStartMillis(now)
        val sessionToday = FocusSessionEntity(
            id = 1,
            tagName = FocusTag.STUDY.name,
            targetDurationSeconds = 25 * 60,
            actualDurationSeconds = 25 * 60,
            startedAtMillis = todayStart + 3_600_000L,
            endedAtMillis = todayStart + 5_100_000L,
            statusName = FocusStatus.COMPLETED.name,
            triggeredByFlip = true
        )
        val cycle = CycleAndRewardEngine.createNewCycle(defaultSettings, todayStart).copy(
            focusedSeconds = 25 * 60,
            rewardEarnedSeconds = 5 * 60,
            stateName = CycleState.REWARD_READY.name
        )

        val protectedSnap = CycleAndRewardEngine.computeWidgetSnapshot(
            sessions = listOf(sessionToday),
            latestCycle = cycle,
            settings = defaultSettings,
            nowMillis = todayStart + 6_000_000L
        )
        assertEquals(1, protectedSnap.streakDays)
        assertTrue(protectedSnap.isStreakProtectedToday)
        assertEquals(25, protectedSnap.focusedTodayMinutes)
        assertEquals(1, protectedSnap.sessionsTodayCount)
        assertEquals(CycleState.REWARD_READY, protectedSnap.cycleState)
        assertEquals(5, protectedSnap.rewardEarnedMinutes)

        // Next day before studying: streak stays alive (1d) but NOT protected today, focused today resets to 0m.
        val nextDaySnap = CycleAndRewardEngine.computeWidgetSnapshot(
            sessions = listOf(sessionToday),
            latestCycle = null,
            settings = defaultSettings,
            nowMillis = todayStart + 25 * 3_600_000L
        )
        assertEquals(1, nextDaySnap.streakDays)
        assertFalse(nextDaySnap.isStreakProtectedToday)
        assertEquals(0, nextDaySnap.focusedTodayMinutes)
        assertEquals(0, nextDaySnap.sessionsTodayCount)
        assertEquals(CycleState.LOCKED, nextDaySnap.cycleState)
    }
}
