package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "facedown_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val FLIP_TO_START = booleanPreferencesKey("flip_to_start")
        val PROXIMITY_CHECK = booleanPreferencesKey("proximity_check")
        val GRACE_SECONDS = intPreferencesKey("grace_seconds")
        val HAPTICS = booleanPreferencesKey("haptics")
        val CHIME = booleanPreferencesKey("chime")
        val ZEN_DIM = booleanPreferencesKey("zen_dim")
        val AUTO_DND = booleanPreferencesKey("auto_dnd")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        val DEFAULT_DURATION = intPreferencesKey("default_duration")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HAS_SEEN_GUIDE = booleanPreferencesKey("has_seen_guide")
        val HAS_SEEN_DISCLOSURE = booleanPreferencesKey("has_seen_disclosure")
        val CYCLE_DURATION_MIN = intPreferencesKey("cycle_duration_minutes")
        val REQUIRED_FOCUS_MIN = intPreferencesKey("required_focus_minutes")
        val REWARD_PER_BLOCK_MIN = intPreferencesKey("reward_per_block_minutes")
        val MAX_REWARD_PASS_MIN = intPreferencesKey("max_reward_pass_minutes")
        val MAX_REWARD_DAY_MIN = intPreferencesKey("max_reward_day_minutes")
        val STRICT_RULE_GUARD = booleanPreferencesKey("strict_rule_guard")
    }

    val settings: Flow<UserSettings> = context.dataStore.data
        .catch { e ->
            if (e is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw e
            }
        }
        .map { prefs ->
            UserSettings(
                flipToStartEnabled = prefs[Keys.FLIP_TO_START] ?: true,
                proximityCheckEnabled = prefs[Keys.PROXIMITY_CHECK] ?: false,
                gracePeriodSeconds = prefs[Keys.GRACE_SECONDS] ?: 5,
                hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
                chimeEnabled = prefs[Keys.CHIME] ?: true,
                zenDimEnabled = prefs[Keys.ZEN_DIM] ?: true,
                autoDndEnabled = prefs[Keys.AUTO_DND] ?: false,
                notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: false,
                defaultDurationMinutes = (prefs[Keys.DEFAULT_DURATION] ?: 25).coerceIn(5, 120),
                themeMode = ThemeMode.fromName(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name),
                hasSeenGuide = prefs[Keys.HAS_SEEN_GUIDE] ?: false,
                hasSeenDisclosure = prefs[Keys.HAS_SEEN_DISCLOSURE] ?: false,
                cycleDurationMinutes = (prefs[Keys.CYCLE_DURATION_MIN] ?: 120).coerceIn(30, 240),
                requiredFocusMinutes = (prefs[Keys.REQUIRED_FOCUS_MIN] ?: 25).coerceIn(15, 120),
                rewardMinutesPerFocusBlock = (prefs[Keys.REWARD_PER_BLOCK_MIN] ?: 5).coerceIn(1, 30),
                maxRewardPerPassMinutes = (prefs[Keys.MAX_REWARD_PASS_MIN] ?: 15).coerceIn(5, 60),
                maxRewardPerDayMinutes = (prefs[Keys.MAX_REWARD_DAY_MIN] ?: 45).coerceIn(10, 180),
                strictRuleGuardEnabled = prefs[Keys.STRICT_RULE_GUARD] ?: true
            )
        }

    suspend fun getSettingsOnce(): UserSettings = settings.first()

    suspend fun setFlipToStart(enabled: Boolean) { context.dataStore.edit { it[Keys.FLIP_TO_START] = enabled } }
    suspend fun setProximityCheck(enabled: Boolean) { context.dataStore.edit { it[Keys.PROXIMITY_CHECK] = enabled } }
    suspend fun setGracePeriodSeconds(seconds: Int) { context.dataStore.edit { it[Keys.GRACE_SECONDS] = seconds.coerceIn(0, 30) } }
    suspend fun setHaptics(enabled: Boolean) { context.dataStore.edit { it[Keys.HAPTICS] = enabled } }
    suspend fun setChime(enabled: Boolean) { context.dataStore.edit { it[Keys.CHIME] = enabled } }
    suspend fun setZenDim(enabled: Boolean) { context.dataStore.edit { it[Keys.ZEN_DIM] = enabled } }
    suspend fun setAutoDnd(enabled: Boolean) { context.dataStore.edit { it[Keys.AUTO_DND] = enabled } }
    suspend fun setNotifications(enabled: Boolean) { context.dataStore.edit { it[Keys.NOTIFICATIONS] = enabled } }
    suspend fun setDefaultDurationMinutes(minutes: Int) { context.dataStore.edit { it[Keys.DEFAULT_DURATION] = minutes.coerceIn(5, 120) } }
    suspend fun setThemeMode(mode: ThemeMode) { context.dataStore.edit { it[Keys.THEME_MODE] = mode.name } }
    suspend fun markGuideSeen() { context.dataStore.edit { it[Keys.HAS_SEEN_GUIDE] = true } }
    suspend fun markDisclosureSeen() { context.dataStore.edit { it[Keys.HAS_SEEN_DISCLOSURE] = true } }

    suspend fun setCycleDurationMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.CYCLE_DURATION_MIN] = minutes.coerceIn(30, 240) }
    }

    suspend fun setRequiredFocusMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.REQUIRED_FOCUS_MIN] = minutes.coerceIn(15, 120) }
    }

    suspend fun setRewardMinutesPerBlock(minutes: Int) {
        context.dataStore.edit { it[Keys.REWARD_PER_BLOCK_MIN] = minutes.coerceIn(1, 30) }
    }

    suspend fun setMaxRewardPerPassMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.MAX_REWARD_PASS_MIN] = minutes.coerceIn(5, 60) }
    }

    suspend fun setMaxRewardPerDayMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.MAX_REWARD_DAY_MIN] = minutes.coerceIn(10, 180) }
    }

    suspend fun setStrictRuleGuard(enabled: Boolean) {
        context.dataStore.edit { it[Keys.STRICT_RULE_GUARD] = enabled }
    }
}
