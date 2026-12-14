package com.example.settings

import android.util.Range

enum class MainSection(val label: String) {
    CAMERA("CAMERA"),
    CINEMATIC("CINEMATIC"),
    COLOR_LAB("COLOR LAB"),
    LENS_STUDIO("LENS STUDIO"),
    GALLERY("GALLERY")
}

enum class CameraMode(
    val displayName: String,
    val shortCode: String,
    val usesSegmentation: Boolean,
    val description: String
) {
    VIDEO("VIDEO", "VID", false, "Standard cinema video with optional LUT & lens look"),
    PORTRAIT_VIDEO("PORTRAIT", "PRT", true, "Real-time human segmentation & adjustable background bokeh"),
    CINEMATIC("CINEMATIC", "CINE", true, "Portrait segmentation, subject tracking, rack focus & cinema grade"),
    MANUAL_PRO("MANUAL PRO", "PRO", false, "Full manual ISO, shutter speed, focus distance & Kelvin WB"),
    SLOW_MOTION("SLOW-MO", "SLO", false, "Hardware high-speed capture where supported by device"),
    TIME_LAPSE("TIME-LAPSE", "TLP", false, "Interval frame capture encoded to smooth 30 FPS MP4"),
    FILM_MODE("FILM MODE", "FILM", false, "Combined 3D LUT, optical lens effects, film grain & grading")
}

enum class PerformanceProfile(
    val label: String,
    val segmentationSkipFrames: Int,
    val blurPasses: Int,
    val maskResolutionScale: Float,
    val description: String
) {
    PERFORMANCE("Performance", 2, 1, 0.5f, "Prioritizes 30 FPS stability & lower thermal load"),
    BALANCED("Balanced", 1, 2, 0.75f, "Balances mask stability, bokeh smoothness & 30 FPS"),
    QUALITY("Quality", 0, 3, 1.0f, "Full-cadence segmentation & multi-pass cinema bokeh")
}

enum class VideoResolution(val label: String, val width: Int, val height: Int) {
    UHD_4K("4K", 3840, 2160),
    FHD_1080P("1080p", 1920, 1080),
    HD_720P("720p", 1280, 720)
}

enum class VideoCodec(val label: String, val mimeType: String) {
    H264("H.264", "video/avc"),
    H265("H.265", "video/hevc")
}

enum class WhiteBalanceMode(val label: String, val camera2Mode: Int, val previewKelvin: Int) {
    AUTO("AWB", 1, 5500),
    DAYLIGHT("Day", 5, 5600),
    CLOUDY("Cloud", 6, 6500),
    TUNGSTEN("Tung", 3, 3200),
    FLUORESCENT("Fluor", 2, 4200),
    CUSTOM_KELVIN("Kelvin", 0, 5200)
}

enum class BokehStyle(val label: String, val subtitle: String) {
    CIRCULAR("Circular", "Clean spherical prime lens discs"),
    SOFT("Soft", "Smooth Gaussian optical falloff"),
    CREAMY("Creamy", "Ultra-smooth portrait transition"),
    ANAMORPHIC("Anamorphic", "2:1 oval cinema highlight squeeze"),
    VINTAGE("Vintage", "Classic Helios-inspired edge ring"),
    DREAMY("Dreamy", "Soft core with luminous glow")
}

enum class BokehPreset(
    val label: String,
    val bokehIntensity: Float,
    val blurRadius: Float,
    val backgroundSoftness: Float,
    val edgeFeathering: Float,
    val foregroundProtection: Float,
    val blurTransition: Float,
    val highlightSoftness: Float,
    val depthIntensity: Float,
    val subjectSeparation: Float,
    val style: BokehStyle
) {
    NATURAL("Natural", 0.42f, 0.38f, 0.45f, 0.65f, 0.78f, 0.60f, 0.35f, 0.45f, 0.55f, BokehStyle.CIRCULAR),
    SOFT_PORTRAIT("Soft Portrait", 0.58f, 0.55f, 0.68f, 0.72f, 0.76f, 0.68f, 0.50f, 0.58f, 0.64f, BokehStyle.SOFT),
    CINEMATIC("Cinematic", 0.68f, 0.64f, 0.62f, 0.68f, 0.80f, 0.62f, 0.66f, 0.70f, 0.72f, BokehStyle.ANAMORPHIC),
    CREAMY("Creamy", 0.74f, 0.72f, 0.85f, 0.78f, 0.75f, 0.75f, 0.60f, 0.72f, 0.68f, BokehStyle.CREAMY),
    STRONG_BOKEH("Strong Bokeh", 0.90f, 0.88f, 0.78f, 0.62f, 0.84f, 0.55f, 0.75f, 0.90f, 0.85f, BokehStyle.CIRCULAR),
    DREAMY("Dreamy", 0.76f, 0.74f, 0.88f, 0.84f, 0.70f, 0.82f, 0.85f, 0.74f, 0.65f, BokehStyle.DREAMY)
}

