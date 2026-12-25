package com.lumencamera.app.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Icon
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
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.FocusModeOption
import com.lumencamera.app.core.model.WhiteBalancePreset
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

private enum class ProTab(val label: String) {
    ISO("ISO"),
    SHUTTER("S"),
    EV("EV"),
    FOCUS("MF"),
    WB("WB")
}

@Composable
fun ProControlsBar(
    capabilities: CameraCapabilities?,
    iso: Int?,
    shutterNs: Long?,
    evIndex: Int,
    focusMode: FocusModeOption,
    manualFocusDiopters: Float,
    wbPreset: WhiteBalancePreset,
    customKelvin: Int,
    aeAfLocked: Boolean,
    onIsoChange: (Int?) -> Unit,
    onShutterChange: (Long?) -> Unit,
    onEvChange: (Int) -> Unit,
    onFocusModeChange: (FocusModeOption) -> Unit,
    onManualFocusChange: (Float) -> Unit,
    onWbPresetChange: (WhiteBalancePreset) -> Unit,
    onCustomKelvinChange: (Int) -> Unit,
    onToggleLock: () -> Unit,
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf<ProTab?>(ProTab.ISO) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.78f))
            .border(0.5.dp, LumenColors.Hairline)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Active control slider panel
        AnimatedVisibility(visible = selectedTab != null) {
            when (selectedTab) {
                ProTab.ISO -> {
                    val range = capabilities?.isoRange
                    if (capabilities?.supportsManualSensor == true && range != null) {
                        val sliderVal = iso?.let { Formatters.isoToSlider(it, range) } ?: 0.25f
                        ProSliderRow(
                            title = "ISO",
                            readout = Formatters.formatIso(iso),
                            isAuto = iso == null,
                            onAutoClick = { onIsoChange(null) },
                            value = sliderVal,
                            onValueChange = { onIsoChange(Formatters.sliderToIso(it, range)) },
                            minLabel = "${range.first}",
                            maxLabel = "${range.last}"
                        )
                    } else {
                        UnsupportedNote(
                            capabilities?.supportedReasonFor("MANUAL_ISO")
                                ?: "Manual ISO unavailable on this sensor."
                        )
                    }
                }
                ProTab.SHUTTER -> {
                    val range = capabilities?.exposureTimeRangeNs
                    if (capabilities?.supportsManualSensor == true && range != null) {
                        val sliderVal = shutterNs?.let { Formatters.exposureTimeNsToSlider(it, range) } ?: 0.4f
                        ProSliderRow(
                            title = "SHUTTER",
                            readout = Formatters.formatShutterSpeed(shutterNs),
                            isAuto = shutterNs == null,
                            onAutoClick = { onShutterChange(null) },
                            value = sliderVal,
                            onValueChange = { onShutterChange(Formatters.sliderToExposureTimeNs(it, range)) },
                            minLabel = Formatters.formatShutterSpeed(range.first),
                            maxLabel = Formatters.formatShutterSpeed(range.last)
                        )
                    } else {
                        UnsupportedNote(
                            capabilities?.supportedReasonFor("MANUAL_SHUTTER")
                                ?: "Manual shutter speed unavailable on this sensor."
                        )
                    }
                }
                ProTab.EV -> {
                    val range = capabilities?.exposureCompRange ?: (-6..6)
                    val step = capabilities?.exposureCompStep ?: 0.33f
                    val minF = range.first.toFloat()
                    val maxF = range.last.toFloat().coerceAtLeast(minF + 1f)
                    ProSliderRow(
                        title = "EXPOSURE COMP",
                        readout = Formatters.formatEv(evIndex, step),
                        isAuto = evIndex == 0,
                        autoLabel = "0.0",
                        onAutoClick = { onEvChange(0) },
                        value = ((evIndex - minF) / (maxF - minF)).coerceIn(0f, 1f),
                        onValueChange = { f -> onEvChange((minF + f * (maxF - minF)).toInt().coerceIn(range)) },
                        minLabel = Formatters.formatEv(range.first, step),
                        maxLabel = Formatters.formatEv(range.last, step)
                    )
                }
                ProTab.FOCUS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FocusModeOption.entries.forEach { fm ->
                                val enabled = fm != FocusModeOption.MANUAL || capabilities?.supportsManualFocus == true
                                PillChip(
                                    label = fm.label,
                                    selected = focusMode == fm,
                                    enabled = enabled,
                                    onClick = { if (enabled) onFocusModeChange(fm) }
                                )
                            }
                        }
                        if (focusMode == FocusModeOption.MANUAL && capabilities?.supportsManualFocus == true) {
                            val maxD = capabilities.minFocusDistanceDiopters.coerceAtLeast(1f)
                            ProSliderRow(
                                title = "FOCUS DISTANCE",
                                readout = Formatters.formatFocusDistance(manualFocusDiopters),
                                isAuto = false,
                                autoLabel = "∞",
                                onAutoClick = { onManualFocusChange(0f) },
                                value = (manualFocusDiopters / maxD).coerceIn(0f, 1f),
                                onValueChange = { f -> onManualFocusChange(f * maxD) },
                                minLabel = "∞",
                                maxLabel = "Macro"
                            )
                        } else if (capabilities?.supportsManualFocus == false) {
                            UnsupportedNote(capabilities.supportedReasonFor("MANUAL_FOCUS") ?: "Fixed-focus lens.")
                        }
                    }
                }
                ProTab.WB -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val available = capabilities?.supportedAwbModes?.ifEmpty { listOf(WhiteBalancePreset.AUTO) }
                                ?: WhiteBalancePreset.entries
                            available.forEach { p ->
                                PillChip(
                                    label = if (p == WhiteBalancePreset.CUSTOM) "${customKelvin}K" else p.label,
                                    selected = wbPreset == p,
                                    enabled = true,
                                    onClick = { onWbPresetChange(p) }
                                )
                            }
                        }
                        if (wbPreset == WhiteBalancePreset.CUSTOM) {
                            if (capabilities?.supportsCustomKelvin == true) {
                                ProSliderRow(
                                    title = "COLOR TEMP",
                                    readout = Formatters.formatKelvin(customKelvin),
                                    isAuto = false,
                                    autoLabel = "5500K",
                                    onAutoClick = { onCustomKelvinChange(5500) },
                                    value = ((customKelvin - 2300f) / (9500f - 2300f)).coerceIn(0f, 1f),
                                    onValueChange = { f ->
                                        val k = ((2300f + f * (9500f - 2300f)) / 100f).toInt() * 100
                                        onCustomKelvinChange(k.coerceIn(2300, 9500))
                                    },
                                    minLabel = "2300K",
                                    maxLabel = "9500K"
                                )
                            } else {
                                UnsupportedNote(capabilities?.supportedReasonFor("CUSTOM_KELVIN") ?: "Custom Kelvin unavailable.")
                            }
                        }
                    }
                }
                null -> Unit
            }
        }

        // Pro control tabs strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProTab.entries.forEach { tab ->
                val valueText = when (tab) {
                    ProTab.ISO -> if (iso == null) "AUTO" else "$iso"
                    ProTab.SHUTTER -> Formatters.formatShutterSpeed(shutterNs)
                    ProTab.EV -> Formatters.formatEv(evIndex, capabilities?.exposureCompStep ?: 0.33f).replace(" EV", "")
                    ProTab.FOCUS -> if (focusMode == FocusModeOption.MANUAL) Formatters.formatFocusDistance(manualFocusDiopters) else focusMode.label
                    ProTab.WB -> if (wbPreset == WhiteBalancePreset.CUSTOM) "${customKelvin}K" else wbPreset.label.take(4).uppercase()
                }
                val isSelected = selectedTab == tab
                val isModified = when (tab) {
                    ProTab.ISO -> iso != null
                    ProTab.SHUTTER -> shutterNs != null
                    ProTab.EV -> evIndex != 0
                    ProTab.FOCUS -> focusMode == FocusModeOption.MANUAL
                    ProTab.WB -> wbPreset != WhiteBalancePreset.AUTO
                }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isSelected) Color.White.copy(alpha = 0.1f) else Color.Transparent)
                        .clickable { selectedTab = if (selectedTab == tab) null else tab }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = tab.label,
                        style = TabularReadoutStyle.copy(fontSize = 9.sp),
                        color = if (isSelected || isModified) LumenColors.Accent else LumenColors.TextSecondary
                    )
                    Text(
                        text = valueText,
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = if (isModified) LumenColors.White else LumenColors.TextSecondary
                    )
                }
            }

            // AE/AF Lock toggle
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (aeAfLocked) LumenColors.AccentDim else Color.Transparent)
                    .clickable(onClick = onToggleLock)
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (aeAfLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    contentDescription = "AE/AF Lock",
                    tint = if (aeAfLocked) LumenColors.Accent else LumenColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = "RST",
                style = TabularReadoutStyle.copy(fontSize = 9.sp),
                color = LumenColors.TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onResetAll)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun ProSliderRow(
    title: String,
    readout: String,
    isAuto: Boolean,
    autoLabel: String = "AUTO",
    onAutoClick: () -> Unit,
    value: Float,
    onValueChange: (Float) -> Unit,
    minLabel: String,
    maxLabel: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(readout, style = TabularReadoutStyle.copy(fontSize = 11.sp), color = LumenColors.Accent)
                Text(
                    text = autoLabel,
                    style = TabularReadoutStyle.copy(fontSize = 9.sp),
                    color = if (isAuto) LumenColors.Black else LumenColors.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (isAuto) LumenColors.Accent else LumenColors.CharcoalElevated)
                        .clickable(onClick = onAutoClick)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(minLabel, style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextMuted)
            Spacer(Modifier.width(6.dp))
            Slider(
                value = value,
                onValueChange = onValueChange,
                colors = SliderDefaults.colors(
                    thumbColor = LumenColors.Accent,
                    activeTrackColor = LumenColors.Accent,
                    inactiveTrackColor = LumenColors.Hairline
                ),
                modifier = Modifier.weight(1f).height(28.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(maxLabel, style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextMuted)
        }
    }
}

@Composable
private fun PillChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(
                when {
                    selected -> LumenColors.Accent
                    enabled -> LumenColors.CharcoalElevated
                    else -> Color.Transparent
                }
            )
            .border(0.5.dp, if (enabled) LumenColors.Hairline else LumenColors.HairlineSubtle, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = TabularReadoutStyle.copy(fontSize = 10.sp),
            color = when {
                selected -> LumenColors.Black
                enabled -> LumenColors.White
                else -> LumenColors.TextMuted
            }
        )
    }
}

@Composable
private fun UnsupportedNote(message: String) {
    Text(
        text = message,
        style = TabularReadoutStyle.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
        color = LumenColors.TextSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .background(LumenColors.Charcoal, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}
