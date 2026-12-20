package com.example.blocker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.FaceDownApp
import com.example.MainActivity
import com.example.R
import com.example.data.BlockCycleEntity
import com.example.data.CycleAndRewardEngine
import com.example.data.SocialAppCatalog
import com.example.data.UserSettings
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Play-Policy-compliant foreground monitor using UsageStatsManager (no AccessibilityService)
 * and instant TYPE_APPLICATION_OVERLAY shield (when granted) with Activity fallback.
 *
 * Behavior:
 * - During active focus session: STRICTLY blocks all restricted apps (never spends reward).
 * - Outside focus session: auto-deducts real seconds from today's accumulated reward bank
 *   while a restricted app is in the foreground; immediately blocks once balance reaches 00:00.
 * - Daily reset at 24:00 local midnight clears any unused reward time automatically.
 */
class AppLockMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var monitorJob: Job? = null

    private var lastDetectedPackage: String? = null
    private var lastShieldLaunchMillis: Long = 0L
    private var lastTickElapsedMs: Long = 0L
    private var rewardUsageAccumMs: Long = 0L
    private var warningSentForDayMillis: Long = -1L

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayTitleView: TextView? = null
    private var overlayBadgeView: TextView? = null
    private var overlaySubtitleView: TextView? = null
    private var overlayMetaView: TextView? = null
    private var isOverlayShowing: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        ensureChannel()
        // Promote immediately on creation so rapid stop/recreate signals can never trip the 5s FGS timeout.
        promoteToForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always satisfy startForeground() contract BEFORE checking ACTION_STOP or pendingStop.
        val inForeground = promoteToForeground()

        if (intent?.action == ACTION_STOP || pendingStop) {
            pendingStop = false
            removeOverlayShield()
            if (inForeground) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            }
            isServiceRunning = false
            isStartingForeground = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (!inForeground) {
            isServiceRunning = false
            isStartingForeground = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (monitorJob?.isActive != true) {
            lastTickElapsedMs = SystemClock.elapsedRealtime()
            monitorJob = serviceScope.launch { runMonitorLoop() }
        }
        return START_STICKY
    }

    private fun promoteToForeground(): Boolean {
        if (isServiceRunning) return true
        val initialNotification = buildNotification(
            title = getString(R.string.monitor_locked_title),
            text = getString(R.string.monitor_locked_body)
        )
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
            true
        }.getOrElse { err ->
            android.util.Log.e("AppLockMonitorService", "startForeground failed", err)
            false
        }
        if (ok) {
            isServiceRunning = true
            isStartingForeground = false
        }
        return ok
    }

    private suspend fun runMonitorLoop() {
        val app = application as FaceDownApp
        val repo = app.focusRepository
        val prefs = app.preferencesRepository
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        var tickCount = 0
        while (true) {
            try {
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val deltaMs = (nowElapsed - lastTickElapsedMs).coerceIn(0L, 2_000L)
            lastTickElapsedMs = nowElapsed

            val settings = prefs.getSettingsOnce()
            val previousCycle = repo.getLatestCycleOnce()
            var cycle = repo.ensureCurrentCycle(settings, nowWall) { consumed ->
                prefs.addRewardUsedTodaySeconds(consumed, nowWall)
            }
            val usedTodaySec = prefs.getRewardUsedTodaySeconds(nowWall)

            if (previousCycle?.stateName != cycle.stateName || previousCycle?.id != cycle.id) {
                WidgetUpdater.refreshAll(this)
            }

            val blockedApps = repo.getActiveBlockedAppsOnce()
            val blockedPackages = blockedApps.map { it.packageName }.toSet()
            val activeFocus = app.activeSessionStore.getOnce()
            val isFocusingNow = activeFocus.isActive && !activeFocus.isPaused &&
                (activeFocus.endAtMillis > nowWall || settings.continueAfterTargetEnabled)

            // Stop quietly only if no blocked apps AND no active focus session running in background.
            if (blockedPackages.isEmpty() && !activeFocus.isActive) {
                removeOverlayShield()
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                isServiceRunning = false
                isStartingForeground = false
                stopSelf()
                return
            }

            // Detect current foreground app rapidly (300ms poll)
            var currentPkg: String? = null
            if (PermissionHelper.hasUsageStatsAccess(this) && blockedPackages.isNotEmpty()) {
                val detected = queryForegroundPackage(nowWall)
                if (detected != null) {
                    lastDetectedPackage = detected
                }
                currentPkg = lastDetectedPackage
            }

            // Ignore our own overlay / app as a "restricted app"
            val inRestrictedApp = currentPkg != null &&
                currentPkg != packageName &&
                blockedPackages.contains(currentPkg)

            val bankedSec = CycleAndRewardEngine.availableRewardSeconds(cycle)
            val remainingDailySec = (settings.maxRewardPerDayMinutes.coerceIn(1, 240) * 60 - usedTodaySec)
                .coerceAtLeast(0)
            val usableRewardSec = minOf(bankedSec, remainingDailySec)

            if (isFocusingNow) {
                // During focus: NEVER spend rewards; strictly block any restricted app immediately.
                rewardUsageAccumMs = 0L
                if (tickCount % 3 == 0) {
                    val isOvertimeNow = nowWall >= activeFocus.endAtMillis
                    val notifTitle = if (isOvertimeNow) {
                        val overSec = ((nowWall - activeFocus.endAtMillis) / 1000L).coerceAtLeast(0L)
                        getString(R.string.monitor_focus_overtime_title, formatMmSs(overSec))
                    } else {
                        val leftSec = ((activeFocus.endAtMillis - nowWall) / 1000L).coerceAtLeast(0L)
                        getString(R.string.monitor_focus_running_title, formatMmSs(leftSec))
                    }
                    val notifBody = getString(
                        if (isOvertimeNow) R.string.monitor_focus_overtime_body else R.string.monitor_focus_running_body
                    )
                    nm.notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            title = notifTitle,
                            text = notifBody
                        )
                    )
                }

                if (inRestrictedApp && currentPkg != null) {
                    showBlockShield(
                        blockedPackage = currentPkg,
                        cycle = cycle,
                        settings = settings,
                        usableRewardSec = usableRewardSec,
                        isFocusingNow = true
                    )
                } else {
                    removeOverlayShield()
                }
            } else if (inRestrictedApp && currentPkg != null) {
                // Outside focus, inside restricted app: auto-deduct reward time second-by-second!
                if (usableRewardSec > 0) {
                    removeOverlayShield()
                    rewardUsageAccumMs += deltaMs
                    if (rewardUsageAccumMs >= 1_000L) {
                        val wholeSec = (rewardUsageAccumMs / 1_000L).toInt()
                        rewardUsageAccumMs -= wholeSec * 1_000L
                        val (updated, deducted) = CycleAndRewardEngine.consumeRewardSeconds(cycle, wholeSec)
                        if (deducted > 0) {
                            repo.updateCycle(updated)
                            prefs.addRewardUsedTodaySeconds(deducted, nowWall)
                            cycle = updated
                            val leftAfter = CycleAndRewardEngine.availableRewardSeconds(updated)
                            val dailyAfter = (settings.maxRewardPerDayMinutes.coerceIn(1, 240) * 60 - (usedTodaySec + deducted))
                                .coerceAtLeast(0)
                            val effectiveAfter = minOf(leftAfter, dailyAfter)

                            if (effectiveAfter in 1..60 && warningSentForDayMillis != cycle.windowStartMillis) {
                                warningSentForDayMillis = cycle.windowStartMillis
                                if (settings.hapticsEnabled) app.feedbackManager.vibrateWarning()
                                nm.notify(
                                    WARNING_NOTIFICATION_ID,
                                    buildNotification(
                                        title = getString(R.string.monitor_warning_title),
                                        text = getString(R.string.monitor_warning_body),
                                        ongoing = false
                                    )
                                )
                            }

                            val appLabel = SocialAppCatalog.resolveAppLabel(this, currentPkg)
                            nm.notify(
                                NOTIFICATION_ID,
                                buildNotification(
                                    title = getString(R.string.monitor_reward_title, appLabel, formatMmSs(effectiveAfter.toLong())),
                                    text = getString(R.string.monitor_reward_body)
                                )
                            )

                            if (effectiveAfter <= 0) {
                                if (settings.hapticsEnabled) app.feedbackManager.vibrateWarning()
                                WidgetUpdater.refreshAll(this)
                                showBlockShield(
                                    blockedPackage = currentPkg,
                                    cycle = updated,
                                    settings = settings,
                                    usableRewardSec = 0,
                                    isFocusingNow = false
                                )
                            } else if (effectiveAfter % 15 == 0) {
                                WidgetUpdater.refreshAll(this)
                            }
                        }
                    }
                } else {
                    // Reward bank exhausted (00:00) or daily cap hit -> IMMEDIATELY lock app!
                    rewardUsageAccumMs = 0L
                    showBlockShield(
                        blockedPackage = currentPkg,
                        cycle = cycle,
                        settings = settings,
                        usableRewardSec = 0,
                        isFocusingNow = false
                    )
                }
            } else {
                // User is NOT in a restricted app -> pause reward deduction & remove overlay.
                rewardUsageAccumMs = 0L
                removeOverlayShield()
                if (tickCount % 16 == 0) {
                    if (usableRewardSec > 0) {
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                title = getString(R.string.monitor_reward_bank_title, formatMmSs(usableRewardSec.toLong())),
                                text = getString(R.string.monitor_reward_bank_body)
                            )
                        )
                    } else {
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                title = getString(R.string.monitor_locked_title),
                                text = getString(R.string.monitor_locked_body)
                            )
                        )
                    }
                }
            }

            tickCount++
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep monitoring safely even if a system service query throws transiently.
            }
            delay(300L)
        }
    }

    private fun queryForegroundPackage(nowMillis: Long): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val events = usm.queryEvents(nowMillis - 120_000L, nowMillis)
        val event = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.timeStamp >= latestTime) {
                val pkg = event.packageName
                // Ignore system overlay/UI flashes that would falsely pause reward tracking or hide shield.
                if (pkg != null && pkg != "com.android.systemui") {
                    latestTime = event.timeStamp
                    latestPkg = pkg
                }
            }
        }
        if (latestPkg != null) return latestPkg

        // Fallback when user has stayed inside the same app for > 2 minutes.
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, nowMillis - 3_600_000L, nowMillis)
        }.getOrNull() ?: return null
        return stats.maxByOrNull { it.lastTimeUsed }?.packageName
    }

    private fun showBlockShield(
        blockedPackage: String,
        cycle: BlockCycleEntity,
        settings: UserSettings,
        usableRewardSec: Int,
        isFocusingNow: Boolean
    ) {
        val appLabel = SocialAppCatalog.resolveAppLabel(this, blockedPackage)
        if (PermissionHelper.hasOverlayPermission(this)) {
            showOrUpdateOverlayShield(
                appLabel = appLabel,
                usableRewardSec = usableRewardSec,
                maxCumulativeMin = settings.maxCumulativeRewardMinutes,
                ratioDenominator = settings.rewardRatioDenominator,
                isFocusingNow = isFocusingNow
            )
            return
        }

        // Fallback if Display Over Other Apps permission hasn't been granted yet.
        val now = System.currentTimeMillis()
        if (now - lastShieldLaunchMillis > 450L) {
            lastShieldLaunchMillis = now
            val intent = Intent(this, LockShieldActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
                putExtra(LockShieldActivity.EXTRA_APP_LABEL, appLabel)
                putExtra(LockShieldActivity.EXTRA_BANKED_REWARD_SECONDS, usableRewardSec)
                putExtra(LockShieldActivity.EXTRA_MAX_CUMULATIVE_SECONDS, settings.maxCumulativeRewardMinutes * 60)
                putExtra(LockShieldActivity.EXTRA_RATIO_DENOMINATOR, settings.rewardRatioDenominator)
                putExtra(LockShieldActivity.EXTRA_IS_FOCUSING_NOW, isFocusingNow)
            }
            runCatching { startActivity(intent) }
        }
    }

    private fun showOrUpdateOverlayShield(
        appLabel: String,
        usableRewardSec: Int,
        maxCumulativeMin: Int,
        ratioDenominator: Int,
        isFocusingNow: Boolean
    ) {
        mainHandler.post {
            val wm = windowManager ?: return@post
            val badgeText = getString(if (isFocusingNow) R.string.shield_focus_badge else R.string.shield_strict_badge)
            val titleText = getString(R.string.shield_title, appLabel)
            val subtitleText = getString(if (isFocusingNow) R.string.shield_subtitle_focusing else R.string.shield_subtitle)
            val metaText = getString(
                R.string.shield_progress_label,
                formatMmSs(usableRewardSec.toLong()),
                maxCumulativeMin
            ) + "\n" + getString(R.string.shield_cycle_reset, "1/$ratioDenominator")

            if (overlayView == null) {
                overlayView = buildOverlayView(
                    badgeText = badgeText,
                    titleText = titleText,
                    subtitleText = subtitleText,
                    metaText = metaText
                )
            } else {
                overlayBadgeView?.text = badgeText
                overlayTitleView?.text = titleText
                overlaySubtitleView?.text = subtitleText
                overlayMetaView?.text = metaText
            }

            if (!isOverlayShowing && overlayView != null) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.OPAQUE
                ).apply {
                    gravity = Gravity.CENTER
                }
                runCatching {
                    wm.addView(overlayView, params)
                    isOverlayShowing = true
                }
            }
        }
    }

    private fun removeOverlayShield() {
        mainHandler.post {
            val view = overlayView
            if (isOverlayShowing && view != null) {
                runCatching { windowManager?.removeViewImmediate(view) }
                isOverlayShowing = false
            }
        }
    }

    private fun buildOverlayView(
        badgeText: String,
        titleText: String,
        subtitleText: String,
        metaText: String
    ): View {
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    returnToHome()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.parseColor("#0E0F12"))
            isFocusableInTouchMode = true
            requestFocus()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val padH = dp(28)
            setPadding(padH, dp(48), padH, dp(48))
        }

        val badge = TextView(this).apply {
            text = badgeText
            setTextColor(Color.parseColor("#FFDAD2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3A1D16"))
                cornerRadius = dp(50).toFloat()
                setStroke(dp(1), Color.parseColor("#66E06D53"))
            }
        }.also { overlayBadgeView = it }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_f2u)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
            }
        }

        val title = TextView(this).apply {
            text = titleText
            setTextColor(Color.parseColor("#F2EFEA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }.also { overlayTitleView = it }

        val subtitle = TextView(this).apply {
            text = subtitleText
            setTextColor(Color.parseColor("#A0A3AC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }.also { overlaySubtitleView = it }

        val metaCard = TextView(this).apply {
            text = metaText
            setTextColor(Color.parseColor("#F5A623"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1.1f)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#16181D"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#2E323C"))
            }
        }.also { overlayMetaView = it }

        val returnBtn = Button(this).apply {
            text = getString(R.string.action_return_to_focus)
            isAllCaps = false
            setTextColor(Color.parseColor("#1E1200"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(28), dp(14), dp(28), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5A623"))
                cornerRadius = dp(50).toFloat()
            }
            setOnClickListener { returnToFocusApp() }
        }

        fun addSpace(heightDp: Int) = col.addView(View(this), LinearLayout.LayoutParams(1, dp(heightDp)))

        col.addView(badge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(26)
        col.addView(icon, LinearLayout.LayoutParams(dp(92), dp(92)))
        addSpace(22)
        col.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(10)
        col.addView(subtitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(24)
        col.addView(metaCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(28)
        col.addView(returnBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)))

        root.addView(
            col,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.CENTER
            }
        )
        return root
    }

    private fun returnToFocusApp() {
        removeOverlayShield()
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_FOCUS)
        }
        runCatching { startActivity(openIntent) }
    }

    private fun returnToHome() {
        removeOverlayShield()
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(homeIntent) }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun formatMmSs(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        return "%02d:%02d".format(safe / 60L, safe % 60L)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.monitor_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.monitor_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String, ongoing: Boolean = true): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            201,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        removeOverlayShield()
        monitorJob?.cancel()
        serviceScope.cancel()
        isServiceRunning = false
        isStartingForeground = false
        pendingStop = false
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "facedown_lock_monitor"
        private const val NOTIFICATION_ID = 2001
        private const val WARNING_NOTIFICATION_ID = 2002
        private const val ACTION_STOP = "com.example.blocker.ACTION_STOP"

        @Volatile private var isServiceRunning: Boolean = false
        @Volatile private var isStartingForeground: Boolean = false
        @Volatile private var pendingStop: Boolean = false

        fun isRunning(): Boolean = isServiceRunning

        fun sync(context: Context, shouldRun: Boolean) {
            val intent = Intent(context, AppLockMonitorService::class.java)
            if (shouldRun) {
                pendingStop = false
                if (isServiceRunning || isStartingForeground) return
                isStartingForeground = true
                val started = runCatching {
                    ContextCompat.startForegroundService(context, intent)
                    true
                }.getOrDefault(false)
                if (!started) {
                    isStartingForeground = false
                }
            } else {
                if (isStartingForeground && !isServiceRunning) {
                    // Defer stop until onStartCommand completes startForeground() to avoid FGS timeout crash.
                    pendingStop = true
                    return
                }
                if (isServiceRunning) {
                    runCatching { context.stopService(intent) }
                }
            }
        }
    }
}
