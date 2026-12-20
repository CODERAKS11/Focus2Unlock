package com.example

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.blocker.FocusDeviceAdminReceiver
import com.example.blocker.PermissionHelper
import com.example.blocker.SafeDnsVpnService
import com.example.blocker.WebFilterAccessibilityService
import com.example.ui.AppDestination
import com.example.ui.FocusEvent
import com.example.ui.FocusViewModel
import com.example.ui.components.BlockedAppsSheet
import com.example.ui.components.DisclosureSheet
import com.example.ui.components.DurationPickerSheet
import com.example.ui.screens.AdultFilterScreen
import com.example.ui.screens.FocusScreen
import com.example.ui.screens.JournalScreen
import com.example.ui.screens.OnboardingFlow
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ZenFocusOverlay
import com.example.ui.theme.FaceDownTheme
import com.example.widget.WidgetUpdater

class MainActivity : ComponentActivity() {

    private val viewModel: FocusViewModel by viewModels {
        val app = application as FaceDownApp
        FocusViewModel.Factory(
            application = app,
            focusRepository = app.focusRepository,
            preferencesRepository = app.preferencesRepository,
            activeSessionStore = app.activeSessionStore,
            sensorMonitor = app.flipSensorMonitor,
            feedbackManager = app.feedbackManager,
            rewardedAdManager = app.rewardedAdManager
        )
    }

