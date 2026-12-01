package com.example.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.LifecycleOwner
import com.example.camera.capabilities.DeviceCapabilityDetector
import com.example.camera.recording.TimeLapseVideoEncoder
import com.example.gpu.CineFlowSurfaceProcessor
import com.example.gpu.GpuPipelineParams
import com.example.segmentation.FrameTelemetrySnapshot
import com.example.segmentation.HumanSegmentationEngine
import com.example.settings.CameraLensOption
import com.example.settings.CameraMode
import com.example.settings.DetectedSubject
import com.example.settings.DeviceCapabilities
import com.example.settings.ManualCameraSettings
import com.example.settings.PerformanceProfile
import com.example.settings.VideoCodec
import com.example.settings.VideoResolution
import com.example.settings.WhiteBalanceMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CineFlowCameraEffect(
    targets: Int,
    executor: Executor,
    processor: CineFlowSurfaceProcessor,
    errorListener: Consumer<Throwable>
) : CameraEffect(targets, executor, processor, errorListener)

class CameraController(
    private val context: Context,
    private val onMeasuredFps: (Float) -> Unit,
    private val onSubjectsDetected: (List<DetectedSubject>) -> Unit,
    private val onTelemetry: (FrameTelemetrySnapshot) -> Unit,
    private val onAudioRecordingAmplitude: (Double) -> Unit,
    private val onRecordingStateChanged: (Boolean, Long, Uri?, String?) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var preview: Preview? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var activeRecording: Recording? = null
    private var timeLapseEncoder: TimeLapseVideoEncoder? = null
    private var activeTimeLapseName: String? = null

    private var surfaceProvider: Preview.SurfaceProvider? = null
    private var lastLifecycleOwner: LifecycleOwner? = null

    val surfaceProcessor = CineFlowSurfaceProcessor(onMeasuredFps)

    val segmentationEngine = HumanSegmentationEngine(
        onMaskReady = { buffer, w, h, subjects ->
            surfaceProcessor.updateSegmentationMask(buffer, w, h)
            onSubjectsDetected(subjects)
        },
        onTelemetryReady = onTelemetry
    )

    private var currentCameraId: String? = null
    private var currentResolution: VideoResolution = VideoResolution.FHD_1080P
    private var currentFps: Int = 30
    private var currentSlowMotion: Boolean = false
    private var currentTorchEnabled: Boolean = false
    private var currentZoomRatio: Float = 1.0f

    fun initialize(
        lifecycleOwner: LifecycleOwner,
        providerSurface: Preview.SurfaceProvider,
        onCapabilitiesReady: (DeviceCapabilities) -> Unit
    ) {
        lastLifecycleOwner = lifecycleOwner
        surfaceProvider = providerSurface

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val caps = DeviceCapabilityDetector.detect(context, provider)
                onCapabilitiesReady(caps)
                if (currentCameraId == null) {
                    currentCameraId = caps.availableCameras.firstOrNull { !it.isFront }?.cameraId
                        ?: caps.availableCameras.firstOrNull()?.cameraId
                }
                bindCamera(lifecycleOwner, caps.availableCameras.firstOrNull { it.cameraId == currentCameraId })
            } catch (e: Exception) {
                Log.e("CameraController", "Camera initialization error", e)
                onCameraError("Camera initialization failed: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun rebind(
        cameraId: String? = currentCameraId,
        resolution: VideoResolution = currentResolution,
        fps: Int = currentFps,
        slowMotion: Boolean = currentSlowMotion,
        lensOption: CameraLensOption? = null
    ) {
        val owner = lastLifecycleOwner ?: return
        currentCameraId = cameraId
        currentResolution = resolution
        currentFps = fps
        currentSlowMotion = slowMotion
        bindCamera(owner, lensOption)
    }

    private fun bindCamera(lifecycleOwner: LifecycleOwner, lensOption: CameraLensOption?) {
        val provider = cameraProvider ?: return
        val sp = surfaceProvider ?: return

        val isFront = lensOption?.isFront == true
        segmentationEngine.isFrontCamera = isFront

        try {
            provider.unbindAll()

            val selector = DeviceCapabilityDetector.selectorForCameraId(currentCameraId)

            val quality = when (currentResolution) {
                VideoResolution.UHD_4K -> Quality.UHD
                VideoResolution.FHD_1080P -> Quality.FHD
                VideoResolution.HD_720P -> Quality.HD
            }
            val qualitySelector = QualitySelector.from(
                quality,
                FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
            )

            val prev = Preview.Builder()
                .setTargetRotation(Surface.ROTATION_0)
                .build()
                .apply {
                    setSurfaceProvider(sp)
                }
            preview = prev

            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .setTargetVideoEncodingBitRate(
                    when (currentResolution) {
                        VideoResolution.UHD_4K -> 36_000_000
                        VideoResolution.FHD_1080P -> 18_000_000
                        VideoResolution.HD_720P -> 10_000_000
                    }
                )
                .build()
            val vc = VideoCapture.Builder(recorder)
                .setTargetRotation(Surface.ROTATION_0)
                .build()
            videoCapture = vc

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(Surface.ROTATION_0)
                .build()
                .apply {
                    setAnalyzer(analysisExecutor) { imageProxy ->
                        segmentationEngine.processImageProxy(imageProxy)
                    }
                }
            imageAnalysis = analysis

            // Slow-motion path using HighSpeedVideoSessionConfig when hardware supports it
            if (currentSlowMotion && bindHighSpeedIfSupported(provider, lifecycleOwner, selector, prev, vc)) {
                return
            }

            val cameraEffect = CineFlowCameraEffect(
                targets = CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                executor = surfaceProcessor.glExecutor,
                processor = surfaceProcessor,
                errorListener = { t ->
                    Log.e("CineFlowCameraEffect", "Effect pipeline error", t)
                }
            )

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(prev)
                .addUseCase(vc)
                .addUseCase(analysis)
                .addEffect(cameraEffect)
                .build()

            boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)
        } catch (e: Exception) {
            Log.e("CameraController", "Binding camera failed, falling back to basic Preview+Video", e)
            try {
                provider.unbindAll()
                val selector = DeviceCapabilityDetector.selectorForCameraId(currentCameraId)
                val prev = Preview.Builder().build().apply { setSurfaceProvider(sp) }
                val vc = VideoCapture.withOutput(Recorder.Builder().build())
                preview = prev
                videoCapture = vc
                boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, prev, vc)
                onCameraError("GPU effect fallback active on this camera stream")
            } catch (e2: Exception) {
                onCameraError("Camera binding failed: ${e2.message}")
            }
        }
    }

    @OptIn(
        androidx.camera.video.ExperimentalHighSpeedVideo::class,
        androidx.camera.core.ExperimentalSessionConfig::class
    )
    private fun bindHighSpeedIfSupported(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: androidx.camera.core.CameraSelector,
        prev: Preview,
        vc: VideoCapture<Recorder>
    ): Boolean {
        return try {
            val infos = selector.filter(provider.availableCameraInfos)
            val info = infos.firstOrNull() ?: return false
            val hsCaps = Recorder.getHighSpeedVideoCapabilities(info) ?: return false
            val hsQualities = hsCaps.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
            if (hsQualities.isEmpty()) return false

            val hsConfigBuilder = HighSpeedVideoSessionConfig.Builder(vc)
                .setPreview(prev)
                .setSlowMotionEnabled(true)

            val ranges = info.getSupportedFrameRateRanges(hsConfigBuilder.build())
            val preferred = ranges.firstOrNull { it.upper >= 120 } ?: ranges.firstOrNull() ?: return false
            hsConfigBuilder.setFrameRateRange(preferred)

            boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, hsConfigBuilder.build())
            true
        } catch (_: Exception) {
            false
        }
    }

    fun updateGpuParams(params: GpuPipelineParams, mode: CameraMode, profile: PerformanceProfile) {
        surfaceProcessor.params = params
        segmentationEngine.segmentationEnabled = mode.usesSegmentation
        segmentationEngine.performanceProfile = profile
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualSettings(manual: ManualCameraSettings, lens: CameraLensOption?) {
        val cam = boundCamera ?: return
        try {
            val c2Control = Camera2CameraControl.from(cam.cameraControl)
            val builder = CaptureRequestOptions.Builder()

            if (manual.autoIso && manual.autoShutter) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
            } else if (lens?.supportsManualSensor == true) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                val safeIso = lens.isoRange?.let { manual.iso.coerceIn(it.lower, it.upper) } ?: manual.iso
                val safeExp = lens.exposureTimeRangeNs?.let {
                    manual.shutterTimeNs.coerceIn(it.lower, it.upper)
                } ?: manual.shutterTimeNs
                builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, safeIso)
                builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, safeExp)
            }

            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, manual.exposureLocked)

            if (manual.autoFocus) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
            } else if (lens?.supportsManualFocus == true) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                val clampedFocus = manual.focusDistanceDiopters.coerceIn(0f, lens.minFocusDistance)
                builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, clampedFocus)
            }

            if (manual.whiteBalanceMode != WhiteBalanceMode.CUSTOM_KELVIN) {
                val modeInt = manual.whiteBalanceMode.camera2Mode
                if (lens == null || lens.supportedAwbModes.contains(modeInt)) {
                    builder.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, modeInt)
                }
            }

            c2Control.setCaptureRequestOptions(builder.build())

            val clampedEv = lens?.exposureCompRange?.let {
                manual.exposureCompensationIndex.coerceIn(it.lower, it.upper)
            } ?: manual.exposureCompensationIndex
            cam.cameraControl.setExposureCompensationIndex(clampedEv)
        } catch (e: Exception) {
            Log.w("CameraController", "Manual Camera2Interop update skipped", e)
        }
    }

    fun tapToFocus(normalizedX: Float, normalizedY: Float, lockFocus: Boolean) {
        val cam = boundCamera ?: return
        try {
            val factory: MeteringPointFactory = SurfaceOrientedMeteringPointFactory(1f, 1f)
            val point = factory.createPoint(normalizedX.coerceIn(0.05f, 0.95f), normalizedY.coerceIn(0.05f, 0.95f))
            val builder = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            if (lockFocus) {
                builder.disableAutoCancel()
            } else {
                builder.setAutoCancelDuration(3, TimeUnit.SECONDS)
            }
            cam.cameraControl.startFocusAndMetering(builder.build())
        } catch (_: Exception) {
        }
    }

    fun setZoomRatio(ratio: Float) {
        currentZoomRatio = ratio
        boundCamera?.cameraControl?.setZoomRatio(ratio)
    }

    fun toggleTorch(): Boolean {
        currentTorchEnabled = !currentTorchEnabled
        boundCamera?.cameraControl?.enableTorch(currentTorchEnabled)
        return currentTorchEnabled
    }

    fun startRecording(
        isTimeLapse: Boolean,
        timeLapseIntervalSec: Float,
        codec: VideoCodec,
        onBeforeAudioCapture: () -> Unit
    ) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "CINEFLOW_${timestamp}.mp4"

        if (isTimeLapse) {
            val encoder = TimeLapseVideoEncoder(
                context = context,
                width = 1080,
                height = 1920,
                codec = codec,
                outputFps = 30
            )
            val surf = encoder.start()
            if (surf == null) {
                onCameraError("Failed to start Time-Lapse hardware encoder")
                return
            }
            timeLapseEncoder = encoder
            activeTimeLapseName = displayName
            val intervalNs = (timeLapseIntervalSec * 1_000_000_000.0).toLong().coerceAtLeast(250_000_000L)
            surfaceProcessor.attachExtraTimeLapseSurface(surf, 1080, 1920, intervalNs) {
                encoder.drainEncoder(false)
            }
            onRecordingStateChanged(true, 0L, null, displayName)
            return
        }

        val vc = videoCapture ?: run {
            onCameraError("VideoCapture not ready")
            return
        }

        onBeforeAudioCapture()

        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineFlowPro")
            }
        }
        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(contentValues)
            .build()

        var pending = vc.output.prepareRecording(context, outputOptions)
        val hasAudio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasAudio) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    onRecordingStateChanged(true, 0L, null, displayName)
                }
                is VideoRecordEvent.Status -> {
                    val durationNs = event.recordingStats.recordedDurationNanos
                    val audioStats = event.recordingStats.audioStats
                    if (audioStats.hasAudio()) {
                        onAudioRecordingAmplitude(audioStats.audioAmplitude)
                    }
                    onRecordingStateChanged(true, durationNs / 1_000_000L, null, displayName)
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    val uri = if (!event.hasError()) event.outputResults.outputUri else null
                    if (event.hasError()) {
                        onCameraError("Recording finalized with error (${event.error})")
                    }
                    onRecordingStateChanged(false, 0L, uri, displayName)
                }
            }
        }
    }

    fun stopRecording() {
        val tl = timeLapseEncoder
        if (tl != null) {
            surfaceProcessor.attachExtraTimeLapseSurface(null, 0, 0, 0L, null)
            val name = activeTimeLapseName ?: "CINEFLOW_TL_${System.currentTimeMillis()}.mp4"
            timeLapseEncoder = null
            activeTimeLapseName = null
            val uri = tl.stopAndSave(name)
            onRecordingStateChanged(false, 0L, uri, name)
            return
        }
        activeRecording?.stop()
        activeRecording = null
    }

    fun release() {
        activeRecording?.stop()
        activeRecording = null
        timeLapseEncoder?.stopAndSave("CINEFLOW_TL_ABORT.mp4")
        timeLapseEncoder = null
        segmentationEngine.release()
        surfaceProcessor.release()
        analysisExecutor.shutdown()
        cameraProvider?.unbindAll()
    }
}
