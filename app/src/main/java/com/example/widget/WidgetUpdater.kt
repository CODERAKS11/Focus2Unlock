package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.AppDatabase
import com.example.data.CycleAndRewardEngine
import com.example.data.FocusRepository
import com.example.data.UserPreferencesRepository
import com.example.data.WidgetSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object WidgetUpdater {

    private const val MIDNIGHT_WORK_NAME = "facedown_midnight_widget_refresh"

    suspend fun loadSnapshot(context: Context): WidgetSnapshot = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(context)
        val repo = FocusRepository(
            dao = db.focusSessionDao(),
            cycleDao = db.blockCycleDao(),
            blockedAppDao = db.blockedAppDao()
        )
        val prefs = UserPreferencesRepository(context)
        val settings = prefs.getSettingsOnce()
        val sessions = repo.getAllSessionsOnce()
        val cycle = repo.ensureCurrentCycle(settings)
        CycleAndRewardEngine.computeWidgetSnapshot(sessions, cycle, settings)
    }

    suspend fun refreshAll(context: Context) {
        runCatching {
            StreakWidget().updateAll(context)
            FocusedTodayWidget().updateAll(context)
        }
    }

    fun scheduleMidnightRefresh(context: Context) {
        val now = System.currentTimeMillis()
        val delayMs = (CycleAndRewardEngine.nextMidnightMillis(now) - now + 2_000L).coerceAtLeast(60_000L)
        val request = OneTimeWorkRequestBuilder<MidnightWidgetWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                MIDNIGHT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun requestPinStreakWidget(context: Context): Boolean =
        requestPin(context, StreakWidgetReceiver::class.java)

    fun requestPinFocusedTodayWidget(context: Context): Boolean =
        requestPin(context, FocusedTodayWidgetReceiver::class.java)

    private fun requestPin(context: Context, receiverClass: Class<*>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val awm = AppWidgetManager.getInstance(context) ?: return false
        if (!awm.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, receiverClass)
        return awm.requestPinAppWidget(provider, null, null)
    }
}

class MidnightWidgetWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        // Trigger daily 24:00 reward bank reconciliation and reset daily counters.
        WidgetUpdater.loadSnapshot(applicationContext)
        WidgetUpdater.refreshAll(applicationContext)
        WidgetUpdater.scheduleMidnightRefresh(applicationContext)
        return Result.success()
    }
}
