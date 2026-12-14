package com.example

import com.example.camera.capabilities.DeviceCapabilityDetector
import com.example.lut.LogColorMath
import com.example.settings.VideoResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CineFlowLogAndFormatTest {

    @Test
    fun cineLog_preservesShadowFloorAndHighlightHeadroom() {
        val black = LogColorMath.encodeCineLog(0f, 0f, 0f)
        val white = LogColorMath.encodeCineLog(1f, 1f, 1f)

        assertTrue("Shadow floor should be lifted >= 0.07", black[0] >= 0.07f)
        assertTrue("Highlight headroom should stay <= 0.93", white[0] <= 0.93f)
        assertTrue("Dynamic range must be strictly compressed vs [0..1]", (white[0] - black[0]) < 0.86f)
    }

    @Test
    fun cineLog_roundTripsThroughRec709MonitoringCurveMonotonically() {
        val samples = listOf(0.05f, 0.18f, 0.45f, 0.72f, 0.95f)
        var prevOut = -1f
        for (x in samples) {
            val encoded = LogColorMath.encodeCineLog(x, x, x)
            val decoded = LogColorMath.decodeCineLogToRec709(encoded[0], encoded[1], encoded[2])
            assertTrue("Decoded monitoring curve must remain monotonic", decoded[0] > prevOut)
            assertTrue(decoded[0] in 0f..1f)
            prevOut = decoded[0]
        }

        // Neutral gray stays neutral after encode -> decode
        val grayLog = LogColorMath.encodeCineLog(0.5f, 0.5f, 0.5f)
        val grayRec = LogColorMath.decodeCineLogToRec709(grayLog[0], grayLog[1], grayLog[2])
        assertTrue(abs(grayRec[0] - grayRec[1]) < 0.005f)
        assertTrue(abs(grayRec[1] - grayRec[2]) < 0.005f)
    }

    @Test
    fun flatIspTonemapCurve_isStrictlyIncreasingAndLiftsMidShadows() {
        val points = LogColorMath.buildFlatIspTonemapPoints(16)
        assertEquals(32, points.size)
        assertEquals(0f, points[0], 0.0001f)
        assertEquals(0f, points[1], 0.0001f)
        assertEquals(1f, points[30], 0.0001f)
        assertEquals(1f, points[31], 0.0001f)

        for (i in 1 until 16) {
            val prevX = points[(i - 1) * 2]
            val curX = points[i * 2]
            val prevY = points[(i - 1) * 2 + 1]
            val curY = points[i * 2 + 1]
            assertTrue("Input X must increase strictly", curX > prevX)
            assertTrue("Output Y must increase monotonically", curY > prevY)
        }

        // Mid-shadow point around x ~= 0.2 should be lifted above linear y = x
        val xMid = points[3 * 2]
        val yMid = points[3 * 2 + 1]
        assertTrue("Flat ISP curve must lift mid-shadows", yMid > xMid)
    }

    @Test
    fun formatMatrix_marks4k60UnsupportedWhenSensorMinFrameDurationCapsAt30Fps() {
        val aeRanges = listOf(15 to 30, 24 to 24, 30 to 30, 30 to 60, 60 to 60)

        val uhd24 = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.UHD_4K,
            fps = 24,
            resolutionSupported = true,
            minFrameDurationNs = 33_333_333L,
            aeFpsRanges = aeRanges,
            supportsHighSpeed60 = false,
            encoderSupported = true
        )
        assertTrue(uhd24.isSupported)

        val uhd30 = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.UHD_4K,
            fps = 30,
            resolutionSupported = true,
            minFrameDurationNs = 33_333_333L,
            aeFpsRanges = aeRanges,
            supportsHighSpeed60 = false,
            encoderSupported = true
        )
        assertTrue(uhd30.isSupported)

        val uhd60 = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.UHD_4K,
            fps = 60,
            resolutionSupported = true,
            minFrameDurationNs = 33_333_333L, // 30 FPS hardware sensor limit at 4K
            aeFpsRanges = aeRanges,
            supportsHighSpeed60 = false,
            encoderSupported = true
        )
        assertFalse("4K 60 FPS must be rejected when sensor caps at 30 FPS", uhd60.isSupported)
        assertTrue(uhd60.unavailableReason?.contains("30 FPS") == true)

        val fhd60 = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.FHD_1080P,
            fps = 60,
            resolutionSupported = true,
            minFrameDurationNs = 16_666_666L, // 60 FPS capable at 1080p
            aeFpsRanges = aeRanges,
            supportsHighSpeed60 = true,
            encoderSupported = true
        )
        assertTrue(fhd60.isSupported)
    }

    @Test
    fun formatMatrix_rejects24FpsWhenAeRangeMissingAndRejectsEncoderLimit() {
        val missing24 = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.FHD_1080P,
            fps = 24,
            resolutionSupported = true,
            minFrameDurationNs = 33_333_333L,
            aeFpsRanges = listOf(15 to 30, 30 to 30),
            supportsHighSpeed60 = false,
            encoderSupported = true
        )
        assertFalse(missing24.isSupported)
        assertTrue(missing24.unavailableReason?.contains("24 FPS") == true)

        val encoderRejected = DeviceCapabilityDetector.evaluateFormatSupport(
            resolution = VideoResolution.UHD_4K,
            fps = 60,
            resolutionSupported = true,
            minFrameDurationNs = 16_666_666L,
            aeFpsRanges = listOf(30 to 60, 60 to 60),
            supportsHighSpeed60 = true,
            encoderSupported = false
        )
        assertFalse(encoderRejected.isSupported)
        assertTrue(encoderRejected.unavailableReason?.contains("encoder", ignoreCase = true) == true)
    }

    @Test
    fun bestFpsPairForTarget_selectsExactMatchesBeforeFallbacks() {
        val ranges = listOf(
            15 to 30,
            24 to 24,
            30 to 30,
            30 to 60,
            60 to 60
        )
        assertEquals(24 to 24, DeviceCapabilityDetector.bestFpsPairForTarget(ranges, 24))
        assertEquals(30 to 30, DeviceCapabilityDetector.bestFpsPairForTarget(ranges, 30))
        assertEquals(60 to 60, DeviceCapabilityDetector.bestFpsPairForTarget(ranges, 60))
        assertNull(DeviceCapabilityDetector.bestFpsPairForTarget(emptyList(), 30))
    }
}
