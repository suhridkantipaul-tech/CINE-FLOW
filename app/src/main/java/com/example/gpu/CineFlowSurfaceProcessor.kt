package com.example.gpu

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.example.lut.CubeLut3D
import com.example.settings.BokehDepthSettings
import com.example.settings.ColorGradingSettings
import com.example.settings.LensEffectsSettings
import com.example.settings.PerformanceProfile
import com.example.shaders.CinemaShaders
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

data class GpuPipelineParams(
    val bokeh: BokehDepthSettings = BokehDepthSettings(),
    val grading: ColorGradingSettings = ColorGradingSettings(),
    val lens: LensEffectsSettings = LensEffectsSettings(),
    val lut: CubeLut3D? = null,
    val lutIntensity: Float = 0.85f,
    val showFocusPeaking: Boolean = false,
    val performanceProfile: PerformanceProfile = PerformanceProfile.BALANCED,
    val bypassEffectsForCompare: Boolean = false,
    val logModeEnabled: Boolean = false,
    val logMonitorRec709: Boolean = true,
    val logSplitCompare: Boolean = false,
    val logSplitPosition: Float = 0.5f
)

class CineFlowSurfaceProcessor(
    private val onMeasuredFps: (Float) -> Unit
) : SurfaceProcessor {

    private val glThread = HandlerThread("CineFlowGL").apply { start() }
    val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = Executor { command -> glHandler.post(command) }

    private val isReleased = AtomicBoolean(false)

    @Volatile
    var params: GpuPipelineParams = GpuPipelineParams()

    @Volatile
    private var extraEncoderSurface: Surface? = null
    private var extraEncoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var extraEncoderWidth = 0
    private var extraEncoderHeight = 0
    private var extraFrameCaptureIntervalNs = 0L
    private var lastExtraCaptureNs = 0L
    private var onExtraFrameEncoded: ((Long) -> Unit)? = null

    private var eglCore: EglCore? = null
    private var oesTexId = 0
    private var maskTexId = 0
    private var maskTexWidth = 0
    private var maskTexHeight = 0
    private var hasValidMask = false

    private var lutTexId = 0
    private var uploadedLutId: String? = null
    private var uploadedLutSize = 0

    // Programs
    private var progPreprocess = 0
    private var progMaskRefine = 0
    private var progBokeh = 0
    private var progComposite = 0
    private var progBlit = 0

    // Reusable FBOs
    private var fboScene = 0
    private var texScene = 0
    private var fboMask = 0
    private var texMaskRefined = 0
    private var fboBokehA = 0
    private var texBokehA = 0
    private var fboBokehB = 0
    private var texBokehB = 0
    private var fboFinal = 0
    private var texRecord = 0
    private var texPreview = 0
    private var fboWidth = 0
    private var fboHeight = 0

    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            // x, y, u, v
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                     1f, -1f, 1f, 0f,
                    -1f,  1f, 0f, 1f,
                     1f,  1f, 1f, 1f
                )
            )
            position(0)
        }

    private var vaoId = 0
    private var vboId = 0

    private val outputSurfaces = LinkedHashMap<SurfaceOutput, OutputTarget>()
    private val stMatrix = FloatArray(16)
    private val previewMatrix = FloatArray(16)
    private val videoMatrix = FloatArray(16)
    private val invPreviewMatrix = FloatArray(16)
    private val videoToUprightMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private var hasPreviewMatrix = false

    private var pendingInputRequest: SurfaceRequest? = null
    private var activeSurfaceTexture: SurfaceTexture? = null
    private var activeInputSurface: Surface? = null

    // FPS tracking
    private var fpsFrameCount = 0
    private var fpsWindowStartNs = 0L
    private var startTimeNs = System.nanoTime()

    private class OutputTarget(
        val surfaceOutput: SurfaceOutput,
        val surface: Surface,
        val eglSurface: EGLSurface
    )

    init {
        glHandler.post { initGl() }
    }

    private fun initGl() {
        try {
            val core = EglCore()
            eglCore = core
            core.makeDefaultCurrent()

            val textures = IntArray(3)
            GLES30.glGenTextures(3, textures, 0)
            oesTexId = textures[0]
            maskTexId = textures[1]
            lutTexId = textures[2]

            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

            progPreprocess = CinemaShaders.buildProgram(CinemaShaders.FULLSCREEN_VERTEX, CinemaShaders.OES_PREPROCESS_FRAGMENT)
            progMaskRefine = CinemaShaders.buildProgram(CinemaShaders.FULLSCREEN_VERTEX, CinemaShaders.MASK_REFINE_FRAGMENT)
            progBokeh = CinemaShaders.buildProgram(CinemaShaders.FULLSCREEN_VERTEX, CinemaShaders.BOKEH_FRAGMENT)
            progComposite = CinemaShaders.buildProgram(CinemaShaders.FULLSCREEN_VERTEX, CinemaShaders.COMPOSITE_GRADE_LUT_LENS_FRAGMENT)
            progBlit = CinemaShaders.buildProgram(CinemaShaders.FULLSCREEN_VERTEX, CinemaShaders.BLIT_OUTPUT_FRAGMENT)

            val vaos = IntArray(1)
            val vbos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            GLES30.glGenBuffers(1, vbos, 0)
            vaoId = vaos[0]
            vboId = vbos[0]

            GLES30.glBindVertexArray(vaoId)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 16 * 4, quadVertices, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
            GLES30.glBindVertexArray(0)
        } catch (e: Exception) {
            Log.e("CineFlowGL", "GLES 3.0 initialization failed", e)
        }
    }

    override fun onInputSurface(surfaceRequest: SurfaceRequest) {
        if (isReleased.get()) {
            surfaceRequest.willNotProvideSurface()
            return
        }
        glHandler.post {
            if (isReleased.get()) {
                surfaceRequest.willNotProvideSurface()
                return@post
            }
            activeInputSurface?.release()
            activeSurfaceTexture?.release()
            pendingInputRequest = surfaceRequest

            val res = surfaceRequest.resolution
            val st = SurfaceTexture(oesTexId).apply {
                setDefaultBufferSize(res.width, res.height)
                setOnFrameAvailableListener({ texture ->
                    onFrameAvailable(texture)
                }, glHandler)
            }
            val surface = Surface(st)
            activeSurfaceTexture = st
            activeInputSurface = surface

            surfaceRequest.provideSurface(surface, glExecutor) {
                surface.release()
                st.release()
                if (activeSurfaceTexture === st) {
                    activeSurfaceTexture = null
                    activeInputSurface = null
                }
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (isReleased.get()) {
            surfaceOutput.close()
            return
        }
        glHandler.post {
            if (isReleased.get()) {
                surfaceOutput.close()
                return@post
            }
            val core = eglCore ?: return@post
            val surface = surfaceOutput.getSurface(glExecutor) {
                removeOutputTarget(surfaceOutput)
            }
            val eglSurf = try {
                core.createWindowSurface(surface)
            } catch (e: Exception) {
                Log.e("CineFlowGL", "Failed to create EGLSurface for output", e)
                surfaceOutput.close()
                return@post
            }
            outputSurfaces[surfaceOutput] = OutputTarget(surfaceOutput, surface, eglSurf)
        }
    }

    private fun removeOutputTarget(surfaceOutput: SurfaceOutput) {
        outputSurfaces.remove(surfaceOutput)?.let { target ->
            eglCore?.makeDefaultCurrent()
            eglCore?.destroySurface(target.eglSurface)
            target.surfaceOutput.close()
        }
    }

    fun updateSegmentationMask(maskBytes: ByteBuffer, width: Int, height: Int) {
        if (isReleased.get()) return
        val copy = ByteBuffer.allocateDirect(maskBytes.remaining())
        copy.put(maskBytes)
        copy.rewind()

        glHandler.post {
            if (isReleased.get() || maskTexId == 0) return@post
            eglCore?.makeDefaultCurrent()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            if (maskTexWidth != width || maskTexHeight != height) {
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8,
                    width, height, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, copy
                )
                maskTexWidth = width
                maskTexHeight = height
            } else {
                GLES30.glTexSubImage2D(
                    GLES30.GL_TEXTURE_2D, 0, 0, 0,
                    width, height, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, copy
                )
            }
            hasValidMask = true
        }
    }

    fun attachExtraTimeLapseSurface(
        surface: Surface?,
        width: Int,
        height: Int,
        intervalNs: Long,
        onFrameDrawn: ((Long) -> Unit)?
    ) {
        glHandler.post {
            val core = eglCore ?: return@post
            core.makeDefaultCurrent()
            if (extraEncoderEglSurface != EGL14.EGL_NO_SURFACE) {
                core.destroySurface(extraEncoderEglSurface)
                extraEncoderEglSurface = EGL14.EGL_NO_SURFACE
            }
            extraEncoderSurface = surface
            extraEncoderWidth = width
            extraEncoderHeight = height
            extraFrameCaptureIntervalNs = intervalNs
            lastExtraCaptureNs = 0L
            onExtraFrameEncoded = onFrameDrawn
            if (surface != null) {
                extraEncoderEglSurface = core.createWindowSurface(surface)
            }
        }
    }

    private fun onFrameAvailable(st: SurfaceTexture) {
        if (isReleased.get()) return
        val core = eglCore ?: return
        core.makeDefaultCurrent()

        try {
            st.updateTexImage()
        } catch (_: Exception) {
            return
        }
        st.getTransformMatrix(stMatrix)
        val timestampNs = st.timestamp

        if (outputSurfaces.isEmpty()) return

        // Update FPS meter
        fpsFrameCount++
        val nowNs = System.nanoTime()
        if (fpsWindowStartNs == 0L) fpsWindowStartNs = nowNs
        val elapsedNs = nowNs - fpsWindowStartNs
        if (elapsedNs >= 500_000_000L) {
            val fps = (fpsFrameCount * 1_000_000_000.0 / elapsedNs).toFloat()
            onMeasuredFps(fps)
            fpsFrameCount = 0
            fpsWindowStartNs = nowNs
        }

        // Identify Preview target matrix so intermediate FBOs render in upright coordinates
        val previewTarget = outputSurfaces.values.firstOrNull {
            (it.surfaceOutput.targets and CameraEffect.PREVIEW) != 0
        } ?: outputSurfaces.values.firstOrNull()
        val videoTarget = outputSurfaces.values.firstOrNull {
            (it.surfaceOutput.targets and CameraEffect.VIDEO_CAPTURE) != 0
        }

        val p = params
        val bypass = p.bypassEffectsForCompare
        val bokehActive = !bypass && p.bokeh.enabled && hasValidMask

        if (previewTarget != null) {
            previewTarget.surfaceOutput.updateTransformMatrix(previewMatrix, stMatrix)
            hasPreviewMatrix = true
            val pSize = previewTarget.surfaceOutput.size
            val vSize = videoTarget?.surfaceOutput?.size
            val pLong = maxOf(pSize.width, pSize.height).coerceAtLeast(480)
            val vLong = vSize?.let { maxOf(it.width, it.height) } ?: pLong
            // Use up to 4K (3840) when not running heavy multi-pass Bokeh; cap at 1080p during Bokeh for 30fps stability
            val maxAllowedLong = if (bokehActive) 1920 else 3840
            val desiredLong = maxOf(pLong, vLong).coerceIn(480, maxAllowedLong)
            val scale = desiredLong.toFloat() / pLong.toFloat()
            val w = ((pSize.width * scale).toInt()).coerceIn(480, 3840)
            val h = ((pSize.height * scale).toInt()).coerceIn(480, 3840)
            ensureFbos(w, h)
        } else {
            ensureFbos(1080, 1920)
        }

        ensureLutTexture(p.lut)

        GLES30.glBindVertexArray(vaoId)

        // PASS 1: OES -> Upright Scene FBO (with Lens FOV crop + Distortion + Chromatic Aberration)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboScene)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glUseProgram(progPreprocess)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progPreprocess, "uCameraTex"), 0)
        GLES30.glUniformMatrix4fv(
            GLES30.glGetUniformLocation(progPreprocess, "uTexMatrix"),
            1,
            false,
            if (hasPreviewMatrix) previewMatrix else stMatrix,
            0
        )
        GLES30.glUniform1f(
            GLES30.glGetUniformLocation(progPreprocess, "uZoomCrop"),
            if (bypass) 1.0f else p.lens.lensSimulation.zoomCropFactor
        )
        GLES30.glUniform1f(
            GLES30.glGetUniformLocation(progPreprocess, "uDistortion"),
            if (bypass) 0.0f else (p.lens.distortion + p.lens.lensSimulation.baseDistortion)
        )
        GLES30.glUniform1f(
            GLES30.glGetUniformLocation(progPreprocess, "uChromaticAberration"),
            if (bypass) 0.0f else p.lens.chromaticAberration
        )
        drawQuad(progPreprocess, identityMatrix)

        if (bokehActive) {
            val maskW = (fboWidth / 2).coerceIn(240, 540)
            val maskH = (fboHeight / 2).coerceIn(240, 960)

            // PASS 2: Mask Edge Refinement & Foreground Protection
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboMask)
            GLES30.glViewport(0, 0, maskW, maskH)
            GLES30.glUseProgram(progMaskRefine)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progMaskRefine, "uMaskTex"), 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texScene)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progMaskRefine, "uSceneTex"), 1)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(progMaskRefine, "uTexelSize"), 1f / maskW, 1f / maskH)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progMaskRefine, "uEdgeFeathering"), p.bokeh.edgeFeathering)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progMaskRefine, "uForegroundProtection"), p.bokeh.foregroundProtection)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progMaskRefine, "uBlurTransition"), p.bokeh.blurTransition)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(progMaskRefine, "uSubjectSeparation"), p.bokeh.subjectSeparation)
            drawQuad(progMaskRefine, identityMatrix)

            // PASS 3: Multi-pass GPU Bokeh Blur
            val passes = p.performanceProfile.blurPasses.coerceIn(1, 3)
            var inputTex = texScene
            for (passIdx in 0 until passes) {
                val targetFbo = if (passIdx % 2 == 0) fboBokehA else fboBokehB
                val outputTex = if (passIdx % 2 == 0) texBokehA else texBokehB
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
                GLES30.glViewport(0, 0, maskW, maskH)
                GLES30.glUseProgram(progBokeh)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTex)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBokeh, "uSceneTex"), 0)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texMaskRefined)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBokeh, "uMaskTex"), 1)
                GLES30.glUniform2f(GLES30.glGetUniformLocation(progBokeh, "uTexelSize"), 1f / maskW, 1f / maskH)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(progBokeh, "uBlurRadius"), p.bokeh.blurRadius)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(progBokeh, "uBackgroundSoftness"), p.bokeh.backgroundSoftness)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(progBokeh, "uHighlightSoftness"), p.bokeh.highlightSoftness)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBokeh, "uBokehStyle"), p.bokeh.bokehStyle.ordinal)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBokeh, "uPassIndex"), passIdx)
                drawQuad(progBokeh, identityMatrix)
                inputTex = outputTex
            }
        }

        // PASS 4: Composite + Color Grading + 3D LUT + Lens Optical Effects -> fboFinal
        val finalBokehTex = if (bokehActive) {
            if ((p.performanceProfile.blurPasses.coerceIn(1, 3) - 1) % 2 == 0) texBokehA else texBokehB
        } else texScene

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboFinal)
        GLES30.glDrawBuffers(2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1), 0)
        GLES30.glViewport(0, 0, fboWidth, fboHeight)
        GLES30.glUseProgram(progComposite)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texScene)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progComposite, "uSceneTex"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finalBokehTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progComposite, "uBokehTex"), 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texMaskRefined)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progComposite, "uMaskTex"), 2)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(progComposite, "uLutTex"), 3)

        GLES30.glUniform2f(GLES30.glGetUniformLocation(progComposite, "uTexelSize"), 1f / fboWidth, 1f / fboHeight)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uTime"), ((nowNs - startTimeNs) / 1_000_000_000f) % 100f)

        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uBokehEnabled"), if (bokehActive) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uBokehIntensity"), p.bokeh.bokehIntensity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uDepthIntensity"), p.bokeh.depthIntensity)

        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLogMode"), if (p.logModeEnabled) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLogMonitorRec709"), if (p.logMonitorRec709) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLogSplitCompare"), if (p.logSplitCompare) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLogSplitPos"), p.logSplitPosition.coerceIn(0.05f, 0.95f))
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uBypassCompare"), if (bypass) 1f else 0f)

        val lutActive = p.lut != null && uploadedLutSize > 0
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLutEnabled"), if (lutActive) 1f else 0f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLutIntensity"), p.lutIntensity)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uLutSize"), uploadedLutSize.coerceAtLeast(2).toFloat())

        val g = p.grading
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uExposure"), g.exposure)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uContrast"), g.contrast)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uSaturation"), g.saturation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uTemperature"), g.temperature)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uTint"), g.tint)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uHighlights"), if (bypass) 0f else g.highlights)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uShadows"), if (bypass) 0f else g.shadows)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uWhites"), if (bypass) 0f else g.whites)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uBlacks"), if (bypass) 0f else g.blacks)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uVibrance"), if (bypass) 0f else g.vibrance)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uSharpness"), if (bypass) 0f else g.sharpness)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uFade"), if (bypass) 0f else g.fade)

        val totalVig = (g.vignette + p.lens.vignette).coerceIn(0f, 1f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uVignette"), totalVig)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uAnamorphicFlare"), p.lens.anamorphicFlare)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uBloom"), p.lens.bloom)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uHalation"), p.lens.halation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uDiffusion"), p.lens.diffusion)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uHighlightGlow"), p.lens.highlightGlow)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(progComposite, "uFilmGrain"), p.lens.filmGrain)
        drawQuad(progComposite, identityMatrix)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        // PASS 5: Blit texPreview -> PREVIEW (with Monitoring LUT + Focus Peaking), texRecord -> VIDEO_CAPTURE (clean LOG or graded)
        for (target in outputSurfaces.values) {
            val isPreview = (target.surfaceOutput.targets and CameraEffect.PREVIEW) != 0
            val outSize = target.surfaceOutput.size
            core.makeCurrent(target.eglSurface)
            GLES30.glViewport(0, 0, outSize.width, outSize.height)
            GLES30.glUseProgram(progBlit)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (isPreview) texPreview else texRecord)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(progBlit, "uFinalTex"), 0)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(progBlit, "uTexelSize"), 1f / fboWidth, 1f / fboHeight)
            // Focus peaking is strictly a preview monitoring aid — never burned into recorded video
            GLES30.glUniform1f(
                GLES30.glGetUniformLocation(progBlit, "uFocusPeaking"),
                if (isPreview && p.showFocusPeaking) 1f else 0f
            )

            val blitMatrix = if (isPreview || !hasPreviewMatrix) {
                identityMatrix
            } else {
                target.surfaceOutput.updateTransformMatrix(videoMatrix, stMatrix)
                if (Matrix.invertM(invPreviewMatrix, 0, previewMatrix, 0)) {
                    Matrix.multiplyMM(videoToUprightMatrix, 0, invPreviewMatrix, 0, videoMatrix, 0)
                    videoToUprightMatrix
                } else {
                    identityMatrix
                }
            }
            drawQuad(progBlit, blitMatrix)

            if (!isPreview && timestampNs > 0L) {
                core.setPresentationTime(target.eglSurface, timestampNs)
            }
            core.swapBuffers(target.eglSurface)
        }

        // Optional Time-Lapse encoder surface feed (uses clean recording output texRecord)
        if (extraEncoderEglSurface != EGL14.EGL_NO_SURFACE && extraFrameCaptureIntervalNs > 0L) {
            if (lastExtraCaptureNs == 0L || (nowNs - lastExtraCaptureNs) >= extraFrameCaptureIntervalNs) {
                lastExtraCaptureNs = nowNs
                core.makeCurrent(extraEncoderEglSurface)
                GLES30.glViewport(0, 0, extraEncoderWidth, extraEncoderHeight)
                GLES30.glUseProgram(progBlit)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texRecord)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(progBlit, "uFinalTex"), 0)
                GLES30.glUniform2f(GLES30.glGetUniformLocation(progBlit, "uTexelSize"), 1f / fboWidth, 1f / fboHeight)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(progBlit, "uFocusPeaking"), 0f)
                drawQuad(progBlit, identityMatrix)
                core.swapBuffers(extraEncoderEglSurface)
                onExtraFrameEncoded?.invoke(nowNs)
            }
        }

        GLES30.glBindVertexArray(0)
        core.makeDefaultCurrent()
    }

    private fun drawQuad(program: Int, texMatrix: FloatArray) {
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uTexMatrix"), 1, false, texMatrix, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun ensureFbos(width: Int, height: Int) {
        if (fboWidth == width && fboHeight == height && fboScene != 0) return
        deleteFbos()
        fboWidth = width
        fboHeight = height
        val halfW = (width / 2).coerceIn(240, 540)
        val halfH = (height / 2).coerceIn(240, 960)

        val scenePair = createFbo(width, height)
        fboScene = scenePair.first
        texScene = scenePair.second

        val maskPair = createFbo(halfW, halfH)
        fboMask = maskPair.first
        texMaskRefined = maskPair.second

        val bokehAPair = createFbo(halfW, halfH)
        fboBokehA = bokehAPair.first
        texBokehA = bokehAPair.second

        val bokehBPair = createFbo(halfW, halfH)
        fboBokehB = bokehBPair.first
        texBokehB = bokehBPair.second

        val dualFinal = createDualAttachmentFbo(width, height)
        fboFinal = dualFinal.first
        texRecord = dualFinal.second.first
        texPreview = dualFinal.second.second
    }

    private fun createDualAttachmentFbo(w: Int, h: Int): Pair<Int, Pair<Int, Int>> {
        val fbos = IntArray(1)
        val texs = IntArray(2)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(2, texs, 0)

        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[i])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[0], 0)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_TEXTURE_2D, texs[1], 0)
        GLES30.glDrawBuffers(2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1), 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return fbos[0] to (texs[0] to texs[1])
    }

    private fun createFbo(w: Int, h: Int): Pair<Int, Int> {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return fbos[0] to texs[0]
    }

    private fun ensureLutTexture(lut: CubeLut3D?) {
        if (lut == null) {
            uploadedLutId = null
            uploadedLutSize = 0
            return
        }
        if (lut.id == uploadedLutId && uploadedLutSize == lut.size) return
        val buf = lut.toRgba8Buffer()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA8,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf
        )
        uploadedLutId = lut.id
        uploadedLutSize = lut.size
    }

    private fun deleteFbos() {
        val fbos = intArrayOf(fboScene, fboMask, fboBokehA, fboBokehB, fboFinal).filter { it != 0 }.toIntArray()
        val texs = intArrayOf(texScene, texMaskRefined, texBokehA, texBokehB, texRecord, texPreview).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
        if (texs.isNotEmpty()) GLES30.glDeleteTextures(texs.size, texs, 0)
        fboScene = 0; fboMask = 0; fboBokehA = 0; fboBokehB = 0; fboFinal = 0
        texScene = 0; texMaskRefined = 0; texBokehA = 0; texBokehB = 0; texRecord = 0; texPreview = 0
    }

    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        glHandler.post {
            val core = eglCore
            core?.makeDefaultCurrent()
            for (target in outputSurfaces.values) {
                core?.destroySurface(target.eglSurface)
                target.surfaceOutput.close()
            }
            outputSurfaces.clear()
            if (extraEncoderEglSurface != EGL14.EGL_NO_SURFACE) {
                core?.destroySurface(extraEncoderEglSurface)
                extraEncoderEglSurface = EGL14.EGL_NO_SURFACE
            }
            activeInputSurface?.release()
            activeSurfaceTexture?.release()
            deleteFbos()
            val texIds = intArrayOf(oesTexId, maskTexId, lutTexId).filter { it != 0 }.toIntArray()
            if (texIds.isNotEmpty()) GLES30.glDeleteTextures(texIds.size, texIds, 0)
            if (vaoId != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            if (vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            listOf(progPreprocess, progMaskRefine, progBokeh, progComposite, progBlit)
                .filter { it != 0 }
                .forEach { GLES30.glDeleteProgram(it) }
            core?.release()
            eglCore = null
            glThread.quitSafely()
        }
    }
}
