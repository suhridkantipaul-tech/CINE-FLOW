package com.example.gallery

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class ClipSidecarMetadata(
    val lutName: String = "None",
    val cameraMode: String = "VIDEO",
    val lensSimulation: String = "35mm Cinema",
    val codec: String = "H.264",
    val targetFps: Int = 30,
    val bokehEnabled: Boolean = false,
    val isLogProfile: Boolean = false,
    val logProfileLabel: String = "",
    val monitoringLutName: String = "None"
)

data class CinemaClip(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long,
    val sidecar: ClipSidecarMetadata
)

class GalleryRepository(private val context: Context) {

    private val metaDir = File(context.filesDir, "clip_meta").apply { mkdirs() }

    fun saveSidecarMetadata(displayName: String, meta: ClipSidecarMetadata) {
        try {
            val file = File(metaDir, "${displayName}.json")
            val json = JSONObject().apply {
                put("lutName", meta.lutName)
                put("cameraMode", meta.cameraMode)
                put("lensSimulation", meta.lensSimulation)
                put("codec", meta.codec)
                put("targetFps", meta.targetFps)
                put("bokehEnabled", meta.bokehEnabled)
                put("isLogProfile", meta.isLogProfile)
                put("logProfileLabel", meta.logProfileLabel)
                put("monitoringLutName", meta.monitoringLutName)
            }
            file.writeText(json.toString())
        } catch (_: Exception) {
        }
    }

    private fun readSidecarMetadata(displayName: String): ClipSidecarMetadata {
        val file = File(metaDir, "${displayName}.json")
        if (!file.exists()) return ClipSidecarMetadata()
        return try {
            val o = JSONObject(file.readText())
            ClipSidecarMetadata(
                lutName = o.optString("lutName", "None"),
                cameraMode = o.optString("cameraMode", "VIDEO"),
                lensSimulation = o.optString("lensSimulation", "35mm Cinema"),
                codec = o.optString("codec", "H.264"),
                targetFps = o.optInt("targetFps", 30),
                bokehEnabled = o.optBoolean("bokehEnabled", false),
                isLogProfile = o.optBoolean("isLogProfile", false),
                logProfileLabel = o.optString("logProfileLabel", ""),
                monitoringLutName = o.optString("monitoringLutName", "None")
            )
        } catch (_: Exception) {
            ClipSidecarMetadata()
        }
    }

    suspend fun loadClips(): List<CinemaClip> = withContext(Dispatchers.IO) {
        val clips = mutableListOf<CinemaClip>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATE_ADDED
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%CineFlowPro%")
        } else {
            arrayOf("CINEFLOW_%")
        }

        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Clip_$id.mp4"
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    clips.add(
                        CinemaClip(
                            id = id,
                            uri = uri,
                            displayName = name,
                            durationMs = cursor.getLong(durCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            dateAddedSec = cursor.getLong(dateCol),
                            sidecar = readSidecarMetadata(name)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        clips
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(200_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun renameClip(clip: CinemaClip, newNameRaw: String): Boolean = withContext(Dispatchers.IO) {
        val sanitized = newNameRaw.trim().replace(Regex("[^a-zA-Z0-9_\\-. ]"), "_")
        if (sanitized.isEmpty()) return@withContext false
        val finalName = if (sanitized.endsWith(".mp4", ignoreCase = true)) sanitized else "$sanitized.mp4"
        return@withContext try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, finalName)
            }
            val updated = context.contentResolver.update(clip.uri, values, null, null) > 0
            if (updated) {
                val oldMeta = File(metaDir, "${clip.displayName}.json")
                if (oldMeta.exists()) {
                    oldMeta.renameTo(File(metaDir, "${finalName}.json"))
                }
            }
            updated
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteClip(clip: CinemaClip): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val deleted = context.contentResolver.delete(clip.uri, null, null) > 0
            if (deleted) {
                File(metaDir, "${clip.displayName}.json").delete()
            }
            deleted
        } catch (_: Exception) {
            false
        }
    }

    fun createShareIntent(clip: CinemaClip): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, clip.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share ${clip.displayName}")
    }
}
