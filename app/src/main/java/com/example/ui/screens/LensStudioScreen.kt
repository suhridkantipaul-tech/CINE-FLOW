package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.settings.BokehStyle
import com.example.settings.LensEffectsSettings
import com.example.settings.LensSimulation
import com.example.ui.CineFlowUiState
import com.example.ui.CineFlowViewModel
import com.example.ui.components.CinemaSliderRow
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LensStudioScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    modifier: Modifier = Modifier
) {
    val lens = uiState.lensEffects

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineObsidian)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("LENS STUDIO", style = MaterialTheme.typography.headlineSmall, color = CineIvory)
                Text(
                    text = stringResource(R.string.simulated_lens_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = CineSilver
                )
            }
            OutlinedButton(
                onClick = { viewModel.updateLensEffects { LensEffectsSettings() } },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Defaults", style = MaterialTheme.typography.labelMedium)
            }
        }

        // Visual Focal FOV & Optical Preview Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CineCharcoal)
                .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
        ) {
            val previewBmp = uiState.colorLabPreviewBitmap
            if (previewBmp != null) {
                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = "Lens simulation preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Simulated FOV framing guide overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cropFactor = lens.lensSimulation.zoomCropFactor
                val boxW = size.width / cropFactor
                val boxH = size.height / cropFactor
                val left = (size.width - boxW) / 2f
                val top = (size.height - boxH) / 2f

                // Subtle flare streak visualization when anamorphic flare > 0.1
                if (lens.anamorphicFlare > 0.05f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                CineCyan.copy(alpha = (lens.anamorphicFlare * 0.45f).coerceIn(0f, 0.55f)),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(0f, size.height * 0.36f),
                        size = Size(size.width, 6.dp.toPx())
                    )
                }

                drawRect(
                    color = CineAmber.copy(alpha = 0.85f),
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CineCharcoal.copy(alpha = 0.85f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "${lens.lensSimulation.label} (${String.format("%.2fx", lens.lensSimulation.zoomCropFactor)} FOV Sim)",
                    style = MaterialTheme.typography.titleSmall,
                    color = CineAmber
                )
                Text(
                    text = lens.lensSimulation.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = CineIvory
                )
            }
        }

        // Focal Length Simulation Selector
        Text("FOCAL LENGTH SIMULATION", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LensSimulation.entries.forEach { sim ->
                val selected = lens.lensSimulation == sim
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) CineAmber.copy(alpha = 0.18f) else CineCharcoal)
                        .border(1.5.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(12.dp))
                        .clickable { viewModel.selectLensSimulation(sim) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("lens_sim_${sim.focalMm}mm")
                ) {
                    Text("${sim.focalMm}mm", style = MaterialTheme.typography.titleMedium, color = if (selected) CineAmber else CineIvory)
                    Text(sim.label.substringAfter(' '), style = MaterialTheme.typography.labelSmall, color = CineSilver)
                }
            }
        }

        // Bokeh Style Character Cards
        Text("BOKEH OPTICAL CHARACTER", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BokehStyle.entries.forEach { style ->
                val selected = uiState.bokehDepth.bokehStyle == style
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) CineCyan.copy(alpha = 0.16f) else CineCharcoal)
                        .border(1.dp, if (selected) CineCyan else CineBorder, RoundedCornerShape(12.dp))
                        .clickable { viewModel.selectBokehStyle(style) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("lens_bokeh_${style.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BokehDiscGlyph(style = style, active = selected)
                    Column {
                        Text(style.label, style = MaterialTheme.typography.titleSmall, color = if (selected) CineCyan else CineIvory)
                        Text(style.subtitle, style = MaterialTheme.typography.labelSmall, color = CineSilver)
                    }
                }
            }
        }

        // 9 Optical Effects Sliders
        Text("OPTICAL EFFECTS", style = MaterialTheme.typography.labelMedium, color = CineSilver)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CineCharcoal)
                .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CinemaSliderRow("Anamorphic Flare", lens.anamorphicFlare) { v ->
                viewModel.updateLensEffects { it.copy(anamorphicFlare = v) }
            }
            CinemaSliderRow("Bloom", lens.bloom) { v ->
                viewModel.updateLensEffects { it.copy(bloom = v) }
            }
            CinemaSliderRow("Halation", lens.halation) { v ->
                viewModel.updateLensEffects { it.copy(halation = v) }
            }
            CinemaSliderRow("Diffusion (Pro-Mist)", lens.diffusion) { v ->
                viewModel.updateLensEffects { it.copy(diffusion = v) }
            }
            CinemaSliderRow("Highlight Glow", lens.highlightGlow) { v ->
                viewModel.updateLensEffects { it.copy(highlightGlow = v) }
            }
            CinemaSliderRow("Vignette", lens.vignette) { v ->
                viewModel.updateLensEffects { it.copy(vignette = v) }
            }
            CinemaSliderRow("Lens Distortion", lens.distortion, -0.35f..0.35f, { "${(it * 100).toInt()}%" }) { v ->
                viewModel.updateLensEffects { it.copy(distortion = v) }
            }
            CinemaSliderRow("Chromatic Aberration", lens.chromaticAberration) { v ->
                viewModel.updateLensEffects { it.copy(chromaticAberration = v) }
            }
            CinemaSliderRow("Film Grain", lens.filmGrain) { v ->
                viewModel.updateLensEffects { it.copy(filmGrain = v) }
            }
        }
    }
}

@Composable
private fun BokehDiscGlyph(style: BokehStyle, active: Boolean) {
    val accent = if (active) CineCyan else CineAmber
    Canvas(modifier = Modifier.size(28.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        when (style) {
            BokehStyle.ANAMORPHIC -> {
                scale(scaleX = 0.62f, scaleY = 1.0f, pivot = c) {
                    drawCircle(accent.copy(alpha = 0.30f), radius = size.minDimension * 0.44f, center = c)
                    drawCircle(accent, radius = size.minDimension * 0.44f, center = c, style = Stroke(1.5.dp.toPx()))
                }
            }
            BokehStyle.VINTAGE -> {
                drawCircle(accent.copy(alpha = 0.14f), radius = size.minDimension * 0.42f, center = c)
                drawCircle(accent, radius = size.minDimension * 0.42f, center = c, style = Stroke(2.4.dp.toPx()))
            }
            BokehStyle.SOFT, BokehStyle.CREAMY, BokehStyle.DREAMY -> {
                drawCircle(
                    brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.7f), Color.Transparent), center = c, radius = size.minDimension * 0.48f),
                    radius = size.minDimension * 0.48f,
                    center = c
                )
            }
            BokehStyle.CIRCULAR -> {
                drawCircle(accent.copy(alpha = 0.35f), radius = size.minDimension * 0.40f, center = c)
                drawCircle(accent, radius = size.minDimension * 0.40f, center = c, style = Stroke(1.4.dp.toPx()))
            }
        }
    }
}
