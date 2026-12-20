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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Instant on-device browser URL, search query & keyword shield.
 * Inspects address bars (both focused/editing and non-editing TextViews), search boxes,
 * event sources, and WebViews inside 30+ browsers, enforces full URL keyword matching
 * for adult terms and user-added sites/keywords, and redirects straight back to Focus2Unlock.
 */
class WebFilterAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var adultFilterEnabled: Boolean = true
    @Volatile private var customBlockedSites: Set<String> = emptySet()
    @Volatile private var customBlockedKeywords: Set<String> = emptySet()
    @Volatile private var lastRedirectAtMillis: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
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
        runCatching {
            val pkg = event?.packageName?.toString() ?: return
            // Never inspect our own app (e.g., while user adds blocked sites/keywords in Settings).
            if (pkg == packageName) return
            if (pkg !in SUPPORTED_BROWSERS) return
            if (!adultFilterEnabled && customBlockedSites.isEmpty() && customBlockedKeywords.isEmpty()) return

            val textsToInspect = LinkedHashSet<String>()

            // 1. Inspect the event's own text, content description, and direct source node
            //    (catches URL bar typing, omnibox updates, and page loads immediately).
            event.text?.forEach { cs ->
                cs?.toString()?.trim()?.takeIf { it.length >= 2 }?.let { textsToInspect.add(it) }
            }
            event.contentDescription?.toString()?.trim()?.takeIf { it.length >= 2 }?.let {
                textsToInspect.add(it)
            }
            event.source?.let { src ->
                src.text?.toString()?.trim()?.takeIf { it.length in 2..500 }?.let { textsToInspect.add(it) }
                src.contentDescription?.toString()?.trim()?.takeIf { it.length in 2..500 }?.let {
                    textsToInspect.add(it)
                }
            }

            // 2. Inspect active browser root AND interactive browser windows for URL/search bars & WebViews.
            val roots = mutableListOf<AccessibilityNodeInfo>()
            rootInActiveWindow?.let { roots.add(it) }
            if (roots.isEmpty()) {
                windows?.forEach { win ->
                    val root = win.root ?: return@forEach
                    if (root.packageName?.toString() == pkg) roots.add(root)
                }
            }

            val idCandidates = BROWSER_URL_BAR_IDS[pkg].orEmpty()
            for (root in roots) {
                for (viewId in idCandidates) {
                    val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
                    nodes?.forEach { node ->
                        node.text?.toString()?.trim()?.takeIf { it.length in 2..500 }?.let { textsToInspect.add(it) }
                        node.contentDescription?.toString()?.trim()?.takeIf { it.length in 2..500 }?.let {
                            textsToInspect.add(it)
                        }
                    }
                }
                // Always scan top editable bars, URL-like TextViews, and WebViews so custom or
                // dynamically-named address bars never slip through.
                if (textsToInspect.size < MAX_INSPECTED_STRINGS) {
                    collectBrowserNodes(root, depth = 0, out = textsToInspect)
                }
            }

            for (candidate in textsToInspect) {
                if (candidate.length > 500) continue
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
    }

    private fun collectBrowserNodes(
        node: AccessibilityNodeInfo?,
        depth: Int,
        out: MutableSet<String>
    ) {
        if (node == null || depth > 10 || out.size >= MAX_INSPECTED_STRINGS) return
        val cls = node.className?.toString().orEmpty()
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        val rawText = node.text?.toString()?.trim().orEmpty()
        val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()

        val isUrlLikeId = viewId.contains("url") ||
            viewId.contains("address") ||
            viewId.contains("location") ||
            viewId.contains("omnibox") ||
            viewId.contains("search_box") ||
            viewId.contains("search_bar") ||
            viewId.contains("title")

        val isAddressOrWeb = node.isEditable ||
            isUrlLikeId ||
            cls.contains("EditText") ||
            cls.contains("AutoComplete") ||
            cls.contains("WebView")

        val looksLikeUrlOrDomain = rawText.contains("://") ||
            rawText.startsWith("www.") ||
            (rawText.contains('.') && !rawText.contains(' ') && rawText.length in 4..300)

        if (isAddressOrWeb || looksLikeUrlOrDomain) {
            if (rawText.length in 2..500) out.add(rawText)
            if (rawDesc.length in 2..500) out.add(rawDesc)
        }

        val count = node.childCount.coerceAtMost(32)
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectBrowserNodes(child, depth + 1, out)
            if (out.size >= MAX_INSPECTED_STRINGS) return
        }
    }

    private fun blockAndRedirectToFocus(match: WebBlockMatch) {
        val now = System.currentTimeMillis()
        if (now - lastRedirectAtMillis < 1_000L) return
        lastRedirectAtMillis = now

        val app = application as? FaceDownApp
        if (app != null) {
            scope.launch {
                runCatching { app.preferencesRepository.incrementWebBlockedToday(now) }
            }
        }

        // Exit the blocked tab/search immediately and bounce straight back to Focus2Unlock.
        runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }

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

    override fun onUnbind(intent: Intent?): Boolean {
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val MAX_INSPECTED_STRINGS = 24

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val SUPPORTED_BROWSERS = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "org.chromium.chrome",
            "com.google.android.googlequicksearchbox",
            "com.android.browser",
            "com.brave.browser",
            "com.brave.browser_beta",
            "com.brave.browser_nightly",
            "org.mozilla.firefox",
            "org.mozilla.firefox_beta",
            "org.mozilla.focus",
            "org.mozilla.klar",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.sec.android.app.sbrowser.beta",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.opera.gx",
            "com.duckduckgo.mobile.android",
            "com.vivaldi.browser",
            "com.kiwibrowser.browser",
            "com.ecosia.android",
            "com.yandex.browser",
            "com.mi.globalbrowser",
            "com.heytap.browser",
            "com.alohamobile.browser",
            "com.UCMobile.intl",
            "com.qwant.liberty",
            "com.phlox.browser"
        )

        private val BROWSER_URL_BAR_IDS = mapOf(
            "com.android.chrome" to listOf(
                "com.android.chrome:id/url_bar",
                "com.android.chrome:id/search_box_text"
            ),
            "com.chrome.beta" to listOf(
                "com.chrome.beta:id/url_bar",
                "com.chrome.beta:id/search_box_text"
            ),
            "com.chrome.dev" to listOf(
                "com.chrome.dev:id/url_bar",
                "com.chrome.dev:id/search_box_text"
            ),
            "com.chrome.canary" to listOf(
                "com.chrome.canary:id/url_bar",
                "com.chrome.canary:id/search_box_text"
            ),
            "org.chromium.chrome" to listOf("org.chromium.chrome:id/url_bar"),
            "com.google.android.googlequicksearchbox" to listOf(
                "com.google.android.googlequicksearchbox:id/googleapp_search_box",
                "com.google.android.googlequicksearchbox:id/search_box",
                "com.google.android.googlequicksearchbox:id/omnibox_title"
            ),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/mozac_browser_toolbar_edit_url_view"
            ),
            "org.mozilla.firefox_beta" to listOf(
                "org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox_beta:id/mozac_browser_toolbar_edit_url_view"
            ),
            "org.mozilla.focus" to listOf(
                "org.mozilla.focus:id/mozac_browser_toolbar_url_view",
                "org.mozilla.focus:id/mozac_browser_toolbar_edit_url_view"
            ),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
            "com.sec.android.app.sbrowser.beta" to listOf("com.sec.android.app.sbrowser.beta:id/location_bar_edit_text"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
            "com.opera.gx" to listOf("com.opera.gx:id/url_field"),
            "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
            "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
            "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar"),
            "com.ecosia.android" to listOf("com.ecosia.android:id/url_bar")
        )

        fun isEnabled(context: Context): Boolean = runCatching {
            val expected = "${context.packageName}/${WebFilterAccessibilityService::class.java.canonicalName}"
            val expectedShort = "${context.packageName}/.blocker.WebFilterAccessibilityService"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val item = splitter.next()
                if (item.equals(expected, ignoreCase = true) || item.equals(expectedShort, ignoreCase = true)) {
                    return true
                }
            }
            false
        }.getOrDefault(false)

        fun createAccessibilitySettingsIntent(): Intent =
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
    }
}
