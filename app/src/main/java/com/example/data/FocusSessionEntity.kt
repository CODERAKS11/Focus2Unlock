package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "focus_sessions")
data class FocusSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tagName: String,
    val targetDurationSeconds: Int,
    val actualDurationSeconds: Int,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val statusName: String,
    val triggeredByFlip: Boolean,
    val cycleId: Long = 0
) {
    val tag: FocusTag get() = FocusTag.fromName(tagName)
    val status: FocusStatus get() = FocusStatus.fromName(statusName)
    val actualMinutes: Int get() = (actualDurationSeconds / 60).coerceAtLeast(if (actualDurationSeconds >= 30) 1 else 0)
}

@Entity(tableName = "block_cycles")
data class BlockCycleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val requiredFocusSeconds: Int,
    val focusedSeconds: Int = 0,
    val rewardEarnedSeconds: Int = 0,
    val rewardUsedSeconds: Int = 0,
    val rewardEndsAtMillis: Long = 0L,
    val stateName: String = CycleState.LOCKED.name
) {
    val state: CycleState get() = CycleState.fromName(stateName)
    val isUnlocked: Boolean get() = state == CycleState.REWARD_READY || state == CycleState.REWARD_ACTIVE
    val progressFraction: Float
        get() = if (requiredFocusSeconds > 0) {
            (focusedSeconds.toFloat() / requiredFocusSeconds.toFloat()).coerceIn(0f, 1f)
        } else 1f
}

@Entity(tableName = "blocked_apps")
data class BlockedAppEntity(
    @PrimaryKey val packageName: String,
    val displayLabel: String,
    val isBlocked: Boolean = true,
    val addedAtMillis: Long = System.currentTimeMillis()
)
