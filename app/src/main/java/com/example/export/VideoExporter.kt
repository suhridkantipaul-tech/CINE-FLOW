package com.example.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.transformer.Effects
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.settings.VideoCodec
import com.example.settings.VideoResolution
import java.io.File

data class ExportRequest(
    val sourceUri: Uri,
    val sourceName: String,
    val resolution: VideoResolution,
    val targetFps: Int,
    val codec: VideoCodec
)

class VideoExporter(private val context: Context) {

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var progressRunnable: Runnable? = null

    @OptIn(UnstableApi::class)
    fun exportClip(
        request: ExportRequest,
        onProgress: (Float) -> Unit,
        onCompleted: (Uri?) -> Unit,
        onError: (String) -> Unit
    ) {
        cancel()

        val tempOut = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
        val videoMime = if (request.codec == VideoCodec.H265) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(videoMime)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopPolling()
                    val savedUri = moveExportToMediaStore(tempOut, request)
                    onProgress(1f)
                    onCompleted(savedUri)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    stopPolling()
                    tempOut.delete()
                    onError(exportException.message ?: "Export failed")
                }
            })
            .build()

        activeTransformer = transformer

        val videoEffects = buildList {
            add(Presentation.createForHeight(request.resolution.height))
            if (request.targetFps == 30) {
                add(FrameDropEffect.createDefaultFrameDropEffect(30f))
            }
        }

        val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(request.sourceUri))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        try {
            transformer.start(editedItem, tempOut.absolutePath)
            startPolling(transformer, onProgress)
        } catch (e: Exception) {
            tempOut.delete()
            onError(e.message ?: "Unable to start Media3 Transformer")
        }
    }

    @OptIn(UnstableApi::class)
    private fun startPolling(transformer: Transformer, onProgress: (Float) -> Unit) {
        val holder = ProgressHolder()
        val r = object : Runnable {
            override fun run() {
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((holder.progress / 100f).coerceIn(0f, 0.99f))
                }
                if (activeTransformer === transformer) {
                    mainHandler.postDelayed(this, 120)
                }
            }
        }
        progressRunnable = r
        mainHandler.post(r)
    }

    private fun stopPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun moveExportToMediaStore(file: File, request: ExportRequest): Uri? {
        if (!file.exists()) return null
        return try {
            val baseName = request.sourceName.substringBeforeLast('.')
            val outName = "${baseName}_${request.resolution.label}_${request.targetFps}fps_${request.codec.name}.mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, outName)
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
            file.delete()
            uri
        } catch (_: Exception) {
            null
        }
    }

    fun cancel() {
        stopPolling()
        try {
            activeTransformer?.cancel()
        } catch (_: Exception) {
        }
        activeTransformer = null
    }
}
