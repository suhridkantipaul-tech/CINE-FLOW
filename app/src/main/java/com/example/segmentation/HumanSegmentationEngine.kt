package com.example.segmentation

import android.graphics.RectF
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.example.settings.DetectedSubject
import com.example.settings.PerformanceProfile
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class FrameTelemetrySnapshot(
    val histogramBins: FloatArray,
    val highlightClippingFraction: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FrameTelemetrySnapshot) return false
        return highlightClippingFraction == other.highlightClippingFraction &&
            histogramBins.contentEquals(other.histogramBins)
    }

    override fun hashCode(): Int {
        var result = histogramBins.contentHashCode()
        result = 31 * result + highlightClippingFraction.hashCode()
        return result
    }
}

class HumanSegmentationEngine(
    private val onMaskReady: (ByteBuffer, Int, Int, List<DetectedSubject>) -> Unit,
    private val onTelemetryReady: (FrameTelemetrySnapshot) -> Unit
) {
    private val segmenter: Segmenter? = try {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(options)
    } catch (e: Exception) {
        Log.e("CineFlowSeg", "Failed to initialize ML Kit SelfieSegmenter", e)
        null
    }

    private val isProcessingSeg = AtomicBoolean(false)
    private var frameCounter = 0
    private var prevSmoothedMask: FloatArray? = null
    private var prevWidth = 0
    private var prevHeight = 0
    private var maskByteBuffer: ByteBuffer? = null

    @Volatile
    var segmentationEnabled: Boolean = false

    @Volatile
    var performanceProfile: PerformanceProfile = PerformanceProfile.BALANCED

    @Volatile
    var isFrontCamera: Boolean = false

    @OptIn(ExperimentalGetImage::class)
    fun processImageProxy(imageProxy: ImageProxy) {
        frameCounter++

        // Compute fast subsampled luma histogram every 3rd frame directly from Y-plane
        if (frameCounter % 3 == 0) {
            computeLumaHistogram(imageProxy)
        }

        val activeSegmenter = segmenter
        if (!segmentationEnabled || activeSegmenter == null) {
            imageProxy.close()
            return
        }

        val skipMod = performanceProfile.segmentationSkipFrames + 1
        if (frameCounter % skipMod != 0 || !isProcessingSeg.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            isProcessingSeg.set(false)
            imageProxy.close()
            return
        }

        val rotation = imageProxy.imageInfo.rotationDegrees
        val inputImage = try {
            InputImage.fromMediaImage(mediaImage, rotation)
        } catch (e: Exception) {
            isProcessingSeg.set(false)
            imageProxy.close()
            return
        }

        activeSegmenter.process(inputImage)
            .addOnSuccessListener { mask ->
                try {
                    val w = mask.width
                    val h = mask.height
                    val floatBuf = mask.buffer
                    floatBuf.rewind()

                    val refined = refineAndSmoothMask(floatBuf, w, h, mirrorX = isFrontCamera)
                    val subjects = extractSubjects(refined, w, h)
                    val outBytes = packMaskToByteBuffer(refined, w, h)
                    onMaskReady(outBytes, w, h, subjects)
                } catch (e: Exception) {
                    Log.w("CineFlowSeg", "Mask post-processing error", e)
                }
            }
            .addOnFailureListener { e ->
                Log.w("CineFlowSeg", "Segmentation inference failed", e)
            }
            .addOnCompleteListener {
                isProcessingSeg.set(false)
                imageProxy.close()
            }
    }

    private fun refineAndSmoothMask(
        floatBuf: ByteBuffer,
        w: Int,
        h: Int,
        mirrorX: Boolean
    ): FloatArray {
        val count = w * h
        val raw = FloatArray(count)
        if (mirrorX) {
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val v = floatBuf.float.coerceIn(0f, 1f)
                    raw[y * w + (w - 1 - x)] = v
                }
            }
        } else {
            for (i in 0 until count) {
                raw[i] = floatBuf.float.coerceIn(0f, 1f)
            }
        }

        // Spatial edge-preserving 3x3 smoothing + foreground hair/shoulder edge protection
        val spatial = FloatArray(count)
        for (y in 0 until h) {
            val y0 = (y - 1).coerceAtLeast(0)
            val y1 = (y + 1).coerceAtMost(h - 1)
            for (x in 0 until w) {
                val x0 = (x - 1).coerceAtLeast(0)
                val x1 = (x + 1).coerceAtMost(w - 1)
                val center = raw[y * w + x]
                val avg = (
                    raw[y0 * w + x0] + raw[y0 * w + x] + raw[y0 * w + x1] +
                        raw[y * w + x0] + center * 2f + raw[y * w + x1] +
                        raw[y1 * w + x0] + raw[y1 * w + x] + raw[y1 * w + x1]
                    ) * 0.1f
                // Preserve sharp foreground cores while smoothing noisy fringes
                spatial[y * w + x] = if (center > 0.85f) {
                    center * 0.7f + avg * 0.3f
                } else {
                    avg
                }
            }
        }

        // Temporal EMA stabilization (prevents boundary flicker while adapting quickly to motion)
        val prev = prevSmoothedMask
        if (prev != null && prevWidth == w && prevHeight == h) {
            for (i in 0 until count) {
                val diff = abs(spatial[i] - prev[i])
                // Adaptive blend: fast response when motion is large, high stability when static
                val alpha = (0.32f + diff * 0.68f).coerceIn(0.32f, 0.92f)
                spatial[i] = prev[i] + (spatial[i] - prev[i]) * alpha
            }
        }
        prevSmoothedMask = spatial
        prevWidth = w
        prevHeight = h
        return spatial
    }

    private fun packMaskToByteBuffer(mask: FloatArray, w: Int, h: Int): ByteBuffer {
        val size = w * h
        var buf = maskByteBuffer
        if (buf == null || buf.capacity() != size) {
            buf = ByteBuffer.allocateDirect(size)
            maskByteBuffer = buf
        }
        buf.clear()
        for (i in 0 until size) {
            buf.put((mask[i].coerceIn(0f, 1f) * 255f).toInt().toByte())
        }
        buf.rewind()
        return buf
    }

    private fun extractSubjects(mask: FloatArray, w: Int, h: Int): List<DetectedSubject> {
        // Scan vertical column energy to detect primary & up to 2 subjects horizontally
        val colCounts = FloatArray(w)
        var totalFg = 0
        for (y in 0 until h step 2) {
            for (x in 0 until w step 2) {
                if (mask[y * w + x] > 0.55f) {
                    colCounts[x] += 1f
                    totalFg++
                }
            }
        }
        if (totalFg < (w * h) / 160) return emptyList()

        // Find contiguous horizontal foreground bands (handles 1 or 2+ subjects)
        val subjects = mutableListOf<DetectedSubject>()
        var inRegion = false
        var startX = 0
        val minColEnergy = (h / 2f) * 0.06f

        for (x in 0 until w step 2) {
            val active = colCounts[x] > minColEnergy
            if (active && !inRegion) {
                inRegion = true
                startX = x
            } else if ((!active || x >= w - 2) && inRegion) {
                inRegion = false
                val endX = if (active) w - 1 else x
                if (endX - startX >= w * 0.08f) {
                    computeSubjectBox(mask, w, h, startX, endX)?.let { box ->
                        val area = box.width() * box.height()
                        subjects.add(
                            DetectedSubject(
                                id = subjects.size + 1,
                                normalizedCenterX = box.centerX(),
                                normalizedCenterY = box.centerY(),
                                normalizedLeft = box.left,
                                normalizedTop = box.top,
                                normalizedRight = box.right,
                                normalizedBottom = box.bottom,
                                areaFraction = area,
                                isPrimary = false
                            )
                        )
                    }
                }
            }
        }

        if (subjects.isEmpty()) return emptyList()
        val maxAreaIdx = subjects.indices.maxByOrNull { subjects[it].areaFraction } ?: 0
        return subjects.mapIndexed { idx, s -> s.copy(isPrimary = idx == maxAreaIdx) }
    }

    private fun computeSubjectBox(mask: FloatArray, w: Int, h: Int, xStart: Int, xEnd: Int): RectF? {
        var minX = w
        var maxX = 0
        var minY = h
        var maxY = 0
        var count = 0
        for (y in 0 until h step 2) {
            for (x in xStart..xEnd.coerceAtMost(w - 1) step 2) {
                if (mask[y * w + x] > 0.55f) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
            }
        }
        if (count < 12 || maxX <= minX || maxY <= minY) return null
        return RectF(
            minX.toFloat() / w,
            minY.toFloat() / h,
            maxX.toFloat() / w,
            maxY.toFloat() / h
        )
    }

    private fun computeLumaHistogram(imageProxy: ImageProxy) {
        try {
            val yPlane = imageProxy.planes.firstOrNull() ?: return
            val buffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride
            val width = imageProxy.width
            val height = imageProxy.height

            val bins = IntArray(32)
            var totalSamples = 0
            var clippedHighlights = 0

            val stepX = (width / 48).coerceAtLeast(4)
            val stepY = (height / 48).coerceAtLeast(4)

            for (y in 0 until height step stepY) {
                val rowBase = y * rowStride
                for (x in 0 until width step stepX) {
                    val idx = rowBase + x * pixelStride
                    if (idx < buffer.limit()) {
                        val luma = buffer.get(idx).toInt() and 0xFF
                        val bin = (luma * 31) / 255
                        bins[bin]++
                        if (luma >= 249) clippedHighlights++
                        totalSamples++
                    }
                }
            }

            if (totalSamples > 0) {
                val maxBin = (bins.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                val normalized = FloatArray(32) { i -> (bins[i] / maxBin).coerceIn(0f, 1f) }
                onTelemetryReady(
                    FrameTelemetrySnapshot(
                        histogramBins = normalized,
                        highlightClippingFraction = clippedHighlights.toFloat() / totalSamples
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        try {
            segmenter?.close()
        } catch (_: Exception) {
        }
    }
}
