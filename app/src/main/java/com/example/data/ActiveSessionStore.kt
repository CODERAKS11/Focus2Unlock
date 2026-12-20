package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.activeSessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "facedown_active_session")

data class PersistedActiveSession(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val tagName: String = FocusTag.STUDY.name,
    val totalSeconds: Int = 25 * 60,
    val remainingWhenPausedSeconds: Int = 0,
    val pausedOvertimeSeconds: Int = 0,
    val startedAtMillis: Long = 0L,
    val endAtMillis: Long = 0L,
    val triggeredByFlip: Boolean = false,
    val cycleId: Long = 0L
)

class ActiveSessionStore(private val context: Context) {
    private object Keys {
        val IS_ACTIVE = booleanPreferencesKey("is_active")
        val IS_PAUSED = booleanPreferencesKey("is_paused")
        val TAG_NAME = stringPreferencesKey("tag_name")
        val TOTAL_SECONDS = intPreferencesKey("total_seconds")
        val PAUSED_REMAINING = intPreferencesKey("paused_remaining")
        val PAUSED_OVERTIME = intPreferencesKey("paused_overtime")
        val STARTED_AT = longPreferencesKey("started_at")
        val END_AT = longPreferencesKey("end_at")
        val TRIGGERED_BY_FLIP = booleanPreferencesKey("triggered_by_flip")
        val CYCLE_ID = longPreferencesKey("cycle_id")
    }

    suspend fun getOnce(): PersistedActiveSession = context.activeSessionDataStore.data.map { p ->
        PersistedActiveSession(
            isActive = p[Keys.IS_ACTIVE] ?: false,
            isPaused = p[Keys.IS_PAUSED] ?: false,
            tagName = p[Keys.TAG_NAME] ?: FocusTag.STUDY.name,
            totalSeconds = p[Keys.TOTAL_SECONDS] ?: (25 * 60),
            remainingWhenPausedSeconds = p[Keys.PAUSED_REMAINING] ?: 0,
            pausedOvertimeSeconds = p[Keys.PAUSED_OVERTIME] ?: 0,
            startedAtMillis = p[Keys.STARTED_AT] ?: 0L,
            endAtMillis = p[Keys.END_AT] ?: 0L,
            triggeredByFlip = p[Keys.TRIGGERED_BY_FLIP] ?: false,
            cycleId = p[Keys.CYCLE_ID] ?: 0L
        )
    }.first()

    suspend fun saveRunning(
        tagName: String,
        totalSeconds: Int,
        startedAtMillis: Long,
        endAtMillis: Long,
        triggeredByFlip: Boolean,
        cycleId: Long
    ) {
        context.activeSessionDataStore.edit { p ->
            p[Keys.IS_ACTIVE] = true
            p[Keys.IS_PAUSED] = false
            p[Keys.TAG_NAME] = tagName
            p[Keys.TOTAL_SECONDS] = totalSeconds
            p[Keys.PAUSED_REMAINING] = 0
            p[Keys.PAUSED_OVERTIME] = 0
            p[Keys.STARTED_AT] = startedAtMillis
            p[Keys.END_AT] = endAtMillis
            p[Keys.TRIGGERED_BY_FLIP] = triggeredByFlip
            p[Keys.CYCLE_ID] = cycleId
        }
    }

    suspend fun savePaused(remainingSeconds: Int, overtimeSeconds: Int = 0) {
        context.activeSessionDataStore.edit { p ->
            p[Keys.IS_PAUSED] = true
            p[Keys.PAUSED_REMAINING] = remainingSeconds.coerceAtLeast(0)
            p[Keys.PAUSED_OVERTIME] = overtimeSeconds.coerceAtLeast(0)
        }
    }

    suspend fun clear() {
        context.activeSessionDataStore.edit { it.clear() }
    }
}
