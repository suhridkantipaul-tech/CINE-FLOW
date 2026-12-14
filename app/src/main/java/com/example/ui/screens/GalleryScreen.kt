package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.gallery.CinemaClip
import com.example.settings.VideoCodec
import com.example.settings.VideoResolution
import com.example.ui.CineFlowUiState
import com.example.ui.CineFlowViewModel
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCrimson
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineElevated
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GalleryScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var playingClip by remember { mutableStateOf<CinemaClip?>(null) }
    var inspectClip by remember { mutableStateOf<CinemaClip?>(null) }
    var renameClipTarget by remember { mutableStateOf<CinemaClip?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteClipTarget by remember { mutableStateOf<CinemaClip?>(null) }
    var exportClipTarget by remember { mutableStateOf<CinemaClip?>(null) }

    BackHandler(enabled = playingClip != null || inspectClip != null || exportClipTarget != null) {
        playingClip = null
        inspectClip = null
        exportClipTarget = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CineObsidian)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("CINEMA GALLERY", style = MaterialTheme.typography.headlineSmall, color = CineIvory)
                    Text("${uiState.clips.size} Recorded Clips • Movies/CineFlowPro", style = MaterialTheme.typography.bodySmall, color = CineSilver)
                }
                IconButton(onClick = { viewModel.refreshGallery() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh gallery", tint = CineIvory)
                }
            }

            if (uiState.exportProgress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CineElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(uiState.exportStatusMessage ?: "Exporting...", style = MaterialTheme.typography.labelMedium, color = CineAmber)
                    LinearProgressIndicator(
                        progress = { uiState.exportProgress },
                        modifier = Modifier.fillMaxWidth(),
                        color = CineAmber,
                        trackColor = CineBorder
                    )
                }
            } else if (uiState.exportStatusMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineSlate)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(uiState.exportStatusMessage, style = MaterialTheme.typography.bodySmall, color = CineCyan)
                    Text("DISMISS", style = MaterialTheme.typography.labelSmall, color = CineAmber, modifier = Modifier.clickable { viewModel.clearExportMessage() })
                }
            }

            if (uiState.clips.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = CineSilver, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.gallery_empty_title), style = MaterialTheme.typography.titleMedium, color = CineIvory)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.gallery_empty_desc), style = MaterialTheme.typography.bodySmall, color = CineSilver)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(uiState.clips, key = { it.id }) { clip ->
                        val thumb = uiState.clipThumbnails[clip.id]
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(CineCharcoal)
                                .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                                .clickable { playingClip = clip }
                                .testTag("gallery_clip_${clip.id}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 10f)
                                    .background(CineSlate)
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = clip.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .align(Alignment.Center)
                                        .clip(CircleShape)
                                        .background(CineObsidian.copy(alpha = 0.72f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Play video", tint = CineIvory)
                                }
                                Text(
                                    text = formatClipDuration(clip.durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CineIvory,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(CineObsidian.copy(alpha = 0.78f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                                if (clip.sidecar.isLogProfile) {
                                    Text(
                                        text = "LOG",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CineObsidian,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(CineCyan)
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(clip.displayName, style = MaterialTheme.typography.titleSmall, color = CineIvory, maxLines = 1)
                                Text(
                                    text = if (clip.sidecar.isLogProfile) {
                                        "${clip.width}x${clip.height} • Clean LOG"
                                    } else {
                                        "${clip.width}x${clip.height} • ${clip.sidecar.lutName}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (clip.sidecar.isLogProfile) CineCyan else CineAmber,
                                    maxLines = 1
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    IconButton(onClick = { inspectClip = clip }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Info, contentDescription = "Clip details", tint = CineSilver, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { exportClipTarget = clip }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.MovieCreation, contentDescription = "Export clip", tint = CineCyan, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { context.startActivity(viewModel.createShareIntent(clip)) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.IosShare, contentDescription = "Share clip", tint = CineIvory, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { deleteClipTarget = clip }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete clip", tint = CineCrimson, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-Screen Media3 ExoPlayer Video Playback Modal
        playingClip?.let { clip ->
            VideoPlayerModal(
                clip = clip,
                onClose = { playingClip = null },
                onExport = {
                    playingClip = null
                    exportClipTarget = clip
                },
                onShare = { context.startActivity(viewModel.createShareIntent(clip)) }
            )
        }
    }

    // Clip Metadata & Rename Inspector Dialog
    inspectClip?.let { clip ->
        val dateText = remember(clip.dateAddedSec) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(clip.dateAddedSec * 1000L))
        }
        AlertDialog(
            onDismissRequest = { inspectClip = null },
            title = { Text("Clip Details & LUT Metadata") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${clip.displayName}", style = MaterialTheme.typography.bodySmall)
                    Text("Resolution: ${clip.width} x ${clip.height}", style = MaterialTheme.typography.bodySmall)
                    Text("Duration: ${formatClipDuration(clip.durationMs)}", style = MaterialTheme.typography.bodySmall)
                    Text("File Size: ${String.format(Locale.US, "%.2f", clip.sizeBytes / (1024f * 1024f))} MB", style = MaterialTheme.typography.bodySmall)
                    Text("Recorded: $dateText", style = MaterialTheme.typography.bodySmall)
                    Text("Camera Mode: ${clip.sidecar.cameraMode}", style = MaterialTheme.typography.bodySmall)
                    if (clip.sidecar.isLogProfile) {
                        Text("Color Profile: ${clip.sidecar.logProfileLabel ?: "Flat LOG (Clean Unbaked)"}", style = MaterialTheme.typography.bodySmall, color = CineCyan)
                        Text("Preview Monitoring LUT: ${clip.sidecar.monitoringLutName ?: clip.sidecar.lutName} (not baked)", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Applied LUT: ${clip.sidecar.lutName}", style = MaterialTheme.typography.bodySmall, color = CineAmber)
                    }
                    Text("Lens Simulation: ${clip.sidecar.lensSimulation}", style = MaterialTheme.typography.bodySmall)
                    Text("Codec / FPS: ${clip.sidecar.codec} • ${clip.sidecar.targetFps} FPS", style = MaterialTheme.typography.bodySmall)
                    Text("Portrait Bokeh: ${if (clip.sidecar.bokehEnabled) "Active" else "Off"}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    renameClipTarget = clip
                    renameText = clip.displayName.substringBeforeLast('.')
                    inspectClip = null
                }) {
                    Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectClip = null }) { Text("Close") }
            }
        )
    }

    // Rename Dialog
    renameClipTarget?.let { clip ->
        AlertDialog(
            onDismissRequest = { renameClipTarget = null },
            title = { Text("Rename Clip") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("New Filename") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameClip(clip, renameText)
                    renameClipTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameClipTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Confirmation
    deleteClipTarget?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleteClipTarget = null },
            title = { Text("Delete Clip?") },
            text = { Text("Permanently remove ${clip.displayName} from Movies/CineFlowPro?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = CineCrimson),
                    onClick = {
                        viewModel.deleteClip(clip)
                        deleteClipTarget = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteClipTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Export Options Dialog
    exportClipTarget?.let { clip ->
        var exportRes by remember { mutableStateOf(VideoResolution.FHD_1080P) }
        var exportFps by remember { mutableIntStateOf(30) }
        var exportCodec by remember { mutableStateOf(VideoCodec.H264) }

        AlertDialog(
            onDismissRequest = { exportClipTarget = null },
            title = { Text("Export Video (Media3)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Resolution", style = MaterialTheme.typography.labelMedium, color = CineSilver)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val resOptions = buildList {
                            if (uiState.capabilities.supportedResolutions.contains(VideoResolution.UHD_4K)) {
                                add(VideoResolution.UHD_4K)
                            }
                            add(VideoResolution.FHD_1080P)
                            add(VideoResolution.HD_720P)
                        }
                        resOptions.forEach { r ->
                            FilterChip(
                                selected = exportRes == r,
                                onClick = { exportRes = r },
                                label = { Text(r.label) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CineAmber, selectedLabelColor = CineObsidian)
                            )
                        }
                    }

                    Text("Frame Rate", style = MaterialTheme.typography.labelMedium, color = CineSilver)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val fpsList = uiState.capabilities.supportedFps.ifEmpty { listOf(30) }
                        fpsList.forEach { fps ->
                            FilterChip(
                                selected = exportFps == fps,
                                onClick = { exportFps = fps },
                                label = { Text("${fps} FPS") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CineCyan, selectedLabelColor = CineObsidian)
                            )
                        }
                    }

                    Text("Codec", style = MaterialTheme.typography.labelMedium, color = CineSilver)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = exportCodec == VideoCodec.H264,
                            onClick = { exportCodec = VideoCodec.H264 },
                            label = { Text("H.264") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CineAmber, selectedLabelColor = CineObsidian)
                        )
                        if (uiState.capabilities.supportsH265Hardware) {
                            FilterChip(
                                selected = exportCodec == VideoCodec.H265,
                                onClick = { exportCodec = VideoCodec.H265 },
                                label = { Text("H.265") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CineAmber, selectedLabelColor = CineObsidian)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.exportClip(clip, exportRes, exportFps, exportCodec)
                    exportClipTarget = null
                }) { Text("Start Export") }
            },
            dismissButton = {
                TextButton(onClick = { exportClipTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun VideoPlayerModal(
    clip: CinemaClip,
    onClose: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    val player = remember(clip.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(clip.uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CineObsidian)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(clip.displayName, style = MaterialTheme.typography.titleSmall, color = CineIvory, maxLines = 1)
                val metaSubtitle = if (clip.sidecar.isLogProfile) {
                    "Clean LOG Recording • Monitored with ${clip.sidecar.monitoringLutName ?: clip.sidecar.lutName}"
                } else {
                    "${clip.sidecar.cameraMode} • LUT: ${clip.sidecar.lutName}"
                }
                Text(metaSubtitle, style = MaterialTheme.typography.labelSmall, color = if (clip.sidecar.isLogProfile) CineCyan else CineAmber)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close player", tint = CineIvory)
            }
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share")
            }
            Button(
                onClick = onExport,
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export")
            }
        }
    }
}

private fun formatClipDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val m = sec / 60L
    val s = sec % 60L
    return String.format(Locale.US, "%02d:%02d", m, s)
}
