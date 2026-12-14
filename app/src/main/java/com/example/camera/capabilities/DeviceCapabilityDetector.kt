package com.example.camera.capabilities

import android.app.ActivityManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.CamcorderProfile
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.opengl.EGL14
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import com.example.settings.CameraLensOption
import com.example.settings.DeviceCapabilities
import com.example.settings.FormatCapabilityOption
import com.example.settings.PerformanceProfile
import com.example.settings.VideoResolution
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object DeviceCapabilityDetector {

    val STANDARD_FPS_OPTIONS = listOf(24, 30, 60)

    @OptIn(
        ExperimentalCamera2Interop::class,
        androidx.camera.video.ExperimentalHighSpeedVideo::class
    )
    fun detect(context: Context, cameraProvider: ProcessCameraProvider? = null): DeviceCapabilities {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val lenses = mutableListOf<CameraLensOption>()

        val hwAvcCaps = findHardwareVideoCapabilities(MediaFormat.MIMETYPE_VIDEO_AVC)
        val hwHevcCaps = findHardwareVideoCapabilities(MediaFormat.MIMETYPE_VIDEO_HEVC)
        val allEncoderCaps = listOfNotNull(hwAvcCaps, hwHevcCaps)

        val cameraInfosById: Map<String, CameraInfo> = cameraProvider?.availableCameraInfos
            ?.associateBy { info -> Camera2CameraInfo.from(info).cameraId }
            ?: emptyMap()

        try {
            for (cameraId in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(cameraId)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT

                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val supportsManualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)

                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val primaryFocal = focalLengths?.firstOrNull()
                val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                val supportsManualFocus = minFocusDist > 0f

                val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val exposureRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0)
                val aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.33f
                val awbModes = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toList() ?: listOf(1)
                val stabModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
                val supportsStab = stabModes.any { it != CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_OFF }

                val tonemapModes = chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES) ?: IntArray(0)
                val tonemapMaxPoints = chars.get(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS) ?: 0
                val supportsContrastCurve = tonemapModes.contains(CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE) && tonemapMaxPoints >= 4

                val supports10BitHlg = checkTenBitHlgSupport(chars, caps)
                val aeFpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList() ?: emptyList()
                val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val camInfo = cameraInfosById[cameraId]

                val formatMatrix = buildLensFormatMatrix(
                    cameraId = cameraId,
                    streamMap = streamMap,
                    aeFpsRanges = aeFpsRanges,
                    cameraInfo = camInfo,
                    encoderCaps = allEncoderCaps
                )

                val label = buildString {
                    append(if (isFront) "Front" else "Back")
                    if (primaryFocal != null) {
                        append(" • ${String.format(Locale.US, "%.1f", primaryFocal)}mm")
                    }
                }

                lenses.add(
                    CameraLensOption(
                        cameraId = cameraId,
                        label = label,
                        isFront = isFront,
                        focalLengthMm = primaryFocal,
                        supportsManualSensor = supportsManualSensor,
                        supportsManualFocus = supportsManualFocus,
                        isoRange = isoRange,
                        exposureTimeRangeNs = exposureRange,
                        minFocusDistance = minFocusDist,
                        exposureCompRange = aeCompRange,
                        exposureCompStep = aeCompStep,
                        supportedAwbModes = awbModes,
                        supportsVideoStabilization = supportsStab,
                        supportsContrastCurveTonemap = supportsContrastCurve,
                        tonemapMaxCurvePoints = tonemapMaxPoints,
                        supports10BitHlg = supports10BitHlg,
                        aeTargetFpsRanges = aeFpsRanges,
                        formatMatrix = formatMatrix
                    )
                )
            }
        } catch (_: Exception) {
            // Keep safe fallback if CameraManager query fails
        }

        val primaryBackLens = lenses.firstOrNull { !it.isFront } ?: lenses.firstOrNull()
        val defaultMatrix = primaryBackLens?.formatMatrix ?: emptyList()

        val supportedResolutions = VideoResolution.entries.filter { res ->
            defaultMatrix.any { it.resolution == res && it.isSupported }
        }.ifEmpty {
            listOf(VideoResolution.FHD_1080P, VideoResolution.HD_720P)
        }

        val supportedFps = STANDARD_FPS_OPTIONS.filter { fps ->
            defaultMatrix.any { it.fps == fps && it.isSupported }
        }.ifEmpty {
            listOf(30)
        }

        val highSpeedFps = mutableSetOf<Int>()
        if (cameraProvider != null) {
            try {
                val backInfo = cameraProvider.availableCameraInfos.firstOrNull { info ->
                    val c2 = Camera2CameraInfo.from(info)
                    c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                } ?: cameraProvider.availableCameraInfos.firstOrNull()

                if (backInfo != null) {
                    val backId = Camera2CameraInfo.from(backInfo).cameraId
                    val fpsRanges = backInfo.supportedFrameRateRanges
                    if (hasAnyHighSpeedCamcorderProfile(backId)) {
                        val hsCaps = Recorder.getHighSpeedVideoCapabilities(backInfo)
                        if (hsCaps != null) {
                            val hsQualities = hsCaps.getSupportedQualities(DynamicRange.SDR)
                            if (hsQualities.isNotEmpty()) {
                                highSpeedFps.add(120)
                                if (fpsRanges.any { it.upper >= 240 }) highSpeedFps.add(240)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val hasH264Hw = hwAvcCaps != null
        val hasH265Hw = hwHevcCaps != null

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val availMb = memInfo.availMem / (1024L * 1024L)

        val recommended = when {
            totalMb >= 7000 -> PerformanceProfile.QUALITY
            totalMb >= 4000 -> PerformanceProfile.BALANCED
            else -> PerformanceProfile.PERFORMANCE
        }

        val eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val glEsVersion = if (eglDisplay != EGL14.EGL_NO_DISPLAY) "3.0+" else "3.0"

        return DeviceCapabilities(
            availableCameras = lenses,
            supportedResolutions = supportedResolutions,
            supportedFps = supportedFps,
            highSpeedFpsOptions = highSpeedFps.sorted(),
            supportsH264Hardware = hasH264Hw,
            supportsH265Hardware = hasH265Hw,
            glEsVersion = glEsVersion,
            totalRamMb = totalMb,
            availableRamMb = availMb,
            recommendedProfile = recommended,
            defaultFormatMatrix = defaultMatrix
        )
    }

    fun hasAnyCamcorderProfile(cameraId: String?): Boolean {
        val camIdInt = cameraId?.toIntOrNull() ?: return false
        return try {
            listOf(
                CamcorderProfile.QUALITY_HIGH,
                CamcorderProfile.QUALITY_LOW,
                CamcorderProfile.QUALITY_2160P,
                CamcorderProfile.QUALITY_1080P,
                CamcorderProfile.QUALITY_720P,
                CamcorderProfile.QUALITY_480P
            ).any { quality -> CamcorderProfile.hasProfile(camIdInt, quality) }
        } catch (_: Exception) {
            false
        }
    }

    fun hasAnyHighSpeedCamcorderProfile(cameraId: String?): Boolean {
        val camIdInt = cameraId?.toIntOrNull() ?: return false
        return try {
            listOf(
                CamcorderProfile.QUALITY_HIGH_SPEED_HIGH,
                CamcorderProfile.QUALITY_HIGH_SPEED_2160P,
                CamcorderProfile.QUALITY_HIGH_SPEED_1080P,
                CamcorderProfile.QUALITY_HIGH_SPEED_720P,
                CamcorderProfile.QUALITY_HIGH_SPEED_480P,
                CamcorderProfile.QUALITY_HIGH_SPEED_LOW
            ).any { quality -> CamcorderProfile.hasProfile(camIdInt, quality) }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveSupportedVideoQualities(
        cameraId: String?,
        cameraInfo: CameraInfo?
    ): Pair<List<Quality>, Int> {
        if (cameraInfo == null) return emptyList<Quality>() to Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES

        if (hasAnyCamcorderProfile(cameraId)) {
            val camcorderQualities = try {
                Recorder.getVideoCapabilities(cameraInfo, Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE)
                    .getSupportedQualities(DynamicRange.SDR)
            } catch (_: Exception) {
                emptyList()
            }
            if (camcorderQualities.isNotEmpty()) {
                return camcorderQualities to Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE
            }
        }

        val codecQualities = try {
            Recorder.getVideoCapabilities(cameraInfo, Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES)
                .getSupportedQualities(DynamicRange.SDR)
        } catch (_: Exception) {
            emptyList()
        }
        return codecQualities to Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES
    }

    private fun checkTenBitHlgSupport(chars: CameraCharacteristics, caps: IntArray): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val hasTenBitCap = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT)
        if (!hasTenBitCap) return false
        val profiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles
            ?: return false
        return profiles.contains(DynamicRangeProfiles.HLG10)
    }

    @OptIn(androidx.camera.video.ExperimentalHighSpeedVideo::class)
    private fun buildLensFormatMatrix(
        cameraId: String,
        streamMap: StreamConfigurationMap?,
        aeFpsRanges: List<Range<Int>>,
        cameraInfo: CameraInfo?,
        encoderCaps: List<MediaCodecInfo.VideoCapabilities>
    ): List<FormatCapabilityOption> {
        val outputSizes = streamMap?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        val (cameraXQualities, _) = resolveSupportedVideoQualities(cameraId, cameraInfo)
        val hsQualities = if (cameraInfo != null && hasAnyHighSpeedCamcorderProfile(cameraId)) {
            try {
                Recorder.getHighSpeedVideoCapabilities(cameraInfo)?.getSupportedQualities(DynamicRange.SDR).orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        val result = mutableListOf<FormatCapabilityOption>()
        for (res in VideoResolution.entries) {
            val matchingSize = findMatchingOutputSize(outputSizes, res)
            val qualityMatch = when (res) {
                VideoResolution.UHD_4K -> Quality.UHD
                VideoResolution.FHD_1080P -> Quality.FHD
                VideoResolution.HD_720P -> Quality.HD
            }
            val resolutionSupported = (cameraXQualities.isEmpty() && matchingSize != null) ||
                cameraXQualities.contains(qualityMatch) ||
                matchingSize != null

            val minFrameDurationNs = if (streamMap != null && matchingSize != null) {
                try {
                    streamMap.getOutputMinFrameDuration(MediaRecorder::class.java, matchingSize)
                } catch (_: Exception) {
                    0L
                }
            } else 0L

            val hsRangesAtSize = if (streamMap != null && matchingSize != null) {
                try {
                    streamMap.getHighSpeedVideoFpsRangesFor(matchingSize)?.toList().orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
            } else emptyList()

            val supportsHighSpeed60 = hsRangesAtSize.any { it.upper >= 60 } ||
                (hsQualities.contains(qualityMatch) && res != VideoResolution.UHD_4K)

            for (fps in STANDARD_FPS_OPTIONS) {
                val encoderSupported = if (encoderCaps.isEmpty()) {
                    true
                } else {
                    encoderCaps.any { caps ->
                        isEncoderSizeRateSupported(caps, res.width, res.height, fps.toDouble())
                    }
                }
                result.add(
                    evaluateFormatSupport(
                        resolution = res,
                        fps = fps,
                        resolutionSupported = resolutionSupported,
                        minFrameDurationNs = minFrameDurationNs,
                        aeFpsRanges = aeFpsRanges.map { it.lower to it.upper },
                        supportsHighSpeed60 = supportsHighSpeed60,
                        encoderSupported = encoderSupported
                    )
                )
            }
        }
        return result
    }

    /**
     * Pure capability evaluation logic shared by runtime Camera2/MediaCodec detection and JVM unit tests.
     */
    fun evaluateFormatSupport(
        resolution: VideoResolution,
        fps: Int,
        resolutionSupported: Boolean,
        minFrameDurationNs: Long,
        aeFpsRanges: List<Pair<Int, Int>>,
        supportsHighSpeed60: Boolean,
        encoderSupported: Boolean
    ): FormatCapabilityOption {
        if (!resolutionSupported) {
            return FormatCapabilityOption(
                resolution = resolution,
                fps = fps,
                isSupported = false,
                maxSensorFps = null,
                unavailableReason = "${resolution.label} unsupported by camera sensor"
            )
        }

        val maxSensorFps = if (minFrameDurationNs > 0L) {
            (1_000_000_000.0 / minFrameDurationNs.toDouble()).roundToInt()
        } else {
            null
        }

        val aeSupportsFps = when (fps) {
            24 -> aeFpsRanges.any { (lo, hi) -> hi == 24 || (lo == 24 && hi <= 30) }
            30 -> aeFpsRanges.isEmpty() || aeFpsRanges.any { (lo, hi) -> lo <= 30 && hi >= 30 }
            60 -> aeFpsRanges.any { (_, hi) -> hi >= 60 } || supportsHighSpeed60
            else -> false
        }

        if (!aeSupportsFps) {
            return FormatCapabilityOption(
                resolution = resolution,
                fps = fps,
                isSupported = false,
                maxSensorFps = maxSensorFps,
                unavailableReason = "${fps} FPS AE range unavailable on this lens"
            )
        }

        // Verify per-resolution sensor readout bandwidth (e.g. 4K often caps at 30 FPS even if 1080p runs 60 FPS)
        val sensorBandwidthOk = if (minFrameDurationNs > 0L) {
            val effectiveMaxFps = 1_000_000_000.0 / minFrameDurationNs.toDouble()
            effectiveMaxFps >= (fps * 0.90) || (fps == 60 && supportsHighSpeed60)
        } else {
            true
        }

        if (!sensorBandwidthOk) {
            return FormatCapabilityOption(
                resolution = resolution,
                fps = fps,
                isSupported = false,
                maxSensorFps = maxSensorFps,
                unavailableReason = "Sensor max ${maxSensorFps ?: 30} FPS at ${resolution.label}"
            )
        }

        if (!encoderSupported) {
            return FormatCapabilityOption(
                resolution = resolution,
                fps = fps,
                isSupported = false,
                maxSensorFps = maxSensorFps,
                unavailableReason = "Hardware encoder limit at ${resolution.label} ${fps}fps"
            )
        }

        return FormatCapabilityOption(
            resolution = resolution,
            fps = fps,
            isSupported = true,
            maxSensorFps = maxSensorFps,
            unavailableReason = null
        )
    }

    private fun findMatchingOutputSize(sizes: List<Size>, resolution: VideoResolution): Size? {
        if (sizes.isEmpty()) return null
        val exact = sizes.firstOrNull {
            (it.width == resolution.width && it.height == resolution.height) ||
                (it.width == resolution.height && it.height == resolution.width)
        }
        if (exact != null) return exact
        return sizes.firstOrNull { s ->
            val longSide = max(s.width, s.height)
            val shortSide = min(s.width, s.height)
            longSide >= resolution.width && shortSide >= resolution.height
        }
    }

    private fun isEncoderSizeRateSupported(
        caps: MediaCodecInfo.VideoCapabilities,
        width: Int,
        height: Int,
        fps: Double
    ): Boolean {
        return try {
            caps.areSizeAndRateSupported(width, height, fps) ||
                caps.areSizeAndRateSupported(height, width, fps)
        } catch (_: Exception) {
            false
        }
    }

    private fun findHardwareVideoCapabilities(mimeType: String): MediaCodecInfo.VideoCapabilities? {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val hwEncoder = list.codecInfos.firstOrNull { info ->
                info.isEncoder &&
                    info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) } &&
                    !info.name.contains("OMX.google", ignoreCase = true) &&
                    !info.name.contains("c2.android", ignoreCase = true)
            } ?: list.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
            hwEncoder?.getCapabilitiesForType(mimeType)?.videoCapabilities
        } catch (_: Exception) {
            null
        }
    }

    fun bestFpsRangeForTarget(aeRanges: List<Range<Int>>, targetFps: Int): Range<Int>? {
        val pairs = aeRanges.map { it.lower to it.upper }
        val chosen = bestFpsPairForTarget(pairs, targetFps) ?: return null
        return aeRanges.firstOrNull { it.lower == chosen.first && it.upper == chosen.second }
    }

    fun bestFpsPairForTarget(aeRanges: List<Pair<Int, Int>>, targetFps: Int): Pair<Int, Int>? {
        if (aeRanges.isEmpty()) return null
        return when (targetFps) {
            24 -> aeRanges.firstOrNull { it.first == 24 && it.second == 24 }
                ?: aeRanges.firstOrNull { it.second == 24 }
                ?: aeRanges.firstOrNull { it.first == 24 }
            60 -> aeRanges.firstOrNull { it.first == 60 && it.second == 60 }
                ?: aeRanges.firstOrNull { it.second >= 60 && it.first >= 30 }
                ?: aeRanges.firstOrNull { it.second >= 60 }
            else -> aeRanges.firstOrNull { it.first == 30 && it.second == 30 }
                ?: aeRanges.firstOrNull { it.second == 30 }
        }
    }

    fun selectorForCameraId(cameraId: String?): CameraSelector {
        if (cameraId == null) return CameraSelector.DEFAULT_BACK_CAMERA
        return CameraSelector.Builder()
            .addCameraFilter { infos ->
                @OptIn(ExperimentalCamera2Interop::class)
                val match = infos.filter { info ->
                    Camera2CameraInfo.from(info).cameraId == cameraId
                }
                match.ifEmpty { infos.take(1) }
            }
            .build()
    }
}
