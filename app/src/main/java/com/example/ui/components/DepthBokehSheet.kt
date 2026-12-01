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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.settings.BokehDepthSettings
import com.example.settings.BokehPreset
import com.example.settings.BokehStyle
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineElevated
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DepthBokehPanel(
    settings: BokehDepthSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (BokehPreset) -> Unit,
    onSelectStyle: (BokehStyle) -> Unit,
    onUpdateSettings: ((BokehDepthSettings) -> BokehDepthSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(CineCharcoal.copy(alpha = 0.96f))
            .border(1.dp, CineBorder, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("DEPTH & BOKEH ENGINE", style = MaterialTheme.typography.titleMedium, color = CineIvory)
                Text(
                    text = stringResource(R.string.simulated_depth_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = CineSilver
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("bokeh_enable_switch")
                )
                IconButton(onClick = onClose, modifier = Modifier.testTag("close_bokeh_panel")) {
                    Icon(Icons.Default.Close, contentDescription = "Close depth panel", tint = CineSilver)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Visual Depth Separation Bar
        DepthSeparationVisualMeter(
            bokehIntensity = settings.bokehIntensity,
            depthIntensity = settings.depthIntensity,
            foregroundProtection = settings.foregroundProtection
        )

        Spacer(Modifier.height(12.dp))
        Text("BOKEH PRESETS", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BokehPreset.entries.forEach { preset ->
                val selected = settings.activePreset == preset
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPreset(preset) },
                    label = { Text(preset.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CineAmber,
                        selectedLabelColor = CineObsidian,
                        containerColor = CineSlate,
                        labelColor = CineIvory
                    ),
                    modifier = Modifier.testTag("bokeh_preset_${preset.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("BOKEH SHAPE & OPTICS", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BokehStyle.entries.forEach { style ->
                val selected = settings.bokehStyle == style
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) CineCyan.copy(alpha = 0.22f) else CineSlate)
                        .border(1.dp, if (selected) CineCyan else CineBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelectStyle(style) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("bokeh_style_${style.name.lowercase()}")
                ) {
                    Text(style.label, style = MaterialTheme.typography.labelMedium, color = if (selected) CineCyan else CineIvory)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        CinemaSliderRow("Bokeh Intensity", settings.bokehIntensity) { v ->
            onUpdateSettings { it.copy(bokehIntensity = v, activePreset = null) }
        }
        CinemaSliderRow("Depth Separation", settings.depthIntensity) { v ->
            onUpdateSettings { it.copy(depthIntensity = v, activePreset = null) }
        }
        CinemaSliderRow("Blur Radius", settings.blurRadius) { v ->
            onUpdateSettings { it.copy(blurRadius = v, activePreset = null) }
        }
        CinemaSliderRow("Background Softness", settings.backgroundSoftness) { v ->
            onUpdateSettings { it.copy(backgroundSoftness = v, activePreset = null) }
        }
        CinemaSliderRow("Subject Separation", settings.subjectSeparation) { v ->
            onUpdateSettings { it.copy(subjectSeparation = v, activePreset = null) }
        }
        CinemaSliderRow("Foreground Protection", settings.foregroundProtection) { v ->
            onUpdateSettings { it.copy(foregroundProtection = v, activePreset = null) }
        }
        CinemaSliderRow("Edge Feathering", settings.edgeFeathering) { v ->
            onUpdateSettings { it.copy(edgeFeathering = v, activePreset = null) }
        }
        CinemaSliderRow("Blur Transition", settings.blurTransition) { v ->
            onUpdateSettings { it.copy(blurTransition = v, activePreset = null) }
        }
        CinemaSliderRow("Highlight Softness", settings.highlightSoftness) { v ->
            onUpdateSettings { it.copy(highlightSoftness = v, activePreset = null) }
        }
    }
}

@Composable
private fun DepthSeparationVisualMeter(
    bokehIntensity: Float,
    depthIntensity: Float,
    foregroundProtection: Float
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CineElevated)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("FG LOCK ${(foregroundProtection * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = CineCyan)
            Text("SIMULATED DEPTH ${(depthIntensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = CineAmber)
            Text("BLUR ${(bokehIntensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = CineIvory)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(CineObsidian)
        ) {
            Box(
                modifier = Modifier
                    .weight(foregroundProtection.coerceIn(0.2f, 0.8f))
                    .height(6.dp)
                    .background(CineCyan)
            )
            Box(
                modifier = Modifier
                    .weight((1f - foregroundProtection).coerceIn(0.2f, 0.8f))
                    .height(6.dp)
                    .background(CineAmber.copy(alpha = bokehIntensity.coerceIn(0.25f, 1f)))
            )
        }
    }
}

@Composable
fun CinemaSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    valueFormatter: (Float) -> String = { "${(it * 100).roundToInt()}%" },
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = CineIvory)
            Text(valueFormatter(value), style = MaterialTheme.typography.labelMedium, color = CineAmber)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CineAmber,
                activeTrackColor = CineAmber,
                inactiveTrackColor = CineBorder
            ),
            modifier = Modifier.height(34.dp)
        )
    }
}
