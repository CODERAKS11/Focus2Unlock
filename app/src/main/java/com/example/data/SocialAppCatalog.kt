package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object SocialAppCatalog {

    val RECOMMENDED_SOCIAL_PACKAGES: Set<String> = setOf(
        "com.instagram.android",
        "com.google.android.youtube",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.snapchat.android",
        "com.facebook.katana",
        "com.facebook.orca",
        "com.facebook.lite",
        "com.instagram.barcelona", // Threads
        "com.pinterest",
        "com.linkedin.android",
        "com.discord",
        "org.telegram.messenger",
        "com.netflix.mediaclient",
        "com.whatsapp",
        "in.mohalla.sharechat",
        "in.mohalla.video"
    )

    /**
     * Queries installed launchable apps using the safe launcher <queries> intent
     * (no QUERY_ALL_PACKAGES needed).
     */
    fun loadInstalledApps(context: Context, blockedPackages: Set<String>): List<InstalledAppItem> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seen = HashSet<String>()
        return resolveInfos
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == selfPkg || !seen.add(pkg)) return@mapNotNull null
                val label = info.loadLabel(pm).toString().ifBlank { pkg }
                InstalledAppItem(
                    packageName = pkg,
                    label = label,
                    isRecommendedSocial = RECOMMENDED_SOCIAL_PACKAGES.contains(pkg),
                    isBlocked = blockedPackages.contains(pkg)
                )
            }
            .sortedWith(
                compareByDescending<InstalledAppItem> { it.isBlocked }
                    .thenByDescending { it.isRecommendedSocial }
                    .thenBy { it.label.lowercase() }
            )
    }

    fun resolveAppLabel(context: Context, packageName: String): String {
        val pm = context.packageManager
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }
}
