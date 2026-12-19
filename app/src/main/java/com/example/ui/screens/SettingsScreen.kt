package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.SensorReading
import com.example.data.ThemeMode
import com.example.data.UserSettings
import com.example.ui.FocusUiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.atan2

private val GRACE_OPTIONS = listOf(0, 5, 10, 15)
private val DEFAULT_DURATION_OPTIONS = listOf(15, 25, 45, 60)
private val MAX_CUMULATIVE_OPTIONS = listOf(15, 20, 30, 45, 60)
private val REWARD_RATIO_OPTIONS = listOf(5, 6, 7, 8, 9, 10)
private val MAX_PASS_OPTIONS = listOf(5, 10, 15, 20, 30)
private val MAX_DAY_OPTIONS = listOf(20, 30, 45, 60, 90)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: FocusUiState,
    onSetMaxCumulativeReward: (Int) -> Unit,
    onSetRequiredFocus: (Int) -> Unit,
    onSetRewardRatioDenominator: (Int) -> Unit,
    onSetMaxRewardPerPass: (Int) -> Unit,
    onSetMaxRewardPerDay: (Int) -> Unit,
    onSetStrictRuleGuard: (Boolean) -> Unit,
    onOpenBlockedApps: () -> Unit,
    onOpenDisclosure: () -> Unit,
    onOpenWebFilterDisclosure: () -> Unit,
    onAddBlockedSite: (String) -> Unit,
    onAddBlockedKeyword: (String) -> Unit,
    onPinStreakWidget: () -> Unit,
    onPinTodayWidget: () -> Unit,
    onSetFlipToStart: (Boolean) -> Unit,
    onSetLockScreenOnFlip: (Boolean) -> Unit,
    onEnableLockAdmin: () -> Unit,
    onRemoveLockAdmin: () -> Unit,
    onSetProximityCheck: (Boolean) -> Unit,
    onSetGracePeriod: (Int) -> Unit,
    onSetHaptics: (Boolean) -> Unit,
    onSetChime: (Boolean) -> Unit,
    onSetZenDim: (Boolean) -> Unit,
    onSetAutoDnd: (Boolean) -> Unit,
    onOpenDndSettings: () -> Unit,
    onSetNotifications: (Boolean) -> Unit,
    onNotificationsDenied: () -> Unit,
    onSetDefaultDuration: (Int) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onRequestClearHistory: () -> Unit,
    onConfirmClearHistory: () -> Unit,
    onDismissClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings: UserSettings = uiState.settings
    val blockedCount = uiState.blockedApps.count { it.isBlocked }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onSetNotifications(true) else onNotificationsDenied()
    }

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier.fillMaxSize()
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("settings_list")
        ) {
            item(key = "header") {
                Column(modifier = Modifier.padding(bottom = 2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "lock_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_lock)) {
                    if (uiState.isRuleGuardLocked) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.settings_guard_locked_note),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        GroupDivider()
                    }

                    ActionSettingRow(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.settings_blocked_apps),
                        subtitle = if (blockedCount > 0) {
                            stringResource(R.string.settings_blocked_apps_count, blockedCount)
                        } else {
                            stringResource(R.string.settings_blocked_apps_none)
                        },
                        actionLabel = stringResource(R.string.action_manage_apps),
                        onAction = onOpenBlockedApps,
                        testTag = "manage_blocked_apps_button"
                    )
                    GroupDivider()
                    ActionSettingRow(
                        icon = Icons.Rounded.Shield,
                        title = stringResource(R.string.disclosure_title),
                        subtitle = if (uiState.hasUsageStatsAccess && uiState.hasOverlayPermission) {
                            stringResource(R.string.disclosure_usage_desc_granted)
                        } else {
                            stringResource(R.string.disclosure_usage_desc_needed)
                        },
                        actionLabel = stringResource(R.string.action_setup_lock),
                        onAction = onOpenDisclosure,
                        testTag = "open_disclosure_button"
                    )
                    GroupDivider()
                    ChipOptionRow(
                        title = stringResource(R.string.settings_max_cumulative_reward),
                        subtitle = stringResource(R.string.settings_max_cumulative_reward_desc),
                        options = MAX_CUMULATIVE_OPTIONS,
                        selected = settings.maxCumulativeRewardMinutes,
                        labelFor = { "${it}m" },
                        onSelect = onSetMaxCumulativeReward,
                        testTagPrefix = "max_cumulative_chip"
                    )
                    GroupDivider()
                    val sampleRewardSec = (25 * 60) / settings.rewardRatioDenominator.coerceIn(5, 10)
                    val sampleRewardLabel = if (sampleRewardSec % 60 == 0) {
                        "${sampleRewardSec / 60}m"
                    } else {
                        "${sampleRewardSec / 60}m ${sampleRewardSec % 60}s"
                    }
                    ChipOptionRow(
                        title = stringResource(R.string.settings_reward_ratio),
                        subtitle = stringResource(
                            R.string.settings_reward_ratio_desc,
                            settings.rewardRatioDenominator,
                            sampleRewardLabel
                        ),
                        options = REWARD_RATIO_OPTIONS,
                        selected = settings.rewardRatioDenominator,
                        labelFor = { "1/$it" },
                        onSelect = onSetRewardRatioDenominator,
                        testTagPrefix = "reward_ratio_chip"
                    )
                    GroupDivider()
                    ChipOptionRow(
                        title = stringResource(R.string.settings_required_focus),
                        options = DEFAULT_DURATION_OPTIONS,
                        selected = settings.requiredFocusMinutes,
                        labelFor = { "${it}m" },
                        onSelect = onSetRequiredFocus,
                        testTagPrefix = "req_focus_chip"
                    )
                    GroupDivider()
                    ChipOptionRow(
                        title = stringResource(R.string.settings_max_reward_pass),
                        options = MAX_PASS_OPTIONS,
                        selected = settings.maxRewardPerPassMinutes,
                        labelFor = { "${it}m" },
                        onSelect = onSetMaxRewardPerPass,
                        testTagPrefix = "max_pass_chip"
                    )
                    GroupDivider()
                    ChipOptionRow(
                        title = stringResource(R.string.settings_max_reward_day),
                        options = MAX_DAY_OPTIONS,
                        selected = settings.maxRewardPerDayMinutes,
                        labelFor = { "${it}m" },
                        onSelect = onSetMaxRewardPerDay,
                        testTagPrefix = "max_day_chip"
                    )
                    GroupDivider()
                    ToggleSettingRow(
                        icon = Icons.Rounded.Lock,
                        title = stringResource(R.string.settings_strict_guard),
                        subtitle = stringResource(R.string.settings_strict_guard_desc),
                        checked = settings.strictRuleGuardEnabled,
                        onCheckedChange = onSetStrictRuleGuard,
                        testTag = "switch_strict_guard"
                    )
                }
            }

            item(key = "web_filter_section") {
                var siteInput by remember { mutableStateOf("") }
                var keywordInput by remember { mutableStateOf("") }
                val sitesList = settings.customBlockedSites.sorted()
                val keywordsList = settings.customBlockedKeywords.sorted()

                SettingsGroupCard(title = stringResource(R.string.settings_section_web_filter)) {
                    // Enabled by default and locked (editing disabled)
                    ToggleSettingRow(
                        icon = Icons.Rounded.Policy,
                        title = stringResource(R.string.settings_web_filter_title),
                        subtitle = stringResource(R.string.settings_web_filter_desc),
                        checked = settings.safeWebFilterEnabled,
                        enabled = !settings.safeWebFilterLocked,
                        onCheckedChange = {},
                        testTag = "switch_safe_web_filter"
                    )
                    GroupDivider()
                    ActionSettingRow(
                        icon = Icons.Rounded.Language,
                        title = stringResource(R.string.settings_web_filter_service_title),
                        subtitle = if (uiState.hasWebFilterAccess) {
                            stringResource(R.string.settings_web_filter_service_active)
                        } else {
                            stringResource(R.string.settings_web_filter_service_needed)
                        },
                        actionLabel = if (uiState.hasWebFilterAccess) {
                            stringResource(R.string.onboarding_perm_active)
                        } else {
                            stringResource(R.string.action_enable_admin)
                        },
                        onAction = onOpenWebFilterDisclosure,
                        testTag = "enable_web_filter_button"
                    )
                    GroupDivider()
                    AddOnlyRuleInputBlock(
                        title = stringResource(R.string.settings_blocked_sites_title),
                        note = stringResource(R.string.settings_blocked_sites_note),
                        placeholder = stringResource(R.string.settings_blocked_sites_hint),
                        value = siteInput,
                        onValueChange = { siteInput = it },
                        onAdd = {
                            onAddBlockedSite(siteInput)
                            siteInput = ""
                        },
                        items = sitesList,
                        inputTestTag = "add_blocked_site_input",
                        buttonTestTag = "add_blocked_site_button"
                    )
                    GroupDivider()
                    AddOnlyRuleInputBlock(
                        title = stringResource(R.string.settings_blocked_keywords_title),
                        note = stringResource(R.string.settings_blocked_keywords_note),
                        placeholder = stringResource(R.string.settings_blocked_keywords_hint),
                        value = keywordInput,
                        onValueChange = { keywordInput = it },
                        onAdd = {
                            onAddBlockedKeyword(keywordInput)
                            keywordInput = ""
                        },
                        items = keywordsList,
                        inputTestTag = "add_blocked_keyword_input",
                        buttonTestTag = "add_blocked_keyword_button"
                    )
                }
            }

            item(key = "widgets_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_widgets)) {
                    ActionSettingRow(
                        icon = Icons.Rounded.LocalFireDepartment,
                        title = stringResource(R.string.widget_streak_title),
                        subtitle = stringResource(R.string.widget_streak_desc),
                        actionLabel = stringResource(R.string.action_pin_widget),
                        onAction = onPinStreakWidget,
                        testTag = "pin_streak_widget_button"
                    )
                    GroupDivider()
                    ActionSettingRow(
                        icon = Icons.Rounded.Schedule,
                        title = stringResource(R.string.widget_today_title),
                        subtitle = stringResource(R.string.widget_today_desc),
                        actionLabel = stringResource(R.string.action_pin_widget),
                        onAction = onPinTodayWidget,
                        testTag = "pin_today_widget_button"
                    )
                }
            }

            item(key = "flip_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_flip)) {
                    ToggleSettingRow(
                        icon = Icons.Rounded.ScreenRotation,
                        title = stringResource(R.string.settings_flip_to_start),
                        subtitle = stringResource(R.string.settings_flip_to_start_desc),
                        checked = settings.flipToStartEnabled,
                        onCheckedChange = onSetFlipToStart,
                        testTag = "switch_flip_to_start"
                    )
                    GroupDivider()
                    if (uiState.hasLockAdminPermission) {
                        ToggleSettingRow(
                            icon = Icons.Rounded.Lock,
                            title = stringResource(R.string.settings_lock_screen_flip),
                            subtitle = stringResource(R.string.settings_lock_screen_flip_enabled),
                            checked = settings.lockScreenOnFlipEnabled,
                            onCheckedChange = onSetLockScreenOnFlip,
                            testTag = "switch_lock_screen_flip"
                        )
                        GroupDivider()
                        ActionSettingRow(
                            icon = Icons.Rounded.Shield,
                            title = stringResource(R.string.device_admin_label),
                            subtitle = stringResource(R.string.settings_lock_screen_flip_enabled),
                            actionLabel = stringResource(R.string.action_disable_admin),
                            onAction = onRemoveLockAdmin,
                            destructive = true,
                            testTag = "remove_lock_admin_button"
                        )
                    } else {
                        ActionSettingRow(
                            icon = Icons.Rounded.Lock,
                            title = stringResource(R.string.settings_lock_screen_flip),
                            subtitle = stringResource(R.string.settings_lock_screen_flip_needs_admin),
                            actionLabel = stringResource(R.string.action_enable_admin),
                            onAction = onEnableLockAdmin,
                            testTag = "enable_lock_admin_button"
                        )
                    }
                    GroupDivider()
                    ToggleSettingRow(
                        icon = Icons.Rounded.NearMe,
                        title = stringResource(R.string.settings_proximity_check),
                        subtitle = stringResource(R.string.settings_proximity_check_desc),
                        checked = settings.proximityCheckEnabled,
                        enabled = uiState.sensorReading.hasProximity,
                        onCheckedChange = onSetProximityCheck,
                        testTag = "switch_proximity_check"
                    )
                    GroupDivider()
                    ChipOptionRow(
                        title = stringResource(R.string.settings_grace_period),
                        subtitle = stringResource(R.string.settings_grace_period_desc),
                        options = GRACE_OPTIONS,
                        selected = settings.gracePeriodSeconds,
                        labelFor = { if (it == 0) stringResource(R.string.settings_grace_strict) else "${it}s" },
                        onSelect = onSetGracePeriod,
                        testTagPrefix = "grace_chip"
                    )
                    GroupDivider()
                    LiveTiltMonitorRow(reading = uiState.sensorReading)
                }
            }

            item(key = "feedback_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_feedback)) {
                    ToggleSettingRow(
                        icon = Icons.Outlined.Vibration,
                        title = stringResource(R.string.settings_haptics),
                        subtitle = stringResource(R.string.settings_haptics_desc),
                        checked = settings.hapticsEnabled,
                        onCheckedChange = onSetHaptics,
                        testTag = "switch_haptics"
                    )
                    GroupDivider()
                    ToggleSettingRow(
                        icon = Icons.Outlined.MusicNote,
                        title = stringResource(R.string.settings_chime),
                        subtitle = stringResource(R.string.settings_chime_desc),
                        checked = settings.chimeEnabled,
                        onCheckedChange = onSetChime,
                        testTag = "switch_chime"
                    )
                    GroupDivider()
                    ToggleSettingRow(
                        icon = Icons.Rounded.DarkMode,
                        title = stringResource(R.string.settings_zen_dim),
                        subtitle = stringResource(R.string.settings_zen_dim_desc),
                        checked = settings.zenDimEnabled,
                        onCheckedChange = onSetZenDim,
                        testTag = "switch_zen_dim"
                    )
                    GroupDivider()
                    if (uiState.hasDndAccess) {
                        ToggleSettingRow(
                            icon = Icons.Outlined.DoNotDisturbOn,
                            title = stringResource(R.string.settings_auto_dnd),
                            subtitle = stringResource(R.string.settings_auto_dnd_granted),
                            checked = settings.autoDndEnabled,
                            onCheckedChange = onSetAutoDnd,
                            testTag = "switch_auto_dnd"
                        )
                    } else {
                        ActionSettingRow(
                            icon = Icons.Outlined.DoNotDisturbOn,
                            title = stringResource(R.string.settings_auto_dnd),
                            subtitle = stringResource(R.string.settings_auto_dnd_needed),
                            actionLabel = stringResource(R.string.action_grant_dnd),
                            onAction = onOpenDndSettings,
                            testTag = "grant_dnd_button"
                        )
                    }
                    GroupDivider()
                    ToggleSettingRow(
                        icon = Icons.Outlined.Notifications,
                        title = stringResource(R.string.settings_notifications),
                        subtitle = stringResource(R.string.settings_notifications_desc),
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enable ->
                            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) onSetNotifications(true)
                                else notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onSetNotifications(enable)
                            }
                        },
                        testTag = "switch_notifications"
                    )
                }
            }

            item(key = "appearance_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_appearance)) {
                    ChipOptionRow(
                        title = stringResource(R.string.settings_default_duration),
                        options = DEFAULT_DURATION_OPTIONS,
                        selected = settings.defaultDurationMinutes,
                        labelFor = { "${it}m" },
                        onSelect = onSetDefaultDuration,
                        testTagPrefix = "default_duration_chip"
                    )
                    GroupDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_theme_mode),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = {
                                        Text(
                                            text = stringResource(mode.labelRes),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            item(key = "privacy_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_privacy)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_privacy_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_privacy_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.label_version_format, com.example.BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item(key = "data_section") {
                SettingsGroupCard(title = stringResource(R.string.settings_section_data)) {
                    ActionSettingRow(
                        icon = Icons.Outlined.DeleteSweep,
                        title = stringResource(R.string.settings_clear_history),
                        subtitle = stringResource(R.string.settings_clear_history_desc),
                        actionLabel = stringResource(R.string.action_clear),
                        onAction = onRequestClearHistory,
                        destructive = true,
                        testTag = "clear_history_button"
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (uiState.showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = onDismissClearHistory,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.dialog_clear_title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = stringResource(R.string.dialog_clear_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmClearHistory,
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissClearHistory,
                    modifier = Modifier.testTag("cancel_clear_history_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun ChipOptionRow(
    title: String,
    options: List<Int>,
    selected: Int,
    labelFor: @Composable (Int) -> String,
    onSelect: (Int) -> Unit,
    testTagPrefix: String,
    subtitle: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            options.forEach { value ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = {
                        Text(
                            text = labelFor(value),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("${testTagPrefix}_$value")
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun ToggleSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onBackground
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ActionSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String,
    destructive: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(
            onClick = onAction,
            shape = CircleShape,
            modifier = Modifier.testTag(testTag)
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun LiveTiltMonitorRow(reading: SensorReading) {
    val accent = if (reading.isFaceDown) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    val angleDeg = Math.toDegrees(atan2(reading.y.toDouble(), reading.z.toDouble())).toFloat()

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Sensors,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.settings_sensor_readout),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(2.dp))
            val readout = if (reading.hasAccelerometer) {
                "Z ${"%.1f".format(reading.z)} m/s² · ${if (reading.isFaceDown) stringResource(R.string.sensor_status_face_down) else stringResource(R.string.sensor_status_ready)}"
            } else {
                stringResource(R.string.settings_sensor_unavailable_desc)
            }
            Text(
                text = readout,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Canvas(modifier = Modifier.size(44.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = track, radius = size.minDimension * 0.46f)
            rotate(degrees = angleDeg.coerceIn(-180f, 180f), pivot = center) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(center.x - 14.dp.toPx(), center.y - 3.dp.toPx()),
                    size = Size(28.dp.toPx(), 6.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddOnlyRuleInputBlock(
    title: String,
    note: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    onAdd: () -> Unit,
    items: List<String>,
    inputTestTag: String,
    buttonTestTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                placeholder = {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag(inputTestTag)
            )
            Button(
                onClick = onAdd,
                enabled = value.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(buttonTestTag)
            ) {
                Text(
                    text = stringResource(R.string.action_add),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        if (items.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items.forEach { entry ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = entry,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        }
    }
}
