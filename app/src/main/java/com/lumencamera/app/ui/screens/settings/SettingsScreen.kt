package com.lumencamera.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.CameraPresetConfig
import com.lumencamera.app.core.model.FlashModeOption
import com.lumencamera.app.core.model.FocusModeOption
import com.lumencamera.app.core.model.GridType
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.PhotoQuality
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoBitratePreset
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onApplyPreset: (CameraPresetConfig) -> Unit,
    onSaveCurrentPreset: (String) -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val s by viewModel.settings.collectAsState()
    val capsList by viewModel.allCapabilities.collectAsState()
    val cameraPresets by viewModel.cameraPresets.collectAsState()
    val customFilters by viewModel.customFilters.collectAsState()
    val backCaps = capsList.firstOrNull { it.facing == CameraLensFacing.BACK } ?: capsList.firstOrNull()

    var showSavePresetDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var presetInput by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LumenColors.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = LumenColors.White,
                modifier = Modifier.size(22.dp).clickable(onClick = onBack)
            )
            Text(
                text = "SETTINGS",
                style = TabularReadoutStyle.copy(fontSize = 14.sp, letterSpacing = 1.4.sp),
                color = LumenColors.White
            )
        }

        HorizontalDivider(color = LumenColors.HairlineSubtle, thickness = 0.6.dp)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 1. CAMERA DEFAULTS
            item { SectionHeader("CAMERA DEFAULTS") }
            item {
                CycleRow("Default Mode", s.defaultMode.label) {
                    val list = CameraMode.entries
                    val next = list[(list.indexOf(s.defaultMode) + 1) % list.size]
                    viewModel.update { it.copy(defaultMode = next) }
                }
            }
            item {
                CycleRow("Default Lens", s.defaultLensFacing.name) {
                    val next = if (s.defaultLensFacing == CameraLensFacing.BACK) CameraLensFacing.FRONT else CameraLensFacing.BACK
                    viewModel.update { it.copy(defaultLensFacing = next) }
                }
            }
            item {
                CycleRow("Default Aspect Ratio", s.defaultAspectRatio.label) {
                    val list = AspectRatioOption.entries
                    viewModel.update { it.copy(defaultAspectRatio = list[(list.indexOf(s.defaultAspectRatio) + 1) % list.size]) }
                }
            }
            item {
                CycleRow("Default Flash", s.defaultFlashMode.label) {
                    val list = listOf(FlashModeOption.AUTO, FlashModeOption.OFF, FlashModeOption.ON)
                    viewModel.update { it.copy(defaultFlashMode = list[(list.indexOf(s.defaultFlashMode) + 1) % list.size]) }
                }
            }
            item {
                CycleRow("Default Focus Mode", s.defaultFocusMode.label) {
                    val list = FocusModeOption.entries
                    viewModel.update { it.copy(defaultFocusMode = list[(list.indexOf(s.defaultFocusMode) + 1) % list.size]) }
                }
            }

            // 2. INTERFACE & PROFESSIONAL VISUAL TOOLS
            item { SectionHeader("VISUAL TOOLS & INTERFACE") }
            item {
                CycleRow("Composition Grid", s.gridType.label) {
                    val list = GridType.entries
                    viewModel.update { it.copy(gridType = list[(list.indexOf(s.gridType) + 1) % list.size]) }
                }
            }
            item { ToggleRow("Live Histogram (RGB + Luma)", s.showHistogram) { v -> viewModel.update { it.copy(showHistogram = v) } } }
            item { ToggleRow("Horizon Level Indicator", s.showLevelIndicator) { v -> viewModel.update { it.copy(showLevelIndicator = v) } } }
            item { ToggleRow("Exposure & Focus Telemetry", s.showCameraInfo) { v -> viewModel.update { it.copy(showCameraInfo = v) } } }
            item { ToggleRow("Focus Peaking (GPU Sobel)", s.showFocusPeaking) { v -> viewModel.update { it.copy(showFocusPeaking = v) } } }
            item { ToggleRow("Zebra Overexposure Warnings", s.showZebraStripes) { v -> viewModel.update { it.copy(showZebraStripes = v) } } }
            item { ToggleRow("Highlight Clipping Indicator", s.showHighlightClipping) { v -> viewModel.update { it.copy(showHighlightClipping = v) } } }
            item { ToggleRow("Shadow Clipping Indicator", s.showShadowClipping) { v -> viewModel.update { it.copy(showShadowClipping = v) } } }
            item { ToggleRow("Haptic Feedback", s.hapticFeedback) { v -> viewModel.update { it.copy(hapticFeedback = v) } } }
            item { ToggleRow("Shutter Sound", s.shutterSound) { v -> viewModel.update { it.copy(shutterSound = v) } } }
            item { ToggleRow("Volume Buttons as Shutter", s.volumeButtonShutter) { v -> viewModel.update { it.copy(volumeButtonShutter = v) } } }

            // 3. CAPTURE & FORMATS
            item { SectionHeader("CAPTURE & FORMATS") }
            item {
                val allowedFormats = PhotoFormat.entries.filter { fmt ->
                    when (fmt) {
                        PhotoFormat.JPEG -> true
                        PhotoFormat.HEIF -> backCaps?.supportsHeif == true
                        PhotoFormat.JPEG_ULTRA_HDR -> backCaps?.supportsUltraHdr == true
                        PhotoFormat.RAW_DNG, PhotoFormat.RAW_PLUS_JPEG -> backCaps?.supportsRaw == true
                    }
                }
                CycleRow("Photo Format", s.photoFormat.label) {
                    val idx = allowedFormats.indexOf(s.photoFormat).coerceAtLeast(0)
                    val next = allowedFormats[(idx + 1) % allowedFormats.size]
                    viewModel.update { it.copy(photoFormat = next) }
                }
            }
            item {
                CycleRow("Photo Quality", "${s.photoQuality.label} (${s.photoQuality.jpegQuality}%)") {
                    val list = PhotoQuality.entries
                    viewModel.update { it.copy(photoQuality = list[(list.indexOf(s.photoQuality) + 1) % list.size]) }
                }
            }
            item {
                ToggleRow("Keep Original With Filter", s.keepOriginalWithFilter) { v ->
                    viewModel.update { it.copy(keepOriginalWithFilter = v) }
                }
            }
            item {
                ToggleRow("Save Location Metadata (EXIF GPS)", s.saveLocationMetadata) { v ->
                    if (v) onRequestLocationPermission()
                    viewModel.update { it.copy(saveLocationMetadata = v) }
                }
            }
            item {
                CycleRow("Storage Folder", s.saveSubfolder) {
                    val folders = listOf("DCIM/LumenCamera", "DCIM/Camera", "Pictures/Lumen")
                    val idx = folders.indexOf(s.saveSubfolder).coerceAtLeast(0)
                    viewModel.update { it.copy(saveSubfolder = folders[(idx + 1) % folders.size]) }
                }
            }

            // 4. VIDEO CONFIGURATION
            item { SectionHeader("VIDEO") }
            item {
                val resOpts = backCaps?.videoResolutions ?: listOf(VideoResolution.HD_720P, VideoResolution.FHD_1080P)
                CycleRow("Default Video Resolution", s.videoResolution.label) {
                    val idx = resOpts.indexOf(s.videoResolution).coerceAtLeast(0)
                    viewModel.update { it.copy(videoResolution = resOpts[(idx + 1) % resOpts.size]) }
                }
            }
            item {
                val fpsOpts = backCaps?.videoFpsByResolution?.get(s.videoResolution) ?: listOf(30)
                CycleRow("Default Frame Rate", "${s.videoFps} FPS") {
                    val idx = fpsOpts.indexOf(s.videoFps).coerceAtLeast(0)
                    viewModel.update { it.copy(videoFps = fpsOpts[(idx + 1) % fpsOpts.size]) }
                }
            }
            item {
                CycleRow("Video Bitrate Preset", s.videoBitratePreset.label) {
                    val list = VideoBitratePreset.entries
                    viewModel.update { it.copy(videoBitratePreset = list[(list.indexOf(s.videoBitratePreset) + 1) % list.size]) }
                }
            }
            item {
                CycleRow("Video Stabilization", s.videoStabilization.label) {
                    val list = StabilizationMode.entries
                    viewModel.update { it.copy(videoStabilization = list[(list.indexOf(s.videoStabilization) + 1) % list.size]) }
                }
            }
            item { ToggleRow("Record Audio", s.recordAudio) { v -> viewModel.update { it.copy(recordAudio = v) } } }
            item {
                val mics = viewModel.audioInputs
                val activeMic = mics.firstOrNull { it.id == s.selectedAudioDeviceId } ?: mics.first()
                CycleRow("Audio Input", "${activeMic.name} (${activeMic.typeLabel})") {
                    val idx = mics.indexOfFirst { it.id == activeMic.id }.coerceAtLeast(0)
                    viewModel.update { it.copy(selectedAudioDeviceId = mics[(idx + 1) % mics.size].id) }
                }
            }

            // 5. PRESETS
            item { SectionHeader("SAVED PRESETS") }
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(LumenColors.Charcoal)
                        .border(0.5.dp, LumenColors.Hairline, RoundedCornerShape(4.dp))
                        .clickable {
                            presetInput = ""
                            showSavePresetDialog = true
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text("+ SAVE CURRENT CAMERA CONFIG AS PRESET", style = TabularReadoutStyle.copy(fontSize = 10.sp), color = LumenColors.Accent)
                }
            }
            cameraPresets.forEach { preset ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LumenColors.SurfaceDark, RoundedCornerShape(4.dp))
                            .border(0.5.dp, LumenColors.HairlineSubtle, RoundedCornerShape(4.dp))
                            .clickable {
                                onApplyPreset(preset)
                                onBack()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(preset.name, style = TabularReadoutStyle.copy(fontSize = 12.sp), color = LumenColors.White)
                            Text(
                                "${preset.mode.label} · ${preset.aspectRatio.label} · ${Formatters.formatIso(preset.iso)} · ${Formatters.formatShutterSpeed(preset.exposureTimeNs)}",
                                style = TabularReadoutStyle.copy(fontSize = 9.sp),
                                color = LumenColors.TextSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Rename",
                                tint = LumenColors.TextSecondary,
                                modifier = Modifier.size(18.dp).clickable {
                                    presetInput = preset.name
                                    renameTarget = "cam" to preset.id
                                }
                            )
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = "Delete",
                                tint = LumenColors.RecordRed,
                                modifier = Modifier.size(18.dp).clickable { viewModel.deleteCameraPreset(preset.id) }
                            )
                        }
                    }
                }
            }
            customFilters.forEach { filter ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LumenColors.SurfaceDark, RoundedCornerShape(4.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Filter: ${filter.name}", style = TabularReadoutStyle.copy(fontSize = 11.sp), color = LumenColors.White)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Rename",
                                tint = LumenColors.TextSecondary,
                                modifier = Modifier.size(18.dp).clickable {
                                    presetInput = filter.name
                                    renameTarget = "filter" to filter.id
                                }
                            )
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = "Delete",
                                tint = LumenColors.RecordRed,
                                modifier = Modifier.size(18.dp).clickable { viewModel.deleteCustomFilter(filter.id) }
                            )
                        }
                    }
                }
            }

            // 6. HARDWARE COMPATIBILITY REPORT
            item { SectionHeader("HARDWARE COMPATIBILITY REPORT") }
            capsList.forEach { cap ->
                item { HardwareReportCard(cap) }
            }

            // 7. PRIVACY & RESET
            item { SectionHeader("PRIVACY & RESET") }
            item {
                Text(
                    text = "Lumen Camera requests NO internet permission. All photos, videos, settings, and presets stay strictly on-device with zero ads, zero telemetry, and zero automatic cloud uploads.",
                    style = TabularReadoutStyle.copy(fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 0.2.sp),
                    color = LumenColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 28.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .border(0.6.dp, LumenColors.RecordRed.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                        .clickable { showResetConfirm = true }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("RESTORE DEFAULT SETTINGS", style = TabularReadoutStyle.copy(fontSize = 10.sp), color = LumenColors.RecordRed)
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = LumenColors.Charcoal,
            title = { Text("Save Camera Preset", color = LumenColors.White) },
            text = {
                OutlinedTextField(
                    value = presetInput,
                    onValueChange = { presetInput = it },
                    label = { Text("Preset name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveCurrentPreset(presetInput.ifBlank { "Custom Config" })
                    showSavePresetDialog = false
                }) { Text("SAVE", color = LumenColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("CANCEL", color = LumenColors.TextSecondary) }
            }
        )
    }

    renameTarget?.let { (kind, id) ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = LumenColors.Charcoal,
            title = { Text("Rename Preset", color = LumenColors.White) },
            text = {
                OutlinedTextField(
                    value = presetInput,
                    onValueChange = { presetInput = it },
                    label = { Text("New name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (kind == "cam") viewModel.renameCameraPreset(id, presetInput)
                    else viewModel.renameCustomFilter(id, presetInput)
                    renameTarget = null
                }) { Text("RENAME", color = LumenColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("CANCEL", color = LumenColors.TextSecondary) }
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = LumenColors.Charcoal,
            title = { Text("Restore defaults?", color = LumenColors.White) },
            text = { Text("Resets all camera and interface preferences to factory defaults.", color = LumenColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    viewModel.restoreDefaults()
                }) { Text("RESTORE", color = LumenColors.RecordRed) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("CANCEL", color = LumenColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp)) {
        Text(
            text = title,
            style = TabularReadoutStyle.copy(fontSize = 10.sp, letterSpacing = 1.2.sp),
            color = LumenColors.Accent
        )
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = LumenColors.HairlineSubtle, thickness = 0.6.dp)
    }
}

@Composable
private fun CycleRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = TabularReadoutStyle.copy(fontSize = 12.sp, letterSpacing = 0.2.sp), color = LumenColors.White)
        Text(
            value,
            style = TabularReadoutStyle.copy(fontSize = 11.sp),
            color = LumenColors.Accent,
            modifier = Modifier
                .background(LumenColors.Charcoal, RoundedCornerShape(3.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = TabularReadoutStyle.copy(fontSize = 12.sp, letterSpacing = 0.2.sp), color = LumenColors.White)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = LumenColors.Black,
                checkedTrackColor = LumenColors.Accent,
                uncheckedThumbColor = LumenColors.TextSecondary,
                uncheckedTrackColor = LumenColors.CharcoalElevated
            )
        )
    }
}

@Composable
private fun HardwareReportCard(cap: CameraCapabilities) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LumenColors.SurfaceDark, RoundedCornerShape(4.dp))
            .border(0.5.dp, LumenColors.HairlineSubtle, RoundedCornerShape(4.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Camera ${cap.cameraId} · ${cap.facing.name} · ${cap.hardwareLevel.label}",
            style = TabularReadoutStyle.copy(fontSize = 11.sp),
            color = LumenColors.White
        )
        ReportLine("Lenses", cap.physicalLenses.joinToString(", ") { "${it.displayLabel} (${it.equivalent35mm.toInt()}mm)" }.ifEmpty { "Single lens" })
        ReportLine("Max Photo", cap.maxPhotoSize?.let { "${it.width}×${it.height} (%.1f MP)".format(it.megapixels) } ?: "Unknown")
        ReportLine("Manual Sensor / ISO", if (cap.supportsFullPro) "Yes (${cap.isoRange?.first}–${cap.isoRange?.last})" else "Unsupported (${cap.hardwareLevel.label})")
        ReportLine("Shutter Range", cap.exposureTimeRangeNs?.let { "${Formatters.formatShutterSpeed(it.first)} – ${Formatters.formatShutterSpeed(it.last)}" } ?: "Auto only")
        ReportLine("Manual Focus", if (cap.supportsManualFocus) "Yes (${cap.minFocusDistanceDiopters}D, ${cap.focusDistanceCalibration})" else "Fixed focus")
        ReportLine("RAW (DNG)", if (cap.supportsRaw) "Supported (${cap.rawSizes.firstOrNull()})" else "Unsupported")
        ReportLine("HEIF / Ultra HDR", "HEIF: ${yn(cap.supportsHeif)} · Ultra HDR: ${yn(cap.supportsUltraHdr)}")
        ReportLine("Stabilization", "OIS: ${yn(cap.supportsOis)} · EIS: ${yn(cap.supportsEis)}")
        ReportLine("Extensions", "Bokeh: ${yn(cap.extensions.bokehSupported)} · Night: ${yn(cap.extensions.nightSupported)} · HDR: ${yn(cap.extensions.hdrSupported)}")
        ReportLine("Video Profiles", cap.videoResolutions.joinToString(", ") { r -> "${r.label}@${cap.videoFpsByResolution[r]?.maxOrNull() ?: 30}" })
        ReportLine("Slow Motion 120+", if (cap.supportsSlowMotion) "Supported" else "Not reported by HAL")
    }
}

@Composable
private fun ReportLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextMuted)
        Text(v, style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextSecondary)
    }
}

private fun yn(flag: Boolean): String = if (flag) "Yes" else "No"
