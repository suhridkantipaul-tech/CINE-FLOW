package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.settings.CameraMode
import com.example.settings.MainSection
import com.example.settings.PerformanceProfile
import com.example.ui.CineFlowUiState
import com.example.ui.CineFlowViewModel
import com.example.ui.components.AudioVuMeter
import com.example.ui.components.CinemaSettingsSheet
import com.example.ui.components.DepthBokehPanel
import com.example.ui.components.ExposureMeterBar
import com.example.ui.components.FormatMatrixPanel
import com.example.ui.components.LumaHistogramView
import com.example.ui.components.ManualProPanel
import com.example.ui.components.ViewfinderGuidesOverlay
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCrimson
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import java.util.Locale
import kotlin.math.roundToInt

private enum class ActiveDrawer {
    NONE, DEPTH_BOKEH, MANUAL_PRO, QUICK_LUT, FORMAT_FPS, SETTINGS
}

@Composable
fun CameraWorkspaceScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    hasCameraPermission: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    var activeDrawer by remember { mutableStateOf(ActiveDrawer.NONE) }
    var previewSize by remember { mutableStateOf(IntSize(1080, 1920)) }

    val cubePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            var name: String? = null
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx)
            }
            viewModel.importCubeLut(uri, name)
        }
    }

    // Open Manual panel automatically when user enters MANUAL PRO mode
    val effectiveDrawer = if (activeDrawer == ActiveDrawer.NONE && uiState.cameraMode == CameraMode.MANUAL_PRO) {
        ActiveDrawer.MANUAL_PRO
    } else activeDrawer

    BackHandler(enabled = activeDrawer != ActiveDrawer.NONE) {
        activeDrawer = ActiveDrawer.NONE
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(hasCameraPermission, lifecycleOwner) {
        if (hasCameraPermission) {
            viewModel.startCamera(lifecycleOwner, previewView.surfaceProvider)
        }
        onDispose { }
    }

    val activeLens = uiState.capabilities.availableCameras.firstOrNull { it.cameraId == uiState.activeCameraId }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CineObsidian)
    ) {
        // 1. Live GPU-Processed Camera Viewfinder
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { previewSize = it }
                .pointerInput(uiState.logModeEnabled, uiState.logSplitCompare) {
                    detectTapGestures { offset ->
                        if (previewSize.width > 0 && previewSize.height > 0) {
                            val nx = offset.x / previewSize.width.toFloat()
                            val ny = offset.y / previewSize.height.toFloat()
                            viewModel.tapToFocusOrSelectSubject(nx, ny)
                        }
                    }
                }
                .then(
                    if (uiState.logModeEnabled && uiState.logSplitCompare) {
                        Modifier.pointerInput(Unit) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                if (previewSize.width > 0) {
                                    val fraction = change.position.x / previewSize.width.toFloat()
                                    viewModel.setLogSplitPosition(fraction)
                                }
                            }
                        }
                    } else Modifier
                )
        )

        // 2. Cinema Guides, Horizon Level, Focus Reticle & Subject Tracking Boxes
        ViewfinderGuidesOverlay(
            monitoring = uiState.monitoring,
            rollDegrees = uiState.rollDegrees,
            subjects = if (uiState.cameraMode.usesSegmentation) uiState.detectedSubjects else emptyList(),
            selectedSubjectId = uiState.selectedSubjectId,
            focusPoint = uiState.focusPointNormalized,
            focusLocked = uiState.manualSettings.focusLocked,
            onSubjectClicked = { sub ->
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                viewModel.rackFocusToSubject(sub)
            }
        )

        // 2b. Split-Screen LOG Before/After Labels when active
        if (uiState.logModeEnabled && uiState.logSplitCompare) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "RAW FLAT LOG",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineIvory,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CineCharcoal.copy(alpha = 0.85f))
                        .border(1.dp, CineBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                Text(
                    text = if (uiState.logMonitoringRec709Enabled) "REC.709 + MON LUT" else "MON LUT",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineObsidian,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CineAmber)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // 3. Top Cinema Telemetry HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Brand / Recording Timer Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (uiState.isRecording) CineCrimson.copy(alpha = 0.88f) else CineCharcoal.copy(alpha = 0.82f))
                        .border(1.dp, if (uiState.isRecording) CineCrimson else CineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (uiState.isRecording) CineIvory else CineCrimson)
                    )
                    Text(
                        text = if (uiState.isRecording) formatDuration(uiState.recordingDurationMs) else "CINEFLOW PRO",
                        style = MaterialTheme.typography.labelMedium,
                        color = CineIvory
                    )
                }

                // Interactive Resolution + FPS + LOG Telemetry Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineCharcoal.copy(alpha = 0.85f))
                        .border(1.dp, if (uiState.logModeEnabled) CineCyan else CineBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            activeDrawer = if (activeDrawer == ActiveDrawer.FORMAT_FPS) ActiveDrawer.NONE else ActiveDrawer.FORMAT_FPS
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("format_telemetry_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${uiState.resolution.label} • ${uiState.targetFps}P • ${uiState.videoCodec.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CineIvory
                    )
                    if (uiState.logModeEnabled) {
                        Text(
                            text = "LOG",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineObsidian,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(CineCyan)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    if (uiState.monitoring.showFpsCounter) {
                        Text(
                            text = "${uiState.measuredFps.toInt()}fps",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.isBelowTargetFps) CineAmber else CineEmerald
                        )
                    }
                }

                // Torch & Settings Buttons
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { viewModel.toggleTorch() },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CineCharcoal.copy(alpha = 0.78f))
                            .testTag("torch_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Toggle torch",
                            tint = if (uiState.torchEnabled) CineAmber else CineIvory
                        )
                    }
                    IconButton(
                        onClick = {
                            activeDrawer = if (activeDrawer == ActiveDrawer.SETTINGS) ActiveDrawer.NONE else ActiveDrawer.SETTINGS
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CineCharcoal.copy(alpha = 0.78f))
                            .testTag("settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Cinema settings", tint = CineIvory)
                    }
                }
            }

            // Second Row: Histogram + Audio VU + Exposure + Storage + LOG/LUT Telemetry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (uiState.monitoring.showHistogram) {
                        LumaHistogramView(
                            bins = uiState.histogramBins,
                            highlightClippingFraction = uiState.highlightClippingFraction
                        )
                    }
                    if (uiState.monitoring.showAudioMeter) {
                        Box(modifier = Modifier.clickable { viewModel.toggleAudioRecording() }) {
                            AudioVuMeter(
                                levelNormalized = if (uiState.audioRecordingEnabled) uiState.audioLevelNormalized else 0f,
                                audioDb = if (uiState.audioRecordingEnabled) uiState.audioDb else -60f
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (uiState.monitoring.showExposureMeter) {
                        ExposureMeterBar(
                            evIndex = uiState.manualSettings.exposureCompensationIndex,
                            evStep = activeLens?.exposureCompStep ?: 0.33f,
                            isLocked = uiState.manualSettings.exposureLocked
                        )
                    }
                    val activeLutName = uiState.availableLuts.firstOrNull { it.id == uiState.activeLutId }?.name
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CineCharcoal.copy(alpha = 0.78f))
                            .border(1.dp, CineBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "${uiState.lensEffects.lensSimulation.focalMm}mm SIM • ${String.format(Locale.US, "%.1f", uiState.availableStorageMb / 1024f)}GB FREE",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineSilver
                        )
                        if (uiState.logModeEnabled) {
                            val badge = activeLens?.logHardwareTier?.shortBadge ?: "CUSTOM FLAT"
                            Text(
                                text = "$badge • CLEAN LOG REC",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineCyan
                            )
                            val monText = when {
                                uiState.logMonitoringRec709Enabled && activeLutName != null -> "MON: REC.709 + $activeLutName"
                                uiState.logMonitoringRec709Enabled -> "MON: REC.709"
                                activeLutName != null -> "MON: $activeLutName"
                                else -> "MON: RAW FLAT LOG"
                            }
                            Text(text = monText, style = MaterialTheme.typography.labelSmall, color = CineAmber)
                        } else if (activeLutName != null) {
                            Text(
                                text = "LUT: $activeLutName",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineAmber
                            )
                        }
                    }
                }
            }

            // Performance / Thermal Warning Banner
            if (uiState.isBelowTargetFps && uiState.performanceProfile != PerformanceProfile.PERFORMANCE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineAmber.copy(alpha = 0.90f))
                        .clickable { viewModel.setPerformanceProfile(PerformanceProfile.PERFORMANCE) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = CineObsidian, modifier = Modifier.size(16.dp))
                    Text(
                        text = stringResource(R.string.perf_warning_fps) + " (Tap to optimize)",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineObsidian
                    )
                }
            } else if (uiState.thermalState.isWarning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineCrimson.copy(alpha = 0.88f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = CineIvory, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${stringResource(R.string.thermal_warning_label)} (${uiState.thermalState.label})",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineIvory
                    )
                }
            }
        }

        // 4. Bottom Cinema Dock & Expandable Panels
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Expandable Drawers
            AnimatedVisibility(
                visible = effectiveDrawer == ActiveDrawer.DEPTH_BOKEH,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                DepthBokehPanel(
                    settings = uiState.bokehDepth,
                    onToggleEnabled = { en -> viewModel.updateBokehDepth { it.copy(enabled = en) } },
                    onSelectPreset = viewModel::applyBokehPreset,
                    onSelectStyle = viewModel::selectBokehStyle,
                    onUpdateSettings = viewModel::updateBokehDepth,
                    onClose = { activeDrawer = ActiveDrawer.NONE },
                    modifier = Modifier.heightIn(max = 360.dp)
                )
            }

            AnimatedVisibility(
                visible = effectiveDrawer == ActiveDrawer.MANUAL_PRO,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                ManualProPanel(
                    manual = uiState.manualSettings,
                    lens = activeLens,
                    onUpdateManual = viewModel::updateManualSettings,
                    onClose = {
                        activeDrawer = ActiveDrawer.NONE
                        if (uiState.cameraMode == CameraMode.MANUAL_PRO) {
                            viewModel.selectCameraMode(CameraMode.VIDEO)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }

            AnimatedVisibility(
                visible = effectiveDrawer == ActiveDrawer.QUICK_LUT,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                QuickLutStrip(
                    uiState = uiState,
                    onSelectLut = { id -> viewModel.selectLut(id) },
                    onLutIntensityChange = { viewModel.setLutIntensity(it) },
                    onImportCube = { cubePickerLauncher.launch(arrayOf("*/*")) },
                    onToggleRec709Monitor = {
                        viewModel.setLogSettings(true, !uiState.logMonitoringRec709Enabled)
                    },
                    onClose = { activeDrawer = ActiveDrawer.NONE }
                )
            }

            AnimatedVisibility(
                visible = effectiveDrawer == ActiveDrawer.FORMAT_FPS,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(CineCharcoal.copy(alpha = 0.96f))
                        .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("VIDEO FORMAT & FPS MATRIX", style = MaterialTheme.typography.titleSmall, color = CineIvory)
                        Text(
                            text = "DONE",
                            style = MaterialTheme.typography.labelMedium,
                            color = CineAmber,
                            modifier = Modifier.clickable { activeDrawer = ActiveDrawer.NONE }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FormatMatrixPanel(
                        capabilities = uiState.capabilities,
                        activeLens = activeLens,
                        resolution = uiState.resolution,
                        targetFps = uiState.targetFps,
                        codec = uiState.videoCodec,
                        onSelectVideoFormat = viewModel::setVideoFormat
                    )
                }
            }

            AnimatedVisibility(
                visible = effectiveDrawer == ActiveDrawer.SETTINGS,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                CinemaSettingsSheet(
                    capabilities = uiState.capabilities,
                    activeLens = activeLens,
                    resolution = uiState.resolution,
                    targetFps = uiState.targetFps,
                    codec = uiState.videoCodec,
                    logModeEnabled = uiState.logModeEnabled,
                    logMonitoringRec709Enabled = uiState.logMonitoringRec709Enabled,
                    audioRecordingEnabled = uiState.audioRecordingEnabled,
                    performanceProfile = uiState.performanceProfile,
                    monitoring = uiState.monitoring,
                    thermalState = uiState.thermalState,
                    availableStorageMb = uiState.availableStorageMb,
                    onSelectVideoFormat = viewModel::setVideoFormat,
                    onSetLogSettings = viewModel::setLogSettings,
                    onToggleAudioRecording = viewModel::toggleAudioRecording,
                    onSelectPerformanceProfile = viewModel::setPerformanceProfile,
                    onUpdateMonitoring = viewModel::updateMonitoring,
                    onClose = { activeDrawer = ActiveDrawer.NONE },
                    modifier = Modifier.heightIn(max = 460.dp)
                )
            }

            // LOG Monitoring Bar when LOG mode is active
            AnimatedVisibility(visible = uiState.logModeEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CineCharcoal.copy(alpha = 0.88f))
                        .border(1.dp, CineCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${activeLens?.logHardwareTier?.shortBadge ?: "CUSTOM FLAT"} (NOT NATIVE LOG)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineCyan
                        )
                        Text(
                            text = "Recording saves clean LOG • Preview LUT unbaked",
                            style = MaterialTheme.typography.labelSmall,
                            color = CineSilver
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (uiState.logMonitoringRec709Enabled) "REC.709 ON" else "RAW LOG",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.logMonitoringRec709Enabled) CineObsidian else CineIvory,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (uiState.logMonitoringRec709Enabled) CineAmber else CineSlate)
                                .clickable {
                                    viewModel.setLogSettings(true, !uiState.logMonitoringRec709Enabled)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("log_rec709_toggle")
                        )
                        Text(
                            text = "SPLIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.logSplitCompare) CineObsidian else CineIvory,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (uiState.logSplitCompare) CineCyan else CineSlate)
                                .clickable { viewModel.toggleLogSplitCompare() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("log_split_toggle")
                        )
                    }
                }
            }

            // Time-Lapse Interval Selector when in TIME_LAPSE mode
            if (uiState.cameraMode == CameraMode.TIME_LAPSE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CineCharcoal.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("INTERVAL", style = MaterialTheme.typography.labelSmall, color = CineSilver)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f, 1f, 2f, 5f, 10f).forEach { sec ->
                            val sel = uiState.timeLapseIntervalSec == sec
                            Text(
                                text = "${if (sec < 1f) sec else sec.toInt()}s",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) CineObsidian else CineIvory,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) CineAmber else CineSlate)
                                    .clickable { viewModel.setTimeLapseInterval(sec) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Quick Tools Row + Mode Carousel + Shutter Control Deck
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CineObsidian.copy(alpha = 0.72f))
                    .padding(top = 8.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Quick Controls Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickChip(
                        icon = null,
                        label = if (uiState.logModeEnabled) "LOG ON" else "LOG",
                        active = uiState.logModeEnabled,
                        accentColor = CineCyan,
                        testTag = "chip_log_toggle"
                    ) {
                        viewModel.toggleLogMode()
                    }

                    QuickChip(
                        icon = { Icon(Icons.Outlined.VideoSettings, null, modifier = Modifier.size(16.dp)) },
                        label = "${uiState.resolution.label} ${uiState.targetFps}",
                        active = effectiveDrawer == ActiveDrawer.FORMAT_FPS,
                        testTag = "chip_format_fps"
                    ) {
                        activeDrawer = if (activeDrawer == ActiveDrawer.FORMAT_FPS) ActiveDrawer.NONE else ActiveDrawer.FORMAT_FPS
                    }

                    val manualSummary = if (uiState.manualSettings.autoIso && uiState.manualSettings.autoShutter && uiState.manualSettings.autoFocus) {
                        "MANUAL"
                    } else {
                        val isoTxt = if (uiState.manualSettings.autoIso) "A" else "${uiState.manualSettings.iso}"
                        val shutTxt = if (uiState.manualSettings.autoShutter) "A" else formatShortShutter(uiState.manualSettings.shutterTimeNs)
                        "$isoTxt • $shutTxt"
                    }
                    QuickChip(
                        icon = { Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp)) },
                        label = manualSummary,
                        active = effectiveDrawer == ActiveDrawer.MANUAL_PRO,
                        testTag = "chip_manual_pro"
                    ) {
                        activeDrawer = if (activeDrawer == ActiveDrawer.MANUAL_PRO) ActiveDrawer.NONE else ActiveDrawer.MANUAL_PRO
                    }

                    QuickChip(
                        icon = { Icon(Icons.Outlined.BlurOn, null, modifier = Modifier.size(16.dp)) },
                        label = if (uiState.bokehDepth.enabled) "BOKEH ${(uiState.bokehDepth.bokehIntensity * 100).toInt()}%" else "BOKEH",
                        active = uiState.bokehDepth.enabled || effectiveDrawer == ActiveDrawer.DEPTH_BOKEH,
                        testTag = "chip_depth_bokeh"
                    ) {
                        activeDrawer = if (activeDrawer == ActiveDrawer.DEPTH_BOKEH) ActiveDrawer.NONE else ActiveDrawer.DEPTH_BOKEH
                    }

                    QuickChip(
                        icon = { Icon(Icons.Outlined.Palette, null, modifier = Modifier.size(16.dp)) },
                        label = uiState.availableLuts.firstOrNull { it.id == uiState.activeLutId }?.name ?: "LUT",
                        active = uiState.activeLutId != null || effectiveDrawer == ActiveDrawer.QUICK_LUT,
                        testTag = "chip_quick_lut"
                    ) {
                        activeDrawer = if (activeDrawer == ActiveDrawer.QUICK_LUT) ActiveDrawer.NONE else ActiveDrawer.QUICK_LUT
                    }

                    QuickChip(
                        icon = {
                            Icon(
                                if (uiState.audioRecordingEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                                null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = if (uiState.audioRecordingEnabled) "MIC ON" else "MUTED",
                        active = !uiState.audioRecordingEnabled,
                        accentColor = CineCrimson,
                        testTag = "chip_audio_toggle"
                    ) {
                        viewModel.toggleAudioRecording()
                    }

                    QuickChip(
                        icon = { Icon(Icons.Default.Compare, null, modifier = Modifier.size(16.dp)) },
                        label = if (uiState.bypassCompareActive) "RAW" else "COMPARE",
                        active = uiState.bypassCompareActive,
                        testTag = "chip_compare"
                    ) {
                        viewModel.setBypassCompare(!uiState.bypassCompareActive)
                    }

                    // Multi-camera lens chips (if more than 1 camera)
                    uiState.capabilities.availableCameras.forEach { cam ->
                        val selected = cam.cameraId == uiState.activeCameraId
                        QuickChip(
                            icon = null,
                            label = cam.label,
                            active = selected,
                            testTag = "chip_cam_${cam.cameraId}"
                        ) {
                            viewModel.switchCamera(cam.cameraId)
                        }
                    }
                }

                // Mode Carousel
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CameraMode.entries.forEach { mode ->
                        val selected = uiState.cameraMode == mode
                        Text(
                            text = mode.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) CineAmber else CineSilver,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) CineAmber.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable { viewModel.selectCameraMode(mode) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("mode_${mode.name.lowercase()}")
                        )
                    }
                }

                // Primary Shutter Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Last Clip Thumbnail / Gallery Shortcut
                    val latestClip = uiState.clips.firstOrNull()
                    val latestThumb = latestClip?.let { uiState.clipThumbnails[it.id] }
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineSlate)
                            .border(1.dp, CineBorder, RoundedCornerShape(12.dp))
                            .clickable { viewModel.selectSection(MainSection.GALLERY) }
                            .testTag("camera_gallery_shortcut"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (latestThumb != null) {
                            Image(
                                bitmap = latestThumb.asImageBitmap(),
                                contentDescription = "Open Gallery",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = "Open Gallery", tint = CineSilver)
                        }
                    }

                    // Record Shutter Button
                    CinemaRecordButton(
                        isRecording = uiState.isRecording,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            viewModel.toggleRecording()
                        }
                    )

                    // Switch Camera Button
                    IconButton(
                        onClick = { viewModel.switchCamera() },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(CineSlate)
                            .border(1.dp, CineBorder, CircleShape)
                            .testTag("switch_camera_button")
                    ) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = "Switch camera", tint = CineIvory)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    icon: (@Composable () -> Unit)?,
    label: String,
    active: Boolean,
    testTag: String,
    accentColor: Color = CineAmber,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accentColor.copy(alpha = 0.22f) else CineSlate.copy(alpha = 0.88f))
            .border(1.dp, if (active) accentColor else CineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Box(modifier = Modifier) {
                icon()
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) accentColor else CineIvory
        )
    }
}

