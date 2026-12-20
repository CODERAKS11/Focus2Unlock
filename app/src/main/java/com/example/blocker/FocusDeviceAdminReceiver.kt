package com.example.blocker

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.example.R

/**
 * Opt-in, least-privilege Device Admin receiver used solely for DevicePolicyManager.lockNow()
 * when the student flips their phone face down during focus (zero wipe/password/camera policies).
 */
class FocusDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context, FocusDeviceAdminReceiver::class.java)

        fun isLockAdminActive(context: Context): Boolean = runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            dpm.isAdminActive(componentName(context))
        }.getOrDefault(false)

        fun createEnableIntent(context: Context): Intent =
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    context.getString(R.string.device_admin_explanation)
                )
            }

        fun lockScreenIfPermitted(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            if (!dpm.isAdminActive(componentName(context))) return false
            return runCatching {
                dpm.lockNow()
                true
            }.getOrDefault(false)
        }

        fun revokeAdmin(context: Context) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return
            runCatching {
                if (dpm.isAdminActive(componentName(context))) {
                    dpm.removeActiveAdmin(componentName(context))
                }
            }
        }
    }
}
