package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.CycleAndRewardEngine
import com.example.data.CycleState
import com.example.data.FocusRepository
import com.example.data.UserSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RewardPersistenceTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FocusRepository

    private val settings = UserSettings(
        requiredFocusMinutes = 25,
        rewardRatioDenominator = 5,
        maxCumulativeRewardMinutes = 30,
        maxRewardPerPassMinutes = 15,
        maxRewardPerDayMinutes = 45
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FocusRepository(
            dao = db.focusSessionDao(),
            cycleDao = db.blockCycleDao(),
            blockedAppDao = db.blockedAppDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun creditCompletedFocus_persistsAndEmitsFiveMinutesForTwentyFiveMinSession() = runBlocking {
        val now = 1_766_174_400_000L
        val credit = repo.creditCompletedFocus(
            completedFocusSeconds = 25 * 60,
            settings = settings,
            nowMillis = now
        )
        assertEquals(300, credit.addedRewardSeconds)
        assertEquals(300, credit.availableRewardSeconds)
        assertEquals(CycleState.REWARD_READY, credit.cycle.state)

        val observed = repo.latestCycle.first()
        assertEquals(300, observed?.rewardEarnedSeconds)
        assertEquals(0, observed?.rewardUsedSeconds)
        assertEquals(300, CycleAndRewardEngine.availableRewardSeconds(observed))
        assertEquals(0, repo.getRewardUsedTodaySeconds(now))
    }

    @Test
    fun concurrentCreditAndConsume_neverLosesEarnedReward() = runBlocking {
        val now = 1_766_174_400_000L
        repo.ensureCurrentCycle(settings, now)

        val jobs = listOf(
            async { repo.creditCompletedFocus(25 * 60, settings, now) },
            async { repo.creditCompletedFocus(25 * 60, settings, now) },
            async { repo.consumeRewardAtomically(30, settings, now) }
        )
        jobs.awaitAll()

        val finalCycle = repo.getLatestCycleOnce()!!
        // Both 5m rewards (600s total) MUST be preserved even if consume ran concurrently!
        assertEquals(600, finalCycle.rewardEarnedSeconds)
        val expectedAvail = finalCycle.rewardEarnedSeconds - finalCycle.rewardUsedSeconds
        assertEquals(expectedAvail, CycleAndRewardEngine.availableRewardSeconds(finalCycle))
    }

    @Test
    fun latestCycleQuery_breaksSameDayTieByHighestId() = runBlocking {
        val dayStart = CycleAndRewardEngine.dayStartMillis(1_766_174_400_000L)
        val older = CycleAndRewardEngine.createNewCycle(settings, dayStart).copy(rewardEarnedSeconds = 0)
        val newer = CycleAndRewardEngine.createNewCycle(settings, dayStart).copy(
            rewardEarnedSeconds = 300,
            stateName = CycleState.REWARD_READY.name
        )
        db.blockCycleDao().insert(older)
        db.blockCycleDao().insert(newer)

        val latest = repo.getLatestCycleOnce()
        assertEquals(300, latest?.rewardEarnedSeconds)
    }
}
