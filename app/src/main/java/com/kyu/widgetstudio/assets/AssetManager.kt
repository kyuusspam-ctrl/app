package com.kyu.widgetstudio.assets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.kyu.widgetstudio.core.model.PackageFormatException
import com.kyu.widgetstudio.core.validator.PackageLimits
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Loads package images for rendering. Widget bitmaps travel to the launcher inside RemoteViews, which
 * has a hard binder size limit, so everything is downscaled to [MAX_EDGE_PX] on its longest edge.
 */
object AssetManager {
    const val MAX_EDGE_PX = 512

    /** Import-time check: the file must really decode as an image of sane size. */
    fun validateImage(file: File, displayPath: String) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw PackageFormatException("$displayPath is not a valid PNG, JPEG or WebP image")
        }
        if (bounds.outWidth > PackageLimits.MAX_IMAGE_EDGE_PX || bounds.outHeight > PackageLimits.MAX_IMAGE_EDGE_PX) {
            throw PackageFormatException("$displayPath is larger than ${PackageLimits.MAX_IMAGE_EDGE_PX}px on a side")
        }
    }

    /** Decodes every [sources] entry that exists inside [packageDir]; unreadable images are skipped. */
    fun loadBitmaps(packageDir: File, sources: Set<String>): Map<String, Bitmap> {
        val canonicalRoot = packageDir.canonicalPath + File.separator
        val result = LinkedHashMap<String, Bitmap>()
        for (src in sources) {
            val file = File(packageDir, src)
            if (!file.canonicalPath.startsWith(canonicalRoot) || !file.isFile) continue
            decodeScaled(file)?.let { result[src] = it }
        }
        return result
    }

    private fun decodeScaled(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_EDGE_PX * 2 || bounds.outHeight / sample > MAX_EDGE_PX * 2) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val longest = max(decoded.width, decoded.height)
        if (longest <= MAX_EDGE_PX) return decoded
        val scale = MAX_EDGE_PX.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).roundToInt().coerceAtLeast(1),
            (decoded.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }
}
