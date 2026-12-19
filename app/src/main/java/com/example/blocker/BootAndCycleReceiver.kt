package com.example.blocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.FaceDownApp
import com.example.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootAndCycleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            runCatching {
                val app = context.applicationContext as FaceDownApp
                val settings = app.preferencesRepository.getSettingsOnce()
                app.focusRepository.ensureCurrentCycle(settings)
                val hasBlocked = app.focusRepository.getActiveBlockedAppsOnce().isNotEmpty()
                if (hasBlocked && PermissionHelper.hasUsageStatsAccess(context)) {
                    AppLockMonitorService.sync(context, shouldRun = true)
                }
                WidgetUpdater.scheduleMidnightRefresh(context)
                WidgetUpdater.refreshAll(context)
            }
            pendingResult.finish()
        }
    }
}