data class BokehDepthSettings(
    val enabled: Boolean = false,
    val bokehIntensity: Float = 0.68f,
    val blurRadius: Float = 0.64f,
    val backgroundSoftness: Float = 0.62f,
    val edgeFeathering: Float = 0.68f,
    val foregroundProtection: Float = 0.80f,
    val blurTransition: Float = 0.62f,
    val highlightSoftness: Float = 0.66f,
    val depthIntensity: Float = 0.70f,
    val subjectSeparation: Float = 0.72f,
    val bokehStyle: BokehStyle = BokehStyle.ANAMORPHIC,
    val activePreset: BokehPreset? = BokehPreset.CINEMATIC
) {
    companion object {
        fun fromPreset(preset: BokehPreset, enabled: Boolean = true): BokehDepthSettings =
            BokehDepthSettings(
                enabled = enabled,
                bokehIntensity = preset.bokehIntensity,
                blurRadius = preset.blurRadius,
                backgroundSoftness = preset.backgroundSoftness,
                edgeFeathering = preset.edgeFeathering,
                foregroundProtection = preset.foregroundProtection,
                blurTransition = preset.blurTransition,
                highlightSoftness = preset.highlightSoftness,
                depthIntensity = preset.depthIntensity,
                subjectSeparation = preset.subjectSeparation,
                bokehStyle = preset.style,
                activePreset = preset
            )
    }
}

data class ColorGradingSettings(
    val exposure: Float = 0f,       // -2.0 .. +2.0 EV
    val contrast: Float = 0f,       // -1.0 .. +1.0
    val saturation: Float = 0f,     // -1.0 .. +1.0
    val temperature: Float = 0f,    // -1.0 .. +1.0 (cool..warm)
    val tint: Float = 0f,           // -1.0 .. +1.0 (green..magenta)
    val highlights: Float = 0f,     // -1.0 .. +1.0
    val shadows: Float = 0f,        // -1.0 .. +1.0
    val whites: Float = 0f,         // -1.0 .. +1.0
    val blacks: Float = 0f,         // -1.0 .. +1.0
    val vibrance: Float = 0f,       // -1.0 .. +1.0
    val sharpness: Float = 0.15f,   // 0.0 .. 1.0
    val fade: Float = 0f,           // 0.0 .. 1.0
    val vignette: Float = 0f        // 0.0 .. 1.0
)

data class SavedColorPreset(
    val id: String,
    val name: String,
    val grading: ColorGradingSettings
)

enum class LensSimulation(
    val label: String,
    val focalMm: Int,
    val zoomCropFactor: Float,
    val baseDistortion: Float,
    val baseVignette: Float,
    val description: String
) {
    WIDE_24MM("24mm Wide", 24, 1.0f, -0.05f, 0.14f, "Expansive architectural & dynamic environmental framing"),
    CINEMATIC_35MM("35mm Cinema", 35, 1.15f, -0.02f, 0.12f, "Classic narrative cinema perspective with natural depth"),
    NATURAL_50MM("50mm Natural", 50, 1.35f, 0.0f, 0.08f, "Human-eye perspective with balanced subject geometry"),
    PORTRAIT_85MM("85mm Portrait", 85, 1.75f, 0.01f, 0.16f, "Flattering facial proportions & background compression"),
    COMPRESSION_135MM("135mm Tele", 135, 2.25f, 0.02f, 0.22f, "Strong foreground-background compression & tight framing")
}

data class LensEffectsSettings(
    val lensSimulation: LensSimulation = LensSimulation.CINEMATIC_35MM,
    val anamorphicFlare: Float = 0.18f,
    val bloom: Float = 0.15f,
    val halation: Float = 0.12f,
    val diffusion: Float = 0.10f,
    val vignette: Float = 0.18f,
    val distortion: Float = 0.0f,
    val chromaticAberration: Float = 0.08f,
    val highlightGlow: Float = 0.14f,
    val filmGrain: Float = 0.10f
)

