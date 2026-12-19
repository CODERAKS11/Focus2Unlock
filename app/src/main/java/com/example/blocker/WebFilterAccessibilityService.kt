package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.FaceDownApp
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Strictly local, kid-safe browser URL & keyword blocker.
 * Inspects ONLY known browser address bars on-device when enabled by the user,
 * blocks adult content plus user-added sites/keywords, and redirects straight back to Focus2Unlock.
 */
class WebFilterAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var adultFilterEnabled: Boolean = true
    @Volatile private var customBlockedSites: Set<String> = emptySet()
    @Volatile private var customBlockedKeywords: Set<String> = emptySet()
    @Volatile private var lastRedirectAtMillis: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = application as? FaceDownApp ?: return
        scope.launch {
            app.preferencesRepository.settings.collect { settings ->
                adultFilterEnabled = settings.safeWebFilterEnabled
                customBlockedSites = settings.customBlockedSites
                customBlockedKeywords = settings.customBlockedKeywords
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg !in SUPPORTED_BROWSERS) return
        if (!adultFilterEnabled && customBlockedSites.isEmpty() && customBlockedKeywords.isEmpty()) return

        val root = rootInActiveWindow ?: return
        val textsToInspect = mutableListOf<String>()

        // 1. Inspect known browser URL/omnibox view IDs first (fast & accurate).
        val idCandidates = BROWSER_URL_BAR_IDS[pkg].orEmpty()
        for (viewId in idCandidates) {
            val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
            nodes?.forEach { node ->
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let { textsToInspect.add(it) }
                node.recycle()
            }
        }

        // 2. Also inspect the active event text (catches search bar typing / incognito titles).
        event.text?.forEach { cs ->
            cs?.toString()?.takeIf { it.isNotBlank() }?.let { textsToInspect.add(it) }
        }

        // 3. Fallback: scan top-level editable bar if no known ID matched.
        if (textsToInspect.isEmpty()) {
            collectEditableBarText(root, depth = 0, out = textsToInspect)
        }

        root.recycle()

        for (candidate in textsToInspect) {
            val match = AdultContentFilter.evaluateBrowserText(
                rawText = candidate,
                adultFilterEnabled = adultFilterEnabled,
                customBlockedSites = customBlockedSites,
                customBlockedKeywords = customBlockedKeywords
            )
            if (match != null) {
                blockAndRedirectToFocus(match)
                return
            }
        }
    }

    private fun collectEditableBarText(node: AccessibilityNodeInfo?, depth: Int, out: MutableList<String>) {
        if (node == null || depth > 5 || out.size >= 4) return
        if (node.isEditable || node.className?.toString()?.contains("EditText") == true) {
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectEditableBarText(child, depth + 1, out)
            child.recycle()
        }
    }

    private fun blockAndRedirectToFocus(match: WebBlockMatch) {
        val now = System.currentTimeMillis()
        if (now - lastRedirectAtMillis < 1_000L) return
        lastRedirectAtMillis = now

        // Step back out of the restricted tab/page and redirect immediately to Focus2Unlock.
        performGlobalAction(GLOBAL_ACTION_BACK)

        val redirectIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_FOCUS)
            putExtra(MainActivity.EXTRA_WEB_BLOCKED_REASON, match.reason.name)
        }
        runCatching { startActivity(redirectIntent) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val SUPPORTED_BROWSERS = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "com.brave.browser",
            "org.mozilla.firefox",
            "org.mozilla.firefox_beta",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.duckduckgo.mobile.android",
            "com.vivaldi.browser",
            "com.kiwibrowser.browser",
            "com.ecosia.android"
        )

        private val BROWSER_URL_BAR_IDS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
            "com.chrome.canary" to listOf("com.chrome.canary:id/url_bar"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/mozac_browser_toolbar_edit_url_view"
            ),
            "org.mozilla.firefox_beta" to listOf(
                "org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox_beta:id/mozac_browser_toolbar_edit_url_view"
            ),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
            "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
            "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
            "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar"),
            "com.ecosia.android" to listOf("com.ecosia.android:id/url_bar")
        )

        fun isEnabled(context: Context): Boolean {
            val expected = "${context.packageName}/${WebFilterAccessibilityService::class.java.canonicalName}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expected, ignoreCase = true)) return true
            }
            return false
        }

        fun createAccessibilitySettingsIntent(): Intent =
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
    }
}
