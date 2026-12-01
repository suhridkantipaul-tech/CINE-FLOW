package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.settings.DetectedSubject
import com.example.settings.MonitoringSettings
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCharcoal
import com.example.ui.theme.CineCrimson
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineIvory
import com.example.ui.theme.CineSilver
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ViewfinderGuidesOverlay(
    monitoring: MonitoringSettings,
    rollDegrees: Float,
    subjects: List<DetectedSubject>,
    selectedSubjectId: Int?,
    focusPoint: Pair<Float, Float>?,
    focusLocked: Boolean,
    onSubjectClicked: (DetectedSubject) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. Rule of Thirds Grid
            if (monitoring.showGridLines) {
                val lineColor = Color.White.copy(alpha = 0.20f)
                val sw = 1.dp.toPx()
                for (i in 1..2) {
                    val x = size.width * (i / 3f)
                    val y = size.height * (i / 3f)
                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = sw)
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = sw)
                }
            }

            // 2. Cinema Safe Area Guides (90% Action Safe & 80% Title Safe)
            if (monitoring.showSafeArea) {
                val actionColor = CineAmber.copy(alpha = 0.35f)
                val titleColor = CineCyan.copy(alpha = 0.30f)
                drawRect(
                    color = actionColor,
                    topLeft = Offset(size.width * 0.05f, size.height * 0.05f),
                    size = Size(size.width * 0.90f, size.height * 0.90f),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawRect(
                    color = titleColor,
                    topLeft = Offset(size.width * 0.10f, size.height * 0.10f),
                    size = Size(size.width * 0.80f, size.height * 0.80f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // 3. Center Crosshair Marker
            if (monitoring.showCenterMarker) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val arm = 10.dp.toPx()
                val markerColor = Color.White.copy(alpha = 0.48f)
                drawLine(markerColor, Offset(cx - arm, cy), Offset(cx + arm, cy), strokeWidth = 1.3.dp.toPx())
                drawLine(markerColor, Offset(cx, cy - arm), Offset(cx, cy + arm), strokeWidth = 1.3.dp.toPx())
            }

            // 4. Dual-axis Horizon Level Indicator
            if (monitoring.showLevelIndicator) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val isLevel = abs(rollDegrees) <= 1.2f
                val levelColor = if (isLevel) CineEmerald else CineAmber.copy(alpha = 0.78f)
                val barWidth = 72.dp.toPx()

                // Fixed reference ticks
                drawLine(Color.White.copy(alpha = 0.3f), Offset(cx - barWidth * 0.7f, cy), Offset(cx - barWidth * 0.45f, cy), 1.5.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.3f), Offset(cx + barWidth * 0.45f, cy), Offset(cx + barWidth * 0.7f, cy), 1.5.dp.toPx())

                rotate(degrees = -rollDegrees.coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
                    drawLine(
                        color = levelColor,
                        start = Offset(cx - barWidth * 0.4f, cy),
                        end = Offset(cx + barWidth * 0.4f, cy),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            }

            // 5. Tap-to-Focus Reticle
            if (focusPoint != null) {
                val fx = focusPoint.first * size.width
                val fy = focusPoint.second * size.height
                val boxSize = 58.dp.toPx()
                val reticleColor = if (focusLocked) CineAmber else CineCyan
                drawRoundRect(
                    color = reticleColor,
                    topLeft = Offset(fx - boxSize / 2f, fy - boxSize / 2f),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }

        // 6. Interactive Subject Tracking & Rack-Focus Boxes
        subjects.forEach { subject ->
            val isSelected = subject.id == selectedSubjectId
            val leftPx = (subject.normalizedLeft * widthPx).roundToInt()
            val topPx = (subject.normalizedTop * heightPx).roundToInt()
            val boxW = with(density) { ((subject.normalizedRight - subject.normalizedLeft) * widthPx).coerceAtLeast(48.dp.toPx()).toDp() }
            val boxH = with(density) { ((subject.normalizedBottom - subject.normalizedTop) * heightPx).coerceAtLeast(48.dp.toPx()).toDp() }
            val borderColor = if (isSelected) CineAmber else CineSilver.copy(alpha = 0.65f)

            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx, topPx) }
                    .size(width = boxW, height = boxH)
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSubjectClicked(subject) }
                    .testTag("subject_box_${subject.id}")
            ) {
                Text(
                    text = if (isSelected) "AF • SUBJ ${subject.id}" else "TAP RACK ${subject.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) Color.Black else CineIvory,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(
                            if (isSelected) CineAmber else CineCharcoal.copy(alpha = 0.78f),
                            RoundedCornerShape(bottomEnd = 6.dp, topStart = 6.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun LumaHistogramView(
    bins: FloatArray,
    highlightClippingFraction: Float,
    modifier: Modifier = Modifier
) {
    val isClipping = highlightClippingFraction > 0.04f
    Column(
        modifier = modifier
            .width(126.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CineCharcoal.copy(alpha = 0.78f))
            .border(1.dp, if (isClipping) CineCrimson.copy(alpha = 0.7f) else CineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("HIST", style = MaterialTheme.typography.labelSmall, color = CineSilver)
            AnimatedVisibility(visible = isClipping, enter = fadeIn(), exit = fadeOut()) {
                Text("CLIP", style = MaterialTheme.typography.labelSmall, color = CineCrimson)
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(top = 3.dp)
        ) {
            if (bins.isEmpty()) return@Canvas
            val path = Path()
            path.moveTo(0f, size.height)
            val step = size.width / (bins.size - 1).coerceAtLeast(1)
            bins.forEachIndexed { i, v ->
                val x = i * step
                val y = size.height * (1f - v.coerceIn(0f, 1f))
                path.lineTo(x, y)
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path, color = CineIvory.copy(alpha = 0.35f))
            drawPath(path, color = if (isClipping) CineAmber else CineIvory.copy(alpha = 0.85f), style = Stroke(1.2.dp.toPx()))
        }
    }
}

@Composable
fun AudioVuMeter(
    levelNormalized: Float,
    audioDb: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CineCharcoal.copy(alpha = 0.78f))
            .border(1.dp, CineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("MIC", style = MaterialTheme.typography.labelSmall, color = CineSilver)
        Canvas(
            modifier = Modifier
                .width(64.dp)
                .height(8.dp)
        ) {
            val segments = 12
            val gap = 2.dp.toPx()
            val segW = (size.width - gap * (segments - 1)) / segments
            val activeCount = (levelNormalized * segments).roundToInt().coerceIn(0, segments)
            for (i in 0 until segments) {
                val segColor = when {
                    i >= 10 -> CineCrimson
                    i >= 7 -> CineAmber
                    else -> CineEmerald
                }
                drawRoundRect(
                    color = if (i < activeCount) segColor else Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(i * (segW + gap), 0f),
                    size = Size(segW, size.height),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }
        Text(
            text = "${audioDb.roundToInt()}dB",
            style = MaterialTheme.typography.labelSmall,
            color = if (audioDb > -6f) CineCrimson else CineIvory
        )
    }
}

@Composable
fun ExposureMeterBar(
    evIndex: Int,
    evStep: Float,
    isLocked: Boolean,
    modifier: Modifier = Modifier
) {
    val evValue = evIndex * evStep
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CineCharcoal.copy(alpha = 0.78f))
            .border(1.dp, if (isLocked) CineAmber else CineBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(if (isLocked) "AE-L" else "EV", style = MaterialTheme.typography.labelSmall, color = if (isLocked) CineAmber else CineSilver)
        Text(
            text = if (evValue >= 0f) "+${String.format("%.1f", evValue)}" else String.format("%.1f", evValue),
            style = MaterialTheme.typography.labelMedium,
            color = CineIvory
        )
    }
}
