package com.example

import android.app.Application
import com.example.data.ActiveSessionStore
import com.example.data.AppDatabase
import com.example.data.FocusRepository
import com.example.data.UserPreferencesRepository
import com.example.sensor.FeedbackManager
import com.example.sensor.FlipSensorMonitor
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FaceDownApp : Application() {
    lateinit var focusRepository: FocusRepository
        private set
    lateinit var preferencesRepository: UserPreferencesRepository
        private set
    lateinit var activeSessionStore: ActiveSessionStore
        private set
    lateinit var flipSensorMonitor: FlipSensorMonitor
        private set
    lateinit var feedbackManager: FeedbackManager
        private set

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getInstance(this)
        focusRepository = FocusRepository(
            dao = db.focusSessionDao(),
            cycleDao = db.blockCycleDao(),
            blockedAppDao = db.blockedAppDao()
        )
        preferencesRepository = UserPreferencesRepository(this)
        activeSessionStore = ActiveSessionStore(this)
        flipSensorMonitor = FlipSensorMonitor(this)
        feedbackManager = FeedbackManager(this).also {
            it.createNotificationChannel()
        }
        WidgetUpdater.scheduleMidnightRefresh(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                val hasBlocked = focusRepository.getActiveBlockedAppsOnce().isNotEmpty()
                if (hasBlocked && com.example.blocker.PermissionHelper.hasUsageStatsAccess(this@FaceDownApp)) {
                    com.example.blocker.AppLockMonitorService.sync(this@FaceDownApp, shouldRun = true)
                }
            }
        }
    }
}
