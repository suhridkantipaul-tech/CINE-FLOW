package com.example.camera.capabilities

import android.app.ActivityManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecList
import android.media.MediaFormat
import android.opengl.EGL14
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import com.example.settings.CameraLensOption
import com.example.settings.DeviceCapabilities
import com.example.settings.PerformanceProfile
import com.example.settings.VideoResolution

object DeviceCapabilityDetector {

    @OptIn(
        ExperimentalCamera2Interop::class,
        androidx.camera.video.ExperimentalHighSpeedVideo::class
    )
    fun detect(context: Context, cameraProvider: ProcessCameraProvider? = null): DeviceCapabilities {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val lenses = mutableListOf<CameraLensOption>()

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

                val label = buildString {
                    append(if (isFront) "Front" else "Back")
                    if (primaryFocal != null) {
                        append(" • ${String.format("%.1f", primaryFocal)}mm")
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
                        supportsVideoStabilization = supportsStab
                    )
                )
            }
        } catch (_: Exception) {
            // Keep safe fallback if CameraManager query fails
        }

        val supportedResolutions = mutableListOf<VideoResolution>()
        val highSpeedFps = mutableSetOf<Int>()
        val standardFps = mutableSetOf(30)

        if (cameraProvider != null) {
            try {
                val backInfo = cameraProvider.availableCameraInfos.firstOrNull { info ->
                    val c2 = Camera2CameraInfo.from(info)
                    c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                } ?: cameraProvider.availableCameraInfos.firstOrNull()

                if (backInfo != null) {
                    val videoCaps = Recorder.getVideoCapabilities(backInfo)
                    val qualities = videoCaps.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
                    if (qualities.contains(Quality.UHD)) supportedResolutions.add(VideoResolution.UHD_4K)
                    if (qualities.contains(Quality.FHD)) supportedResolutions.add(VideoResolution.FHD_1080P)
                    if (qualities.contains(Quality.HD)) supportedResolutions.add(VideoResolution.HD_720P)

                    val fpsRanges = backInfo.supportedFrameRateRanges
                    if (fpsRanges.any { it.upper >= 60 }) {
                        standardFps.add(60)
                    }

                    val hsCaps = Recorder.getHighSpeedVideoCapabilities(backInfo)
                    if (hsCaps != null) {
                        val hsQualities = hsCaps.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
                        if (hsQualities.isNotEmpty()) {
                            highSpeedFps.add(120)
                            if (fpsRanges.any { it.upper >= 240 }) highSpeedFps.add(240)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (supportedResolutions.isEmpty()) {
            supportedResolutions.addAll(listOf(VideoResolution.FHD_1080P, VideoResolution.HD_720P))
        }

        val hasH264Hw = hasHardwareEncoder(MediaFormat.MIMETYPE_VIDEO_AVC)
        val hasH265Hw = hasHardwareEncoder(MediaFormat.MIMETYPE_VIDEO_HEVC)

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
            supportedFps = standardFps.sorted(),
            highSpeedFpsOptions = highSpeedFps.sorted(),
            supportsH264Hardware = hasH264Hw,
            supportsH265Hardware = hasH265Hw,
            glEsVersion = glEsVersion,
            totalRamMb = totalMb,
            availableRamMb = availMb,
            recommendedProfile = recommended
        )
    }

    private fun hasHardwareEncoder(mimeType: String): Boolean {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                info.isEncoder &&
                    info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) } &&
                    !info.name.contains("OMX.google", ignoreCase = true) &&
                    !info.name.contains("c2.android", ignoreCase = true)
            }
        } catch (_: Exception) {
            mimeType == MediaFormat.MIMETYPE_VIDEO_AVC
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
