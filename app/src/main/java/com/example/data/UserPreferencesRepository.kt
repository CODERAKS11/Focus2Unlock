package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
        val REQUIRED_FOCUS_MIN = intPreferencesKey("required_focus_minutes")
        val REWARD_RATIO_DENOM = intPreferencesKey("reward_ratio_denominator")
        val MAX_CUMULATIVE_REWARD_MIN = intPreferencesKey("max_cumulative_reward_minutes")
        val MAX_REWARD_PASS_MIN = intPreferencesKey("max_reward_pass_minutes")
        val MAX_REWARD_DAY_MIN = intPreferencesKey("max_reward_day_minutes")
        val STRICT_RULE_GUARD = booleanPreferencesKey("strict_rule_guard")
        val LOCK_SCREEN_ON_FLIP = booleanPreferencesKey("lock_screen_on_flip")
        val CONTINUE_AFTER_TARGET = booleanPreferencesKey("continue_after_target")
        val REWARD_USED_TODAY_DAY = androidx.datastore.preferences.core.longPreferencesKey("reward_used_today_day")
        val REWARD_USED_TODAY_SEC = intPreferencesKey("reward_used_today_seconds")
        val SAFE_WEB_FILTER_ENABLED = booleanPreferencesKey("safe_web_filter_enabled")
        val SAFE_WEB_FILTER_LOCKED = booleanPreferencesKey("safe_web_filter_locked")
        val CUSTOM_BLOCKED_SITES = stringSetPreferencesKey("custom_blocked_sites")
        val CUSTOM_BLOCKED_KEYWORDS = stringSetPreferencesKey("custom_blocked_keywords")
        val WEB_BLOCKED_TODAY_DAY = androidx.datastore.preferences.core.longPreferencesKey("web_blocked_today_day")
        val WEB_BLOCKED_TODAY_COUNT = intPreferencesKey("web_blocked_today_count")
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
                requiredFocusMinutes = (prefs[Keys.REQUIRED_FOCUS_MIN] ?: 25).coerceIn(15, 120),
                rewardRatioDenominator = (prefs[Keys.REWARD_RATIO_DENOM] ?: 5).coerceIn(5, 10),
                maxCumulativeRewardMinutes = (prefs[Keys.MAX_CUMULATIVE_REWARD_MIN] ?: 30).coerceIn(10, 120),
                maxRewardPerPassMinutes = (prefs[Keys.MAX_REWARD_PASS_MIN] ?: 15).coerceIn(5, 60),
                maxRewardPerDayMinutes = (prefs[Keys.MAX_REWARD_DAY_MIN] ?: 45).coerceIn(10, 180),
                strictRuleGuardEnabled = prefs[Keys.STRICT_RULE_GUARD] ?: true,
                lockScreenOnFlipEnabled = prefs[Keys.LOCK_SCREEN_ON_FLIP] ?: true,
                continueAfterTargetEnabled = prefs[Keys.CONTINUE_AFTER_TARGET] ?: true,
                safeWebFilterEnabled = prefs[Keys.SAFE_WEB_FILTER_ENABLED] ?: true,
                safeWebFilterLocked = prefs[Keys.SAFE_WEB_FILTER_LOCKED] ?: true,
                customBlockedSites = prefs[Keys.CUSTOM_BLOCKED_SITES] ?: emptySet(),
                customBlockedKeywords = prefs[Keys.CUSTOM_BLOCKED_KEYWORDS] ?: emptySet()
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

    suspend fun setRequiredFocusMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.REQUIRED_FOCUS_MIN] = minutes.coerceIn(15, 120) }
    }

    suspend fun setRewardRatioDenominator(denominator: Int) {
        context.dataStore.edit { it[Keys.REWARD_RATIO_DENOM] = denominator.coerceIn(5, 10) }
    }

    suspend fun setMaxCumulativeRewardMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.MAX_CUMULATIVE_REWARD_MIN] = minutes.coerceIn(10, 120) }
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

    suspend fun setLockScreenOnFlip(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOCK_SCREEN_ON_FLIP] = enabled }
    }

    suspend fun setContinueAfterTarget(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONTINUE_AFTER_TARGET] = enabled }
    }

    suspend fun getRewardUsedTodaySeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        val today = CycleAndRewardEngine.dayStartMillis(nowMillis)
        val prefs = context.dataStore.data.first()
        return if (prefs[Keys.REWARD_USED_TODAY_DAY] == today) {
            (prefs[Keys.REWARD_USED_TODAY_SEC] ?: 0).coerceAtLeast(0)
        } else 0
    }

    suspend fun addRewardUsedTodaySeconds(deltaSeconds: Int, nowMillis: Long = System.currentTimeMillis()) {
        if (deltaSeconds <= 0) return
        val today = CycleAndRewardEngine.dayStartMillis(nowMillis)
        context.dataStore.edit { prefs ->
            val current = if (prefs[Keys.REWARD_USED_TODAY_DAY] == today) {
                (prefs[Keys.REWARD_USED_TODAY_SEC] ?: 0).coerceAtLeast(0)
            } else 0
            prefs[Keys.REWARD_USED_TODAY_DAY] = today
            prefs[Keys.REWARD_USED_TODAY_SEC] = current + deltaSeconds
        }
    }

    suspend fun resetRewardUsedToday() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.REWARD_USED_TODAY_DAY)
            prefs.remove(Keys.REWARD_USED_TODAY_SEC)
        }
    }

    suspend fun addCustomBlockedSites(normalizedSites: Collection<String>) {
        val clean = normalizedSites.filter { it.isNotBlank() }.toSet()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_SITES] ?: emptySet()
            prefs[Keys.CUSTOM_BLOCKED_SITES] = current + clean
        }
    }

    suspend fun addCustomBlockedKeywords(normalizedKeywords: Collection<String>) {
        val clean = normalizedKeywords.filter { it.isNotBlank() }.toSet()
        if (clean.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_KEYWORDS] ?: emptySet()
            prefs[Keys.CUSTOM_BLOCKED_KEYWORDS] = current + clean
        }
    }

    val webBlockedTodayCount: Flow<Int> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw e
        }
        .map { prefs ->
            val today = CycleAndRewardEngine.dayStartMillis(System.currentTimeMillis())
            if (prefs[Keys.WEB_BLOCKED_TODAY_DAY] == today) {
                (prefs[Keys.WEB_BLOCKED_TODAY_COUNT] ?: 0).coerceAtLeast(0)
            } else 0
        }

    suspend fun incrementWebBlockedToday(nowMillis: Long = System.currentTimeMillis()) {
        val today = CycleAndRewardEngine.dayStartMillis(nowMillis)
        context.dataStore.edit { prefs ->
            val current = if (prefs[Keys.WEB_BLOCKED_TODAY_DAY] == today) {
                (prefs[Keys.WEB_BLOCKED_TODAY_COUNT] ?: 0).coerceAtLeast(0)
            } else 0
            prefs[Keys.WEB_BLOCKED_TODAY_DAY] = today
            prefs[Keys.WEB_BLOCKED_TODAY_COUNT] = current + 1
        }
    }
}