data class MonitoringSettings(
    val showHistogram: Boolean = true,
    val showFocusPeaking: Boolean = false,
    val showExposureMeter: Boolean = true,
    val showGridLines: Boolean = true,
    val showCenterMarker: Boolean = true,
    val showLevelIndicator: Boolean = true,
    val showSafeArea: Boolean = false,
    val showAudioMeter: Boolean = true,
    val showFpsCounter: Boolean = true
)

data class ManualCameraSettings(
    val autoIso: Boolean = true,
    val iso: Int = 400,
    val autoShutter: Boolean = true,
    val shutterTimeNs: Long = 16_666_666L, // 1/60s default
    val whiteBalanceMode: WhiteBalanceMode = WhiteBalanceMode.AUTO,
    val customKelvin: Int = 5500,
    val autoFocus: Boolean = true,
    val focusDistanceDiopters: Float = 0f,
    val focusLocked: Boolean = false,
    val exposureCompensationIndex: Int = 0,
    val exposureLocked: Boolean = false
)

enum class LogHardwareTier(
    val shortBadge: String,
    val honestDescription: String
) {
    CUSTOM_FLAT_ISP(
        "FLAT ISP LOG",
        "Custom Flat Profile: Camera2 linear tone-map curve + flat log transfer (not native vendor LOG)"
    ),
    CUSTOM_FLAT_PROFILE(
        "CUSTOM FLAT",
        "Custom Flat Profile: Shadow-lifted, highlight-preserving flat curve (not native vendor LOG)"
    )
}

data class FormatCapabilityOption(
    val resolution: VideoResolution,
    val fps: Int,
    val isSupported: Boolean,
    val maxSensorFps: Int? = null,
    val unavailableReason: String? = null
)

data class CameraLensOption(
    val cameraId: String,
    val label: String,
    val isFront: Boolean,
    val focalLengthMm: Float?,
    val supportsManualSensor: Boolean,
    val supportsManualFocus: Boolean,
    val isoRange: Range<Int>?,
    val exposureTimeRangeNs: Range<Long>?,
    val minFocusDistance: Float,
    val exposureCompRange: Range<Int>,
    val exposureCompStep: Float,
    val supportedAwbModes: List<Int>,
    val supportsVideoStabilization: Boolean,
    val supportsContrastCurveTonemap: Boolean = false,
    val tonemapMaxCurvePoints: Int = 0,
    val supports10BitHlg: Boolean = false,
    val aeTargetFpsRanges: List<Range<Int>> = emptyList(),
    val formatMatrix: List<FormatCapabilityOption> = emptyList()
) {
    fun isFormatSupported(resolution: VideoResolution, fps: Int): Boolean {
        if (formatMatrix.isEmpty()) return fps == 30 && resolution != VideoResolution.UHD_4K
        return formatMatrix.firstOrNull { it.resolution == resolution && it.fps == fps }?.isSupported ?: false
    }

    fun formatStatus(resolution: VideoResolution, fps: Int): FormatCapabilityOption? =
        formatMatrix.firstOrNull { it.resolution == resolution && it.fps == fps }

    val logHardwareTier: LogHardwareTier
        get() = if (supportsContrastCurveTonemap) {
            LogHardwareTier.CUSTOM_FLAT_ISP
        } else {
            LogHardwareTier.CUSTOM_FLAT_PROFILE
        }
}

data class DeviceCapabilities(
    val availableCameras: List<CameraLensOption> = emptyList(),
    val supportedResolutions: List<VideoResolution> = listOf(VideoResolution.FHD_1080P, VideoResolution.HD_720P),
    val supportedFps: List<Int> = listOf(30),
    val highSpeedFpsOptions: List<Int> = emptyList(),
    val supportsH264Hardware: Boolean = true,
    val supportsH265Hardware: Boolean = false,
    val glEsVersion: String = "3.0",
    val totalRamMb: Long = 0L,
    val availableRamMb: Long = 0L,
    val recommendedProfile: PerformanceProfile = PerformanceProfile.BALANCED,
    val defaultFormatMatrix: List<FormatCapabilityOption> = emptyList()
)

enum class ThermalState(val label: String, val isWarning: Boolean) {
    NOMINAL("NOMINAL", false),
    LIGHT("WARM", false),
    MODERATE("HOT", true),
    SEVERE("THERMAL LIMIT", true)
}

data class DetectedSubject(
    val id: Int,
    val normalizedCenterX: Float,
    val normalizedCenterY: Float,
    val normalizedLeft: Float,
    val normalizedTop: Float,
    val normalizedRight: Float,
    val normalizedBottom: Float,
    val areaFraction: Float,
    val isPrimary: Boolean
)
