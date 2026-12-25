package com.lumencamera.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

@Composable
fun ShutterButton(
    isVideoMode: Boolean,
    isRecording: Boolean,
    isBusy: Boolean,
    countdownSeconds: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.90f else 1f, tween(90), label = "shutterScale")

    val innerColor by animateColorAsState(
        targetValue = when {
            isVideoMode -> LumenColors.RecordRed
            isBusy -> LumenColors.Accent
            else -> LumenColors.White
        },
        animationSpec = tween(160),
        label = "shutterColor"
    )
    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 26.dp else 56.dp,
        animationSpec = tween(160),
        label = "shutterSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 6.dp else 28.dp,
        animationSpec = tween(160),
        label = "shutterCorner"
    )

    Box(
        modifier = modifier
            .size(74.dp)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(72.dp)) {
            drawCircle(
                color = if (isRecording) LumenColors.RecordRed.copy(alpha = 0.85f) else Color.White,
                style = Stroke(width = 2.6.dp.toPx())
            )
        }
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor),
            contentAlignment = Alignment.Center
        ) {
            if (countdownSeconds > 0) {
                Text(
                    text = "$countdownSeconds",
                    color = LumenColors.Black,
                    style = TabularReadoutStyle.copy(fontSize = 22.sp)
                )
            }
        }
    }
}
