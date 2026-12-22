package com.example.ui.theme

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlin.math.max
import kotlin.math.min
import android.graphics.Color as AndroidColor

data class ExtractedWallpaperPalette(
    val accentArgb: Long,
    val surfaceArgb: Long
)

/**
 * Extracts a system-wide Material 3 accent & deep surface tint directly from any custom wallpaper image
 * using fast downsampled HSV bucket scoring (zero external dependencies).
 */
object WallpaperColorExtractor {

    fun extractFromFile(file: File): ExtractedWallpaperPalette? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return null

            var sampleSize = 1
            while (maxDim / sampleSize > 96) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            try {
                extractFromBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun extractFromBitmap(bitmap: android.graphics.Bitmap): ExtractedWallpaperPalette {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        // 12 hue buckets (30 degrees each) to find the dominant vibrant hue
        val bucketWeight = FloatArray(12)
        val bucketHueSum = FloatArray(12)
        val bucketSatSum = FloatArray(12)
        val bucketValSum = FloatArray(12)
        val bucketCount = IntArray(12)

        var totalR = 0L
        var totalG = 0L
        var totalB = 0L
        var validPixels = 0

        val hsv = FloatArray(3)
        for (px in pixels) {
            if (AndroidColor.alpha(px) < 180) continue
            val r = AndroidColor.red(px)
            val g = AndroidColor.green(px)
            val b = AndroidColor.blue(px)
            totalR += r
            totalG += g
            totalB += b
            validPixels++

            AndroidColor.RGBToHSV(r, g, b, hsv)
            val hue = hsv[0]
            val sat = hsv[1]
            val value = hsv[2]

            if (sat >= 0.16f && value in 0.14f..0.96f) {
                val idx = ((hue / 30f).toInt()).coerceIn(0, 11)
                val vibrancyWeight = (sat * sat) * (1f - kotlin.math.abs(value - 0.62f))
                bucketWeight[idx] += vibrancyWeight
                bucketHueSum[idx] += hue
                bucketSatSum[idx] += sat
                bucketValSum[idx] += value
                bucketCount[idx]++
            }
        }

        val bestBucket = bucketWeight.indices.maxByOrNull { bucketWeight[it] } ?: -1
        val accentInt = if (bestBucket >= 0 && bucketCount[bestBucket] > 0) {
            val count = bucketCount[bestBucket].toFloat()
            val avgHue = bucketHueSum[bestBucket] / count
            val avgSat = (bucketSatSum[bestBucket] / count).coerceIn(0.48f, 0.84f)
            val avgVal = (bucketValSum[bestBucket] / count).coerceIn(0.72f, 0.92f)
            AndroidColor.HSVToColor(floatArrayOf(avgHue, avgSat, avgVal))
        } else if (validPixels > 0) {
            val avgR = (totalR / validPixels).toInt()
            val avgG = (totalG / validPixels).toInt()
            val avgB = (totalB / validPixels).toInt()
            AndroidColor.RGBToHSV(avgR, avgG, avgB, hsv)
            AndroidColor.HSVToColor(
                floatArrayOf(
                    hsv[0],
                    max(hsv[1], 0.32f).coerceAtMost(0.68f),
                    0.78f
                )
            )
        } else {
            MidnightAccentBlue.toArgb()
        }

        // Compute a rich dark atmospheric surface tint from the dominant/average hue
        val surfaceHsv = FloatArray(3)
        if (validPixels > 0) {
            AndroidColor.RGBToHSV(
                (totalR / validPixels).toInt(),
                (totalG / validPixels).toInt(),
                (totalB / validPixels).toInt(),
                surfaceHsv
            )
        } else {
            AndroidColor.colorToHSV(accentInt, surfaceHsv)
        }
        val accentHsv = FloatArray(3)
        AndroidColor.colorToHSV(accentInt, accentHsv)
        val blendedHue = if (surfaceHsv[1] >= 0.14f) surfaceHsv[0] else accentHsv[0]
        val surfaceInt = AndroidColor.HSVToColor(
            floatArrayOf(
                blendedHue,
                min(max(accentHsv[1] * 0.45f, 0.20f), 0.40f),
                0.12f
            )
        )

        return ExtractedWallpaperPalette(
            accentArgb = accentInt.toLong() and 0xFFFFFFFFL,
            surfaceArgb = surfaceInt.toLong() and 0xFFFFFFFFL
        )
    }
}

internal fun Color.blendWith(other: Color, ratio: Float): Color {
    val t = ratio.coerceIn(0f, 1f)
    return Color(
        red = red * (1f - t) + other.red * t,
        green = green * (1f - t) + other.green * t,
        blue = blue * (1f - t) + other.blue * t,
        alpha = alpha * (1f - t) + other.alpha * t
    )
}

internal fun Color.shiftHue(degrees: Float, satScale: Float = 0.85f, valScale: Float = 0.95f): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(this.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    hsv[1] = (hsv[1] * satScale).coerceIn(0.18f, 0.88f)
    hsv[2] = (hsv[2] * valScale).coerceIn(0.30f, 0.94f)
    return Color(AndroidColor.HSVToColor(hsv))
}

internal fun Color.contrastingOnColor(): Color {
    return if (luminance() > 0.52f) Color(0xFF0A1119) else Color.White
}
