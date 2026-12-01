package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.settings.CameraLensOption
import com.example.settings.ManualCameraSettings
import com.example.settings.WhiteBalanceMode
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class ManualControlTab(val label: String) {
    ISO("ISO"),
    SHUTTER("SHUTTER"),
    WB("WB"),
    FOCUS("FOCUS"),
    EV("EV")
}

@Composable
fun ManualProPanel(
    manual: ManualCameraSettings,
    lens: CameraLensOption?,
    onUpdateManual: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(ManualControlTab.ISO) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CineCharcoal.copy(alpha = 0.94f))
            .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ManualControlTab.entries.forEach { tab ->
                    val supported = when (tab) {
                        ManualControlTab.ISO -> lens?.isoRange != null || true
                        ManualControlTab.SHUTTER -> lens?.exposureTimeRangeNs != null || true
                        ManualControlTab.WB -> true
                        ManualControlTab.FOCUS -> lens?.supportsManualFocus != false
                        ManualControlTab.EV -> lens == null || lens.exposureCompRange.upper > lens.exposureCompRange.lower
                    }
                    if (supported) {
                        val selected = activeTab == tab
                        val readout = when (tab) {
                            ManualControlTab.ISO -> if (manual.autoIso) "AUTO" else "${manual.iso}"
                            ManualControlTab.SHUTTER -> if (manual.autoShutter) "AUTO" else formatShutter(manual.shutterTimeNs)
                            ManualControlTab.WB -> if (manual.whiteBalanceMode == WhiteBalanceMode.CUSTOM_KELVIN) "${manual.customKelvin}K" else manual.whiteBalanceMode.label
                            ManualControlTab.FOCUS -> if (manual.autoFocus) "AF" else String.format("%.1fD", manual.focusDistanceDiopters)
                            ManualControlTab.EV -> {
                                val step = lens?.exposureCompStep ?: 0.33f
                                val ev = manual.exposureCompensationIndex * step
                                if (ev >= 0f) "+${String.format("%.1f", ev)}" else String.format("%.1f", ev)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) CineAmber.copy(alpha = 0.18f) else CineSlate)
                                .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(10.dp))
                                .clickable { activeTab = tab }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("manual_tab_${tab.name.lowercase()}"),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(tab.label, style = MaterialTheme.typography.labelSmall, color = CineSilver)
                            Text(readout, style = MaterialTheme.typography.labelMedium, color = if (selected) CineAmber else CineIvory)
                        }
                    }
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.testTag("close_manual_panel")) {
                Icon(Icons.Default.Close, contentDescription = "Close manual controls", tint = CineSilver)
            }
        }

        Spacer(Modifier.height(10.dp))

        when (activeTab) {
            ManualControlTab.ISO -> {
                val range = lens?.isoRange
                val minIso = (range?.lower ?: 50).toFloat()
                val maxIso = (range?.upper ?: 6400).toFloat()
                val manualSupported = lens?.supportsManualSensor == true && range != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (manualSupported) "ISO Sensitivity (${minIso.toInt()}–${maxIso.toInt()})" else "Auto ISO (Hardware sensor lock unavailable)",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineSilver
                    )
                    ModePillButton(
                        text = if (manual.autoIso) "AUTO" else "MANUAL",
                        selected = !manual.autoIso,
                        enabled = manualSupported
                    ) {
                        onUpdateManual { it.copy(autoIso = !it.autoIso) }
                    }
                }
                if (manualSupported && !manual.autoIso) {
                    Slider(
                        value = manual.iso.toFloat().coerceIn(minIso, maxIso),
                        onValueChange = { v -> onUpdateManual { it.copy(iso = v.roundToInt(), autoIso = false, autoShutter = false) } },
                        valueRange = minIso..maxIso,
                        colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                    )
                }
            }

            ManualControlTab.SHUTTER -> {
                val range = lens?.exposureTimeRangeNs
                val minNs = (range?.lower ?: 100_000L).toDouble().coerceAtLeast(10_000.0)
                val maxNs = (range?.upper ?: 125_000_000L).toDouble().coerceAtMost(250_000_000.0)
                val manualSupported = lens?.supportsManualSensor == true && range != null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (manualSupported) "Shutter Speed (${formatShutter(manual.shutterTimeNs)})" else "Auto Shutter (Hardware manual exposure unavailable)",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineSilver
                    )
                    ModePillButton(
                        text = if (manual.autoShutter) "AUTO" else "MANUAL",
                        selected = !manual.autoShutter,
                        enabled = manualSupported
                    ) {
                        onUpdateManual { it.copy(autoShutter = !it.autoShutter) }
                    }
                }
                if (manualSupported && !manual.autoShutter) {
                    val logMin = ln(minNs).toFloat()
                    val logMax = ln(maxNs).toFloat()
                    val currentLog = ln(manual.shutterTimeNs.toDouble().coerceIn(minNs, maxNs)).toFloat()
                    Slider(
                        value = currentLog,
                        onValueChange = { v ->
                            val ns = kotlin.math.E.pow(v.toDouble()).toLong()
                            onUpdateManual { it.copy(shutterTimeNs = ns, autoShutter = false, autoIso = false) }
                        },
                        valueRange = logMin..logMax,
                        colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                    )
                }
            }

            ManualControlTab.WB -> {
                val supportedModes = lens?.supportedAwbModes ?: listOf(1)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WhiteBalanceMode.entries.forEach { wb ->
                        val available = wb == WhiteBalanceMode.CUSTOM_KELVIN || supportedModes.contains(wb.camera2Mode)
                        if (available) {
                            ModePillButton(
                                text = wb.label,
                                selected = manual.whiteBalanceMode == wb
                            ) {
                                onUpdateManual { it.copy(whiteBalanceMode = wb) }
                            }
                        }
                    }
                }
                if (manual.whiteBalanceMode == WhiteBalanceMode.CUSTOM_KELVIN) {
                    Spacer(Modifier.height(6.dp))
                    CinemaSliderRow(
                        label = "Color Temperature",
                        value = manual.customKelvin.toFloat(),
                        range = 2500f..10000f,
                        valueFormatter = { "${it.roundToInt()}K" }
                    ) { k ->
                        onUpdateManual { it.copy(customKelvin = k.roundToInt()) }
                    }
                }
            }

            ManualControlTab.FOCUS -> {
                val maxDiopters = lens?.minFocusDistance ?: 10f
                val supportsMf = lens?.supportsManualFocus ?: true
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (manual.autoFocus) "Continuous Auto Focus" else "Manual Focus (${String.format("%.2f", manual.focusDistanceDiopters)} D)",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineSilver
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ModePillButton(
                            text = if (manual.focusLocked) "AF-L ON" else "AF-L",
                            selected = manual.focusLocked
                        ) {
                            onUpdateManual { it.copy(focusLocked = !it.focusLocked) }
                        }
                        if (supportsMf && maxDiopters > 0f) {
                            ModePillButton(
                                text = if (manual.autoFocus) "AF" else "MF",
                                selected = !manual.autoFocus
                            ) {
                                onUpdateManual { it.copy(autoFocus = !it.autoFocus) }
                            }
                        }
                    }
                }
                if (supportsMf && !manual.autoFocus && maxDiopters > 0f) {
                    Slider(
                        value = manual.focusDistanceDiopters.coerceIn(0f, maxDiopters),
                        onValueChange = { d -> onUpdateManual { it.copy(focusDistanceDiopters = d, autoFocus = false) } },
                        valueRange = 0f..maxDiopters,
                        colors = SliderDefaults.colors(thumbColor = CineCyan, activeTrackColor = CineCyan)
                    )
                }
            }

            ManualControlTab.EV -> {
                val range = lens?.exposureCompRange
                val minEv = (range?.lower ?: -6).toFloat()
                val maxEv = (range?.upper ?: 6).toFloat()
                val step = lens?.exposureCompStep ?: 0.33f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Exposure Bias (${String.format("%.1f", manual.exposureCompensationIndex * step)} EV)",
                        style = MaterialTheme.typography.bodySmall,
                        color = CineSilver
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (manual.exposureLocked) CineAmber else CineSlate)
                            .clickable { onUpdateManual { it.copy(exposureLocked = !it.exposureLocked) } }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (manual.exposureLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Exposure Lock",
                            tint = if (manual.exposureLocked) CineObsidian else CineIvory,
                            modifier = Modifier.height(14.dp)
                        )
                        Text(
                            text = if (manual.exposureLocked) "AE LOCKED" else "AE LOCK",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (manual.exposureLocked) CineObsidian else CineIvory
                        )
                    }
                }
                if (maxEv > minEv) {
                    Slider(
                        value = manual.exposureCompensationIndex.toFloat().coerceIn(minEv, maxEv),
                        onValueChange = { idx -> onUpdateManual { it.copy(exposureCompensationIndex = idx.roundToInt()) } },
                        valueRange = minEv..maxEv,
                        colors = SliderDefaults.colors(thumbColor = CineAmber, activeTrackColor = CineAmber)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePillButton(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) CineAmber else CineSlate)
            .border(1.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = when {
                !enabled -> CineSilver.copy(alpha = 0.4f)
                selected -> CineObsidian
                else -> CineIvory
            }
        )
    }
}

private fun formatShutter(ns: Long): String {
    if (ns <= 0L) return "1/60"
    val denom = (1_000_000_000.0 / ns).roundToInt()
    return if (denom >= 2) "1/$denom" else "${String.format("%.2f", ns / 1_000_000_000.0)}s"
}
