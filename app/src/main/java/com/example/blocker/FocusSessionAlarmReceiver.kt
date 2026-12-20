package com.example.blocker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.FaceDownApp
import com.example.data.CycleAndRewardEngine
import com.example.data.FocusSessionEntity
import com.example.data.FocusStatus
import com.example.data.FocusTag
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Completes an active focus session accurately in the background even when the phone is locked
 * and the display is off (uses Play-policy-safe inexact setAndAllowWhileIdle, no SCHEDULE_EXACT_ALARM).
 */
class FocusSessionAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            runCatching {
                val app = context.applicationContext as FaceDownApp
                val active = app.activeSessionStore.getOnce()
                if (active.isActive && !active.isPaused && active.endAtMillis > 0L) {
                    val now = System.currentTimeMillis()
                    if (now + 1500L >= active.endAtMillis) {
                        val settings = app.preferencesRepository.getSettingsOnce()
                        if (settings.continueAfterTargetEnabled) {
                            return@launch
                        }
                        val cycle = app.focusRepository.ensureCurrentCycle(settings, now) { consumed ->
                            app.preferencesRepository.addRewardUsedTodaySeconds(consumed, now)
                        }
                        val usedToday = app.preferencesRepository.getRewardUsedTodaySeconds(now)
                        val updatedCycle = CycleAndRewardEngine.applyCompletedFocus(
                            cycle = cycle,
                            completedFocusSeconds = active.totalSeconds,
                            settings = settings,
                            rewardUsedTodaySeconds = usedToday
                        )
                        app.focusRepository.updateCycle(updatedCycle)
                        app.focusRepository.insert(
                            FocusSessionEntity(
                                tagName = active.tagName,
                                targetDurationSeconds = active.totalSeconds,
                                actualDurationSeconds = active.totalSeconds,
                                startedAtMillis = active.startedAtMillis,
                                endedAtMillis = active.endAtMillis,
                                statusName = FocusStatus.COMPLETED.name,
                                triggeredByFlip = active.triggeredByFlip,
                                cycleId = cycle.id
                            )
                        )
                        app.activeSessionStore.clear()
                        app.feedbackManager.exitFocusDnd()
                        if (settings.hapticsEnabled) app.feedbackManager.vibrateComplete()
                        if (settings.chimeEnabled) app.feedbackManager.playChime(isCompletion = true)
                        if (settings.notificationsEnabled) {
                            val tagLabel = context.getString(FocusTag.fromName(active.tagName).labelRes)
                            app.feedbackManager.showCompletionNotification(
                                durationMinutes = active.totalSeconds / 60,
                                tagLabel = tagLabel
                            )
                        }
                        WidgetUpdater.refreshAll(context)
                    }
                }
            }
            pending.finish()
        }
    }

    companion object {
        private const val REQUEST_CODE = 3007

        fun schedule(context: Context, endAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, FocusSessionAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAtMillis, pi)
            }
        }

        fun cancel(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, FocusSessionAlarmReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }
    }
}
