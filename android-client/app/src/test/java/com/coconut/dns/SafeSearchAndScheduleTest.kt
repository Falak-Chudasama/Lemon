package com.coconut.dns

import com.coconut.policy.LemonPolicyCoordinator
import com.coconut.service.YouTubeShortsDetector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeSearchAndScheduleTest {

    private val googleSafeIp = byteArrayOf(216.toByte(), 239.toByte(), 38, 120)
    private val bingStrictIp = byteArrayOf(150.toByte(), 171.toByte(), 27, 16)
    private val ddgSafeIp = byteArrayOf(20, 207.toByte(), 72, 188.toByte())
    private val braveSafeIp = byteArrayOf(15, 197.toByte(), 160.toByte(), 66)

    @Test
    fun testSafeSearchEnforcerGoogleBingDdgBrave() {
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("www.google.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("m.google.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("images.google.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("google.co.in.", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(bingStrictIp, SafeSearchEnforcer.resolveForcedIpv4("www.bing.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(ddgSafeIp, SafeSearchEnforcer.resolveForcedIpv4("duckduckgo.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertArrayEquals(braveSafeIp, SafeSearchEnforcer.resolveForcedIpv4("search.brave.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
        assertNull(SafeSearchEnforcer.resolveForcedIpv4("www.google.com", safeSearchEnabled = false, youtubeRestrictedEnabled = false))
        assertNull(SafeSearchEnforcer.resolveForcedIpv4("example.com", safeSearchEnabled = true, youtubeRestrictedEnabled = true))
    }

    @Test
    fun testRefreshLiveVipsUpdatesSafely() {
        val customIp = byteArrayOf(216.toByte(), 239.toByte(), 38, 119)
        SafeSearchEnforcer.refreshLiveVips { host ->
            if (host == "forcesafesearch.google.com") customIp else null
        }
        assertArrayEquals(customIp, SafeSearchEnforcer.resolveForcedIpv4("www.google.com", true, false))
        // Restore verified default VIP
        SafeSearchEnforcer.refreshLiveVips { host ->
            if (host == "forcesafesearch.google.com") googleSafeIp else null
        }
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("www.google.com", true, false))
    }

    @Test
    fun testYoutubeRestrictedEnforcer() {
        assertNotNull(SafeSearchEnforcer.resolveForcedIpv4("youtube.com", safeSearchEnabled = false, youtubeRestrictedEnabled = true))
        assertNotNull(SafeSearchEnforcer.resolveForcedIpv4("www.youtube.com", safeSearchEnabled = false, youtubeRestrictedEnabled = true))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("m.youtube.com", safeSearchEnabled = false, youtubeRestrictedEnabled = true))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("music.youtube.com", safeSearchEnabled = false, youtubeRestrictedEnabled = true))
        assertArrayEquals(googleSafeIp, SafeSearchEnforcer.resolveForcedIpv4("youtubei.googleapis.com", safeSearchEnabled = false, youtubeRestrictedEnabled = true))
        assertNull(SafeSearchEnforcer.resolveForcedIpv4("www.youtube.com", safeSearchEnabled = true, youtubeRestrictedEnabled = false))
    }

    @Test
    fun testFormatTimeAndWindow12H() {
        assertEquals("12:00 AM", DnsScheduleManager.formatTime12H(0, 0))
        assertEquals("6:00 AM", DnsScheduleManager.formatTime12H(6, 0))
        assertEquals("6:05 AM", DnsScheduleManager.formatTime12H(6, 5))
        assertEquals("12:00 PM", DnsScheduleManager.formatTime12H(12, 0))
        assertEquals("11:00 PM", DnsScheduleManager.formatTime12H(23, 0))
        assertEquals("11:30 PM", DnsScheduleManager.formatTime12H(23, 30))
        assertEquals("11:00 PM – 6:00 AM", DnsScheduleManager.formatWindow12H(23, 0, 6, 0))
        assertEquals("10:30 PM – 5:45 AM", DnsScheduleManager.formatWindow12H(22, 30, 5, 45))
    }

    @Test
    fun testFocusExpiringInsideNightLockHasNoLoophole() {
        // 10:30 PM: Focus started for 60m (manual DNS OFF, Night Lock not yet active)
        val at1030pm = LemonPolicyCoordinator.evaluatePolicy(
            manualDnsEnabled = false,
            nightScheduleActive = false,
            quarantineActive = false,
            focusActive = true
        )
        assertTrue(at1030pm.effectiveDnsDesired)
        assertTrue(at1030pm.isMandatory)
        assertFalse(at1030pm.canUserDisableManual)
        assertEquals(listOf("FOCUS"), at1030pm.triggerReasons)

        // 11:15 PM: Both Focus and Night Lock overlap
        val at1115pm = LemonPolicyCoordinator.evaluatePolicy(
            manualDnsEnabled = false,
            nightScheduleActive = true,
            quarantineActive = false,
            focusActive = true
        )
        assertTrue(at1115pm.effectiveDnsDesired)
        assertTrue(at1115pm.isMandatory)
        assertFalse(at1115pm.canUserDisableManual)
        assertEquals(listOf("NIGHT_SCHEDULE", "FOCUS"), at1115pm.triggerReasons)

        // 11:30 PM: Focus ends inside the 11:00 PM – 6:00 AM window -> Night Lock MUST keep DNS locked ON
        val at1130pm = LemonPolicyCoordinator.evaluatePolicy(
            manualDnsEnabled = false,
            nightScheduleActive = true,
            quarantineActive = false,
            focusActive = false
        )
        assertTrue("DNS must remain ON when Focus expires during Night Lock", at1130pm.effectiveDnsDesired)
        assertTrue("Night Lock remains mandatory after Focus ends", at1130pm.isMandatory)
        assertFalse("User must not be able to disable DNS during Night Lock", at1130pm.canUserDisableManual)
        assertEquals(listOf("NIGHT_SCHEDULE"), at1130pm.triggerReasons)
    }

    @Test
    fun testYouTubeShortsUrlMatching() {
        assertTrue(YouTubeShortsDetector.isShortsUrl("https://www.youtube.com/shorts/abc123"))
        assertTrue(YouTubeShortsDetector.isShortsUrl("https://m.youtube.com/shorts/abc123?feature=share"))
        assertTrue(YouTubeShortsDetector.isShortsUrl("youtube.com/shorts"))
        assertTrue(YouTubeShortsDetector.isShortsUrl("m.youtube.com/shorts/"))
        assertTrue(YouTubeShortsDetector.isShortsUrl("https://www.youtube-nocookie.com/shorts/xyz"))

        assertFalse(YouTubeShortsDetector.isShortsUrl("https://www.youtube.com/watch?v=abc123"))
        assertFalse(YouTubeShortsDetector.isShortsUrl("https://m.youtube.com/"))
        assertFalse(YouTubeShortsDetector.isShortsUrl("https://youtube.com/results?search_query=shorts"))
        assertFalse(YouTubeShortsDetector.isShortsUrl("https://example.com/shorts/123"))
    }

    @Test
    fun testPermanentNightLockConstants() {
        assertEquals(23, DnsScheduleManager.NIGHT_LOCK_START_HOUR)
        assertEquals(0, DnsScheduleManager.NIGHT_LOCK_START_MINUTE)
        assertEquals(6, DnsScheduleManager.NIGHT_LOCK_END_HOUR)
        assertEquals(0, DnsScheduleManager.NIGHT_LOCK_END_MINUTE)
        assertEquals("11:00 PM – 6:00 AM", DnsScheduleManager.NIGHT_LOCK_WINDOW_LABEL)
    }
}
