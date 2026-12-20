package com.example.data

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.School
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

enum class FocusTag(
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    STUDY(R.string.tag_study, Icons.Rounded.School),
    DEEP_WORK(R.string.tag_deep_work, Icons.Rounded.LaptopMac),
    READ(R.string.tag_read, Icons.Rounded.MenuBook),
    CREATE(R.string.tag_create, Icons.Rounded.Palette),
    UNWIND(R.string.tag_unwind, Icons.Rounded.AutoAwesome);

    companion object {
        fun fromName(name: String): FocusTag =
            entries.firstOrNull { it.name == name } ?: STUDY
    }
}

enum class FocusStatus {
    COMPLETED,
    INTERRUPTED;

    companion object {
        fun fromName(name: String): FocusStatus =
            entries.firstOrNull { it.name == name } ?: COMPLETED
    }
}

enum class CycleState {
    LOCKED,
    REWARD_READY,
    REWARD_ACTIVE,
    EXPIRED;

    companion object {
        fun fromName(name: String): CycleState =
            entries.firstOrNull { it.name == name } ?: LOCKED
    }
}

enum class ThemeMode(@StringRes val labelRes: Int) {
    DARK(R.string.theme_dark),
    LIGHT(R.string.theme_light),
    SYSTEM(R.string.theme_system);

    companion object {
        fun fromName(name: String): ThemeMode =
            entries.firstOrNull { it.name == name } ?: DARK
    }
}

data class UserSettings(
    val flipToStartEnabled: Boolean = true,
    val proximityCheckEnabled: Boolean = false,
    val gracePeriodSeconds: Int = 5,
    val hapticsEnabled: Boolean = true,
    val chimeEnabled: Boolean = true,
    val zenDimEnabled: Boolean = true,
    val autoDndEnabled: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val defaultDurationMinutes: Int = 25,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val hasSeenGuide: Boolean = false,
    val hasSeenDisclosure: Boolean = false,
    // Cumulative exam-prep social lock & ratio-based reward bank
    val requiredFocusMinutes: Int = 25,
    val rewardRatioDenominator: Int = 5, // 1/5 .. 1/10 (1 min reward per X min focused)
    val maxCumulativeRewardMinutes: Int = 30,
    val maxRewardPerPassMinutes: Int = 15,
    val maxRewardPerDayMinutes: Int = 45,
    val strictRuleGuardEnabled: Boolean = true,
    val lockScreenOnFlipEnabled: Boolean = true,
    // Keep counting silently past target duration until user ends the session manually.
    val continueAfterTargetEnabled: Boolean = true,
    // Kid-safe adult website & custom site/keyword filter (ON and locked by default)
    val safeWebFilterEnabled: Boolean = true,
    val safeWebFilterLocked: Boolean = true,
    val customBlockedSites: Set<String> = emptySet(),
    val customBlockedKeywords: Set<String> = emptySet()
)

data class SensorReading(
    val hasAccelerometer: Boolean = false,
    val hasProximity: Boolean = false,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 9.8f,
    val isFaceDown: Boolean = false,
    val isNear: Boolean = false,
    val isActive: Boolean = false
) {
    val faceDownProgress: Float
        get() = ((-z) / 9.8f).coerceIn(0f, 1f)
}

data class DayBucket(
    val dayEpoch: Long,
    val label: String,
    val totalMinutes: Int,
    val isToday: Boolean
)

data class TagSummary(
    val tag: FocusTag,
    val totalMinutes: Int,
    val sessionCount: Int,
    val fraction: Float
)

data class JournalStats(
    val totalMinutes: Int = 0,
    val focusedTodayMinutes: Int = 0,
    val sessionsTodayCount: Int = 0,
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val currentStreakDays: Int = 0,
    val isStreakProtectedToday: Boolean = false,
    val completionRatePercent: Int = 0,
    val cyclesClearedCount: Int = 0,
    val rewardUsedTodayMinutes: Int = 0,
    val last7Days: List<DayBucket> = emptyList(),
    val tagBreakdown: List<TagSummary> = emptyList()
)

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isRecommendedSocial: Boolean,
    val isBlocked: Boolean
)

data class WidgetSnapshot(
    val streakDays: Int = 0,
    val isStreakProtectedToday: Boolean = false,
    val focusedTodayMinutes: Int = 0,
    val sessionsTodayCount: Int = 0,
    val targetFocusMinutes: Int = 25,
    val cycleState: CycleState = CycleState.LOCKED,
    val rewardEarnedMinutes: Int = 0,
    val themeMode: ThemeMode = ThemeMode.DARK
)
