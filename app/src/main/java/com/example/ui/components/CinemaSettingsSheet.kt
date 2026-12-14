package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.camera.capabilities.DeviceCapabilityDetector
import com.example.settings.CameraLensOption
import com.example.settings.DeviceCapabilities
import com.example.settings.MonitoringSettings
import com.example.settings.PerformanceProfile
import com.example.settings.ThermalState
import com.example.settings.VideoCodec
import com.example.settings.VideoResolution
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCrimson
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineElevated
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineMuted
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CinemaSettingsSheet(
    capabilities: DeviceCapabilities,
    activeLens: CameraLensOption?,
    resolution: VideoResolution,
    targetFps: Int,
    codec: VideoCodec,
    logModeEnabled: Boolean,
    logMonitoringRec709Enabled: Boolean,
    audioRecordingEnabled: Boolean,
    performanceProfile: PerformanceProfile,
    monitoring: MonitoringSettings,
    thermalState: ThermalState,
    availableStorageMb: Long,
    onSelectVideoFormat: (VideoResolution, Int, VideoCodec) -> Unit,
    onSetLogSettings: (Boolean, Boolean) -> Unit,
    onToggleAudioRecording: () -> Unit,
    onSelectPerformanceProfile: (PerformanceProfile) -> Unit,
    onUpdateMonitoring: ((MonitoringSettings) -> MonitoringSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(CineCharcoal.copy(alpha = 0.97f))
            .border(1.dp, CineBorder, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CINEMA SYSTEM & MONITORING", style = MaterialTheme.typography.titleMedium, color = CineIvory)
            IconButton(onClick = onClose, modifier = Modifier.testTag("close_settings_sheet")) {
                Icon(Icons.Default.Close, contentDescription = "Close settings", tint = CineSilver)
            }
        }

        Spacer(Modifier.height(8.dp))
        FormatMatrixPanel(
            capabilities = capabilities,
            activeLens = activeLens,
            resolution = resolution,
            targetFps = targetFps,
            codec = codec,
            onSelectVideoFormat = onSelectVideoFormat
        )

        Spacer(Modifier.height(14.dp))
        Text("LOG RECORDING & MONITORING", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Spacer(Modifier.height(6.dp))
        MonitoringToggleRow(
            label = "LOG Video Profile (${activeLens?.logHardwareTier?.shortBadge ?: "CUSTOM FLAT"})",
            checked = logModeEnabled
        ) { on -> onSetLogSettings(on, logMonitoringRec709Enabled) }
        if (logModeEnabled) {
            Text(
                text = activeLens?.logHardwareTier?.honestDescription
                    ?: "Custom Flat Profile: Shadow-lifted flat curve (not native vendor LOG)",
                style = MaterialTheme.typography.bodySmall,
                color = CineAmber,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            MonitoringToggleRow(
                label = "Rec.709 Preview Monitoring LUT (Unbaked Recording)",
                checked = logMonitoringRec709Enabled
            ) { mon -> onSetLogSettings(true, mon) }
        }
        MonitoringToggleRow(
            label = "Record Microphone Audio (AAC)",
            checked = audioRecordingEnabled
        ) { onToggleAudioRecording() }

        Spacer(Modifier.height(14.dp))
        Text("GPU PIPELINE PERFORMANCE PROFILE", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PerformanceProfile.entries.forEach { profile ->
                val selected = performanceProfile == profile
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) CineAmber.copy(alpha = 0.16f) else CineSlate)
                        .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelectPerformanceProfile(profile) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile.label, style = MaterialTheme.typography.titleSmall, color = if (selected) CineAmber else CineIvory)
                        Text(profile.description, style = MaterialTheme.typography.bodySmall, color = CineSilver)
                    }
                    if (selected) {
                        Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = CineAmber)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("MONITORING TOOLS", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Spacer(Modifier.height(6.dp))
        MonitoringToggleRow("Live Luma Histogram", monitoring.showHistogram) { v -> onUpdateMonitoring { it.copy(showHistogram = v) } }
        MonitoringToggleRow("Focus Peaking (Preview Only)", monitoring.showFocusPeaking) { v -> onUpdateMonitoring { it.copy(showFocusPeaking = v) } }
        MonitoringToggleRow("Exposure Meter", monitoring.showExposureMeter) { v -> onUpdateMonitoring { it.copy(showExposureMeter = v) } }
        MonitoringToggleRow("Rule of Thirds Grid", monitoring.showGridLines) { v -> onUpdateMonitoring { it.copy(showGridLines = v) } }
        MonitoringToggleRow("Center Crosshair", monitoring.showCenterMarker) { v -> onUpdateMonitoring { it.copy(showCenterMarker = v) } }
        MonitoringToggleRow("Horizon Level Indicator", monitoring.showLevelIndicator) { v -> onUpdateMonitoring { it.copy(showLevelIndicator = v) } }
        MonitoringToggleRow("Safe Area Guides (90%/80%)", monitoring.showSafeArea) { v -> onUpdateMonitoring { it.copy(showSafeArea = v) } }
        MonitoringToggleRow("Audio VU Level Meter", monitoring.showAudioMeter) { v -> onUpdateMonitoring { it.copy(showAudioMeter = v) } }
        MonitoringToggleRow("Real-time GPU FPS", monitoring.showFpsCounter) { v -> onUpdateMonitoring { it.copy(showFpsCounter = v) } }

        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CineElevated)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("HARDWARE CAPABILITY TELEMETRY", style = MaterialTheme.typography.labelMedium, color = CineCyan)
            Text("Cameras Detected: ${capabilities.availableCameras.size} (${capabilities.availableCameras.joinToString { it.label }})", style = MaterialTheme.typography.bodySmall, color = CineSilver)
            Text(
                text = "Active Lens LOG Path: ${activeLens?.logHardwareTier?.shortBadge ?: "CUSTOM FLAT"} • ISP ToneCurve=${activeLens?.supportsContrastCurveTonemap ?: false} • 10-bit HLG=${activeLens?.supports10BitHlg ?: false}",
                style = MaterialTheme.typography.bodySmall,
                color = CineSilver
            )
            Text("Hardware Encoders: H.264=${capabilities.supportsH264Hardware}, H.265=${capabilities.supportsH265Hardware}", style = MaterialTheme.typography.bodySmall, color = CineSilver)
            Text("OpenGL ES: ${capabilities.glEsVersion} • RAM: ${capabilities.availableRamMb}/${capabilities.totalRamMb} MB", style = MaterialTheme.typography.bodySmall, color = CineSilver)
            Text("Thermal: ${thermalState.label} • Free Storage: ${String.format(Locale.US, "%.1f", availableStorageMb / 1024f)} GB", style = MaterialTheme.typography.bodySmall, color = CineSilver)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormatMatrixPanel(
    capabilities: DeviceCapabilities,
    activeLens: CameraLensOption?,
    resolution: VideoResolution,
    targetFps: Int,
    codec: VideoCodec,
    onSelectVideoFormat: (VideoResolution, Int, VideoCodec) -> Unit,
    modifier: Modifier = Modifier
) {
    val matrix = activeLens?.formatMatrix?.takeIf { it.isNotEmpty() } ?: capabilities.defaultFormatMatrix

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("RESOLUTION & FRAME RATE (HARDWARE VERIFIED)", style = MaterialTheme.typography.labelMedium, color = CineSilver)

        // Resolution Row (4K, 1080p, 720p)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VideoResolution.entries.forEach { res ->
                val resHasAny = if (matrix.isEmpty()) {
                    capabilities.supportedResolutions.contains(res)
                } else {
                    matrix.any { it.resolution == res && it.isSupported }
                }
                val selected = resolution == res
                FilterChip(
                    selected = selected,
                    enabled = resHasAny,
                    onClick = {
                        val bestFps = if (matrix.isEmpty() || matrix.any { it.resolution == res && it.fps == targetFps && it.isSupported }) {
                            targetFps
                        } else {
                            matrix.firstOrNull { it.resolution == res && it.isSupported && it.fps == 30 }?.fps
                                ?: matrix.firstOrNull { it.resolution == res && it.isSupported }?.fps
                                ?: 30
                        }
                        onSelectVideoFormat(res, bestFps, codec)
                    },
                    label = {
                        Text(
                            text = if (resHasAny) "${res.label} (${res.width}x${res.height})" else "${res.label} (N/A)",
                            style = MaterialTheme.typography.labelMedium,
                            textDecoration = if (resHasAny) TextDecoration.None else TextDecoration.LineThrough
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CineAmber,
                        selectedLabelColor = CineObsidian,
                        containerColor = CineSlate,
                        labelColor = CineIvory,
                        disabledContainerColor = CineSlate.copy(alpha = 0.4f),
                        disabledLabelColor = CineMuted
                    ),
                    modifier = Modifier.testTag("format_res_${res.name.lowercase()}")
                )
            }
        }

        // Per-resolution FPS Row (24, 30, 60 FPS)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DeviceCapabilityDetector.STANDARD_FPS_OPTIONS.forEach { fps ->
                val status = matrix.firstOrNull { it.resolution == resolution && it.fps == fps }
                val supported = status?.isSupported ?: capabilities.supportedFps.contains(fps)
                val selected = targetFps == fps && supported
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                selected -> CineCyan
                                supported -> CineSlate
                                else -> CineSlate.copy(alpha = 0.35f)
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                selected -> CineCyan
                                supported -> CineBorder
                                else -> CineBorder.copy(alpha = 0.4f)
                            },
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectVideoFormat(resolution, fps, codec) }
                        .padding(vertical = 8.dp, horizontal = 6.dp)
                        .testTag("format_fps_${fps}"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "$fps FPS",
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            selected -> CineObsidian
                            supported -> CineIvory
                            else -> CineMuted
                        },
                        textDecoration = if (supported) TextDecoration.None else TextDecoration.LineThrough
                    )
                    Text(
                        text = when {
                            selected -> "ACTIVE"
                            supported -> "READY"
                            else -> "UNAVAILABLE"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            selected -> CineObsidian
                            supported -> CineEmerald
                            else -> CineCrimson.copy(alpha = 0.85f)
                        }
                    )
                }
            }
        }

        // Show explicit reason for any unavailable FPS at selected resolution
        val unavailableNotes = matrix.filter { it.resolution == resolution && !it.isSupported && !it.unavailableReason.isNullOrBlank() }
        if (unavailableNotes.isNotEmpty()) {
            unavailableNotes.forEach { note ->
                Text(
                    text = "${resolution.label} ${note.fps} FPS unavailable: ${note.unavailableReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CineSilver
                )
            }
        }

        Text("HARDWARE VIDEO CODEC", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = codec == VideoCodec.H264,
                onClick = { onSelectVideoFormat(resolution, targetFps, VideoCodec.H264) },
                label = { Text("H.264 AVC", style = MaterialTheme.typography.labelMedium) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CineAmber,
                    selectedLabelColor = CineObsidian,
                    containerColor = CineSlate,
                    labelColor = CineIvory
                )
            )
            if (capabilities.supportsH265Hardware) {
                FilterChip(
                    selected = codec == VideoCodec.H265,
                    onClick = { onSelectVideoFormat(resolution, targetFps, VideoCodec.H265) },
                    label = { Text("H.265 HEVC", style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CineAmber,
                        selectedLabelColor = CineObsidian,
                        containerColor = CineSlate,
                        labelColor = CineIvory
                    )
                )
            }
        }
    }
}

@Composable
private fun MonitoringToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = CineIvory, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
