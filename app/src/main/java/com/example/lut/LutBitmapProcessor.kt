package com.example.lut

import android.graphics.Bitmap
import com.example.settings.ColorGradingSettings
import com.example.settings.LensEffectsSettings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

object LutBitmapProcessor {

    fun processBitmap(
        source: Bitmap,
        lut: CubeLut3D?,
        lutIntensity: Float,
        grading: ColorGradingSettings = ColorGradingSettings(),
        lens: LensEffectsSettings? = null,
        previewAsLogToRec709: Boolean = false
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val expMul = 2f.pow(grading.exposure)
        val contrastMul = 1f + grading.contrast * 0.85f
        val satMul = 1f + grading.saturation
        val totalVignette = (grading.vignette + (lens?.vignette ?: 0f)).coerceIn(0f, 1f)
        val halation = lens?.halation ?: 0f
        val fade = grading.fade.coerceIn(0f, 1f) * 0.14f

        for (y in 0 until h) {
            val ny = (y.toFloat() / h) - 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val px = pixels[i]
                var r = ((px ushr 16) and 0xFF) / 255f
                var g = ((px ushr 8) and 0xFF) / 255f
                var b = (px and 0xFF) / 255f

                if (previewAsLogToRec709) {
                    val encoded = LogColorMath.encodeCineLog(r, g, b)
                    val decoded = LogColorMath.decodeCineLogToRec709(encoded[0], encoded[1], encoded[2])
                    r = decoded[0]
                    g = decoded[1]
                    b = decoded[2]
                }

                // Exposure & WB Temperature / Tint
                r *= expMul * (1f + grading.temperature * 0.18f + grading.tint * 0.06f)
                g *= expMul * (1f - grading.tint * 0.12f)
                b *= expMul * (1f - grading.temperature * 0.18f + grading.tint * 0.06f)

                r = r.coerceIn(0f, 1f)
                g = g.coerceIn(0f, 1f)
                b = b.coerceIn(0f, 1f)

                // Highlights / Shadows / Whites / Blacks
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val shadowW = (1f - luma).pow(2f)
                val highW = luma.pow(2f)
                val toneDelta = grading.shadows * 0.25f * shadowW +
                    grading.highlights * 0.25f * highW +
                    grading.blacks * 0.14f * (1f - luma).pow(3f) +
                    grading.whites * 0.14f * luma.pow(3f)
                r = (r + toneDelta).coerceIn(0f, 1f)
                g = (g + toneDelta).coerceIn(0f, 1f)
                b = (b + toneDelta).coerceIn(0f, 1f)

                // Contrast
                r = (0.5f + (r - 0.5f) * contrastMul).coerceIn(0f, 1f)
                g = (0.5f + (g - 0.5f) * contrastMul).coerceIn(0f, 1f)
                b = (0.5f + (b - 0.5f) * contrastMul).coerceIn(0f, 1f)

                // Vibrance + Saturation
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC
                val luma2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val vibFactor = satMul + grading.vibrance * (1f - chroma) * 0.8f
                r = (luma2 + (r - luma2) * vibFactor).coerceIn(0f, 1f)
                g = (luma2 + (g - luma2) * vibFactor).coerceIn(0f, 1f)
                b = (luma2 + (b - luma2) * vibFactor).coerceIn(0f, 1f)

                // 3D LUT trilinear lookup
                if (lut != null && lutIntensity > 0.001f) {
                    val mapped = lut.sampleTrilinear(r, g, b)
                    val m = lutIntensity.coerceIn(0f, 1f)
                    r = r + (mapped[0] - r) * m
                    g = g + (mapped[1] - g) * m
                    b = b + (mapped[2] - b) * m
                }

                // Halation highlight red warmth
                if (halation > 0.01f && luma2 > 0.78f) {
                    val hw = ((luma2 - 0.78f) / 0.22f) * halation * 0.35f
                    r = (r + hw).coerceIn(0f, 1f)
                    g = (g + hw * 0.28f).coerceIn(0f, 1f)
                }

                // Fade (lifted blacks)
                if (fade > 0f) {
                    r = fade + r * (1f - fade)
                    g = fade + g * (1f - fade)
                    b = fade + b * (1f - fade)
                }

                // Vignette
                if (totalVignette > 0.005f) {
                    val nx = (x.toFloat() / w) - 0.5f
                    val dist = sqrt(nx * nx + ny * ny) * 1.414f
                    val vig = (1f - totalVignette * 0.75f * (dist * dist)).coerceIn(0.15f, 1f)
                    r *= vig
                    g *= vig
                    b *= vig
                }

                val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
                val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
                val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
                pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
