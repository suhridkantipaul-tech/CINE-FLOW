package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.lut.BuiltInLuts
import com.example.ui.CineFlowUiState
import com.example.ui.CineFlowViewModel
import com.example.ui.components.CinemaSliderRow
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
import kotlin.math.roundToInt

@Composable
fun ColorLabScreen(
    uiState: CineFlowUiState,
    viewModel: CineFlowViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf("All") }
    var splitFraction by remember { mutableFloatStateOf(0.55f) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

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

    val filteredLuts = remember(uiState.availableLuts, selectedCategory, uiState.favoriteLutIds) {
        when (selectedCategory) {
            "All" -> uiState.availableLuts
            "Favorites" -> uiState.availableLuts.filter { uiState.favoriteLutIds.contains(it.id) }
            else -> uiState.availableLuts.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
    }

    val activeLut = uiState.availableLuts.firstOrNull { it.id == uiState.activeLutId }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CineObsidian)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + .cube import
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("COLOR LAB", style = MaterialTheme.typography.headlineSmall, color = CineIvory)
                Text("3D LUT Engine & Non-Destructive Grading", style = MaterialTheme.typography.bodySmall, color = CineSilver)
            }
            Button(
                onClick = { cubePickerLauncher.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = CineAmber, contentColor = CineObsidian),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("import_cube_lut_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Import .CUBE", style = MaterialTheme.typography.labelMedium)
            }
        }

        // Before / After Interactive Wipe Preview
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CineCharcoal)
                .border(1.dp, CineBorder, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            splitFraction = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                        }
                    }
                }
        ) {
            val origBmp = uiState.colorLabOriginalBitmap
            val gradedBmp = uiState.colorLabPreviewBitmap
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val splitDp = with(density) { (widthPx * splitFraction).toDp() }

            if (origBmp != null) {
                Image(
                    bitmap = origBmp.asImageBitmap(),
                    contentDescription = "Original before grading",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (gradedBmp != null) {
                Box(
                    modifier = Modifier
                        .width(splitDp)
                        .fillMaxHeight()
                        .clipToBounds()
                ) {
                    Image(
                        bitmap = gradedBmp.asImageBitmap(),
                        contentDescription = "Graded after LUT",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(this@BoxWithConstraints.maxWidth)
                            .fillMaxHeight()
                    )
                }
            }

            // Divider Handle
            Box(
                modifier = Modifier
                    .offset { IntOffset((widthPx * splitFraction).roundToInt() - 1, 0) }
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(CineAmber)
            )
            Text(
                text = buildString {
                    if (uiState.logModeEnabled && uiState.logMonitoringRec709Enabled) {
                        append("LOG -> REC.709")
                    } else if (uiState.logModeEnabled) {
                        append("RAW LOG + LUT")
                    } else {
                        append("GRADED")
                    }
                    activeLut?.let { append(" • ${it.name}") }
                },
                style = MaterialTheme.typography.labelSmall,
                color = CineObsidian,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (uiState.logModeEnabled && uiState.logMonitoringRec709Enabled) CineCyan else CineAmber)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
            Text(
                text = if (uiState.logModeEnabled) "FLAT LOG (DRAG WIPE)" else "ORIGINAL (DRAG WIPE)",
                style = MaterialTheme.typography.labelSmall,
                color = CineIvory,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CineCharcoal.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Category Filters
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BuiltInLuts.categories.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CineAmber,
                        selectedLabelColor = CineObsidian,
                        containerColor = CineSlate,
                        labelColor = CineIvory
                    )
                )
            }
        }

        // LUT Library Cards
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            item {
                val noneSel = uiState.activeLutId == null
                Column(
                    modifier = Modifier
                        .width(120.dp)
                        .height(152.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (noneSel) CineAmber.copy(alpha = 0.16f) else CineCharcoal)
                        .border(1.5.dp, if (noneSel) CineAmber else CineBorder, RoundedCornerShape(14.dp))
                        .clickable { viewModel.selectLut(null) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("BYPASS LUT", style = MaterialTheme.typography.titleSmall, color = if (noneSel) CineAmber else CineIvory)
                    Spacer(Modifier.height(4.dp))
                    Text("Neutral Rec.709", style = MaterialTheme.typography.bodySmall, color = CineSilver)
                }
            }
            items(filteredLuts, key = { it.id }) { lut ->
                val selected = uiState.activeLutId == lut.id
                val isFav = uiState.favoriteLutIds.contains(lut.id)
                val thumb = uiState.lutThumbnails[lut.id]
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CineCharcoal)
                        .border(1.5.dp, if (selected) CineAmber else CineBorder, RoundedCornerShape(14.dp))
                        .clickable { viewModel.selectLut(lut.id) }
                        .testTag("lut_card_${lut.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp)
                            .background(CineSlate)
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = lut.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleFavoriteLut(lut.id) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Favorite LUT",
                                tint = if (isFav) CineCrimson else CineIvory,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(lut.name, style = MaterialTheme.typography.titleSmall, color = if (selected) CineAmber else CineIvory, maxLines = 1)
                        Text(lut.category, style = MaterialTheme.typography.labelSmall, color = CineCyan)
                        Text(lut.description, style = MaterialTheme.typography.bodySmall, color = CineSilver, maxLines = 2)
                        if (!lut.isBuiltIn) {
                            Text(
                                text = "REMOVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = CineCrimson,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable { viewModel.deleteCustomLut(lut) }
                            )
                        }
                    }
                }
            }
        }

        // LUT Intensity
        if (uiState.activeLutId != null) {
            CinemaSliderRow(
                label = "LUT Intensity (${activeLut?.name ?: ""})",
                value = uiState.activeLutIntensity
            ) { viewModel.setLutIntensity(it) }
        }

        // Saved Color Presets
        if (uiState.savedColorPresets.isNotEmpty()) {
            Text("SAVED COLOR PRESETS", style = MaterialTheme.typography.labelMedium, color = CineSilver)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uiState.savedColorPresets.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(CineElevated)
                            .border(1.dp, CineBorder, RoundedCornerShape(10.dp))
                            .clickable { viewModel.applyColorPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(preset.name, style = MaterialTheme.typography.labelMedium, color = CineIvory)
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete preset",
                            tint = CineSilver,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { viewModel.deleteColorPreset(preset.id) }
                        )
                    }
                }
            }
        }

        // Manual Color Grading Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("COLOR GRADING CONTROLS", style = MaterialTheme.typography.titleMedium, color = CineIvory)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.resetColorGrading() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { showSavePresetDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = CineElevated, contentColor = CineAmber),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Preset", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        val g = uiState.colorGrading
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CineCharcoal)
                .border(1.dp, CineBorder, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CinemaSliderRow("Exposure", g.exposure, -2f..2f, { String.format("%+.2f EV", it) }) { v ->
                viewModel.updateColorGrading { it.copy(exposure = v) }
            }
            CinemaSliderRow("Contrast", g.contrast, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(contrast = v) }
            }
            CinemaSliderRow("Saturation", g.saturation, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(saturation = v) }
            }
            CinemaSliderRow("Temperature", g.temperature, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(temperature = v) }
            }
            CinemaSliderRow("Tint", g.tint, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(tint = v) }
            }
            CinemaSliderRow("Highlights", g.highlights, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(highlights = v) }
            }
            CinemaSliderRow("Shadows", g.shadows, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(shadows = v) }
            }
            CinemaSliderRow("Whites", g.whites, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(whites = v) }
            }
            CinemaSliderRow("Blacks", g.blacks, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(blacks = v) }
            }
            CinemaSliderRow("Vibrance", g.vibrance, -1f..1f, { "${(it * 100).roundToInt()}" }) { v ->
                viewModel.updateColorGrading { it.copy(vibrance = v) }
            }
            CinemaSliderRow("Sharpness", g.sharpness, 0f..1f) { v ->
                viewModel.updateColorGrading { it.copy(sharpness = v) }
            }
            CinemaSliderRow("Film Fade", g.fade, 0f..1f) { v ->
                viewModel.updateColorGrading { it.copy(fade = v) }
            }
            CinemaSliderRow("Vignette", g.vignette, 0f..1f) { v ->
                viewModel.updateColorGrading { it.copy(vignette = v) }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Save Color Grading Preset") },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    label = { Text("Preset Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveColorPreset(presetNameInput)
                    presetNameInput = ""
                    showSavePresetDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("Cancel") }
            }
        )
    }
}
