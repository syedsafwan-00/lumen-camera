package com.lumencamera.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumencamera.app.core.model.GridType
import com.lumencamera.app.core.model.LiveTelemetry
import com.lumencamera.app.core.sensors.LevelState
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.core.util.HistogramData
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle
import kotlin.math.roundToInt

@Composable
fun CompositionGridOverlay(gridType: GridType, modifier: Modifier = Modifier) {
    if (gridType == GridType.NONE) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineColor = Color.White.copy(alpha = 0.28f)
        val stroke = 1.dp.toPx()

        when (gridType) {
            GridType.RULE_OF_THIRDS -> {
                for (i in 1..2) {
                    val x = w * i / 3f
                    val y = h * i / 3f
                    drawLine(lineColor, Offset(x, 0f), Offset(x, h), stroke)
                    drawLine(lineColor, Offset(0f, y), Offset(w, y), stroke)
                }
            }
            GridType.GOLDEN_RATIO -> {
                val phi = 0.381966f
                val x1 = w * phi
                val x2 = w * (1f - phi)
                val y1 = h * phi
                val y2 = h * (1f - phi)
                drawLine(lineColor, Offset(x1, 0f), Offset(x1, h), stroke)
                drawLine(lineColor, Offset(x2, 0f), Offset(x2, h), stroke)
                drawLine(lineColor, Offset(0f, y1), Offset(w, y1), stroke)
                drawLine(lineColor, Offset(0f, y2), Offset(w, y2), stroke)
            }
            GridType.CROSSHAIR -> {
                val cx = w / 2f
                val cy = h / 2f
                val arm = 22.dp.toPx()
                drawLine(lineColor, Offset(cx - arm, cy), Offset(cx + arm, cy), stroke * 1.2f)
                drawLine(lineColor, Offset(cx, cy - arm), Offset(cx, cy + arm), stroke * 1.2f)
                drawCircle(lineColor.copy(alpha = 0.35f), radius = 3.dp.toPx(), center = Offset(cx, cy))
            }
            GridType.NONE -> Unit
        }
    }
}

