package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.camera.core.Preview
import com.example.R
import com.example.audio.AudioMeterMonitor
import com.example.audio.OrientationLevelMonitor
import com.example.audio.ThermalAndStorageMonitor
import com.example.camera.CameraController
import com.example.export.ExportRequest
import com.example.export.VideoExporter
import com.example.gallery.CinemaClip
import com.example.gallery.ClipSidecarMetadata
import com.example.gallery.GalleryRepository
import com.example.gpu.GpuPipelineParams
import com.example.lut.BuiltInLuts
import com.example.lut.CubeLut3D
import com.example.lut.CubeLutParser
import com.example.lut.LutBitmapProcessor
import com.example.settings.BokehDepthSettings
import com.example.settings.BokehPreset
import com.example.settings.BokehStyle
import com.example.settings.CameraLensOption
import com.example.settings.CameraMode
import com.example.settings.ColorGradingSettings
import com.example.settings.CustomLutMetadata
import com.example.settings.DetectedSubject
import com.example.settings.DeviceCapabilities
import com.example.settings.LensEffectsSettings
import com.example.settings.LensSimulation
import com.example.settings.MainSection
import com.example.settings.ManualCameraSettings
import com.example.settings.MonitoringSettings
import com.example.settings.PerformanceProfile
import com.example.settings.SavedColorPreset
import com.example.settings.SettingsRepository
import com.example.settings.ThermalState
import com.example.settings.VideoCodec
import com.example.settings.VideoResolution
import com.example.settings.WhiteBalanceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class CineFlowUiState(
    val currentSection: MainSection = MainSection.CAMERA,
    val cameraMode: CameraMode = CameraMode.VIDEO,
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val activeCameraId: String? = null,
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val targetFps: Int = 30,
    val videoCodec: VideoCodec = VideoCodec.H264,
    val timeLapseIntervalSec: Float = 1.0f,
    val performanceProfile: PerformanceProfile = PerformanceProfile.BALANCED,
    val measuredFps: Float = 30f,
    val isBelowTargetFps: Boolean = false,
    val torchEnabled: Boolean = false,
    val zoomRatio: Float = 1.0f,

    // LOG Video & Separated Monitoring
    val logModeEnabled: Boolean = false,
    val logMonitoringRec709Enabled: Boolean = true,
    val logSplitCompare: Boolean = false,
    val logSplitPosition: Float = 0.5f,
    val audioRecordingEnabled: Boolean = true,

    // Recording
    val isRecording: Boolean = false,
    val recordingDurationMs: Long = 0L,
    val lastSavedClipUri: Uri? = null,
    val statusBannerMessage: String? = null,

    // Segmentation & Bokeh
    val bokehDepth: BokehDepthSettings = BokehDepthSettings(enabled = false),
    val detectedSubjects: List<DetectedSubject> = emptyList(),
    val selectedSubjectId: Int? = null,
    val focusPointNormalized: Pair<Float, Float>? = null,

    // Color Lab & Grading
    val availableLuts: List<CubeLut3D> = BuiltInLuts.all,
    val favoriteLutIds: Set<String> = emptySet(),
    val activeLutId: String? = null,
    val activeLutIntensity: Float = 0.85f,
    val colorGrading: ColorGradingSettings = ColorGradingSettings(),
    val savedColorPresets: List<SavedColorPreset> = emptyList(),
    val lutThumbnails: Map<String, Bitmap> = emptyMap(),
    val colorLabPreviewBitmap: Bitmap? = null,
    val colorLabOriginalBitmap: Bitmap? = null,
    val colorLabUseLiveCamera: Boolean = false,
    val bypassCompareActive: Boolean = false,

    // Lens Studio
    val lensEffects: LensEffectsSettings = LensEffectsSettings(),

    // Manual Camera & Monitoring
    val manualSettings: ManualCameraSettings = ManualCameraSettings(),
    val monitoring: MonitoringSettings = MonitoringSettings(),
    val histogramBins: FloatArray = FloatArray(32),
    val highlightClippingFraction: Float = 0f,
    val audioLevelNormalized: Float = 0f,
    val audioDb: Float = -60f,
    val availableStorageMb: Long = 0L,
    val thermalState: ThermalState = ThermalState.NOMINAL,
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,

    // Gallery & Export
    val clips: List<CinemaClip> = emptyList(),
    val clipThumbnails: Map<Long, Bitmap> = emptyMap(),
    val isLoadingGallery: Boolean = false,
    val exportProgress: Float? = null,
    val exportStatusMessage: String? = null
)

class CineFlowViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepo = SettingsRepository(appContext)
    private val galleryRepo = GalleryRepository(appContext)
    private val videoExporter = VideoExporter(appContext)
    private val audioMonitor = AudioMeterMonitor(appContext)
    private val thermalStorageMonitor = ThermalAndStorageMonitor(appContext)
    private val orientationMonitor = OrientationLevelMonitor(appContext)

    private val _uiState = MutableStateFlow(CineFlowUiState())
    val uiState: StateFlow<CineFlowUiState> = _uiState.asStateFlow()

    private var previewRenderJob: Job? = null
    private var baseRefBitmap: Bitmap? = null
    private var thumbRefBitmap: Bitmap? = null

    val cameraController = CameraController(
        context = appContext,
        onMeasuredFps = { fps ->
            _uiState.update { s ->
                val target = if (s.cameraMode == CameraMode.SLOW_MOTION) 30f else s.targetFps.toFloat()
                s.copy(
                    measuredFps = fps,
                    isBelowTargetFps = fps > 1f && fps < (target * 0.80f)
                )
            }
        },
        onSubjectsDetected = { subjects ->
            _uiState.update { s ->
                val selId = s.selectedSubjectId
                val tracked = subjects.firstOrNull { it.id == selId } ?: subjects.firstOrNull { it.isPrimary }
                s.copy(
                    detectedSubjects = subjects,
                    selectedSubjectId = tracked?.id
                )
            }
        },
        onTelemetry = { snap ->
            _uiState.update {
                it.copy(
                    histogramBins = snap.histogramBins,
                    highlightClippingFraction = snap.highlightClippingFraction
                )
            }
        },
        onAudioRecordingAmplitude = { amp ->
            audioMonitor.updateFromRecordingAmplitude(amp)
        },
        onRecordingStateChanged = { recording, durationMs, savedUri, displayName ->
            if (!recording && savedUri != null && displayName != null) {
                val s = _uiState.value
                val activeLutName = s.availableLuts.firstOrNull { it.id == s.activeLutId }?.name ?: "None"
                val activeLens = activeLensOption()
                val logLabel = if (s.logModeEnabled) {
                    activeLens?.logHardwareTier?.shortBadge ?: "CUSTOM FLAT"
                } else ""
                galleryRepo.saveSidecarMetadata(
                    displayName,
                    ClipSidecarMetadata(
                        lutName = if (s.logModeEnabled) "Clean LOG (Unbaked)" else activeLutName,
                        cameraMode = s.cameraMode.displayName,
                        lensSimulation = s.lensEffects.lensSimulation.label,
                        codec = s.videoCodec.label,
                        targetFps = s.targetFps,
                        bokehEnabled = s.bokehDepth.enabled,
                        isLogProfile = s.logModeEnabled,
                        logProfileLabel = logLabel,
                        monitoringLutName = if (s.logModeEnabled && s.logMonitoringRec709Enabled) {
                            if (activeLutName != "None") "Rec.709 + $activeLutName" else "Rec.709"
                        } else activeLutName
                    )
                )
                refreshGallery()
                if (s.audioRecordingEnabled) {
                    audioMonitor.startIdleMonitoring(viewModelScope)
                }
            }
            _uiState.update {
                it.copy(
                    isRecording = recording,
                    recordingDurationMs = durationMs,
                    lastSavedClipUri = savedUri ?: it.lastSavedClipUri,
                    statusBannerMessage = if (!recording && savedUri != null) {
                        if (it.logModeEnabled) "Saved clean LOG clip: $displayName" else "Saved $displayName"
                    } else it.statusBannerMessage
                )
            }
        },
        onCameraError = { msg ->
            _uiState.update { it.copy(statusBannerMessage = msg) }
        }
    )

    init {
        thermalStorageMonitor.start(viewModelScope)
        orientationMonitor.start()
        observeMonitors()
        observePreferences()
        prepareReferenceBitmapsAndThumbnails()
        refreshGallery()
    }

    private fun observeMonitors() {
        viewModelScope.launch {
            audioMonitor.audioLevelNormalized.collect { lvl ->
                _uiState.update { it.copy(audioLevelNormalized = lvl) }
            }
        }
        viewModelScope.launch {
            audioMonitor.audioDb.collect { db ->
                _uiState.update { it.copy(audioDb = db) }
            }
        }
        viewModelScope.launch {
            thermalStorageMonitor.availableStorageMb.collect { mb ->
                _uiState.update { it.copy(availableStorageMb = mb) }
            }
        }
        viewModelScope.launch {
            thermalStorageMonitor.thermalState.collect { thermal ->
                _uiState.update { it.copy(thermalState = thermal) }
            }
        }
        viewModelScope.launch {
            orientationMonitor.rollDegrees.collect { roll ->
                _uiState.update { it.copy(rollDegrees = roll) }
            }
        }
        viewModelScope.launch {
            orientationMonitor.pitchDegrees.collect { pitch ->
                _uiState.update { it.copy(pitchDegrees = pitch) }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            settingsRepo.preferencesFlow.collect { prefs ->
                val customLuts = loadCustomLutsFromFiles(prefs.customLuts)
                val allLuts = BuiltInLuts.all + customLuts
                _uiState.update { s ->
                    s.copy(
                        performanceProfile = prefs.performanceProfile,
                        favoriteLutIds = prefs.favoriteLutIds,
                        activeLutId = prefs.activeLutId,
                        activeLutIntensity = prefs.activeLutIntensity,
                        savedColorPresets = prefs.savedColorPresets,
                        availableLuts = allLuts,
                        monitoring = prefs.monitoring,
                        videoCodec = prefs.preferredCodec,
                        resolution = prefs.preferredResolution,
                        targetFps = prefs.preferredFps,
                        logModeEnabled = prefs.logModeEnabled,
                        logMonitoringRec709Enabled = prefs.logMonitoringRec709Enabled,
                        audioRecordingEnabled = prefs.audioRecordingEnabled
                    )
                }
                syncGpuPipeline()
                refreshColorLabPreview()
            }
        }
    }

    private fun loadCustomLutsFromFiles(metas: List<CustomLutMetadata>): List<CubeLut3D> {
        return metas.mapNotNull { meta ->
            val f = File(meta.filePath)
            if (!f.exists()) return@mapNotNull null
            f.inputStream().use { stream ->
                when (val res = CubeLutParser.parse(stream, meta.id, meta.name, meta.category, meta.description, meta.filePath)) {
                    is CubeLutParser.ParseResult.Success -> res.lut
                    is CubeLutParser.ParseResult.Error -> null
                }
            }
        }
    }

    private fun prepareReferenceBitmapsAndThumbnails() {
        viewModelScope.launch(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val full = BitmapFactory.decodeResource(appContext.resources, R.drawable.img_color_lab_reference, opts) ?: return@launch
            val previewScaled = Bitmap.createScaledBitmap(full, 540, (540f * full.height / full.width).toInt().coerceAtLeast(300), true)
            val thumbScaled = Bitmap.createScaledBitmap(full, 128, (128f * full.height / full.width).toInt().coerceAtLeast(80), true)
            full.recycle()

            baseRefBitmap = previewScaled
            thumbRefBitmap = thumbScaled
            _uiState.update {
                it.copy(
                    colorLabOriginalBitmap = previewScaled,
                    colorLabPreviewBitmap = previewScaled
                )
            }
            refreshColorLabPreview()

            val thumbs = mutableMapOf<String, Bitmap>()
            for (lut in _uiState.value.availableLuts) {
                thumbs[lut.id] = LutBitmapProcessor.processBitmap(thumbScaled, lut, 0.9f)
            }
            _uiState.update { it.copy(lutThumbnails = thumbs) }
        }
    }

    fun startCamera(lifecycleOwner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider) {
        if (_uiState.value.audioRecordingEnabled) {
            audioMonitor.startIdleMonitoring(viewModelScope)
        }
        cameraController.initialize(lifecycleOwner, surfaceProvider) { caps ->
            val defaultCam = caps.availableCameras.firstOrNull { !it.isFront } ?: caps.availableCameras.firstOrNull()
            _uiState.update { s ->
                val (validRes, validFps) = resolveBestSupportedFormat(defaultCam, s.resolution, s.targetFps, caps)
                val validCodec = if (s.videoCodec == VideoCodec.H265 && !caps.supportsH265Hardware) VideoCodec.H264 else s.videoCodec
                s.copy(
                    capabilities = caps,
                    activeCameraId = defaultCam?.cameraId,
                    resolution = validRes,
                    videoCodec = validCodec,
                    targetFps = validFps,
                    performanceProfile = caps.recommendedProfile
                )
            }
            val current = _uiState.value
            cameraController.applyManualAndLogSettings(current.manualSettings, defaultCam, current.logModeEnabled)
            syncGpuPipeline()
        }
    }

    fun onPermissionsGranted() {
        if (_uiState.value.audioRecordingEnabled) {
            audioMonitor.startIdleMonitoring(viewModelScope)
        }
    }

    fun selectSection(section: MainSection) {
        _uiState.update { s ->
            val nextMode = when (section) {
                MainSection.CINEMATIC -> if (s.cameraMode.usesSegmentation) s.cameraMode else CameraMode.CINEMATIC
                MainSection.CAMERA -> if (s.cameraMode == CameraMode.CINEMATIC) CameraMode.VIDEO else s.cameraMode
                else -> s.cameraMode
            }
            val nextBokeh = if (section == MainSection.CINEMATIC) {
                s.bokehDepth.copy(enabled = true)
            } else if (section == MainSection.CAMERA && !nextMode.usesSegmentation) {
                s.bokehDepth.copy(enabled = false)
            } else {
                s.bokehDepth
            }
            s.copy(currentSection = section, cameraMode = nextMode, bokehDepth = nextBokeh)
        }
        syncGpuPipeline()
        if (section == MainSection.GALLERY) refreshGallery()
    }

    fun selectCameraMode(mode: CameraMode) {
        val prevSlowMo = _uiState.value.cameraMode == CameraMode.SLOW_MOTION
        val nextSlowMo = mode == CameraMode.SLOW_MOTION

        _uiState.update { s ->
            val bokehEnabled = mode.usesSegmentation
            val nextLut = if (mode == CameraMode.FILM_MODE && s.activeLutId == null) "kodak_film" else s.activeLutId
            val nextSection = if (mode == CameraMode.CINEMATIC) MainSection.CINEMATIC else if (s.currentSection == MainSection.CINEMATIC) MainSection.CAMERA else s.currentSection
            s.copy(
                currentSection = nextSection,
                cameraMode = mode,
                bokehDepth = s.bokehDepth.copy(enabled = bokehEnabled),
                activeLutId = nextLut
            )
        }
        if (prevSlowMo != nextSlowMo) {
            val activeLens = activeLensOption()
            cameraController.rebind(
                cameraId = _uiState.value.activeCameraId,
                resolution = _uiState.value.resolution,
                fps = _uiState.value.targetFps,
                slowMotion = nextSlowMo,
                logEnabled = _uiState.value.logModeEnabled,
                lensOption = activeLens
            )
            cameraController.applyManualAndLogSettings(
                _uiState.value.manualSettings,
                activeLens,
                _uiState.value.logModeEnabled
            )
        }
        syncGpuPipeline()
    }

    fun switchCamera(cameraId: String? = null) {
        if (_uiState.value.isRecording) return
        val cams = _uiState.value.capabilities.availableCameras
        if (cams.isEmpty()) return
        val nextLens = if (cameraId != null) {
            cams.firstOrNull { it.cameraId == cameraId }
        } else {
            val currIdx = cams.indexOfFirst { it.cameraId == _uiState.value.activeCameraId }
            cams[(currIdx + 1) % cams.size]
        } ?: return

        val (validRes, validFps) = resolveBestSupportedFormat(
            lens = nextLens,
            requestedRes = _uiState.value.resolution,
            requestedFps = _uiState.value.targetFps,
            caps = _uiState.value.capabilities
        )
        val adjustedNotice = if (validRes != _uiState.value.resolution || validFps != _uiState.value.targetFps) {
            "${nextLens.label} adjusted to ${validRes.label} ${validFps}fps"
        } else null

        _uiState.update {
            it.copy(
                activeCameraId = nextLens.cameraId,
                resolution = validRes,
                targetFps = validFps,
                torchEnabled = false,
                statusBannerMessage = adjustedNotice ?: it.statusBannerMessage
            )
        }
        cameraController.rebind(
            cameraId = nextLens.cameraId,
            resolution = validRes,
            fps = validFps,
            slowMotion = _uiState.value.cameraMode == CameraMode.SLOW_MOTION,
            logEnabled = _uiState.value.logModeEnabled,
            lensOption = nextLens
        )
        cameraController.applyManualAndLogSettings(
            _uiState.value.manualSettings,
            nextLens,
            _uiState.value.logModeEnabled
        )
    }

    fun setVideoFormat(resolution: VideoResolution, fps: Int, codec: VideoCodec) {
        if (_uiState.value.isRecording) {
            _uiState.update { it.copy(statusBannerMessage = "Stop recording before changing format") }
            return
        }
        val caps = _uiState.value.capabilities
        val activeLens = activeLensOption()
        val safeCodec = if (codec == VideoCodec.H265 && !caps.supportsH265Hardware) VideoCodec.H264 else codec

        val requestedStatus = activeLens?.formatStatus(resolution, fps)
        if (requestedStatus != null && !requestedStatus.isSupported) {
            val reason = requestedStatus.unavailableReason ?: "${resolution.label} ${fps}fps unavailable on this device"
            _uiState.update { it.copy(statusBannerMessage = "Unavailable: $reason") }
            return
        }

        val (safeRes, safeFps) = resolveBestSupportedFormat(activeLens, resolution, fps, caps)
        _uiState.update { it.copy(resolution = safeRes, targetFps = safeFps, videoCodec = safeCodec) }
        viewModelScope.launch { settingsRepo.setVideoFormat(safeRes, safeFps, safeCodec) }
        cameraController.rebind(
            cameraId = _uiState.value.activeCameraId,
            resolution = safeRes,
            fps = safeFps,
            slowMotion = _uiState.value.cameraMode == CameraMode.SLOW_MOTION,
            logEnabled = _uiState.value.logModeEnabled,
            lensOption = activeLens
        )
        cameraController.applyManualAndLogSettings(
            _uiState.value.manualSettings,
            activeLens,
            _uiState.value.logModeEnabled
        )
    }

    fun toggleLogMode() {
        val next = !_uiState.value.logModeEnabled
        setLogSettings(logEnabled = next, rec709MonitorEnabled = _uiState.value.logMonitoringRec709Enabled)
    }

    fun setLogSettings(logEnabled: Boolean, rec709MonitorEnabled: Boolean) {
        val lens = activeLensOption()
        val banner = if (logEnabled) {
            lens?.logHardwareTier?.honestDescription
                ?: "Custom Flat Profile enabled (monitoring LUT excluded from recording)"
        } else null
        _uiState.update {
            it.copy(
                logModeEnabled = logEnabled,
                logMonitoringRec709Enabled = rec709MonitorEnabled,
                logSplitCompare = if (!logEnabled) false else it.logSplitCompare,
                statusBannerMessage = banner
            )
        }
        viewModelScope.launch { settingsRepo.setLogSettings(logEnabled, rec709MonitorEnabled) }
        cameraController.applyManualAndLogSettings(_uiState.value.manualSettings, lens, logEnabled)
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun toggleLogSplitCompare() {
        _uiState.update { it.copy(logSplitCompare = !it.logSplitCompare) }
        syncGpuPipeline()
    }

    fun setLogSplitPosition(fraction: Float) {
        _uiState.update { it.copy(logSplitPosition = fraction.coerceIn(0.1f, 0.9f)) }
        syncGpuPipeline()
    }

    fun toggleAudioRecording() {
        if (_uiState.value.isRecording) return
        val next = !_uiState.value.audioRecordingEnabled
        _uiState.update {
            it.copy(
                audioRecordingEnabled = next,
                audioLevelNormalized = if (next) it.audioLevelNormalized else 0f,
                audioDb = if (next) it.audioDb else -60f
            )
        }
        if (next) {
            audioMonitor.startIdleMonitoring(viewModelScope)
        } else {
            audioMonitor.stopIdleMonitoring()
        }
        viewModelScope.launch { settingsRepo.setAudioRecordingEnabled(next) }
    }

    fun setPerformanceProfile(profile: PerformanceProfile) {
        _uiState.update { it.copy(performanceProfile = profile) }
        viewModelScope.launch { settingsRepo.setPerformanceProfile(profile) }
        syncGpuPipeline()
    }

    fun setTimeLapseInterval(seconds: Float) {
        _uiState.update { it.copy(timeLapseIntervalSec = seconds) }
    }

    fun toggleRecording() {
        val s = _uiState.value
        if (s.isRecording) {
            cameraController.stopRecording()
        } else {
            if (s.availableStorageMb in 1L..250L) {
                _uiState.update { it.copy(statusBannerMessage = "Low storage warning: only ${s.availableStorageMb} MB free") }
            }
            cameraController.startRecording(
                isTimeLapse = s.cameraMode == CameraMode.TIME_LAPSE,
                timeLapseIntervalSec = s.timeLapseIntervalSec,
                codec = s.videoCodec,
                audioEnabled = s.audioRecordingEnabled,
                logEnabled = s.logModeEnabled,
                onBeforeAudioCapture = { audioMonitor.stopIdleMonitoring() }
            )
        }
    }

    fun toggleTorch() {
        val enabled = cameraController.toggleTorch()
        _uiState.update { it.copy(torchEnabled = enabled) }
    }

    fun setZoomRatio(ratio: Float) {
        _uiState.update { it.copy(zoomRatio = ratio) }
        cameraController.setZoomRatio(ratio)
    }

    fun tapToFocusOrSelectSubject(normX: Float, normY: Float) {
        val subjects = _uiState.value.detectedSubjects
        val hit = subjects.firstOrNull { sub ->
            normX in sub.normalizedLeft..sub.normalizedRight && normY in sub.normalizedTop..sub.normalizedBottom
        }
        val lock = _uiState.value.manualSettings.focusLocked
        _uiState.update {
            it.copy(
                focusPointNormalized = normX to normY,
                selectedSubjectId = hit?.id ?: it.selectedSubjectId
            )
        }
        cameraController.tapToFocus(normX, normY, lock)
    }

    fun rackFocusToSubject(subject: DetectedSubject) {
        _uiState.update {
            it.copy(
                selectedSubjectId = subject.id,
                focusPointNormalized = subject.normalizedCenterX to subject.normalizedCenterY
            )
        }
        cameraController.tapToFocus(subject.normalizedCenterX, subject.normalizedCenterY, _uiState.value.manualSettings.focusLocked)
    }

    fun updateBokehDepth(transform: (BokehDepthSettings) -> BokehDepthSettings) {
        _uiState.update { s ->
            val updated = transform(s.bokehDepth)
            s.copy(bokehDepth = updated)
        }
        syncGpuPipeline()
    }

    fun applyBokehPreset(preset: BokehPreset) {
        _uiState.update { s ->
            s.copy(bokehDepth = BokehDepthSettings.fromPreset(preset, enabled = true))
        }
        syncGpuPipeline()
    }

    fun selectBokehStyle(style: BokehStyle) {
        updateBokehDepth { it.copy(bokehStyle = style, activePreset = null, enabled = true) }
    }

    fun selectLut(lutId: String?, intensity: Float = _uiState.value.activeLutIntensity) {
        _uiState.update { it.copy(activeLutId = lutId, activeLutIntensity = intensity) }
        viewModelScope.launch { settingsRepo.setActiveLut(lutId, intensity) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun setLutIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        _uiState.update { it.copy(activeLutIntensity = clamped) }
        viewModelScope.launch { settingsRepo.setActiveLut(_uiState.value.activeLutId, clamped) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun toggleFavoriteLut(lutId: String) {
        viewModelScope.launch { settingsRepo.toggleFavoriteLut(lutId) }
    }

    fun importCubeLut(uri: Uri, displayName: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val id = "custom_${UUID.randomUUID().toString().take(8)}"
                val fallback = displayName?.substringBeforeLast('.') ?: "Custom LUT"
                val lutsDir = File(appContext.filesDir, "luts").apply { mkdirs() }
                val destFile = File(lutsDir, "${id}.cube")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("Unable to open selected .cube file")

                val parseResult = destFile.inputStream().use { stream ->
                    CubeLutParser.parse(stream, id, fallback, "Imported", "Imported 3D .cube LUT", destFile.absolutePath)
                }
                when (parseResult) {
                    is CubeLutParser.ParseResult.Success -> {
                        val lut = parseResult.lut
                        settingsRepo.addCustomLut(
                            CustomLutMetadata(
                                id = lut.id,
                                name = lut.name,
                                filePath = destFile.absolutePath,
                                category = "Imported",
                                description = "${lut.size}x${lut.size}x${lut.size} 3D .cube LUT"
                            )
                        )
                        thumbRefBitmap?.let { thumb ->
                            val bmp = LutBitmapProcessor.processBitmap(thumb, lut, 0.9f)
                            _uiState.update { it.copy(lutThumbnails = it.lutThumbnails + (lut.id to bmp)) }
                        }
                        settingsRepo.setActiveLut(lut.id, _uiState.value.activeLutIntensity)
                        _uiState.update { it.copy(statusBannerMessage = "Imported LUT: ${lut.name}") }
                    }
                    is CubeLutParser.ParseResult.Error -> {
                        destFile.delete()
                        _uiState.update { it.copy(statusBannerMessage = parseResult.message) }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(statusBannerMessage = "LUT import failed: ${e.message}") }
            }
        }
    }

    fun deleteCustomLut(lut: CubeLut3D) {
        if (lut.isBuiltIn) return
        viewModelScope.launch(Dispatchers.IO) {
            lut.filePath?.let { File(it).delete() }
            settingsRepo.removeCustomLut(lut.id)
            if (_uiState.value.activeLutId == lut.id) {
                settingsRepo.setActiveLut(null, _uiState.value.activeLutIntensity)
            }
        }
    }

    fun updateColorGrading(transform: (ColorGradingSettings) -> ColorGradingSettings) {
        _uiState.update { s -> s.copy(colorGrading = transform(s.colorGrading)) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun resetColorGrading() {
        _uiState.update { it.copy(colorGrading = ColorGradingSettings()) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun saveColorPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val preset = SavedColorPreset(
            id = UUID.randomUUID().toString().take(8),
            name = trimmed,
            grading = _uiState.value.colorGrading
        )
        viewModelScope.launch { settingsRepo.saveColorPreset(preset) }
        _uiState.update { it.copy(statusBannerMessage = "Saved color preset: $trimmed") }
    }

    fun applyColorPreset(preset: SavedColorPreset) {
        _uiState.update { it.copy(colorGrading = preset.grading) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun deleteColorPreset(presetId: String) {
        viewModelScope.launch { settingsRepo.deleteColorPreset(presetId) }
    }

    fun toggleColorLabSource(useLive: Boolean) {
        _uiState.update { it.copy(colorLabUseLiveCamera = useLive) }
    }

    fun setBypassCompare(bypass: Boolean) {
        _uiState.update { it.copy(bypassCompareActive = bypass) }
        syncGpuPipeline()
    }

    fun updateLensEffects(transform: (LensEffectsSettings) -> LensEffectsSettings) {
        _uiState.update { it.copy(lensEffects = transform(it.lensEffects)) }
        syncGpuPipeline()
        refreshColorLabPreview()
    }

    fun selectLensSimulation(sim: LensSimulation) {
        updateLensEffects {
            it.copy(
                lensSimulation = sim,
                vignette = sim.baseVignette
            )
        }
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        val updated = transform(_uiState.value.manualSettings)
        _uiState.update { it.copy(manualSettings = updated) }
        cameraController.applyManualAndLogSettings(updated, activeLensOption(), _uiState.value.logModeEnabled)
        syncGpuPipeline()
    }

    fun updateMonitoring(transform: (MonitoringSettings) -> MonitoringSettings) {
        val updated = transform(_uiState.value.monitoring)
        _uiState.update { it.copy(monitoring = updated) }
        viewModelScope.launch { settingsRepo.updateMonitoring(updated) }
        syncGpuPipeline()
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingGallery = true) }
            val clips = galleryRepo.loadClips()
            _uiState.update { it.copy(clips = clips, isLoadingGallery = false) }
            clips.forEach { clip ->
                if (!_uiState.value.clipThumbnails.containsKey(clip.id)) {
                    launch {
                        val bmp = galleryRepo.loadThumbnail(clip.uri)
                        if (bmp != null) {
                            _uiState.update { s ->
                                s.copy(clipThumbnails = s.clipThumbnails + (clip.id to bmp))
                            }
                        }
                    }
                }
            }
        }
    }

    fun renameClip(clip: CinemaClip, newName: String) {
        viewModelScope.launch {
            if (galleryRepo.renameClip(clip, newName)) {
                refreshGallery()
                _uiState.update { it.copy(statusBannerMessage = "Clip renamed") }
            }
        }
    }

    fun deleteClip(clip: CinemaClip) {
        viewModelScope.launch {
            if (galleryRepo.deleteClip(clip)) {
                refreshGallery()
                _uiState.update { it.copy(statusBannerMessage = "Clip deleted") }
            }
        }
    }

    fun createShareIntent(clip: CinemaClip) = galleryRepo.createShareIntent(clip)

    fun exportClip(clip: CinemaClip, resolution: VideoResolution, fps: Int, codec: VideoCodec) {
        _uiState.update { it.copy(exportProgress = 0.01f, exportStatusMessage = "Exporting ${resolution.label} ${fps}fps ${codec.label}...") }
        videoExporter.exportClip(
            request = ExportRequest(
                sourceUri = clip.uri,
                sourceName = clip.displayName,
                resolution = resolution,
                targetFps = fps,
                codec = codec
            ),
            onProgress = { prog ->
                _uiState.update { it.copy(exportProgress = prog) }
            },
            onCompleted = { _ ->
                _uiState.update {
                    it.copy(
                        exportProgress = null,
                        exportStatusMessage = "Export saved to Movies/CineFlowPro"
                    )
                }
                refreshGallery()
            },
            onError = { err ->
                _uiState.update {
                    it.copy(
                        exportProgress = null,
                        exportStatusMessage = "Export error: $err"
                    )
                }
            }
        )
    }

    fun clearExportMessage() {
        _uiState.update { it.copy(exportStatusMessage = null) }
    }

    private fun resolveBestSupportedFormat(
        lens: CameraLensOption?,
        requestedRes: VideoResolution,
        requestedFps: Int,
        caps: DeviceCapabilities
    ): Pair<VideoResolution, Int> {
        val matrix = lens?.formatMatrix?.takeIf { it.isNotEmpty() } ?: caps.defaultFormatMatrix
        if (matrix.isEmpty()) {
            val safeRes = if (caps.supportedResolutions.contains(requestedRes)) requestedRes else VideoResolution.FHD_1080P
            val safeFps = if (caps.supportedFps.contains(requestedFps)) requestedFps else 30
            return safeRes to safeFps
        }
        val exact = matrix.firstOrNull { it.resolution == requestedRes && it.fps == requestedFps && it.isSupported }
        if (exact != null) return exact.resolution to exact.fps

        val sameResOtherFps = matrix.firstOrNull { it.resolution == requestedRes && it.isSupported && it.fps == 30 }
            ?: matrix.firstOrNull { it.resolution == requestedRes && it.isSupported }
        if (sameResOtherFps != null) return sameResOtherFps.resolution to sameResOtherFps.fps

        val fallback = matrix.firstOrNull { it.resolution == VideoResolution.FHD_1080P && it.fps == 30 && it.isSupported }
            ?: matrix.firstOrNull { it.isSupported }
        return if (fallback != null) fallback.resolution to fallback.fps else VideoResolution.FHD_1080P to 30
    }

    private fun activeLensOption(): CameraLensOption? {
        val id = _uiState.value.activeCameraId
        return _uiState.value.capabilities.availableCameras.firstOrNull { it.cameraId == id }
    }

    private fun syncGpuPipeline() {
        val s = _uiState.value
        val activeLut = s.availableLuts.firstOrNull { it.id == s.activeLutId }

        // If Custom Kelvin is active, apply subtle GPU temperature offset around 5500K neutral
        val kelvinDelta = if (s.manualSettings.whiteBalanceMode == WhiteBalanceMode.CUSTOM_KELVIN) {
            ((s.manualSettings.customKelvin - 5500) / 3500f).coerceIn(-0.8f, 0.8f)
        } else 0f

        val effectiveGrading = s.colorGrading.copy(
            temperature = (s.colorGrading.temperature + kelvinDelta).coerceIn(-1f, 1f)
        )

        val gpuParams = GpuPipelineParams(
            bokeh = s.bokehDepth,
            grading = effectiveGrading,
            lens = s.lensEffects,
            lut = activeLut,
            lutIntensity = s.activeLutIntensity,
            showFocusPeaking = s.monitoring.showFocusPeaking,
            performanceProfile = s.performanceProfile,
            bypassEffectsForCompare = s.bypassCompareActive,
            logModeEnabled = s.logModeEnabled,
            logMonitorRec709 = s.logMonitoringRec709Enabled,
            logSplitCompare = s.logSplitCompare,
            logSplitPosition = s.logSplitPosition
        )
        cameraController.updateGpuParams(gpuParams, s.cameraMode, s.performanceProfile)
    }

    private fun refreshColorLabPreview() {
        val base = baseRefBitmap ?: return
        previewRenderJob?.cancel()
        previewRenderJob = viewModelScope.launch(Dispatchers.Default) {
            val s = _uiState.value
            val activeLut = s.availableLuts.firstOrNull { it.id == s.activeLutId }
            val processed = LutBitmapProcessor.processBitmap(
                source = base,
                lut = activeLut,
                lutIntensity = s.activeLutIntensity,
                grading = s.colorGrading,
                lens = s.lensEffects,
                previewAsLogToRec709 = s.logModeEnabled && s.logMonitoringRec709Enabled
            )
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(colorLabPreviewBitmap = processed) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioMonitor.stopIdleMonitoring()
        thermalStorageMonitor.stop()
        orientationMonitor.stop()
        videoExporter.cancel()
        cameraController.release()
    }
}
