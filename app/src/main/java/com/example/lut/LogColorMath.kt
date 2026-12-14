package com.example.lut

import kotlin.math.ln
import kotlin.math.pow

/**
 * Mathematically paired flat LOG encoding and Rec.709 monitoring De-Log transfer curves.
 * Designed so Monitoring LUTs on Preview never bake into clean LOG recordings while
 * remaining analytically invertible for Before/After monitoring and post-production grading.
 */
object LogColorMath {

    private const val LOG_C = 8.0f
    private const val LOG_FLOOR = 0.075f
    private const val LOG_RANGE = 0.845f // 0.075 + 0.845 = 0.920 highlight headroom
    private val LOG_DENOM = ln(1f + LOG_C)

    /**
     * Converts normalized sensor RGB [0..1] into a low-contrast, shadow-lifted,
     * highlight-preserving CineLog flat curve with gentle gamut compression.
     */
    fun encodeCineLog(r: Float, g: Float, b: Float): FloatArray {
        val rr = r.coerceIn(0f, 1f)
        val gg = g.coerceIn(0f, 1f)
        val bb = b.coerceIn(0f, 1f)

        // Subtle wide-gamut saturation containment before log compression
        val luma = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
        val cr = luma + (rr - luma) * 0.82f
        val cg = luma + (gg - luma) * 0.82f
        val cb = luma + (bb - luma) * 0.82f

        return floatArrayOf(
            encodeChannel(cr),
            encodeChannel(cg),
            encodeChannel(cb)
        )
    }

    fun encodeChannel(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return (LOG_FLOOR + LOG_RANGE * (ln(1f + LOG_C * c) / LOG_DENOM)).coerceIn(0f, 1f)
    }

    /**
     * Analytical inverse of encodeCineLog followed by a filmic Rec.709 display transform.
     * Used exclusively for Preview Monitoring LUTs (and Color Lab LOG previewing).
     */
    fun decodeCineLogToRec709(r: Float, g: Float, b: Float): FloatArray {
        val lr = decodeLogChannel(r)
        val lg = decodeLogChannel(g)
        val lb = decodeLogChannel(b)

        // Restore gamut compression gently around Rec.709 luma
        val luma = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
        val rr = (luma + (lr - luma) * 1.18f).coerceIn(0f, 1f)
        val gg = (luma + (lg - luma) * 1.18f).coerceIn(0f, 1f)
        val bb = (luma + (lb - luma) * 1.18f).coerceIn(0f, 1f)

        return floatArrayOf(
            filmicRec709Curve(rr),
            filmicRec709Curve(gg),
            filmicRec709Curve(bb)
        )
    }

    fun decodeLogChannel(y: Float): Float {
        val u = ((y - LOG_FLOOR) / LOG_RANGE).coerceIn(0f, 1f)
        return (((1f + LOG_C).pow(u) - 1f) / LOG_C).coerceIn(0f, 1f)
    }

    private fun filmicRec709Curve(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        // Smooth Rec.709 S-curve: crisp shadow anchor + midtone punch + soft highlight rolloff
        return (c * c * (3f - 2f * c) * 0.35f + c * 0.65f).coerceIn(0f, 1f)
    }

    /**
     * Generates monotonic (in, out) control points for Camera2 TonemapCurve
     * (TONEMAP_MODE_CONTRAST_CURVE) to bypass the ISP's default high-contrast S-curve
     * and preserve shadow/highlight latitude.
     */
    fun buildFlatIspTonemapPoints(maxCurvePoints: Int): FloatArray {
        val count = maxCurvePoints.coerceIn(2, 16)
        val points = FloatArray(count * 2)
        val denom = ln(8.5f)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).toFloat()
            val out = if (i == 0) {
                0f
            } else if (i == count - 1) {
                1f
            } else {
                (ln(1f + 7.5f * t) / denom).coerceIn(0f, 1f)
            }
            points[i * 2] = t
            points[i * 2 + 1] = out
        }
        return points
    }
}