@Composable
fun HorizonLevelOverlay(levelState: LevelState, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val color = if (levelState.isLevel) LumenColors.LevelGreen.copy(alpha = 0.9f)
        else Color.White.copy(alpha = 0.55f)
        val stroke = if (levelState.isLevel) 2.dp.toPx() else 1.2.dp.toPx()

        // Fixed reference side ticks
        val innerGap = 32.dp.toPx()
        val outerLen = 58.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.45f), Offset(cx - outerLen, cy), Offset(cx - innerGap, cy), 1.2.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.45f), Offset(cx + innerGap, cy), Offset(cx + outerLen, cy), 1.2.dp.toPx(), StrokeCap.Round)

        // Rotating horizon bar
        rotate(degrees = -levelState.rollDegrees, pivot = Offset(cx, cy)) {
            drawLine(color, Offset(cx - 26.dp.toPx(), cy), Offset(cx + 26.dp.toPx(), cy), stroke, StrokeCap.Round)
        }
        if (levelState.isLevel) {
            drawCircle(color, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

@Composable
fun FocusReticleOverlay(
    tapPoint: Offset?,
    isLocked: Boolean,
    evOffsetNorm: Float, // -1f..1f visual EV slider alongside focus box
    visible: Boolean
) {
    AnimatedVisibility(
        visible = visible && tapPoint != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        val pt = tapPoint ?: return@AnimatedVisibility
        val color = if (isLocked) LumenColors.Accent else Color.White.copy(alpha = 0.92f)
        Box(
            modifier = Modifier.offset {
                IntOffset((pt.x - 42.dp.toPx()).roundToInt(), (pt.y - 42.dp.toPx()).roundToInt())
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(modifier = Modifier.size(64.dp)) {
                    val s = size.width
                    val seg = 14.dp.toPx()
                    val stroke = 1.4.dp.toPx()
                    // Hairline corner brackets
                    drawLine(color, Offset(0f, 0f), Offset(seg, 0f), stroke)
                    drawLine(color, Offset(0f, 0f), Offset(0f, seg), stroke)
                    drawLine(color, Offset(s, 0f), Offset(s - seg, 0f), stroke)
                    drawLine(color, Offset(s, 0f), Offset(s, seg), stroke)
                    drawLine(color, Offset(0f, s), Offset(seg, s), stroke)
                    drawLine(color, Offset(0f, s), Offset(0f, s - seg), stroke)
                    drawLine(color, Offset(s, s), Offset(s - seg, s), stroke)
                    drawLine(color, Offset(s, s), Offset(s, s - seg), stroke)
                    // Center dot
                    drawCircle(color, 2.dp.toPx(), Offset(s / 2f, s / 2f))
                }
                Spacer(Modifier.width(8.dp))
                // Vertical EV indicator bar
                Canvas(modifier = Modifier.width(10.dp).height(58.dp)) {
                    val mx = size.width / 2f
                    drawLine(color.copy(alpha = 0.35f), Offset(mx, 0f), Offset(mx, size.height), 1.dp.toPx())
                    val knobY = ((1f - (evOffsetNorm.coerceIn(-1f, 1f) * 0.5f + 0.5f)) * size.height)
                    drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(mx, knobY))
                }
            }
            if (isLocked) {
                Text(
                    text = "AE/AF LOCK",
                    color = LumenColors.Accent,
                    style = TabularReadoutStyle.copy(fontSize = 8.sp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(x = (-8).dp, y = (-16).dp)
                        .background(LumenColors.Scrim, RoundedCornerShape(2.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
fun LiveHistogramOverlay(
    histogram: HistogramData,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(136.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp)
    ) {
        Canvas(modifier = Modifier.width(124.dp).height(44.dp)) {
            val w = size.width
            val h = size.height

            fun drawChannel(data: FloatArray, strokeColor: Color, fillAlpha: Float = 0f) {
                if (data.isEmpty()) return
                val step = w / (data.size - 1).coerceAtLeast(1)
                val linePath = Path()
                val fillPath = Path()
                fillPath.moveTo(0f, h)
                data.forEachIndexed { idx, v ->
                    val x = idx * step
                    val y = h - (v.coerceIn(0f, 1f) * h)
                    if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                fillPath.lineTo(w, h)
                fillPath.close()
                if (fillAlpha > 0f) {
                    drawPath(fillPath, strokeColor.copy(alpha = fillAlpha))
                }
                drawPath(linePath, strokeColor, style = Stroke(width = 1.dp.toPx()))
            }

            // Subtle quarter reference grid
            for (q in 1..3) {
                val x = w * q / 4f
                drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, h), 0.5.dp.toPx())
            }

            drawChannel(histogram.red, Color(0xFFEF4444).copy(alpha = 0.65f))
            drawChannel(histogram.green, Color(0xFF4ADE80).copy(alpha = 0.65f))
            drawChannel(histogram.blue, Color(0xFF60A5FA).copy(alpha = 0.65f))
            drawChannel(histogram.luma, Color.White.copy(alpha = 0.85f), fillAlpha = 0.14f)
        }
        Spacer(Modifier.height(3.dp))
        Row(
            modifier = Modifier.width(124.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "S ${histogram.shadowClipPct.roundToInt()}%",
                style = TabularReadoutStyle.copy(fontSize = 8.sp),
                color = if (histogram.shadowClipPct > 5f) Color(0xFF60A5FA) else LumenColors.TextSecondary
            )
            Text(
                text = "L ${(histogram.meanLuma * 100).roundToInt()}",
                style = TabularReadoutStyle.copy(fontSize = 8.sp),
                color = LumenColors.TextSecondary
            )
            Text(
                text = "H ${histogram.highlightClipPct.roundToInt()}%",
                style = TabularReadoutStyle.copy(fontSize = 8.sp),
                color = if (histogram.highlightClipPct > 3f) LumenColors.RecordRed else LumenColors.TextSecondary
            )
        }
    }
}

@Composable
fun CameraTelemetryStrip(
    telemetry: LiveTelemetry,
    extraBadge: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(3.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        telemetry.aperture?.let {
            Text(Formatters.formatAperture(it), style = TabularReadoutStyle, color = LumenColors.White.copy(alpha = 0.9f))
        }
        Text(
            Formatters.formatShutterSpeed(telemetry.exposureTimeNs),
            style = TabularReadoutStyle,
            color = LumenColors.White.copy(alpha = 0.9f)
        )
        Text(
            Formatters.formatIso(telemetry.iso),
            style = TabularReadoutStyle,
            color = LumenColors.White.copy(alpha = 0.9f)
        )
        Text(
            text = "${telemetry.afState} · ${telemetry.aeState}",
            style = TabularReadoutStyle.copy(fontSize = 9.sp),
            color = if (telemetry.aeState == "AE-L" || telemetry.afState == "AF-L") LumenColors.Accent
            else LumenColors.TextSecondary
        )
        extraBadge?.let {
            Text(
                text = it,
                style = TabularReadoutStyle.copy(fontSize = 9.sp),
                color = LumenColors.Accent
            )
        }
    }
}
