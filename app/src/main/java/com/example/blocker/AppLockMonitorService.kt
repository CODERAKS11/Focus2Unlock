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
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.FaceDownApp
import com.example.MainActivity
import com.example.R
import com.example.data.BlockCycleEntity
import com.example.data.CycleState
import com.example.data.SocialAppCatalog
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Play-Policy-compliant background monitor using UsageStatsManager (no AccessibilityService)
 * to enforce recurring 2-hour social-app lock cycles and finite capped reward timers.
 */
class AppLockMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private var lastDetectedPackage: String? = null
    private var lastShieldLaunchMillis: Long = 0L
    private var warningSentForCycleId: Long = -1L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildNotification(
            title = getString(R.string.monitor_locked_title),
            text = getString(R.string.monitor_locked_body, 25)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch { runMonitorLoop() }
        }
        return START_STICKY
    }

    private suspend fun runMonitorLoop() {
        val app = application as FaceDownApp
        val repo = app.focusRepository
        val prefs = app.preferencesRepository
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        var tickCount = 0
        while (true) {
            val now = System.currentTimeMillis()
            val settings = prefs.getSettingsOnce()
            val previousCycle = repo.getLatestCycleOnce()
            val cycle = repo.ensureCurrentCycle(settings, now) { consumed ->
                prefs.addRewardUsedTodaySeconds(consumed, now)
            }

            if (previousCycle?.stateName != cycle.stateName || previousCycle?.id != cycle.id) {
                WidgetUpdater.refreshAll(this)
            }

            val blockedApps = repo.getActiveBlockedAppsOnce()
            val blockedPackages = blockedApps.map { it.packageName }.toSet()
            val activeFocus = app.activeSessionStore.getOnce()

            // Stop quietly only if no blocked apps AND no active focus session running in background.
            if (blockedPackages.isEmpty() && cycle.state != CycleState.REWARD_ACTIVE && !activeFocus.isActive) {
                stopSelf()
                return
            }

            if (activeFocus.isActive && !activeFocus.isPaused && activeFocus.endAtMillis > now) {
                val leftSec = ((activeFocus.endAtMillis - now) / 1000L).coerceAtLeast(0L)
                val mm = leftSec / 60L
                val ss = leftSec % 60L
                nm.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        title = getString(R.string.monitor_focus_running_title, "%02d:%02d".format(mm, ss)),
                        text = getString(R.string.monitor_focus_running_body)
                    )
                )
            } else if (cycle.state == CycleState.REWARD_ACTIVE && cycle.rewardEndsAtMillis > 0L) {
                val remainingSec = ((cycle.rewardEndsAtMillis - now) / 1000L).coerceAtLeast(0L)
                if (remainingSec in 1L..60L && warningSentForCycleId != cycle.id) {
                    warningSentForCycleId = cycle.id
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

                if (tickCount % 2 == 0) {
                    val mm = remainingSec / 60L
                    val ss = remainingSec % 60L
                    nm.notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            title = getString(R.string.monitor_reward_title, "%02d:%02d".format(mm, ss)),
                            text = getString(R.string.monitor_reward_body)
                        )
                    )
                }
            } else {
                // Cycle is LOCKED or REWARD_READY (reward not started yet -> still keep blocked apps locked until reward starts)
                val neededMin = ((cycle.requiredFocusSeconds - cycle.focusedSeconds) / 60)
                    .coerceAtLeast(0)
                if (tickCount % 10 == 0) {
                    nm.notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            title = getString(R.string.monitor_locked_title),
                            text = if (neededMin > 0) {
                                getString(R.string.monitor_locked_body, neededMin)
                            } else {
                                getString(R.string.cycle_banner_ready_title, ((cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds) / 60).coerceAtLeast(0))
                            }
                        )
                    )
                }
            }

            if (cycle.state != CycleState.REWARD_ACTIVE &&
                PermissionHelper.hasUsageStatsAccess(this) &&
                blockedPackages.isNotEmpty()
            ) {
                val foregroundPkg = queryForegroundPackage(now)
                if (foregroundPkg != null) {
                    lastDetectedPackage = foregroundPkg
                }
                val activePkg = lastDetectedPackage
                if (activePkg != null &&
                    activePkg != packageName &&
                    blockedPackages.contains(activePkg) &&
                    now - lastShieldLaunchMillis > 1600L
                ) {
                    lastShieldLaunchMillis = now
                    launchLockShield(activePkg, cycle, settings)
                }
            }

            tickCount++
            delay(1000L)
        }
    }

    private fun queryForegroundPackage(nowMillis: Long): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val events = usm.queryEvents(nowMillis - 5_000L, nowMillis)
        val event = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED && event.timeStamp >= latestTime) {
                latestTime = event.timeStamp
                latestPkg = event.packageName
            }
        }
        return latestPkg
    }

    private fun launchLockShield(
        blockedPackage: String,
        cycle: BlockCycleEntity,
        settings: com.example.data.UserSettings
    ) {
        val appLabel = SocialAppCatalog.resolveAppLabel(this, blockedPackage)
        val bankedSec = (cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds).coerceAtLeast(0)
        val intent = Intent(this, LockShieldActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(LockShieldActivity.EXTRA_APP_LABEL, appLabel)
            putExtra(LockShieldActivity.EXTRA_BANKED_REWARD_SECONDS, bankedSec)
            putExtra(LockShieldActivity.EXTRA_MAX_CUMULATIVE_SECONDS, settings.maxCumulativeRewardMinutes * 60)
            putExtra(LockShieldActivity.EXTRA_RATIO_DENOMINATOR, settings.rewardRatioDenominator)
        }
        runCatching { startActivity(intent) }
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
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "facedown_lock_monitor"
        private const val NOTIFICATION_ID = 2001
        private const val WARNING_NOTIFICATION_ID = 2002
        private const val ACTION_STOP = "com.example.blocker.ACTION_STOP"

        fun sync(context: Context, shouldRun: Boolean) {
            val intent = Intent(context, AppLockMonitorService::class.java)
            if (shouldRun) {
                runCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                context.stopService(intent)
            }
        }
    }
}