@Composable
private fun CinemaRecordButton(
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val innerSize by animateDpAsState(targetValue = if (isRecording) 26.dp else 54.dp, label = "recSize")
    val innerRadius by animateDpAsState(targetValue = if (isRecording) 6.dp else 27.dp, label = "recRadius")
    val ringColor by animateColorAsState(targetValue = if (isRecording) CineCrimson else CineIvory, label = "recRing")

    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .border(3.dp, ringColor, CircleShape)
            .clickable(onClick = onClick)
            .testTag("record_shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerRadius))
                .background(CineCrimson)
        )
    }
}

@Composable
private fun QuickLutStrip(
    uiState: CineFlowUiState,
    onSelectLut: (String?) -> Unit,
    onLutIntensityChange: (Float) -> Unit,
    onImportCube: () -> Unit,
    onToggleRec709Monitor: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CineCharcoal.copy(alpha = 0.95f))
            .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (uiState.logModeEnabled) "MONITORING LUT (PREVIEW ONLY)" else "QUICK LUT LOOKS",
                style = MaterialTheme.typography.labelMedium,
                color = CineSilver
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (uiState.logModeEnabled) {
                    Text(
                        text = if (uiState.logMonitoringRec709Enabled) "REC.709 ON" else "REC.709 OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.logMonitoringRec709Enabled) CineCyan else CineSilver,
                        modifier = Modifier.clickable(onClick = onToggleRec709Monitor)
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CineSlate)
                        .clickable(onClick = onImportCube)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Import .cube LUT", tint = CineAmber, modifier = Modifier.size(14.dp))
                    Text(".CUBE", style = MaterialTheme.typography.labelSmall, color = CineAmber)
                }
                Text(
                    text = "DONE",
                    style = MaterialTheme.typography.labelMedium,
                    color = CineAmber,
                    modifier = Modifier.clickable(onClick = onClose)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            item {
                val noneSel = uiState.activeLutId == null
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (noneSel) CineAmber.copy(alpha = 0.2f) else CineSlate)
                        .border(1.dp, if (noneSel) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelectLut(null) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("NONE", style = MaterialTheme.typography.labelMedium, color = if (noneSel) CineAmber else CineIvory)
                }
            }
            items(uiState.availableLuts, key = { it.id }) { lut ->
                val selected = uiState.activeLutId == lut.id
                val thumb = uiState.lutThumbnails[lut.id]
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CineSlate)
                        .border(1.5.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelectLut(lut.id) }
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = lut.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        )
                    } else {
                        Spacer(Modifier.height(46.dp))
                    }
                    Text(
                        text = lut.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) CineAmber else CineIvory,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }

        if (uiState.activeLutId != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "INTENSITY ${(uiState.activeLutIntensity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineSilver
                )
                Slider(
                    value = uiState.activeLutIntensity,
                    onValueChange = onLutIntensityChange,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

private fun formatShortShutter(ns: Long): String {
    if (ns <= 0L) return "1/60"
    val denom = (1_000_000_000.0 / ns).roundToInt()
    return if (denom >= 2) "1/$denom" else "${String.format(Locale.US, "%.1f", ns / 1_000_000_000.0)}s"
}
