package com.lumencamera.app.ui.components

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.lumencamera.app.core.model.ColorGradingParams
import com.lumencamera.app.core.model.FilterPreset
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle
import kotlin.math.roundToInt

@Composable
fun FilterStripPanel(
    presets: List<FilterPreset>,
    selectedPresetId: String,
    grading: ColorGradingParams,
    onSelectPreset: (FilterPreset) -> Unit,
    onUpdateGrading: (ColorGradingParams) -> Unit,
    onReset: () -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showFineTune by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.80f))
            .border(0.5.dp, LumenColors.Hairline)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Preset pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { preset ->
                val active = preset.id == selectedPresetId
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (active) LumenColors.Accent else LumenColors.CharcoalElevated)
                        .border(0.5.dp, if (active) LumenColors.Accent else LumenColors.Hairline, RoundedCornerShape(4.dp))
                        .clickable { onSelectPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = preset.name.uppercase(),
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = if (active) LumenColors.Black else LumenColors.White
                    )
                }
            }
        }

        // Master intensity + action icons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("MIX", style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextSecondary)
            Slider(
                value = grading.intensity,
                onValueChange = { onUpdateGrading(grading.copy(intensity = it)) },
                colors = SliderDefaults.colors(
                    thumbColor = LumenColors.Accent,
                    activeTrackColor = LumenColors.Accent,
                    inactiveTrackColor = LumenColors.Hairline
                ),
                modifier = Modifier.weight(1f).height(24.dp)
            )
            Text(
                "${(grading.intensity * 100).roundToInt()}%",
                style = TabularReadoutStyle.copy(fontSize = 10.sp),
                color = LumenColors.White,
                modifier = Modifier.width(34.dp)
            )
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = "Adjust",
                tint = if (showFineTune) LumenColors.Accent else LumenColors.TextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable { showFineTune = !showFineTune }
            )
            Icon(
                imageVector = Icons.Outlined.BookmarkAdd,
                contentDescription = "Save Preset",
                tint = LumenColors.TextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable {
                        presetName = ""
                        showSaveDialog = true
                    }
            )
            Icon(
                imageVector = Icons.Outlined.RestartAlt,
                contentDescription = "Reset Grading",
                tint = LumenColors.TextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onReset)
            )
        }

        if (showFineTune) {
            ColorGradingSliders(
                grading = grading,
                onChange = onUpdateGrading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .padding(horizontal = 12.dp)
            )
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = LumenColors.Charcoal,
            title = { Text("Save Filter Preset", color = LumenColors.White) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCustomPreset(presetName.ifBlank { "Custom Look" })
                        showSaveDialog = false
                    }
                ) { Text("SAVE", color = LumenColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("CANCEL", color = LumenColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
fun ColorGradingSliders(
    grading: ColorGradingParams,
    onChange: (ColorGradingParams) -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.foundation.lazy.LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item { GradeSlider("Brightness", grading.brightness, -1f..1f) { onChange(grading.copy(brightness = it)) } }
        item { GradeSlider("Contrast", grading.contrast, -1f..1f) { onChange(grading.copy(contrast = it)) } }
        item { GradeSlider("Saturation", grading.saturation, -1f..1f) { onChange(grading.copy(saturation = it)) } }
        item { GradeSlider("Highlights", grading.highlights, -1f..1f) { onChange(grading.copy(highlights = it)) } }
        item { GradeSlider("Shadows", grading.shadows, -1f..1f) { onChange(grading.copy(shadows = it)) } }
        item { GradeSlider("Temperature", grading.temperature, -1f..1f) { onChange(grading.copy(temperature = it)) } }
        item { GradeSlider("Tint", grading.tint, -1f..1f) { onChange(grading.copy(tint = it)) } }
        item { GradeSlider("Sharpness", grading.sharpness, 0f..1f) { onChange(grading.copy(sharpness = it)) } }
        item { GradeSlider("Fade", grading.fade, 0f..1f) { onChange(grading.copy(fade = it)) } }
        item { GradeSlider("Vignette", grading.vignette, 0f..1f) { onChange(grading.copy(vignette = it)) } }
        item { GradeSlider("Grain", grading.grain, 0f..1f) { onChange(grading.copy(grain = it)) } }
    }
}

@Composable
private fun GradeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label.uppercase(),
            style = TabularReadoutStyle.copy(fontSize = 9.sp),
            color = LumenColors.TextSecondary,
            modifier = Modifier.width(86.dp)
        )
        Slider(
            value = value.coerceIn(range),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = LumenColors.White,
                activeTrackColor = LumenColors.Accent,
                inactiveTrackColor = LumenColors.Hairline
            ),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Spacer(Modifier.width(6.dp))
        val disp = if (range.start < 0f) {
            val pct = (value * 100).roundToInt()
            if (pct > 0) "+$pct" else "$pct"
        } else {
            "${(value * 100).roundToInt()}"
        }
        Text(
            disp,
            style = TabularReadoutStyle.copy(fontSize = 9.sp),
            color = LumenColors.White,
            modifier = Modifier.width(28.dp)
        )
    }
}
