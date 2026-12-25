package com.lumencamera.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumencamera.app.core.model.PhysicalLensInfo
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle
import kotlin.math.abs

@Composable
fun ZoomSelector(
    lenses: List<PhysicalLensInfo>,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var showRuler by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AnimatedVisibility(visible = showRuler) {
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .border(0.5.dp, LumenColors.Hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    Formatters.formatZoomRatio(currentZoom),
                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                    color = LumenColors.Accent,
                    modifier = Modifier.widthIn(min = 32.dp)
                )
                Slider(
                    value = currentZoom.coerceIn(minZoom, maxZoom),
                    onValueChange = onSelectZoom,
                    valueRange = minZoom..maxZoom.coerceAtLeast(minZoom + 0.1f),
                    colors = SliderDefaults.colors(
                        thumbColor = LumenColors.Accent,
                        activeTrackColor = LumenColors.Accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.50f), CircleShape)
                .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val displayLenses = if (lenses.isNotEmpty()) lenses else listOf(
                PhysicalLensInfo("0", "0", com.lumencamera.app.core.model.CameraLensFacing.BACK, 4f, 24f, 1f, "1×", 1.8f, 0f, false, false, false)
            )
            displayLenses.forEach { lens ->
                val active = abs(currentZoom - lens.relativeZoomRatio) < 0.22f
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable {
                            if (active) showRuler = !showRuler
                            else {
                                onSelectZoom(lens.relativeZoomRatio)
                                showRuler = false
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (active) Formatters.formatZoomRatio(currentZoom) else lens.displayLabel,
                        style = TabularReadoutStyle.copy(fontSize = 11.sp),
                        color = if (active) LumenColors.Accent else LumenColors.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}
