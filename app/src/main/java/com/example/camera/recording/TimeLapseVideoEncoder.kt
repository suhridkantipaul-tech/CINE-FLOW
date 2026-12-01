package com.example.camera.recording

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.example.settings.VideoCodec
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class TimeLapseVideoEncoder(
    private val context: Context,
    private val width: Int,
    private val height: Int,
    private val codec: VideoCodec,
    private val outputFps: Int = 30
) {
    private var mediaCodec: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private val isRunning = AtomicBoolean(false)
    private var frameCount = 0L
    private var outputUri: Uri? = null
    private var tempFile: File? = null
    private val bufferInfo = MediaCodec.BufferInfo()

    fun start(): Surface? {
        return try {
            val mime = codec.mimeType
            val format = MediaFormat.createVideoFormat(mime, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, if (width >= 1920) 14_000_000 else 8_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, outputFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val mc = MediaCodec.createEncoderByType(mime)
            mc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = mc.createInputSurface()
            mc.start()

            val file = File(context.cacheDir, "timelapse_${System.currentTimeMillis()}.mp4")
            tempFile = file
            mediaMuxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mediaCodec = mc
            inputSurface = surface
            isRunning.set(true)
            frameCount = 0L
            surface
        } catch (e: Exception) {
            Log.e("TimeLapseEncoder", "Failed to start encoder", e)
            cleanupInternal()
            null
        }
    }

    @Synchronized
    fun drainEncoder(endOfStream: Boolean = false) {
        val mc = mediaCodec ?: return
        val muxer = mediaMuxer ?: return
        if (!isRunning.get() && !endOfStream) return

        if (endOfStream) {
            try {
                mc.signalEndOfInputStream()
            } catch (_: Exception) {
            }
        }

        while (true) {
            val outIndex = mc.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(mc.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = mc.getOutputBuffer(outIndex)
                    if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                        if (muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            val ptsUs = (frameCount * 1_000_000L) / outputFps
                            bufferInfo.presentationTimeUs = ptsUs
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                            frameCount++
                        }
                    }
                    mc.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    fun stopAndSave(displayName: String): Uri? {
        if (!isRunning.compareAndSet(true, false)) return null
        drainEncoder(endOfStream = true)
        cleanupInternal()

        val file = tempFile ?: return null
        if (!file.exists() || file.length() == 0L) return null

        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineFlowPro")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            }
            outputUri = uri
            file.delete()
            uri
        } catch (e: Exception) {
            Log.e("TimeLapseEncoder", "Failed saving timelapse to MediaStore", e)
            null
        }
    }

    private fun cleanupInternal() {
        try {
            mediaCodec?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaCodec?.release()
        } catch (_: Exception) {
        }
        try {
            if (muxerStarted) mediaMuxer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaMuxer?.release()
        } catch (_: Exception) {
        }
        inputSurface?.release()
        mediaCodec = null
        mediaMuxer = null
        inputSurface = null
        muxerStarted = false
    }
}
