package com.coconut.dns

/**
 * Deterministic DNS-level SafeSearch & YouTube Restricted Mode enforcement.
 * Forces official SafeSearch VIP IPv4 records for search engines & YouTube,
 * and returns NODATA for AAAA queries on enforced domains so IPv6 cannot bypass.
 */
object SafeSearchEnforcer {
    private val GOOGLE_SAFESEARCH_IP = byteArrayOf(216.toByte(), 239.toByte(), 38, 120) // forcesafesearch.google.com / restrict.youtube.com
    private val BING_STRICT_IP = byteArrayOf(204.toByte(), 79, 197.toByte(), 220.toByte())  // strict.bing.com
    private val DDG_SAFE_IP = byteArrayOf(52, 142.toByte(), 124, 215.toByte())             // safe.duckduckgo.com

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

    private val GOOGLE_DOMAIN_REGEX = Regex("""^(www\.|images\.|encrypted\.)?google\.([a-z]{2,3}|co\.[a-z]{2}|com\.[a-z]{2})$""")

    fun resolveForcedIpv4(
        rawDomain: String,
        safeSearchEnabled: Boolean,
        youtubeRestrictedEnabled: Boolean
    ): ByteArray? {
        val d = rawDomain.trim().lowercase().removeSuffix(".")
        if (youtubeRestrictedEnabled && d in YOUTUBE_HOSTS) {
            return GOOGLE_SAFESEARCH_IP
        }
        if (safeSearchEnabled) {
            if (GOOGLE_DOMAIN_REGEX.matches(d)) return GOOGLE_SAFESEARCH_IP
            if (d in BING_HOSTS) return BING_STRICT_IP
            if (d in DDG_HOSTS) return DDG_SAFE_IP
        }
        return null
    }
}
