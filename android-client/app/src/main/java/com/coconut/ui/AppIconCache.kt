package com.coconut.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object AppIconCache {
    // Thread-safe LruCache (240 icons covers virtually any phone with zero reload flicker)
    private val cache = LruCache<String, ImageBitmap>(240)
    private val inFlight = ConcurrentHashMap<String, Boolean>()

    fun get(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun loadIcon(context: Context, packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(packageName)?.let { return@withContext it }
            if (inFlight.putIfAbsent(packageName, true) != null) {
                return@withContext cache.get(packageName)
            }
            try {
                val pm = context.packageManager
                val drawable = pm.getApplicationIcon(packageName)
                val bitmap = drawableToBitmap(drawable)
                val imageBitmap = bitmap.asImageBitmap()
                cache.put(packageName, imageBitmap)
                imageBitmap
            } catch (_: Exception) {
                null
            } finally {
                inFlight.remove(packageName)
            }
        }
    }

    fun clear() {
        cache.evictAll()
        inFlight.clear()
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        val target = 128
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            val b = drawable.bitmap
            if (b.width in 1..target && b.height in 1..target) {
                return b
            }
            if (b.width > 0 && b.height > 0) {
                return Bitmap.createScaledBitmap(b, target, target, true)
            }
        }
        val bitmap = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, target, target)
        drawable.draw(canvas)
        return bitmap
    }
}
