package com.lumencamera.app.ui.screens.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumencamera.app.core.model.BuiltInFilters
import com.lumencamera.app.editor.CropAspect
import com.lumencamera.app.ui.components.ColorGradingSliders
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle

private enum class EditorTab(val label: String) {
    FILTERS("Filters"),
    ADJUST("Adjust"),
    CROP("Crop & Rotate")
}

@Composable
fun EditorScreen(
    uriString: String,
    viewModel: EditorViewModel,
    onBack: () -> Unit
) {
    val ui by viewModel.uiState.collectAsState()
    val customFilters by viewModel.customFilters.collectAsState(initial = emptyList())
    val allPresets = BuiltInFilters.ALL + customFilters

    var tab by remember { mutableStateOf(EditorTab.ADJUST) }
    var showSaveDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uriString) { viewModel.loadImage(uriString) }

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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = LumenColors.White,
                modifier = Modifier.size(22.dp).clickable(onClick = onBack)
            )
            Text("EDITOR", style = TabularReadoutStyle.copy(fontSize = 13.sp, letterSpacing = 1.2.sp), color = LumenColors.White)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = "Reset",
                    tint = LumenColors.TextSecondary,
                    modifier = Modifier.size(20.dp).clickable { viewModel.resetAll() }
                )
                Text(
                    text = "SAVE",
                    style = TabularReadoutStyle.copy(fontSize = 11.sp),
                    color = LumenColors.Black,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(LumenColors.Accent)
                        .clickable(enabled = !ui.saving) { showSaveDialog = true }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Canvas Preview with Hold-to-Compare Original
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(LumenColors.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            viewModel.setComparingOriginal(true)
                            tryAwaitRelease()
                            viewModel.setComparingOriginal(false)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val bmp = if (ui.comparingOriginal) ui.originalBitmap else ui.previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Editor Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp)
                )
            } else {
                CircularProgressIndicator(color = LumenColors.Accent, strokeWidth = 2.dp)
            }

            if (ui.comparingOriginal) {
                Text(
                    text = "ORIGINAL",
                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                    color = LumenColors.Black,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .background(LumenColors.Accent, RoundedCornerShape(3.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Outlined.Compare, contentDescription = null, tint = LumenColors.TextSecondary, modifier = Modifier.size(14.dp))
                    Text("HOLD TO COMPARE", style = TabularReadoutStyle.copy(fontSize = 8.sp), color = LumenColors.TextSecondary)
                }
            }

            if (ui.saving) {
                CircularProgressIndicator(color = LumenColors.Accent, strokeWidth = 2.dp)
            }
        }

        ui.message?.let { msg ->
            Text(
                text = msg,
                style = TabularReadoutStyle.copy(fontSize = 10.sp),
                color = LumenColors.Accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LumenColors.Charcoal)
                    .clickable { viewModel.clearMessage() }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        // Control Drawer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LumenColors.SurfaceDark)
                .border(0.5.dp, LumenColors.Hairline)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (tab) {
                EditorTab.FILTERS -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allPresets.forEach { preset ->
                            val active = preset.id == ui.selectedFilterId
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (active) LumenColors.Accent else LumenColors.CharcoalElevated)
                                    .clickable { viewModel.selectFilter(preset) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    preset.name.uppercase(),
                                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                                    color = if (active) LumenColors.Black else LumenColors.White
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                EditorTab.ADJUST -> {
                    ColorGradingSliders(
                        grading = ui.grading,
                        onChange = viewModel::updateGrading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                            .padding(horizontal = 14.dp)
                    )
                }
                EditorTab.CROP -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CropAspect.entries.forEach { asp ->
                            val active = ui.cropAspect == asp
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (active) LumenColors.Accent else LumenColors.CharcoalElevated)
                                    .clickable { viewModel.setCropAspect(asp) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    asp.label.uppercase(),
                                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                                    color = if (active) LumenColors.Black else LumenColors.White
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(LumenColors.CharcoalElevated)
                                .clickable { viewModel.rotate90() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = null, tint = LumenColors.White, modifier = Modifier.size(16.dp))
                            Text("ROTATE 90°", style = TabularReadoutStyle.copy(fontSize = 10.sp), color = LumenColors.White)
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (ui.flipHorizontal) LumenColors.Accent else LumenColors.CharcoalElevated)
                                .clickable { viewModel.flipHorizontal() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Flip,
                                contentDescription = null,
                                tint = if (ui.flipHorizontal) LumenColors.Black else LumenColors.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "FLIP",
                                style = TabularReadoutStyle.copy(fontSize = 10.sp),
                                color = if (ui.flipHorizontal) LumenColors.Black else LumenColors.White
                            )
                        }
                    }
                }
            }

            // Tab selector
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                EditorTab.entries.forEach { t ->
                    Text(
                        text = t.label.uppercase(),
                        style = TabularReadoutStyle.copy(fontSize = 11.sp),
                        color = if (tab == t) LumenColors.Accent else LumenColors.TextSecondary,
                        modifier = Modifier
                            .clickable { tab = t }
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = LumenColors.Charcoal,
            title = { Text("Save Edited Photo", color = LumenColors.White) },
            text = {
                Text(
                    "Save as a new copy to keep your original untouched, or explicitly replace the original file.",
                    color = LumenColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSaveDialog = false
                    viewModel.saveCopy(onSaved = onBack)
                }) { Text("SAVE COPY", color = LumenColors.Accent) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        showSaveDialog = false
                        viewModel.replaceOriginal(onSaved = onBack)
                    }) { Text("REPLACE", color = LumenColors.RecordRed) }
                    TextButton(onClick = { showSaveDialog = false }) {
                        Text("CANCEL", color = LumenColors.TextSecondary)
                    }
                }
            }
        )
    }
}
