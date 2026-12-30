package com.coconut.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches and caches real site favicons with memory + disk LRU storage.
 * Uses Google S2 & DuckDuckGo icon services so favicons load reliably even when
 * the target domain itself is blocked by Lemon's local DNS Shield.
 */
object SiteIconCache {
    private val memoryCache = LruCache<String, ImageBitmap>(160)
    private val inFlight = ConcurrentHashMap<String, Boolean>()
    private val failedRecently = ConcurrentHashMap<String, Long>()
    private val lock = Mutex()
    private const val RETRY_AFTER_MS = 10 * 60_000L

    private fun cacheFile(context: Context, domain: String): File {
        val dir = File(context.cacheDir, "site_icons")
        if (!dir.exists()) dir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(domain.lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(dir, "$digest.png")
    }

    private fun normalizeHost(rawDomain: String): String =
        rawDomain.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("tls://")
            .substringBefore("/")
            .substringBefore(":")
            .removeSuffix(".")

    fun getCached(domain: String): ImageBitmap? = memoryCache.get(normalizeHost(domain))

    suspend fun loadIcon(context: Context, rawDomain: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val host = normalizeHost(rawDomain)
        if (host.isBlank() || !host.contains(".")) return@withContext null

        memoryCache.get(host)?.let { return@withContext it }

        // 1. Check disk cache first (instant offline load!)
        val file = cacheFile(context, host)
        if (file.exists() && file.length() > 64L) {
            runCatching {
                BitmapFactory.decodeFile(file.absolutePath)?.let { bmp ->
                    val img = bmp.asImageBitmap()
                    lock.withLock { memoryCache.put(host, img) }
                    return@withContext img
                }
            }
        }

        // Skip hammering offline failures within cooldown
        val lastFail = failedRecently[host]
        if (lastFail != null && System.currentTimeMillis() - lastFail < RETRY_AFTER_MS) {
            return@withContext null
        }

        if (inFlight.putIfAbsent(host, true) != null) {
            return@withContext memoryCache.get(host)
        }

        try {
            val candidates = listOf(
                "https://www.google.com/s2/favicons?domain=$host&sz=128",
                "https://icons.duckduckgo.com/ip3/$host.ico",
                "https://$host/favicon.ico"
            )
            for (urlStr in candidates) {
                val bmp = downloadBitmap(urlStr) ?: continue
                if (bmp.width >= 16 && bmp.height >= 16) {
                    val scaled = if (bmp.width > 128 || bmp.height > 128) {
                        Bitmap.createScaledBitmap(bmp, 128, 128, true)
                    } else bmp
                    runCatching {
                        FileOutputStream(file).use { out ->
                            scaled.compress(Bitmap.CompressFormat.PNG, 92, out)
                        }
                    }
                    val img = scaled.asImageBitmap()
                    lock.withLock { memoryCache.put(host, img) }
                    failedRecently.remove(host)
                    return@withContext img
                }
            }
            failedRecently[host] = System.currentTimeMillis()
            null
        } catch (_: Exception) {
            failedRecently[host] = System.currentTimeMillis()
            null
        } finally {
            inFlight.remove(host)
        }
    }

    private fun downloadBitmap(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 Android Lemon")
            }
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 64) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
