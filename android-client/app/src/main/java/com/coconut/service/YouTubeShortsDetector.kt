package com.coconut.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Fast, privacy-preserving YouTube Shorts detector covering BOTH:
 * 1. Native YouTube Android app (com.google.android.youtube) via known Shorts player
 *    resource IDs + semantic selected-tab fallback on pivot_bar.
 * 2. Web browsers (Chrome, Brave, Edge, Samsung Internet, Firefox, Opera, Vivaldi, Kiwi, DDG)
 *    via O(1) URL bar view-ID inspection matching youtube.com/shorts paths.
 *
 * Strictly skips all non-YouTube / non-browser packages and never logs or transmits text.
 */
object YouTubeShortsDetector {
    const val YOUTUBE_PACKAGE = "com.google.android.youtube"

    private val SHORTS_URL_REGEX = Regex(
        """(^|//|\.)(m\.|www\.)?youtube(-nocookie)?\.com/shorts(/|\?|#|$)""",
        RegexOption.IGNORE_CASE
    )

    private val YOUTUBE_SHORTS_VIEW_IDS = arrayOf(
        "com.google.android.youtube:id/reel_watch_fragment_root",
        "com.google.android.youtube:id/reel_recycler",
        "com.google.android.youtube:id/reel_player_page_container",
        "com.google.android.youtube:id/reel_player_overlay_container",
        "com.google.android.youtube:id/reel_vod_player_view",
        "com.google.android.youtube:id/reel_player_underlay"
    )

    val BROWSER_URL_IDS: Map<String, Array<String>> = mapOf(
        "com.android.chrome" to arrayOf("com.android.chrome:id/url_bar"),
        "com.chrome.beta" to arrayOf("com.chrome.beta:id/url_bar"),
        "com.chrome.dev" to arrayOf("com.chrome.dev:id/url_bar"),
        "com.chrome.canary" to arrayOf("com.chrome.canary:id/url_bar"),
        "com.brave.browser" to arrayOf("com.brave.browser:id/url_bar"),
        "com.microsoft.emmx" to arrayOf("com.microsoft.emmx:id/url_bar"),
        "com.vivaldi.browser" to arrayOf("com.vivaldi.browser:id/url_bar"),
        "com.kiwibrowser.browser" to arrayOf("com.kiwibrowser.browser:id/url_bar"),
        "com.sec.android.app.sbrowser" to arrayOf(
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.sec.android.app.sbrowser:id/location_bar_display_text"
        ),
        "org.mozilla.firefox" to arrayOf(
            "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "org.mozilla.firefox:id/url_bar_title"
        ),
        "org.mozilla.fenix" to arrayOf("org.mozilla.fenix:id/mozac_browser_toolbar_url_view"),
        "org.mozilla.focus" to arrayOf("org.mozilla.focus:id/display_url"),
        "com.opera.browser" to arrayOf("com.opera.browser:id/url_field"),
        "com.opera.mini.native" to arrayOf("com.opera.mini.native:id/url_field"),
        "com.opera.gx" to arrayOf("com.opera.gx:id/url_field"),
        "com.duckduckgo.mobile.android" to arrayOf("com.duckduckgo.mobile.android:id/omnibarTextInput")
    )

    fun isRelevantPackage(pkg: String): Boolean {
        return pkg == YOUTUBE_PACKAGE || BROWSER_URL_IDS.containsKey(pkg)
    }

    fun isShortsUrl(rawUrl: String): Boolean {
        val cleaned = rawUrl.trim()
        if (cleaned.isEmpty()) return false
        return SHORTS_URL_REGEX.containsMatchIn(cleaned)
    }

    fun isNativeYoutubeOnShorts(root: AccessibilityNodeInfo): Boolean {
        // 1. Direct O(1) Shorts player container ID checks (only match visible nodes)
        for (viewId in YOUTUBE_SHORTS_VIEW_IDS) {
            val hits = root.findAccessibilityNodeInfosByViewId(viewId)
            if (!hits.isNullOrEmpty() && hits.any { it.isVisibleToUser }) {
                return true
            }
        }

        // 2. Semantic fallback: check if the bottom pivot bar's "Shorts" tab is actively selected
        val pivotBars = root.findAccessibilityNodeInfosByViewId("com.google.android.youtube:id/pivot_bar")
        if (!pivotBars.isNullOrEmpty()) {
            for (bar in pivotBars) {
                if (hasSelectedShortsTab(bar, depth = 0)) return true
            }
        }
        return false
    }

    private fun hasSelectedShortsTab(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 4) return false
        val desc = node.contentDescription?.toString()?.trim()
        val text = node.text?.toString()?.trim()
        val matchesShorts = desc.equals("Shorts", ignoreCase = true) || text.equals("Shorts", ignoreCase = true)
        if (matchesShorts && (node.isSelected || node.parent?.isSelected == true)) {
            return true
        }
        for (i in 0 until node.childCount) {
            if (hasSelectedShortsTab(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    fun isBrowserOnShorts(pkg: String, root: AccessibilityNodeInfo): Boolean {
        val urlIds = BROWSER_URL_IDS[pkg] ?: return false
        for (urlId in urlIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(urlId)
            if (nodes.isNullOrEmpty()) continue
            for (node in nodes) {
                val urlText = node.text?.toString()
                    ?: node.contentDescription?.toString()
                    ?: continue
                if (isShortsUrl(urlText)) return true
            }
        }
        return false
    }
}
