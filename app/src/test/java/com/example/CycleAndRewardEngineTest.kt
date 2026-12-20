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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleAndRewardEngineTest {

    private val defaultSettings = UserSettings(
        requiredFocusMinutes = 25,
        rewardRatioDenominator = 5, // 1/5
        maxCumulativeRewardMinutes = 30,
        maxRewardPerPassMinutes = 15,
        maxRewardPerDayMinutes = 45
    )

    @Test
    fun computeSessionRewardSeconds_respectsRatioFromOneFifthToOneTenth() {
        // 1/5 of 25m = 5m
        assertEquals(
            5 * 60,
            CycleAndRewardEngine.computeSessionRewardSeconds(25 * 60, defaultSettings.copy(rewardRatioDenominator = 5))
        )
        // 1/6 of 30m = 5m
        assertEquals(
            5 * 60,
            CycleAndRewardEngine.computeSessionRewardSeconds(30 * 60, defaultSettings.copy(rewardRatioDenominator = 6))
        )
        // 1/10 of 50m = 5m
        assertEquals(
            5 * 60,
            CycleAndRewardEngine.computeSessionRewardSeconds(50 * 60, defaultSettings.copy(rewardRatioDenominator = 10))
        )
    }

    @Test
    fun applyCompletedFocus_accumulatesAndCapsAtMaxCumulativeReward() {
        val start = 1_700_000_000_000L
        var bank = CycleAndRewardEngine.createNewCycle(defaultSettings, start)

        // First 50m session at 1/5 -> +10m banked
        bank = CycleAndRewardEngine.applyCompletedFocus(bank, 50 * 60, defaultSettings, 0)
        assertEquals(CycleState.REWARD_READY, bank.state)
        assertEquals(10 * 60, CycleAndRewardEngine.availableRewardSeconds(bank))

        // Second 150m session at 1/5 -> +30m raw, capped at 30m cumulative max bank!
        bank = CycleAndRewardEngine.applyCompletedFocus(bank, 150 * 60, defaultSettings, 0)
        assertEquals(30 * 60, CycleAndRewardEngine.availableRewardSeconds(bank))
        assertEquals(CycleState.REWARD_READY, bank.state)
    }

    @Test
    fun rewardPass_respectsPerPassCapAndPreservesRemainingBank() {
        val start = 1_700_000_000_000L
        val bank = CycleAndRewardEngine.createNewCycle(defaultSettings, start).copy(
            rewardEarnedSeconds = 20 * 60,
            stateName = CycleState.REWARD_READY.name
        )

        // Starting a pass with 20m banked caps the pass at 15m per pass.
        val active = CycleAndRewardEngine.startRewardPass(bank, defaultSettings, 0, start)
        assertNotNull(active)
        assertEquals(CycleState.REWARD_ACTIVE, active!!.state)
        assertEquals(start + 15 * 60_000L, active.rewardEndsAtMillis)

        // When the 15m pass ends, 5m remains in the bank (REWARD_READY)!
        val reconciled = CycleAndRewardEngine.reconcileCycle(active, start + 16 * 60_000L)
        assertTrue(reconciled is CycleReconcileResult.Updated)
        val updated = (reconciled as CycleReconcileResult.Updated)
        assertEquals(15 * 60, updated.rewardConsumedSeconds)
        assertEquals(5 * 60, CycleAndRewardEngine.availableRewardSeconds(updated.cycle))
        assertEquals(CycleState.REWARD_READY, updated.cycle.state)
    }

    @Test
    fun endRewardPassEarly_deductsOnlyElapsedSeconds() {
        val start = 1_700_000_000_000L
        val bank = CycleAndRewardEngine.createNewCycle(defaultSettings, start).copy(
            rewardEarnedSeconds = 20 * 60,
            stateName = CycleState.REWARD_READY.name
        )
        val active = CycleAndRewardEngine.startRewardPass(bank, defaultSettings, 0, start)!!
        val (afterEarlyLock, consumed) = CycleAndRewardEngine.endRewardPassEarly(active, start + 3 * 60_000L)

        assertEquals(3 * 60, consumed)
        assertEquals(17 * 60, CycleAndRewardEngine.availableRewardSeconds(afterEarlyLock))
        assertEquals(CycleState.REWARD_READY, afterEarlyLock.state)
    }

    @Test
    fun consumeRewardSeconds_deductsBalanceAndLocksAtZero() {
        val start = 1_700_000_000_000L
        val bank = CycleAndRewardEngine.createNewCycle(defaultSettings, start).copy(
            rewardEarnedSeconds = 120,
            stateName = CycleState.REWARD_READY.name
        )

        val (after45, deducted1) = CycleAndRewardEngine.consumeRewardSeconds(bank, 45)
        assertEquals(45, deducted1)
        assertEquals(75, CycleAndRewardEngine.availableRewardSeconds(after45))
        assertEquals(CycleState.REWARD_READY, after45.state)

        val (afterExhaust, deducted2) = CycleAndRewardEngine.consumeRewardSeconds(after45, 200)
        assertEquals(75, deducted2)
        assertEquals(0, CycleAndRewardEngine.availableRewardSeconds(afterExhaust))
        assertEquals(CycleState.LOCKED, afterExhaust.state)
    }

    @Test
    fun reconcileCycle_keepsSameDayRewardsAndResetsAtMidnight() {
        val dayStart = CycleAndRewardEngine.dayStartMillis(1_766_174_400_000L)
        val bank = CycleAndRewardEngine.createNewCycle(defaultSettings, dayStart + 3_600_000L).copy(
            focusedSeconds = 25 * 60,
            rewardEarnedSeconds = 5 * 60,
            stateName = CycleState.REWARD_READY.name
        )

        // Same day 10 hours later -> reward balance stays intact.
        val sameDay = CycleAndRewardEngine.reconcileCycle(bank, dayStart + 11 * 3_600_000L)
        assertTrue(sameDay is CycleReconcileResult.Unchanged)
        assertEquals(5 * 60, CycleAndRewardEngine.availableRewardSeconds((sameDay as CycleReconcileResult.Unchanged).cycle))

        // After 24:00 local midnight -> resets completely!
        val nextMidnight = CycleAndRewardEngine.nextMidnightMillis(dayStart)
        val afterMidnight = CycleAndRewardEngine.reconcileCycle(bank, nextMidnight + 1_000L)
        assertTrue(afterMidnight is CycleReconcileResult.NeedsNewCycle)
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
        val bank = CycleAndRewardEngine.createNewCycle(defaultSettings, todayStart).copy(
            focusedSeconds = 25 * 60,
            rewardEarnedSeconds = 5 * 60,
            stateName = CycleState.REWARD_READY.name
        )

        val protectedSnap = CycleAndRewardEngine.computeWidgetSnapshot(
            sessions = listOf(sessionToday),
            latestCycle = bank,
            settings = defaultSettings,
            nowMillis = todayStart + 6_000_000L
        )
        assertEquals(1, protectedSnap.streakDays)
        assertTrue(protectedSnap.isStreakProtectedToday)
        assertEquals(25, protectedSnap.focusedTodayMinutes)
        assertEquals(1, protectedSnap.sessionsTodayCount)
        assertEquals(CycleState.REWARD_READY, protectedSnap.cycleState)
        assertEquals(5, protectedSnap.rewardEarnedMinutes)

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

    @Test
    fun applyAdReward_creditsTwoMinutesAndUnlocksFromLocked() {
        val start = 1_700_000_000_000L
        val locked = CycleAndRewardEngine.createNewCycle(defaultSettings, start)

        val (updated, added) = CycleAndRewardEngine.applyAdReward(
            cycle = locked,
            rewardSeconds = 120,
            settings = defaultSettings,
            rewardUsedTodaySeconds = 0
        )

        assertEquals(120, added)
        assertEquals(120, CycleAndRewardEngine.availableRewardSeconds(updated))
        assertEquals(CycleState.REWARD_READY, updated.state)
    }

    @Test
    fun applyAdReward_capsAtMaxCumulativeBankAndDailyAllowance() {
        val start = 1_700_000_000_000L
        val nearlyFullBank = CycleAndRewardEngine.createNewCycle(defaultSettings, start).copy(
            rewardEarnedSeconds = 29 * 60,
            stateName = CycleState.REWARD_READY.name
        )

        val (cappedBank, added1) = CycleAndRewardEngine.applyAdReward(
            cycle = nearlyFullBank,
            rewardSeconds = 120,
            settings = defaultSettings,
            rewardUsedTodaySeconds = 0
        )
        assertEquals(60, added1)
        assertEquals(30 * 60, CycleAndRewardEngine.availableRewardSeconds(cappedBank))

        val (alreadyFull, added2) = CycleAndRewardEngine.applyAdReward(
            cycle = cappedBank,
            rewardSeconds = 120,
            settings = defaultSettings,
            rewardUsedTodaySeconds = 0
        )
        assertEquals(0, added2)
        assertEquals(30 * 60, CycleAndRewardEngine.availableRewardSeconds(alreadyFull))

        val dailyLimited = CycleAndRewardEngine.createNewCycle(defaultSettings, start)
        val (afterDailyCap, added3) = CycleAndRewardEngine.applyAdReward(
            cycle = dailyLimited,
            rewardSeconds = 120,
            settings = defaultSettings,
            rewardUsedTodaySeconds = 44 * 60
        )
        assertEquals(60, added3)
        assertEquals(60, CycleAndRewardEngine.availableRewardSeconds(afterDailyCap))

        val (_, added4) = CycleAndRewardEngine.applyAdReward(
            cycle = afterDailyCap,
            rewardSeconds = 120,
            settings = defaultSettings,
            rewardUsedTodaySeconds = 45 * 60
        )
        assertEquals(0, added4)
    }
}