    private var requestedTabState = mutableStateOf<AppDestination?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveTargetTab(intent)?.let { requestedTabState.value = it }
        intent.getStringExtra(EXTRA_WEB_BLOCKED_REASON)?.let { reason ->
            viewModel.notifyWebBlockedRedirect(reason)
        }
    }

    private fun resolveTargetTab(intent: Intent?): AppDestination? {
        return when (intent?.getStringExtra(EXTRA_OPEN_TAB)) {
            TAB_FOCUS -> AppDestination.FOCUS
            TAB_JOURNAL -> AppDestination.JOURNAL
            TAB_SETTINGS -> AppDestination.SETTINGS
            else -> null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialTab = resolveTargetTab(intent) ?: AppDestination.FOCUS
        if (savedInstanceState == null) {
            intent?.getStringExtra(EXTRA_WEB_BLOCKED_REASON)?.let { reason ->
                viewModel.notifyWebBlockedRedirect(reason)
            }
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current
            val context = LocalContext.current
            val snackbarHostState = remember { SnackbarHostState() }
            var currentTab by rememberSaveable { mutableStateOf(initialTab) }
            val deepLinkTab by requestedTabState

            val vpnPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    SafeDnsVpnService.start(context)
                    viewModel.notifyDnsVpnEnabled()
                } else {
                    viewModel.notifyDnsVpnDenied()
                }
            }

            LaunchedEffect(deepLinkTab) {
                deepLinkTab?.let {
                    currentTab = it
                    requestedTabState.value = null
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            viewModel.startSensorListening()
                            (application as FaceDownApp).rewardedAdManager.loadAd()
                        }
                        Lifecycle.Event.ON_PAUSE -> viewModel.stopSensorListening()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            DisposableEffect(
                uiState.isSessionActive,
                uiState.isZenOverlayVisible,
                uiState.isDisplayBlackedOut,
                uiState.settings.zenDimEnabled
            ) {
                val lp = window.attributes
                // Clear FLAG_KEEP_SCREEN_ON whenever display blackout is active so the hardware panel can sleep & turn off.
                if (uiState.isSessionActive && uiState.settings.zenDimEnabled && !uiState.isDisplayBlackedOut) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                lp.screenBrightness = when {
                    uiState.isDisplayBlackedOut -> 0.0f
                    uiState.isZenOverlayVisible -> 0.08f
                    else -> android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                window.attributes = lp
                onDispose {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val resetLp = window.attributes
                    resetLp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    window.attributes = resetLp
                }
            }

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is FocusEvent.ShowSnackbar -> {
                            snackbarHostState.showSnackbar(
                                message = context.getString(event.messageRes),
                                duration = SnackbarDuration.Short
                            )
                        }
                    }
                }
            }

            BackHandler(enabled = uiState.isZenOverlayVisible) {
                viewModel.exitZenOverlay()
            }
            BackHandler(enabled = !uiState.isZenOverlayVisible && !uiState.showAdultFilterScreen && currentTab != AppDestination.FOCUS) {
                currentTab = AppDestination.FOCUS
            }

            FaceDownTheme(themeMode = uiState.settings.themeMode) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        bottomBar = {
                            if (!useRail && !uiState.isZenOverlayVisible) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    windowInsets = WindowInsets.navigationBars,
                                    tonalElevation = 0.dp
                                ) {
                                    AppDestination.entries.forEach { destination ->
                                        val selected = currentTab == destination
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { currentTab = destination },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                                    contentDescription = stringResource(destination.labelRes)
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = stringResource(destination.labelRes),
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            modifier = Modifier.testTag(destination.testTag)
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useRail && !uiState.isZenOverlayVisible) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    AppDestination.entries.forEach { destination ->
                                        val selected = currentTab == destination
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { currentTab = destination },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                                    contentDescription = stringResource(destination.labelRes)
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = stringResource(destination.labelRes),
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                            modifier = Modifier.testTag(destination.testTag)
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                Crossfade(
                                    targetState = currentTab,
                                    label = "tab_crossfade"
                                ) { destination ->
                                    when (destination) {
                                        AppDestination.FOCUS -> FocusScreen(
                                            uiState = uiState,
                                            onSelectTag = viewModel::selectTag,
                                            onSelectDuration = viewModel::selectDuration,
                                            onOpenDurationSheet = viewModel::openDurationSheet,
                                            onStartManual = viewModel::onStartFocusClicked,
                                            onStartFlippedZen = { viewModel.startSession(byFlip = true) },
                                            onPause = viewModel::pauseSession,
                                            onResume = viewModel::resumeSession,
                                            onCancelWaitingForFlip = { viewModel.cancelWaitingForFlip(timedOut = false) },
                                            onKeepFocusingFromLift = viewModel::keepFocusingFromLift,
                                            onRequestEndEarly = viewModel::requestEndEarly,
                                            onConfirmEndEarly = viewModel::finishSessionEarly,
                                            onDismissEndEarly = viewModel::dismissEndEarlyDialog,
                                            onEnterZenOverlay = viewModel::enterZenOverlay,
                                            onResetAfterComplete = viewModel::resetAfterComplete,
                                            onOpenGuide = viewModel::openGuideSheet,
                                            onUseReward = viewModel::startRewardPass,
                                            onLockNow = viewModel::endRewardNow,
                                            onOpenLockSetup = viewModel::openDisclosureSheet
                                        )

                                        AppDestination.JOURNAL -> JournalScreen(
                                            sessions = uiState.sessions,
                                            stats = uiState.stats
                                        )

                                        AppDestination.SETTINGS -> SettingsScreen(
                                            uiState = uiState,
                                            onSetMaxCumulativeReward = viewModel::setMaxCumulativeReward,
                                            onSetRequiredFocus = viewModel::setRequiredFocus,
                                            onSetRewardRatioDenominator = viewModel::setRewardRatioDenominator,
                                            onSetMaxRewardPerPass = viewModel::setMaxRewardPerPass,
                                            onSetMaxRewardPerDay = viewModel::setMaxRewardPerDay,
                                            onSetStrictRuleGuard = viewModel::setStrictRuleGuard,
                                            onOpenBlockedApps = viewModel::openBlockedAppsSheet,
                                            onOpenDisclosure = viewModel::openDisclosureSheet,
                                            onOpenAdultFilterScreen = viewModel::openAdultFilterScreen,
                                            onWatchAdForReward = {
                                                if (uiState.isSessionActive) return@SettingsScreen
                                                val cycle = uiState.currentCycle
                                                val bankedSec = if (cycle != null) {
                                                    (cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds).coerceAtLeast(0)
                                                } else 0
                                                val remainingDailySec = (uiState.settings.maxRewardPerDayMinutes * 60 - uiState.rewardUsedTodaySeconds).coerceAtLeast(0)
                                                val maxBankSec = (uiState.settings.maxCumulativeRewardMinutes * 60).coerceAtLeast(60)
                                                if (bankedSec >= maxBankSec || bankedSec >= remainingDailySec) {
                                                    viewModel.notifyAdBankFull()
                                                } else {
                                                    (application as FaceDownApp).rewardedAdManager.showAd(
                                                        activity = this@MainActivity,
                                                        onRewardEarned = viewModel::grantAdReward,
                                                        onLoading = viewModel::notifyAdLoading,
                                                        onUnavailable = viewModel::notifyAdUnavailable
                                                    )
                                                }
                                            },
                                            onPinStreakWidget = {
                                                viewModel.notifyWidgetPinResult(WidgetUpdater.requestPinStreakWidget(context))
                                            },
                                            onPinTodayWidget = {
                                                viewModel.notifyWidgetPinResult(WidgetUpdater.requestPinFocusedTodayWidget(context))
                                            },
                                            onSetFlipToStart = viewModel::setFlipToStart,
                                            onSetLockScreenOnFlip = viewModel::setLockScreenOnFlip,
                                            onEnableLockAdmin = {
                                                runCatching { startActivity(FocusDeviceAdminReceiver.createEnableIntent(context)) }
                                            },
                                            onRemoveLockAdmin = viewModel::removeLockAdminPermission,
                                            onSetProximityCheck = viewModel::setProximityCheck,
                                            onSetGracePeriod = viewModel::setGracePeriodSeconds,
                                            onSetHaptics = viewModel::setHaptics,
                                            onSetChime = viewModel::setChime,
                                            onSetZenDim = viewModel::setZenDim,
                                            onSetAutoDnd = viewModel::setAutoDnd,
                                            onOpenDndSettings = {
                                                val app = application as FaceDownApp
                                                runCatching { startActivity(app.feedbackManager.createDndSettingsIntent()) }
                                            },
                                            onSetNotifications = viewModel::setNotifications,
                                            onNotificationsDenied = viewModel::notifyNotificationsDenied,
                                            onSetContinueAfterTarget = viewModel::setContinueAfterTarget,
                                            onSetDefaultDuration = viewModel::setDefaultDuration,
                                            onSetThemeMode = viewModel::setThemeMode
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = uiState.showAdultFilterScreen,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AdultFilterScreen(
                            uiState = uiState,
                            onBack = viewModel::closeAdultFilterScreen,
                            onEnableDnsVpn = viewModel::openDnsVpnDisclosure,
                            onOpenWebFilterDisclosure = viewModel::openWebFilterDisclosure,
                            onOpenNetworkSettings = {
                                runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                            },
                            onDnsCopied = viewModel::notifyDnsCopied,
                            onAddBlockedSite = viewModel::addCustomBlockedSite,
                            onAddBlockedKeyword = viewModel::addCustomBlockedKeyword
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.isZenOverlayVisible,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        ZenFocusOverlay(
                            uiState = uiState,
                            onReveal = viewModel::exitZenOverlay
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.showGuideSheet,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        OnboardingFlow(
                            uiState = uiState,
                            isInitialSetup = uiState.isInitialSetupFlow,
                            onSetMaxCumulativeReward = viewModel::setMaxCumulativeReward,
                            onSetRewardRatioDenominator = viewModel::setRewardRatioDenominator,
                            onOpenBlockedApps = viewModel::openBlockedAppsSheet,
                            onGrantUsageStats = {
                                runCatching { startActivity(PermissionHelper.createUsageAccessIntent()) }
                            },
                            onGrantOverlay = {
                                runCatching { startActivity(PermissionHelper.createOverlaySettingsIntent(context)) }
                            },
                            onEnableLockAdmin = {
                                runCatching { startActivity(FocusDeviceAdminReceiver.createEnableIntent(context)) }
                            },
                            onGrantWebFilter = viewModel::openWebFilterDisclosure,
                            onSetNotifications = viewModel::setNotifications,
                            onNotificationsDenied = viewModel::notifyNotificationsDenied,
                            onFinish = viewModel::dismissGuideSheet
                        )
                    }

                    if (uiState.showDisclosureSheet) {
                        DisclosureSheet(
                            hasUsageStats = uiState.hasUsageStatsAccess,
                            hasOverlay = uiState.hasOverlayPermission,
                            onGrantUsageStats = {
                                runCatching { startActivity(PermissionHelper.createUsageAccessIntent()) }
                            },
                            onGrantOverlay = {
                                runCatching { startActivity(PermissionHelper.createOverlaySettingsIntent(context)) }
                            },
                            onDismiss = viewModel::dismissDisclosureSheet
                        )
                    }

                    if (uiState.showBlockedAppsSheet) {
                        BlockedAppsSheet(
                            installedApps = uiState.installedApps,
                            isRuleGuardLocked = uiState.isRuleGuardLocked && !uiState.isInitialSetupFlow,
                            onToggleApp = viewModel::toggleBlockedApp,
                            onDismiss = viewModel::dismissBlockedAppsSheet
                        )
                    }

                    if (uiState.showDnsVpnDisclosureDialog) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = viewModel::dismissDnsVpnDisclosure,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            title = {
                                Text(
                                    text = stringResource(R.string.adult_filter_dns_disclosure_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            text = {
                                Text(
                                    text = stringResource(R.string.adult_filter_dns_disclosure_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        viewModel.dismissDnsVpnDisclosure()
                                        val prepareIntent = runCatching { VpnService.prepare(context) }.getOrNull()
                                        if (prepareIntent != null) {
                                            runCatching { vpnPermissionLauncher.launch(prepareIntent) }
                                        } else {
                                            SafeDnsVpnService.start(context)
                                            viewModel.notifyDnsVpnEnabled()
                                        }
                                    },
                                    modifier = Modifier.testTag("confirm_dns_vpn_disclosure_button")
                                ) {
                                    Text(stringResource(R.string.action_continue))
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = viewModel::dismissDnsVpnDisclosure
                                ) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        )
                    }

                    if (uiState.showWebFilterDisclosureDialog) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = viewModel::dismissWebFilterDisclosure,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            title = {
                                Text(
                                    text = stringResource(R.string.web_filter_disclosure_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                            },
                            text = {
                                Text(
                                    text = stringResource(R.string.web_filter_disclosure_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    onClick = {
                                        viewModel.dismissWebFilterDisclosure()
                                        runCatching {
                                            startActivity(WebFilterAccessibilityService.createAccessibilitySettingsIntent())
                                        }
                                    },
                                    modifier = Modifier.testTag("confirm_web_filter_disclosure_button")
                                ) {
                                    Text(stringResource(R.string.action_continue))
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = viewModel::dismissWebFilterDisclosure
                                ) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        )
                    }

                    if (uiState.showDurationSheet) {
                        DurationPickerSheet(
                            initialMinutes = uiState.selectedDurationMinutes,
                            onConfirm = viewModel::selectDuration,
                            onDismiss = viewModel::dismissDurationSheet
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_WEB_BLOCKED_REASON = "extra_web_blocked_reason"
        const val TAB_FOCUS = "focus"
        const val TAB_JOURNAL = "journal"
        const val TAB_SETTINGS = "settings"
    }
}
