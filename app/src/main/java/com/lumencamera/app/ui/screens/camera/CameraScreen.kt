package com.lumencamera.app.ui.screens.camera

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.HdrOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lumencamera.app.camera.gl.GlCameraPreview
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.FlashModeOption
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.ui.components.CameraTelemetryStrip
import com.lumencamera.app.ui.components.CompositionGridOverlay
import com.lumencamera.app.ui.components.FilterStripPanel
import com.lumencamera.app.ui.components.FocusReticleOverlay
import com.lumencamera.app.ui.components.HorizonLevelOverlay
import com.lumencamera.app.ui.components.LiveHistogramOverlay
import com.lumencamera.app.ui.components.ProControlsBar
import com.lumencamera.app.ui.components.ShutterButton
import com.lumencamera.app.ui.components.ZoomSelector
import com.lumencamera.app.ui.theme.LumenColors
import com.lumencamera.app.ui.theme.TabularReadoutStyle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestMicPermission: () -> Unit
) {
    val ui by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val caps by viewModel.activeCapabilities.collectAsState()
    val telemetry by viewModel.telemetry.collectAsState()
    val histogram by viewModel.histogram.collectAsState()
    val levelState by viewModel.levelState.collectAsState()
    val filters by viewModel.allFilters.collectAsState()
    val cameraError by viewModel.cameraError.collectAsState()
    val streamNotice by viewModel.streamNotice.collectAsState()
    val activeStreamConfig by viewModel.activeStreamConfig.collectAsState()
    val isPreviewShutterCapped by viewModel.isPreviewShutterCapped.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current

    var previewSize by remember { mutableStateOf(IntSize(1080, 1920)) }
    var tapPoint by remember { mutableStateOf<Offset?>(null) }
    var showFocusReticle by remember { mutableStateOf(false) }

    val glPreview = remember(context) { GlCameraPreview(context) }

    // Rebind when user toggles live histogram so ImageAnalysis is only attached when needed
    LaunchedEffect(settings.showHistogram) {
        if (ui.initialized && !ui.isRecording && !ui.isCapturingTimeLapse) {
            viewModel.rebindIfReady()
        }
    }

    // Push real-time shader uniforms directly to GL preview
    LaunchedEffect(
        ui.gradingParams,
        settings.showZebraStripes,
        settings.showFocusPeaking,
        settings.showHighlightClipping,
        settings.showShadowClipping,
        ui.facing,
        ui.aspectRatio
    ) {
        glPreview.gradingParams = ui.gradingParams
        glPreview.showZebra = settings.showZebraStripes
        glPreview.showFocusPeaking = settings.showFocusPeaking
        glPreview.showHighlightClip = settings.showHighlightClipping
        glPreview.showShadowClip = settings.showShadowClipping
        glPreview.mirrorFrontCamera = ui.facing == CameraLensFacing.FRONT
        glPreview.fitCenter = ui.aspectRatio != com.lumencamera.app.core.model.AspectRatioOption.FULL_SENSOR
    }

    // Lifecycle binding for GLSurfaceView + sensor manager
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    glPreview.onResume()
                    viewModel.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glPreview.onPause()
                    viewModel.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.attachCamera(lifecycleOwner, glPreview.surfaceProvider)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Auto-dismiss focus reticle after 3.5s when unlocked
    LaunchedEffect(tapPoint, ui.manualState.aeLocked) {
        if (tapPoint != null && !ui.manualState.aeLocked) {
            showFocusReticle = true
            delay(3500L)
            showFocusReticle = false
        } else if (ui.manualState.aeLocked && tapPoint != null) {
            showFocusReticle = true
        }
    }

    // Auto-dismiss toast banner
    LaunchedEffect(ui.toastMessage) {
        if (ui.toastMessage != null) {
            delay(2800L)
            viewModel.clearToast()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LumenColors.Black)
    ) {
        // FULL-SCREEN GPU CAMERA VIEWFINDER
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { previewSize = it }
                .pointerInput(caps?.minZoomRatio, caps?.maxDigitalZoom) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (zoomChange != 1f) {
                            viewModel.setZoomRatio(ui.zoomRatio * zoomChange)
                        }
                    }
                }
                .pointerInput(previewSize) {
                    detectTapGestures(
                        onTap = { pos ->
                            tapPoint = pos
                            val nx = if (previewSize.width > 0) pos.x / previewSize.width else 0.5f
                            val ny = if (previewSize.height > 0) pos.y / previewSize.height else 0.5f
                            viewModel.tapToFocus(nx, ny, lock = false)
                        },
                        onLongPress = { pos ->
                            tapPoint = pos
                            val nx = if (previewSize.width > 0) pos.x / previewSize.width else 0.5f
                            val ny = if (previewSize.height > 0) pos.y / previewSize.height else 0.5f
                            viewModel.tapToFocus(nx, ny, lock = true)
                        }
                    )
                }
        ) {
            AndroidView(
                factory = { glPreview },
                modifier = Modifier.fillMaxSize()
            )

            // Composition grid
            CompositionGridOverlay(settings.gridType)

            // Horizon level indicator
            if (settings.showLevelIndicator) {
                HorizonLevelOverlay(levelState)
            }

            // Tap-to-focus & EV reticle
            val evRange = caps?.exposureCompRange ?: (-6..6)
            val evSpan = ((evRange.last - evRange.first).coerceAtLeast(1)) / 2f
            val evNorm = (ui.manualState.exposureCompensationIndex / evSpan).coerceIn(-1f, 1f)
            FocusReticleOverlay(
                tapPoint = tapPoint,
                isLocked = ui.manualState.aeLocked,
                evOffsetNorm = evNorm,
                visible = showFocusReticle
            )

            // Shutter flash feedback
            if (ui.shutterFlashPulse) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.72f))
                )
            }
        }

        // TOP MINIMAL BAR
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.42f))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = LumenColors.White,
                    modifier = Modifier
                        .size(24.dp)
                        .clickable(onClick = onOpenSettings)
                )

                // Flash
                Icon(
                    imageVector = when (ui.flashMode) {
                        FlashModeOption.AUTO -> Icons.Outlined.FlashAuto
                        FlashModeOption.ON -> Icons.Outlined.FlashOn
                        FlashModeOption.OFF -> Icons.Outlined.FlashOff
                        FlashModeOption.TORCH -> Icons.Outlined.FlashlightOn
                    },
                    contentDescription = "Flash",
                    tint = if (ui.flashMode == FlashModeOption.OFF) LumenColors.TextSecondary else LumenColors.Accent,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable { viewModel.cycleFlash() }
                )

                // Aspect Ratio or Recording Timer
                if (ui.isRecording) {
                    Row(
                        modifier = Modifier
                            .background(LumenColors.RecordRed, RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
                        Text(
                            text = Formatters.formatDuration(ui.recordingElapsedMs),
                            style = TabularReadoutStyle.copy(fontSize = 11.sp),
                            color = Color.White
                        )
                    }
                } else {
                    Text(
                        text = if (ui.mode.isVideo) "${ui.videoResolution.label} · ${ui.videoFps}"
                        else ui.aspectRatio.label.uppercase(),
                        style = TabularReadoutStyle,
                        color = LumenColors.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                            .clickable {
                                if (!ui.mode.isVideo) viewModel.cycleAspectRatio()
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                // HDR / Burst / Timer quick icons (photo modes)
                if (!ui.mode.isVideo) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.HdrOn,
                            contentDescription = "HDR",
                            tint = when {
                                ui.hdrEnabled -> LumenColors.Accent
                                caps?.supportsHdr == true -> LumenColors.White
                                else -> LumenColors.TextMuted
                            },
                            modifier = Modifier.size(22.dp).clickable { viewModel.toggleHdr() }
                        )
                        Icon(
                            imageVector = Icons.Outlined.BurstMode,
                            contentDescription = "Burst",
                            tint = if (ui.burstMode) LumenColors.Accent else LumenColors.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(20.dp).clickable { viewModel.toggleBurstMode() }
                        )
                        Icon(
                            imageVector = Icons.Outlined.Timer,
                            contentDescription = "Timer",
                            tint = if (ui.timer.seconds > 0) LumenColors.Accent else LumenColors.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(20.dp).clickable { viewModel.cycleTimer() }
                        )
                    }
                } else {
                    Icon(
                        imageVector = if (ui.recordAudio) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                        contentDescription = "Audio",
                        tint = if (ui.recordAudio) LumenColors.White else LumenColors.RecordRed,
                        modifier = Modifier.size(20.dp).clickable {
                            if (!ui.recordAudio) onRequestMicPermission()
                            viewModel.toggleRecordAudio()
                        }
                    )
                }

                // Remaining storage indicator
                Text(
                    text = Formatters.formatStorageBytes(ui.availableStorageBytes),
                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                    color = LumenColors.TextSecondary
                )
            }

            // Secondary telemetry + format row
            if (settings.showCameraInfo) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CameraTelemetryStrip(
                        telemetry = telemetry,
                        extraBadge = when {
                            isPreviewShutterCapped -> "PREV 1/15s"
                            ui.mode == CameraMode.NIGHT -> when {
                                caps?.extensions?.nightSupported == true -> "HW NIGHT"
                                ui.nightStackingEnabled -> "4F STACK"
                                else -> "NIGHT 1F"
                            }
                            ui.mode == CameraMode.PORTRAIT -> if (caps?.extensions?.bokehSupported == true) "HW DEPTH" else "SW BLUR"
                            ui.mode == CameraMode.MACRO -> "MACRO ${Formatters.formatFocusDistance(telemetry.focusDistanceDiopters)}"
                            ui.timer.seconds > 0 -> ui.timer.label
                            activeStreamConfig?.includeImageAnalysis == true -> "HIST ON"
                            else -> settings.photoFormat.label.takeIf { !ui.mode.isVideo && it != "JPEG" }
                        }
                    )
                    caps?.let { activeCaps ->
                        Text(
                            text = activeCaps.hardwareLevel.label,
                            style = TabularReadoutStyle.copy(fontSize = 9.sp),
                            color = LumenColors.TextMuted
                        )
                    }
                }
            }

            // Minimal opt-in 4F STACK toggle pill in Night mode (when HW extension unavailable)
            if (ui.mode == CameraMode.NIGHT && caps?.extensions?.nightSupported != true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MiniPill(
                        label = if (ui.nightStackingEnabled) "4F STACK: ON" else "4F STACK: OFF",
                        active = ui.nightStackingEnabled,
                        onClick = { viewModel.toggleNightStacking() }
                    )
                    Text(
                        text = if (ui.nightStackingEnabled) "Sequential 4-frame capture" else "Single frame capture",
                        style = TabularReadoutStyle.copy(fontSize = 9.sp),
                        color = LumenColors.TextSecondary
                    )
                }
            }

            // Video Resolution / FPS / Stabilization quick bar in Video mode
            if (ui.mode == CameraMode.VIDEO || ui.mode == CameraMode.SLOW_MOTION) {
                val resOptions = caps?.videoResolutions ?: listOf(VideoResolution.HD_720P, VideoResolution.FHD_1080P)
                val fpsOptions = caps?.videoFpsByResolution?.get(ui.videoResolution) ?: listOf(30)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    resOptions.forEach { res ->
                        val active = ui.videoResolution == res
                        MiniPill(
                            label = res.label,
                            active = active,
                            onClick = { viewModel.setVideoResolution(res) }
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    fpsOptions.forEach { fps ->
                        MiniPill(
                            label = "${fps}p",
                            active = ui.videoFps == fps,
                            onClick = { viewModel.setVideoFps(fps) }
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    StabilizationMode.entries.filter { it != StabilizationMode.HYBRID }.forEach { st ->
                        val supported = st == StabilizationMode.OFF ||
                            (st == StabilizationMode.OIS && caps?.supportsOis == true) ||
                            (st == StabilizationMode.EIS && caps?.supportsEis == true)
                        if (supported) {
                            MiniPill(
                                label = "STAB:${st.label}",
                                active = ui.stabilization == st,
                                onClick = { viewModel.setStabilization(st) }
                            )
                        }
                    }
                }
            }
        }

        // OPTIONAL LIVE HISTOGRAM (top-right below top bar)
        if (settings.showHistogram) {
            LiveHistogramOverlay(
                histogram = histogram,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 86.dp, end = 12.dp)
            )
        }

        // ERROR / TOAST / CAPTURE STATUS BANNERS
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnimatedVisibility(visible = cameraError != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = cameraError ?: "",
                    style = TabularReadoutStyle.copy(fontSize = 11.sp),
                    color = Color.White,
                    modifier = Modifier
                        .background(LumenColors.RecordRed.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                        .clickable { viewModel.clearCameraError() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            AnimatedVisibility(visible = streamNotice != null && cameraError == null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = streamNotice ?: "",
                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                    color = LumenColors.Accent,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                        .border(0.5.dp, LumenColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                        .clickable { viewModel.clearStreamNotice() }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            AnimatedVisibility(visible = ui.toastMessage != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = ui.toastMessage ?: "",
                    style = TabularReadoutStyle.copy(fontSize = 10.sp),
                    color = LumenColors.White,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                        .border(0.5.dp, LumenColors.Hairline, RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            if (ui.captureStatus != null) {
                Row(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        color = LumenColors.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(ui.captureStatus ?: "", style = TabularReadoutStyle, color = LumenColors.White)
                }
            }
        }

        // BOTTOM CONTROL CLUSTER
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.62f))
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Mode-specific slim adjustment bar (Portrait Blur, Panorama Guide, Time-Lapse Interval)
            if (ui.mode == CameraMode.PORTRAIT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (caps?.extensions?.bokehSupported == true) "BOKEH" else "BLUR (SW)",
                        style = TabularReadoutStyle.copy(fontSize = 9.sp),
                        color = LumenColors.Accent
                    )
                    Slider(
                        value = ui.portraitBlurIntensity,
                        onValueChange = viewModel::setPortraitBlur,
                        colors = SliderDefaults.colors(
                            thumbColor = LumenColors.Accent,
                            activeTrackColor = LumenColors.Accent,
                            inactiveTrackColor = LumenColors.Hairline
                        ),
                        modifier = Modifier.weight(1f).height(24.dp)
                    )
                    Text(
                        "${(ui.portraitBlurIntensity * 100).roundToInt()}%",
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = LumenColors.White
                    )
                }
            } else if (ui.mode == CameraMode.TIME_LAPSE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("INTERVAL", style = TabularReadoutStyle.copy(fontSize = 9.sp), color = LumenColors.TextSecondary)
                    listOf(0.5f, 1f, 2f, 5f, 10f, 30f).forEach { sec ->
                        MiniPill(
                            label = if (sec < 1f) "0.5s" else "${sec.toInt()}s",
                            active = ui.timeLapseIntervalSec == sec,
                            onClick = { viewModel.setTimeLapseInterval(sec) }
                        )
                    }
                    if (ui.isCapturingTimeLapse) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${ui.timeLapseFrameCount} F",
                            style = TabularReadoutStyle,
                            color = LumenColors.Accent
                        )
                    }
                }
            } else if (ui.mode == CameraMode.PANORAMA && ui.isCapturingPanorama) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "PAN RIGHT · ${ui.panoramaFrameCount} FRAMES · YAW ${levelState.yawDeltaDegrees.roundToInt()}°",
                        style = TabularReadoutStyle.copy(fontSize = 10.sp),
                        color = LumenColors.Accent
                    )
                    MiniPill(
                        label = "CAPTURE NEXT",
                        active = true,
                        onClick = { viewModel.captureNextPanoramaSlice() }
                    )
                }
            }

            // Expandable Pro Controls panel
            AnimatedVisibility(visible = ui.showProControls) {
                ProControlsBar(
                    capabilities = caps,
                    iso = ui.manualState.manualIso,
                    shutterNs = ui.manualState.manualExposureTimeNs,
                    evIndex = ui.manualState.exposureCompensationIndex,
                    focusMode = ui.manualState.focusMode,
                    manualFocusDiopters = ui.manualFocusSliderValue,
                    wbPreset = ui.manualState.whiteBalancePreset,
                    customKelvin = ui.manualState.customKelvin,
                    aeAfLocked = ui.manualState.aeLocked,
                    onIsoChange = viewModel::setManualIso,
                    onShutterChange = viewModel::setManualShutter,
                    onEvChange = viewModel::setEvIndex,
                    onFocusModeChange = viewModel::setFocusMode,
                    onManualFocusChange = viewModel::setManualFocusDiopters,
                    onWbPresetChange = viewModel::setWbPreset,
                    onCustomKelvinChange = viewModel::setCustomKelvin,
                    onToggleLock = viewModel::toggleAeAfLock,
                    onResetAll = viewModel::resetManualControls
                )
            }

            // Expandable Real-Time Filter Panel
            AnimatedVisibility(visible = ui.showFilterPanel) {
                FilterStripPanel(
                    presets = filters,
                    selectedPresetId = ui.selectedFilterId,
                    grading = ui.gradingParams,
                    onSelectPreset = viewModel::selectFilterPreset,
                    onUpdateGrading = viewModel::updateGradingParams,
                    onReset = viewModel::resetGrading,
                    onSaveCustomPreset = viewModel::saveCustomFilterPreset
                )
            }

            Spacer(Modifier.height(6.dp))

            // Zoom / physical lens selector
            ZoomSelector(
                lenses = caps?.physicalLenses.orEmpty(),
                currentZoom = ui.zoomRatio,
                minZoom = caps?.minZoomRatio ?: 1.0f,
                maxZoom = caps?.maxDigitalZoom ?: 8.0f,
                onSelectZoom = viewModel::setZoomRatio
            )

            Spacer(Modifier.height(8.dp))

            // Photography & Videography Mode Selector Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraMode.entries.forEach { m ->
                    val active = ui.mode == m
                    Text(
                        text = m.shortLabel,
                        style = TabularReadoutStyle.copy(fontSize = 11.sp),
                        color = when {
                            active -> LumenColors.Accent
                            m == CameraMode.SLOW_MOTION && caps?.supportsSlowMotion == false -> LumenColors.TextMuted
                            else -> LumenColors.White.copy(alpha = 0.72f)
                        },
                        modifier = Modifier
                            .clickable { viewModel.selectMode(m) }
                            .padding(vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // PRIMARY BOTTOM ACTION ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Recent Gallery Thumbnail
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(LumenColors.Charcoal)
                        .border(0.8.dp, LumenColors.Hairline, RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenGallery),
                    contentAlignment = Alignment.Center
                ) {
                    val uri = ui.latestMedia?.uriString
                    if (uri != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(Uri.parse(uri))
                                .crossfade(true)
                                .build(),
                            contentDescription = "Gallery",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = "Gallery",
                            tint = LumenColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Pro controls toggle (or Pause button during video recording)
                if (ui.isRecording) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(0.8.dp, LumenColors.Hairline, CircleShape)
                            .clickable { viewModel.togglePauseVideo() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (ui.isRecordingPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = "Pause/Resume",
                            tint = LumenColors.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Pro Controls",
                        tint = if (ui.showProControls) LumenColors.Accent else LumenColors.White,
                        modifier = Modifier
                            .size(26.dp)
                            .clickable { viewModel.toggleProControls() }
                    )
                }

                // LARGE SHUTTER / RECORD BUTTON
                ShutterButton(
                    isVideoMode = ui.mode.isVideo,
                    isRecording = ui.isRecording || ui.isCapturingTimeLapse || ui.isCapturingPanorama,
                    isBusy = ui.isCapturing,
                    countdownSeconds = ui.countdownSeconds,
                    onClick = { viewModel.onShutterPressed() }
                )

                // Real-Time Filters toggle
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = "Filters",
                    tint = if (ui.showFilterPanel || !ui.gradingParams.isIdentity) LumenColors.Accent else LumenColors.White,
                    modifier = Modifier
                        .size(24.dp)
                        .clickable { viewModel.toggleFilterPanel() }
                )

                // Front / Rear Camera Switch
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(LumenColors.Charcoal.copy(alpha = 0.7f))
                        .border(0.6.dp, LumenColors.Hairline, CircleShape)
                        .clickable { viewModel.switchCamera() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Cameraswitch,
                        contentDescription = "Switch Camera",
                        tint = LumenColors.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(if (active) LumenColors.Accent else Color.Black.copy(alpha = 0.55f))
            .border(0.5.dp, if (active) LumenColors.Accent else LumenColors.Hairline, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = TabularReadoutStyle.copy(fontSize = 9.sp),
            color = if (active) LumenColors.Black else LumenColors.White
        )
    }
}
