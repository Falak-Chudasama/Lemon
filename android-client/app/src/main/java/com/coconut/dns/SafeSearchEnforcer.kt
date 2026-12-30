package com.coconut.dns

/**
 * Deterministic DNS-level SafeSearch & YouTube Restricted Mode enforcement.
 * Forces official SafeSearch VIP IPv4 records for Google, YouTube, Bing, DuckDuckGo, and Brave Search,
 * and returns NODATA for AAAA/HTTPS queries on enforced domains so IPv6/SVCB hints cannot bypass.
 *
 * Defaults are live-verified IPv4 VIPs, and CoconutVpnService refreshes them over the physical network
 * whenever connectivity changes so CDN IP rotations never silently break SafeSearch.
 */
object SafeSearchEnforcer {
    @Volatile var googleSafeSearchIp: ByteArray = byteArrayOf(216.toByte(), 239.toByte(), 38, 120) // forcesafesearch.google.com
    @Volatile var youtubeRestrictedIp: ByteArray = byteArrayOf(216.toByte(), 239.toByte(), 38, 120) // restrict.youtube.com
    @Volatile var bingStrictIp: ByteArray = byteArrayOf(150.toByte(), 171.toByte(), 27, 16)          // strict.bing.com
    @Volatile var ddgSafeIp: ByteArray = byteArrayOf(20, 207.toByte(), 72, 188.toByte())              // safe.duckduckgo.com
    @Volatile var braveSafeIp: ByteArray = byteArrayOf(15, 197.toByte(), 160.toByte(), 66)            // safesearch.brave.com

    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtubei.googleapis.com",
        "youtube.googleapis.com",
        "www.youtube-nocookie.com"
    )

    private val BING_HOSTS = setOf(
        "bing.com",
        "www.bing.com"
    )

    private val DDG_HOSTS = setOf(
        "duckduckgo.com",
        "www.duckduckgo.com"
    )

    private val BRAVE_HOSTS = setOf(
        "search.brave.com"
    )

    private val GOOGLE_DOMAIN_REGEX =
        Regex("""^(www\.|m\.|images\.|encrypted\.)?google\.([a-z]{2,3}|co\.[a-z]{2}|com\.[a-z]{2})$""")

    fun refreshLiveVips(resolveIpv4: (String) -> ByteArray?) {
        resolveIpv4("forcesafesearch.google.com")?.takeIf { it.size == 4 }?.let { googleSafeSearchIp = it }
        resolveIpv4("restrict.youtube.com")?.takeIf { it.size == 4 }?.let { youtubeRestrictedIp = it }
        resolveIpv4("strict.bing.com")?.takeIf { it.size == 4 }?.let { bingStrictIp = it }
        resolveIpv4("safe.duckduckgo.com")?.takeIf { it.size == 4 }?.let { ddgSafeIp = it }
        resolveIpv4("safesearch.brave.com")?.takeIf { it.size == 4 }?.let { braveSafeIp = it }
    }

    fun resolveForcedIpv4(
        rawDomain: String,
        safeSearchEnabled: Boolean,
        youtubeRestrictedEnabled: Boolean
    ): ByteArray? {
        val d = rawDomain.trim().lowercase().removeSuffix(".")
        if (youtubeRestrictedEnabled && d in YOUTUBE_HOSTS) {
            return youtubeRestrictedIp
        }
        if (safeSearchEnabled) {
            if (GOOGLE_DOMAIN_REGEX.matches(d)) return googleSafeSearchIp
            if (d in BING_HOSTS) return bingStrictIp
            if (d in DDG_HOSTS) return ddgSafeIp
            if (d in BRAVE_HOSTS) return braveSafeIp
        }
        return null
    }
}
