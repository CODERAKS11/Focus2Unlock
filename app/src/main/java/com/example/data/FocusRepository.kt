package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class RewardCreditResult(
    val cycle: BlockCycleEntity,
    val addedRewardSeconds: Int,
    val rawRewardSeconds: Int,
    val availableRewardSeconds: Int
)

class FocusRepository(
    private val dao: FocusSessionDao,
    private val cycleDao: BlockCycleDao,
    private val blockedAppDao: BlockedAppDao
) {
    private val cycleMutex = Mutex()

    val allSessions: Flow<List<FocusSessionEntity>> = dao.observeAll()
    val latestCycle: Flow<BlockCycleEntity?> = cycleDao.observeLatestCycle()
    val allCycles: Flow<List<BlockCycleEntity>> = cycleDao.observeAllCycles()
    val blockedApps: Flow<List<BlockedAppEntity>> = blockedAppDao.observeAll()

    suspend fun getAllSessionsOnce(): List<FocusSessionEntity> = dao.getAllOnce()
    suspend fun getLatestCycleOnce(): BlockCycleEntity? = cycleDao.getLatestCycleOnce()
    suspend fun getActiveBlockedAppsOnce(): List<BlockedAppEntity> = blockedAppDao.getActiveBlockedOnce()

    suspend fun insert(session: FocusSessionEntity): Long = dao.insert(session)
    suspend fun deleteById(id: Long) = dao.deleteById(id)
    suspend fun clearAll() {
        dao.clearAll()
        cycleDao.clearAll()
    }

    suspend fun getRewardUsedTodaySeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        val dayStart = CycleAndRewardEngine.dayStartMillis(nowMillis)
        return cycleDao.getCyclesSince(dayStart).sumOf { it.rewardUsedSeconds }
    }

    private suspend fun ensureCurrentCycleLocked(
        settings: UserSettings,
        nowMillis: Long,
        onRewardConsumed: suspend (Int) -> Unit = {}
    ): BlockCycleEntity {
        val existing = cycleDao.getLatestCycleOnce()
        return when (val result = CycleAndRewardEngine.reconcileCycle(existing, nowMillis)) {
            is CycleReconcileResult.Unchanged -> result.cycle
            is CycleReconcileResult.Updated -> {
                cycleDao.update(result.cycle)
                if (result.rewardConsumedSeconds > 0) {
                    onRewardConsumed(result.rewardConsumedSeconds)
                }
                result.cycle
            }
            CycleReconcileResult.NeedsNewCycle -> {
                val fresh = CycleAndRewardEngine.createNewCycle(settings, nowMillis)
                val id = cycleDao.insert(fresh)
                fresh.copy(id = id)
            }
        }
    }

    suspend fun ensureCurrentCycle(
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis(),
        onRewardConsumed: suspend (Int) -> Unit = {}
    ): BlockCycleEntity = cycleMutex.withLock {
        ensureCurrentCycleLocked(settings, nowMillis, onRewardConsumed)
    }

    suspend fun creditCompletedFocus(
        completedFocusSeconds: Int,
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): RewardCreditResult = cycleMutex.withLock {
        val cycle = ensureCurrentCycleLocked(settings, nowMillis)
        val usedToday = getRewardUsedTodaySeconds(nowMillis)
        val availableBefore = CycleAndRewardEngine.availableRewardSeconds(cycle)
        val rawReward = CycleAndRewardEngine.computeSessionRewardSeconds(completedFocusSeconds, settings)
        val updated = CycleAndRewardEngine.applyCompletedFocus(
            cycle = cycle,
            completedFocusSeconds = completedFocusSeconds,
            settings = settings,
            rewardUsedTodaySeconds = usedToday
        )
        cycleDao.update(updated)
        val availableAfter = CycleAndRewardEngine.availableRewardSeconds(updated)
        RewardCreditResult(
            cycle = updated,
            addedRewardSeconds = (availableAfter - availableBefore).coerceAtLeast(0),
            rawRewardSeconds = rawReward,
            availableRewardSeconds = availableAfter
        )
    }

    suspend fun consumeRewardAtomically(
        secondsToConsume: Int,
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<BlockCycleEntity, Int> = cycleMutex.withLock {
        val cycle = ensureCurrentCycleLocked(settings, nowMillis)
        val (updated, deducted) = CycleAndRewardEngine.consumeRewardSeconds(cycle, secondsToConsume)
        if (deducted > 0 || updated.stateName != cycle.stateName) {
            cycleDao.update(updated)
        }
        updated to deducted
    }

    suspend fun startRewardPassAtomically(
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): BlockCycleEntity? = cycleMutex.withLock {
        val cycle = ensureCurrentCycleLocked(settings, nowMillis)
        val usedToday = getRewardUsedTodaySeconds(nowMillis)
        val updated = CycleAndRewardEngine.startRewardPass(cycle, settings, usedToday, nowMillis)
            ?: return@withLock null
        cycleDao.update(updated)
        updated
    }

    suspend fun endRewardPassEarlyAtomically(
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<BlockCycleEntity, Int>? = cycleMutex.withLock {
        val cycle = cycleDao.getLatestCycleOnce() ?: return@withLock null
        if (cycle.state != CycleState.REWARD_ACTIVE) return@withLock null
        val (updated, consumedSec) = CycleAndRewardEngine.endRewardPassEarly(cycle, nowMillis)
        cycleDao.update(updated)
        updated to consumedSec
    }

    suspend fun updateCycle(cycle: BlockCycleEntity) = cycleMutex.withLock {
        cycleDao.update(cycle)
    }

    suspend fun toggleBlockedApp(packageName: String, displayLabel: String, block: Boolean) {
        if (block) {
            blockedAppDao.upsert(
                BlockedAppEntity(
                    packageName = packageName,
                    displayLabel = displayLabel,
                    isBlocked = true
                )
            )
        } else {
            blockedAppDao.deleteByPackage(packageName)
        }
    }

    suspend fun seedRecommendedAppsIfEmpty(installedApps: List<InstalledAppItem>) {
        if (blockedAppDao.getActiveBlockedOnce().isNotEmpty()) return
        installedApps.filter { it.isRecommendedSocial }.forEach { app ->
            blockedAppDao.upsert(
                BlockedAppEntity(
                    packageName = app.packageName,
                    displayLabel = app.label,
                    isBlocked = true
                )
            )
        }
    }

    companion object {
        fun computeStats(
            sessions: List<FocusSessionEntity>,
            cycles: List<BlockCycleEntity> = emptyList(),
            nowMillis: Long = System.currentTimeMillis()
        ): JournalStats {
            val todayKey = dayKey(nowMillis)
            val completed = sessions.filter { it.status == FocusStatus.COMPLETED }
            val totalSeconds = sessions.sumOf { it.actualDurationSeconds }
            val totalMinutes = (totalSeconds + 30) / 60

            val todaySessions = sessions.filter { dayKey(it.endedAtMillis) == todayKey }
            val focusedTodaySeconds = todaySessions.sumOf { it.actualDurationSeconds }
            val focusedTodayMinutes = (focusedTodaySeconds + 30) / 60
            val isStreakProtectedToday = completed.any { dayKey(it.endedAtMillis) == todayKey }

            val rate = if (sessions.isEmpty()) 0 else ((completed.size * 100f) / sessions.size).toInt()
            val streak = computeStreak(completed, nowMillis)
            val buckets = computeLast7Days(sessions, nowMillis)
            val tags = computeTagSummaries(sessions)

            val cyclesCleared = cycles.count { it.focusedSeconds >= it.requiredFocusSeconds }
            val rewardUsedTodaySeconds = cycles
                .filter { it.windowStartMillis >= todayKey }
                .sumOf { it.rewardUsedSeconds }

            return JournalStats(
                totalMinutes = totalMinutes,
                focusedTodayMinutes = focusedTodayMinutes,
                sessionsTodayCount = todaySessions.size,
                completedCount = completed.size,
                totalCount = sessions.size,
                currentStreakDays = streak,
                isStreakProtectedToday = isStreakProtectedToday,
                completionRatePercent = rate,
                cyclesClearedCount = cyclesCleared,
                rewardUsedTodayMinutes = (rewardUsedTodaySeconds + 30) / 60,
                last7Days = buckets,
                tagBreakdown = tags
            )
        }

        fun computeStats(
            sessions: List<FocusSessionEntity>,
            nowMillis: Long
        ): JournalStats = computeStats(sessions, emptyList(), nowMillis)

        private fun dayKey(millis: Long): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = millis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }

        private fun computeStreak(completed: List<FocusSessionEntity>, nowMillis: Long): Int {
            if (completed.isEmpty()) return 0
            val completedDays = completed.map { dayKey(it.endedAtMillis) }.toSet()
            val cal = Calendar.getInstance().apply {
                timeInMillis = dayKey(nowMillis)
            }
            if (!completedDays.contains(cal.timeInMillis)) {
                cal.add(Calendar.DAY_OF_YEAR, -1)
            }
            var streak = 0
            while (completedDays.contains(cal.timeInMillis)) {
                streak++
                cal.add(Calendar.DAY_OF_YEAR, -1)
            }
            return streak
        }

        private fun computeLast7Days(sessions: List<FocusSessionEntity>, nowMillis: Long): List<DayBucket> {
            val todayKey = dayKey(nowMillis)
            val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
            val secondsByDay = sessions.groupBy { dayKey(it.endedAtMillis) }
                .mapValues { (_, list) -> list.sumOf { it.actualDurationSeconds } }

            return (6 downTo 0).map { offset ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = todayKey
                    add(Calendar.DAY_OF_YEAR, -offset)
                }
                val key = cal.timeInMillis
                val mins = ((secondsByDay[key] ?: 0) + 30) / 60
                val rawLabel = dayFormat.format(cal.time).take(1).uppercase(Locale.getDefault())
                DayBucket(
                    dayEpoch = key,
                    label = rawLabel,
                    totalMinutes = mins,
                    isToday = offset == 0
                )
            }
        }

        private fun computeTagSummaries(sessions: List<FocusSessionEntity>): List<TagSummary> {
            if (sessions.isEmpty()) return emptyList()
            val grouped = sessions.groupBy { it.tag }
            val maxSeconds = grouped.values.maxOfOrNull { list -> list.sumOf { it.actualDurationSeconds } }
                ?.coerceAtLeast(1) ?: 1

            return grouped.entries
                .map { (tag, list) ->
                    val secs = list.sumOf { it.actualDurationSeconds }
                    TagSummary(
                        tag = tag,
                        totalMinutes = (secs + 30) / 60,
                        sessionCount = list.size,
                        fraction = (secs.toFloat() / maxSeconds.toFloat()).coerceIn(0f, 1f)
                    )
                }
                .sortedByDescending { it.totalMinutes }
        }
    }
}
