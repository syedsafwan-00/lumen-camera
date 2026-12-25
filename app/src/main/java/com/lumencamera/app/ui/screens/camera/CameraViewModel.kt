package com.lumencamera.app.ui.screens.camera

import android.app.Application
import android.graphics.Bitmap
import android.location.Location
import android.media.MediaActionSound
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.camera.core.Preview
import androidx.camera.video.VideoRecordEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.lumencamera.app.LumenCameraApp
import com.lumencamera.app.camera.engine.CaptureProcessor
import com.lumencamera.app.camera.engine.LumenCameraEngine
import com.lumencamera.app.camera.engine.ManualControlState
import com.lumencamera.app.camera.engine.TimeLapseEncoder
import com.lumencamera.app.camera.gl.GlPhotoRenderer
import com.lumencamera.app.core.model.AppSettings
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.model.BuiltInFilters
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.CameraPresetConfig
import com.lumencamera.app.core.model.CaptureTimer
import com.lumencamera.app.core.model.ColorGradingParams
import com.lumencamera.app.core.model.FilterPreset
import com.lumencamera.app.core.model.FlashModeOption
import com.lumencamera.app.core.model.FocusModeOption
import com.lumencamera.app.core.model.LiveTelemetry
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.model.WhiteBalancePreset
import com.lumencamera.app.core.sensors.LevelState
import com.lumencamera.app.core.sensors.OrientationSensorManager
import com.lumencamera.app.core.storage.ExifHelper
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.core.util.HistogramData
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class CameraUiState(
    val initialized: Boolean = false,
    val facing: CameraLensFacing = CameraLensFacing.BACK,
    val mode: CameraMode = CameraMode.AUTO,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val flashMode: FlashModeOption = FlashModeOption.AUTO,
    val zoomRatio: Float = 1.0f,
    val hdrEnabled: Boolean = false,
    val timer: CaptureTimer = CaptureTimer.OFF,
    val burstMode: Boolean = false,
    val portraitBlurIntensity: Float = 0.55f,
    val nightStackingEnabled: Boolean = false,
    val timeLapseIntervalSec: Float = 1.0f,
    val timeLapseOutputFps: Int = 30,

    // Video active state
    val videoResolution: VideoResolution = VideoResolution.FHD_1080P,
    val videoFps: Int = 30,
    val stabilization: StabilizationMode = StabilizationMode.EIS,
    val recordAudio: Boolean = true,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingElapsedMs: Long = 0L,

    // Manual / Pro state
    val showProControls: Boolean = false,
    val showFilterPanel: Boolean = false,
    val manualState: ManualControlState = ManualControlState(),
    val manualFocusSliderValue: Float = 0f,

    // Filter state
    val selectedFilterId: String = BuiltInFilters.NATURAL.id,
    val gradingParams: ColorGradingParams = ColorGradingParams(),

    // Capture progress
    val isCapturing: Boolean = false,
    val captureStatus: String? = null,
    val countdownSeconds: Int = 0,
    val shutterFlashPulse: Boolean = false,

    // Panorama state
    val isCapturingPanorama: Boolean = false,
    val panoramaFrameCount: Int = 0,

    // Time-lapse active state
    val isCapturingTimeLapse: Boolean = false,
    val timeLapseFrameCount: Int = 0,

    // Environment & feedback
    val availableStorageBytes: Long = -1L,
    val latestMedia: MediaItem? = null,
    val toastMessage: String? = null
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LumenCameraApp
    val engine: LumenCameraEngine = app.cameraEngine
    private val settingsRepo = app.settingsRepository
    private val mediaRepo = app.mediaRepository
    private val mediaStore = app.mediaStoreRepository
    val orientationManager = OrientationSensorManager(application)

    private val shutterSound = runCatching { MediaActionSound() }.getOrNull()?.apply {
        runCatching { load(MediaActionSound.SHUTTER_CLICK) }
        runCatching { load(MediaActionSound.START_VIDEO_RECORDING) }
        runCatching { load(MediaActionSound.STOP_VIDEO_RECORDING) }
    }

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val customFilters: StateFlow<List<FilterPreset>> = settingsRepo.customFilterPresetsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allFilters: StateFlow<List<FilterPreset>> = customFilters
        .combine(_dummyFlow()) { custom, _ -> BuiltInFilters.ALL + custom }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BuiltInFilters.ALL)

    val activeCapabilities: StateFlow<CameraCapabilities?> = engine.activeCapabilities
    val allCapabilities: StateFlow<List<CameraCapabilities>> = engine.allCapabilities
    val activeStreamConfig = engine.activeStreamConfig
    val isPreviewShutterCapped = engine.isPreviewShutterCapped
    val streamNotice = engine.streamNotice
    val telemetry: StateFlow<LiveTelemetry> = engine.telemetry
    val histogram: StateFlow<HistogramData> = engine.histogram
    val levelState: StateFlow<LevelState> = orientationManager.levelState
    val cameraError: StateFlow<String?> = engine.cameraError

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastSurfaceProvider: Preview.SurfaceProvider? = null
    private var timerJob: Job? = null
    private var recordTimerJob: Job? = null
    private var timeLapseJob: Job? = null
    private val panoramaFrames = mutableListOf<Bitmap>()

    init {
        viewModelScope.launch {
            val saved = settingsRepo.getSettings()
            _uiState.update {
                it.copy(
                    facing = saved.defaultLensFacing,
                    mode = saved.defaultMode,
                    aspectRatio = saved.defaultAspectRatio,
                    zoomRatio = saved.defaultZoomRatio,
                    flashMode = saved.defaultFlashMode,
                    videoResolution = saved.videoResolution,
                    videoFps = saved.videoFps,
                    stabilization = saved.videoStabilization,
                    recordAudio = saved.recordAudio,
                    showProControls = saved.defaultMode == CameraMode.PRO,
                    manualState = it.manualState.copy(focusMode = saved.defaultFocusMode),
                    availableStorageBytes = mediaStore.getAvailableStorageBytes()
                )
            }
            engine.initialize()
            _uiState.update { it.copy(initialized = true) }
            rebindIfReady()
            refreshLatestMedia()
        }
    }

    fun attachCamera(lifecycleOwner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider) {
        lastLifecycleOwner = lifecycleOwner
        lastSurfaceProvider = surfaceProvider
        orientationManager.start()
        rebindIfReady()
    }

    fun onPause() {
        orientationManager.stop()
        if (_uiState.value.isRecording) {
            stopVideoRecording()
        }
        if (_uiState.value.isCapturingTimeLapse) {
            stopTimeLapse()
        }
    }

    fun onResume() {
        orientationManager.start()
        refreshStorage()
        refreshLatestMedia()
    }

    fun refreshStorage() {
        _uiState.update { it.copy(availableStorageBytes = mediaStore.getAvailableStorageBytes()) }
    }

    fun refreshLatestMedia() {
        viewModelScope.launch {
            val latest = mediaRepo.getLatestMediaItem()
            _uiState.update { it.copy(latestMedia = latest) }
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun clearCameraError() {
        engine.clearError()
        engine.clearStreamNotice()
    }

    fun clearStreamNotice() {
        engine.clearStreamNotice()
    }

    fun toggleNightStacking() {
        val caps = activeCapabilities.value
        if (caps != null && !caps.supportsSequentialNightStacking) {
            _uiState.update { it.copy(toastMessage = "4F Stack unavailable on this hardware.") }
            return
        }
        val next = !_uiState.value.nightStackingEnabled
        _uiState.update {
            it.copy(
                nightStackingEnabled = next,
                toastMessage = if (next) "4F Stack ON (sequential capture)" else "4F Stack OFF (single frame)"
            )
        }
    }

    fun rebindIfReady() {
        val owner = lastLifecycleOwner ?: return
        val provider = lastSurfaceProvider ?: return
        if (!_uiState.value.initialized) return

        val s = _uiState.value
        val curSettings = settings.value
        val caps = engine.getCapabilitiesForFacing(s.facing)
        val (validFps, note) = if (caps != null && s.mode.isVideo) {
            engine.capabilityEngine.validateVideoCombo(caps, s.videoResolution, s.videoFps, s.stabilization)
        } else {
            s.videoFps to null
        }
        if (validFps != s.videoFps) {
            _uiState.update { it.copy(videoFps = validFps, toastMessage = note) }
        }

        val bindResult = engine.bindCamera(
            lifecycleOwner = owner,
            surfaceProvider = provider,
            facing = s.facing,
            mode = s.mode,
            aspectRatio = s.aspectRatio,
            flashMode = s.flashMode,
            photoQuality = curSettings.photoQuality,
            photoFormat = curSettings.photoFormat,
            videoResolution = s.videoResolution,
            videoFps = validFps,
            videoBitratePreset = curSettings.videoBitratePreset,
            stabilization = s.stabilization,
            hdrEnabled = s.hdrEnabled,
            wantHistogramAnalysis = curSettings.showHistogram,
            manualState = s.manualState
        )
        bindResult.onSuccess { resolved ->
            if (resolved.isVideoSession && (resolved.videoResolution != s.videoResolution || resolved.videoFps != validFps)) {
                _uiState.update {
                    it.copy(videoResolution = resolved.videoResolution, videoFps = resolved.videoFps)
                }
            }
            engine.setZoomRatio(s.zoomRatio)
        }
    }

    fun switchCamera() {
        if (_uiState.value.isRecording || _uiState.value.isCapturingTimeLapse) return
        hapticTick()
        val next = if (_uiState.value.facing == CameraLensFacing.BACK) CameraLensFacing.FRONT else CameraLensFacing.BACK
        _uiState.update { it.copy(facing = next, zoomRatio = 1.0f, manualState = ManualControlState()) }
        rebindIfReady()
    }

    fun selectMode(mode: CameraMode) {
        if (_uiState.value.mode == mode) return
        if (_uiState.value.isRecording || _uiState.value.isCapturingTimeLapse) return
        hapticTick()

        val caps = activeCapabilities.value
        var targetZoom = _uiState.value.zoomRatio
        var note: String? = null

        if (mode == CameraMode.SLOW_MOTION && caps?.supportsSlowMotion == false) {
            note = caps.supportedReasonFor("SLOW_MOTION")
        } else if (mode == CameraMode.PORTRAIT && caps?.extensions?.bokehSupported == false) {
            note = "No hardware depth extension; using software portrait blur."
        } else if (mode == CameraMode.NIGHT) {
            note = if (caps?.extensions?.nightSupported == true) {
                "Hardware Night extension active."
            } else {
                "Night ready. Tap 4F STACK to enable optional multi-frame stacking."
            }
        } else if (mode == CameraMode.MACRO) {
            val macroLens = caps?.physicalLenses?.firstOrNull { it.isMacroCapable }
            if (macroLens != null) {
                targetZoom = macroLens.relativeZoomRatio
                note = "Switched to macro-capable lens (${macroLens.displayLabel})."
            } else {
                note = "Hold 10–15 cm from subject. Use MF for closest focus."
            }
        }

        _uiState.update {
            it.copy(
                mode = mode,
                zoomRatio = targetZoom,
                showProControls = mode == CameraMode.PRO,
                showFilterPanel = if (mode == CameraMode.PANORAMA) false else it.showFilterPanel,
                nightStackingEnabled = if (mode != CameraMode.NIGHT) false else it.nightStackingEnabled,
                toastMessage = note
            )
        }
        rebindIfReady()
    }

    fun cycleFlash() {
        val caps = activeCapabilities.value
        if (caps?.hasFlash == false) {
            _uiState.update { it.copy(toastMessage = caps.supportedReasonFor("FLASH")) }
            return
        }
        val order = if (_uiState.value.mode.isVideo) {
            listOf(FlashModeOption.OFF, FlashModeOption.TORCH)
        } else {
            listOf(FlashModeOption.AUTO, FlashModeOption.ON, FlashModeOption.OFF, FlashModeOption.TORCH)
        }
        val next = order[(order.indexOf(_uiState.value.flashMode) + 1) % order.size]
        _uiState.update { it.copy(flashMode = next) }
        engine.setFlashMode(next)
    }

    fun cycleAspectRatio() {
        val order = AspectRatioOption.entries
        val next = order[(order.indexOf(_uiState.value.aspectRatio) + 1) % order.size]
        _uiState.update { it.copy(aspectRatio = next) }
        rebindIfReady()
    }

    fun cycleTimer() {
        val order = CaptureTimer.entries
        val next = order[(order.indexOf(_uiState.value.timer) + 1) % order.size]
        _uiState.update { it.copy(timer = next, toastMessage = "Timer: ${next.label}") }
    }

    fun toggleBurstMode() {
        val next = !_uiState.value.burstMode
        _uiState.update { it.copy(burstMode = next, toastMessage = if (next) "Burst capture ON (5 frames)" else "Burst capture OFF") }
    }

    fun toggleHdr() {
        val caps = activeCapabilities.value
        if (caps?.supportsHdr == false) {
            _uiState.update { it.copy(toastMessage = "Vendor HDR extension not supported on this device.") }
            return
        }
        _uiState.update { it.copy(hdrEnabled = !it.hdrEnabled) }
        rebindIfReady()
    }

    fun setZoomRatio(ratio: Float) {
        val caps = activeCapabilities.value
        val minZ = caps?.minZoomRatio ?: 1f
        val maxZ = caps?.maxDigitalZoom ?: 8f
        val clamped = ratio.coerceIn(minZ, maxZ)
        _uiState.update { it.copy(zoomRatio = clamped) }
        engine.setZoomRatio(clamped)
    }

    fun toggleProControls() {
        _uiState.update { it.copy(showProControls = !it.showProControls, showFilterPanel = false) }
    }

    fun toggleFilterPanel() {
        _uiState.update { it.copy(showFilterPanel = !it.showFilterPanel, showProControls = false) }
    }

    fun tapToFocus(nx: Float, ny: Float, lock: Boolean = false) {
        hapticTick()
        engine.tapToFocus(nx, ny, lock)
        if (lock) {
            _uiState.update {
                it.copy(manualState = it.manualState.copy(aeLocked = true, afLocked = true))
            }
        }
    }

    fun setManualIso(iso: Int?) = updateManual { copy(manualIso = iso) }
    fun setManualShutter(ns: Long?) = updateManual { copy(manualExposureTimeNs = ns) }
    fun setEvIndex(idx: Int) = updateManual { copy(exposureCompensationIndex = idx) }
    fun setFocusMode(fm: FocusModeOption) = updateManual {
        copy(focusMode = fm, manualFocusDiopters = if (fm == FocusModeOption.MANUAL) manualFocusDiopters ?: 0f else null)
    }
    fun setManualFocusDiopters(diopters: Float) {
        _uiState.update { it.copy(manualFocusSliderValue = diopters) }
        updateManual { copy(focusMode = FocusModeOption.MANUAL, manualFocusDiopters = diopters) }
    }
    fun setWbPreset(preset: WhiteBalancePreset) = updateManual { copy(whiteBalancePreset = preset) }
    fun setCustomKelvin(kelvin: Int) = updateManual { copy(whiteBalancePreset = WhiteBalancePreset.CUSTOM, customKelvin = kelvin) }
    fun toggleAeAfLock() = updateManual {
        val next = !aeLocked
        copy(aeLocked = next, afLocked = next)
    }
    fun resetManualControls() {
        _uiState.update { it.copy(manualState = ManualControlState(), manualFocusSliderValue = 0f) }
        val cfg = engine.activeStreamConfig.value
        engine.applyManualControls(
            ManualControlState(),
            stabilization = cfg?.stabilization ?: _uiState.value.stabilization,
            videoFpsRange = cfg?.targetFpsRange,
            isVideo = cfg?.isVideoSession ?: _uiState.value.mode.isVideo
        )
    }

    private fun updateManual(transform: ManualControlState.() -> ManualControlState) {
        val next = _uiState.value.manualState.transform()
        _uiState.update { it.copy(manualState = next) }
        val cfg = engine.activeStreamConfig.value
        engine.applyManualControls(
            next,
            stabilization = cfg?.stabilization ?: _uiState.value.stabilization,
            videoFpsRange = cfg?.targetFpsRange,
            isVideo = cfg?.isVideoSession ?: _uiState.value.mode.isVideo
        )
    }

    fun selectFilterPreset(preset: FilterPreset) {
        _uiState.update {
            it.copy(
                selectedFilterId = preset.id,
                gradingParams = preset.params.copy(intensity = it.gradingParams.intensity.coerceAtLeast(0.1f))
            )
        }
    }

    fun updateGradingParams(params: ColorGradingParams) {
        _uiState.update { it.copy(gradingParams = params) }
    }

    fun resetGrading() {
        _uiState.update { it.copy(selectedFilterId = BuiltInFilters.NATURAL.id, gradingParams = ColorGradingParams()) }
    }

    fun saveCustomFilterPreset(name: String) {
        viewModelScope.launch {
            val saved = settingsRepo.saveCustomFilterPreset(name, _uiState.value.gradingParams)
            _uiState.update { it.copy(selectedFilterId = saved.id, toastMessage = "Saved filter \"${saved.name}\"") }
        }
    }

    fun setPortraitBlur(intensity: Float) {
        _uiState.update { it.copy(portraitBlurIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun setTimeLapseInterval(seconds: Float) {
        _uiState.update { it.copy(timeLapseIntervalSec = seconds) }
    }

    fun setVideoResolution(res: VideoResolution) {
        val caps = activeCapabilities.value
        val (validFps, note) = if (caps != null) {
            engine.capabilityEngine.validateVideoCombo(caps, res, _uiState.value.videoFps, _uiState.value.stabilization)
        } else _uiState.value.videoFps to null
        _uiState.update { it.copy(videoResolution = res, videoFps = validFps, toastMessage = note) }
        rebindIfReady()
    }

    fun setVideoFps(fps: Int) {
        val caps = activeCapabilities.value
        val (validFps, note) = if (caps != null) {
            engine.capabilityEngine.validateVideoCombo(caps, _uiState.value.videoResolution, fps, _uiState.value.stabilization)
        } else fps to null
        _uiState.update { it.copy(videoFps = validFps, toastMessage = note) }
        rebindIfReady()
    }

    fun setStabilization(mode: StabilizationMode) {
        val caps = activeCapabilities.value
        if (mode == StabilizationMode.OIS && caps?.supportsOis == false) {
            _uiState.update { it.copy(toastMessage = caps.supportedReasonFor("OIS")) }
            return
        }
        if (mode == StabilizationMode.EIS && caps?.supportsEis == false) {
            _uiState.update { it.copy(toastMessage = caps.supportedReasonFor("EIS")) }
            return
        }
        _uiState.update { it.copy(stabilization = mode) }
        rebindIfReady()
    }

    fun toggleRecordAudio() {
        _uiState.update { it.copy(recordAudio = !it.recordAudio) }
    }

    fun applyCameraPreset(preset: CameraPresetConfig) {
        _uiState.update {
            it.copy(
                mode = preset.mode,
                aspectRatio = preset.aspectRatio,
                flashMode = preset.flashMode,
                selectedFilterId = preset.filterPresetId,
                gradingParams = preset.gradingParams,
                manualState = ManualControlState(
                    focusMode = preset.focusMode,
                    manualIso = preset.iso,
                    manualExposureTimeNs = preset.exposureTimeNs,
                    exposureCompensationIndex = preset.exposureCompensationIndex,
                    whiteBalancePreset = preset.whiteBalancePreset,
                    customKelvin = preset.customKelvin
                ),
                toastMessage = "Applied preset \"${preset.name}\""
            )
        }
        rebindIfReady()
    }

    fun saveCurrentAsCameraPreset(name: String) {
        viewModelScope.launch {
            val s = _uiState.value
            val config = CameraPresetConfig(
                id = "preset_${UUID.randomUUID().toString().take(8)}",
                name = name.ifBlank { "Custom Config" },
                mode = s.mode,
                aspectRatio = s.aspectRatio,
                flashMode = s.flashMode,
                focusMode = s.manualState.focusMode,
                iso = s.manualState.manualIso,
                exposureTimeNs = s.manualState.manualExposureTimeNs,
                exposureCompensationIndex = s.manualState.exposureCompensationIndex,
                whiteBalancePreset = s.manualState.whiteBalancePreset,
                customKelvin = s.manualState.customKelvin,
                filterPresetId = s.selectedFilterId,
                gradingParams = s.gradingParams,
                photoFormat = settings.value.photoFormat
            )
            settingsRepo.saveCameraPreset(config)
            _uiState.update { it.copy(toastMessage = "Saved camera preset \"${config.name}\"") }
        }
    }

    // --- PRIMARY SHUTTER ACTION ---
    fun onShutterPressed() {
        val s = _uiState.value
        if (!mediaStore.hasSufficientStorage()) {
            _uiState.update { it.copy(toastMessage = "Insufficient storage space (< 100 MB free).") }
            return
        }

        // Cancel active countdown if tapped again
        if (s.countdownSeconds > 0) {
            timerJob?.cancel()
            _uiState.update { it.copy(countdownSeconds = 0) }
            return
        }

        when {
            s.mode == CameraMode.VIDEO || s.mode == CameraMode.SLOW_MOTION -> {
                if (s.isRecording) stopVideoRecording() else startVideoRecording()
            }
            s.mode == CameraMode.TIME_LAPSE -> {
                if (s.isCapturingTimeLapse) stopTimeLapse() else startTimeLapse()
            }
            s.mode == CameraMode.PANORAMA -> {
                if (s.isCapturingPanorama) finishPanorama() else startOrCapturePanoramaSlice()
            }
            else -> {
                if (s.isCapturing) return
                val delaySec = s.timer.seconds
                if (delaySec > 0) {
                    timerJob = viewModelScope.launch {
                        for (rem in delaySec downTo 1) {
                            _uiState.update { it.copy(countdownSeconds = rem) }
                            hapticTick()
                            delay(1000L)
                        }
                        _uiState.update { it.copy(countdownSeconds = 0) }
                        executePhotoCapture()
                    }
                } else {
                    viewModelScope.launch { executePhotoCapture() }
                }
            }
        }
    }

    fun captureNextPanoramaSlice() {
        if (!_uiState.value.isCapturingPanorama || _uiState.value.isCapturing) return
        viewModelScope.launch { capturePanoramaFrame() }
    }

    private suspend fun executePhotoCapture() {
        val s = _uiState.value
        val cfg = settings.value
        val caps = activeCapabilities.value
        val subfolder = mediaStore.getRelativePathForSubfolder(cfg.saveSubfolder)

        _uiState.update { it.copy(isCapturing = true, shutterFlashPulse = true) }
        playShutterSound(MediaActionSound.SHUTTER_CLICK)
        hapticTick()
        delay(80)
        _uiState.update { it.copy(shutterFlashPulse = false) }

        try {
            // Genuine RAW / DNG capture via Camera2 DngCreator
            if ((cfg.photoFormat == PhotoFormat.RAW_DNG || cfg.photoFormat == PhotoFormat.RAW_PLUS_JPEG) &&
                caps?.supportsRaw == true && s.mode != CameraMode.NIGHT
            ) {
                _uiState.update { it.copy(captureStatus = "Capturing RAW DNG…") }
                // Optionally save JPEG first if RAW+JPEG
                if (cfg.photoFormat == PhotoFormat.RAW_PLUS_JPEG) {
                    captureSingleStandardPhoto(subfolder, s, cfg)
                }
                engine.unbindAll()
                val rawRes = CaptureProcessor.captureRawDng(
                    context = getApplication(),
                    cameraId = caps.cameraId,
                    mediaStore = mediaStore,
                    subfolder = subfolder,
                    manualIso = s.manualState.manualIso,
                    manualExposureNs = s.manualState.manualExposureTimeNs,
                    manualFocusDiopters = s.manualState.manualFocusDiopters
                )
                rebindIfReady()
                rawRes.onSuccess {
                    _uiState.update { it.copy(toastMessage = if (cfg.photoFormat == PhotoFormat.RAW_PLUS_JPEG) "Saved RAW + JPEG" else "Saved DNG RAW") }
                }.onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "RAW capture failed: ${err.message}") }
                }
                refreshLatestMedia()
                refreshStorage()
                return
            }

            // Burst capture
            if (s.burstMode) {
                var ok = 0
                for (i in 1..5) {
                    _uiState.update { it.copy(captureStatus = "Burst $i / 5") }
                    if (captureSingleStandardPhoto(subfolder, s, cfg)) ok++
                }
                _uiState.update { it.copy(toastMessage = "Captured $ok burst photos") }
                refreshLatestMedia()
                refreshStorage()
                return
            }

            // Optional Night Mode sequential 4-frame alignment + stacking (NEVER automatic!)
            if (s.mode == CameraMode.NIGHT && s.nightStackingEnabled && caps?.extensions?.nightSupported != true) {
                val frameCount = 4
                val frames = mutableListOf<Bitmap>()
                val tmpFiles = mutableListOf<File>()
                try {
                    for (i in 1..frameCount) {
                        _uiState.update { it.copy(captureStatus = "Hold steady… $i/$frameCount") }
                        val f = File(getApplication<Application>().cacheDir, "night_$i.jpg")
                        engine.takePhotoToFile(f).onSuccess {
                            tmpFiles.add(it)
                            CaptureProcessor.decodeOrientedBitmap(it, maxDim = 2048)?.let(frames::add)
                        }
                    }
                    if (frames.size >= 2) {
                        _uiState.update { it.copy(captureStatus = "Aligning & stacking…") }
                        var merged = CaptureProcessor.stackNightFrames(frames)
                        merged = CaptureProcessor.cropToAspectRatio(merged, s.aspectRatio)
                        if (!s.gradingParams.isIdentity) {
                            merged = GlPhotoRenderer.render(merged, s.gradingParams)
                        }
                        mediaStore.saveBitmap(
                            bitmap = merged,
                            subfolder = subfolder,
                            quality = cfg.photoQuality.jpegQuality,
                            prefix = "LUMEN_NIGHT",
                            exifSourceFile = tmpFiles.firstOrNull()
                        )
                        merged.recycle()
                        _uiState.update { it.copy(toastMessage = "Night photo saved (${frames.size} frames stacked)") }
                    } else if (frames.size == 1) {
                        mediaStore.insertMediaFile(
                            sourceFile = tmpFiles.first(),
                            displayName = "LUMEN_NIGHT_${Formatters.fileTimestampSuffix()}.jpg",
                            mimeType = "image/jpeg",
                            isVideo = false,
                            relativePath = subfolder
                        )
                        _uiState.update { it.copy(toastMessage = "Saved single Night frame (insufficient frames for stack)") }
                    } else {
                        _uiState.update { it.copy(toastMessage = "Night capture failed") }
                    }
                } finally {
                    frames.forEach { if (!it.isRecycled) it.recycle() }
                    tmpFiles.forEach { it.delete() }
                }
                refreshLatestMedia()
                refreshStorage()
                return
            }

            // Pro long-exposure still capture: preview stayed capped <= 1/15s while still gets exact shutter!
            val reqExp = s.manualState.manualExposureTimeNs
            if (caps?.supportsManualSensor == true && reqExp != null &&
                reqExp > com.lumencamera.app.camera.capability.CameraConfigurationManager.PREVIEW_MAX_SHUTTER_NS
            ) {
                _uiState.update { it.copy(captureStatus = "Long exposure ${Formatters.formatShutterSpeed(reqExp)}…") }
                val tmpLong = File(getApplication<Application>().cacheDir, "long_${System.currentTimeMillis()}.jpg")
                val iso = (s.manualState.manualIso ?: engine.telemetry.value.iso ?: 100)
                    .let { v -> caps.isoRange?.let { v.coerceIn(it) } ?: v }
                engine.unbindAll()
                val res = CaptureProcessor.captureManualStillJpeg(
                    context = getApplication(),
                    cameraId = caps.cameraId,
                    outputFile = tmpLong,
                    manualIso = iso,
                    manualExposureNs = caps.exposureTimeRangeNs?.let { reqExp.coerceIn(it) } ?: reqExp,
                    manualFocusDiopters = s.manualState.manualFocusDiopters,
                    jpegQuality = cfg.photoQuality.jpegQuality
                )
                rebindIfReady()
                res.onSuccess { f ->
                    mediaStore.insertMediaFile(
                        sourceFile = f,
                        displayName = "LUMEN_PRO_${Formatters.fileTimestampSuffix()}.jpg",
                        mimeType = "image/jpeg",
                        isVideo = false,
                        relativePath = subfolder
                    )
                    f.delete()
                    _uiState.update { it.copy(toastMessage = "Saved long exposure (${Formatters.formatShutterSpeed(reqExp)})") }
                }.onFailure { err ->
                    _uiState.update { it.copy(toastMessage = "Long exposure failed: ${err.message}") }
                }
                refreshLatestMedia()
                refreshStorage()
                return
            }

            // Standard / Pro / Portrait / Macro capture
            val saved = captureSingleStandardPhoto(subfolder, s, cfg)
            if (!saved) {
                _uiState.update { it.copy(toastMessage = "Photo capture failed") }
            }
            refreshLatestMedia()
            refreshStorage()
        } finally {
            _uiState.update { it.copy(isCapturing = false, captureStatus = null) }
        }
    }

    private suspend fun captureSingleStandardPhoto(
        subfolder: String,
        s: CameraUiState,
        cfg: AppSettings
    ): Boolean {
        val tmpFile = File(getApplication<Application>().cacheDir, "cap_${System.currentTimeMillis()}.jpg")
        val capResult = engine.takePhotoToFile(tmpFile)
        val file = capResult.getOrElse {
            _uiState.update { st -> st.copy(toastMessage = "Capture error: ${it.message}") }
            return false
        }

        // Write EXIF metadata (and optional location if user explicitly enabled it)
        val tel = engine.telemetry.value
        val loc: Location? = if (cfg.saveLocationMetadata) getLastKnownLocationSafe() else null
        ExifHelper.writeMetadataToFile(
            file = file,
            iso = tel.iso,
            exposureTimeNs = tel.exposureTimeNs,
            aperture = tel.aperture,
            focalLengthMm = tel.focalLengthMm,
            location = loc
        )

        val needsSoftwareBlur = s.mode == CameraMode.PORTRAIT &&
            activeCapabilities.value?.extensions?.bokehSupported != true &&
            s.portraitBlurIntensity > 0.05f
        val needsFilter = !s.gradingParams.isIdentity
        val needsCrop = s.aspectRatio == AspectRatioOption.RATIO_1_1

        if (!needsFilter && !needsSoftwareBlur && !needsCrop) {
            val saved = mediaStore.insertMediaFile(
                sourceFile = file,
                displayName = "LUMEN_${Formatters.fileTimestampSuffix()}.jpg",
                mimeType = "image/jpeg",
                isVideo = false,
                relativePath = subfolder
            )
            file.delete()
            return saved.isSuccess
        }

        // Keep untouched original if user enabled it alongside filtered export
        if (needsFilter && cfg.keepOriginalWithFilter) {
            mediaStore.insertMediaFile(
                sourceFile = file,
                displayName = "LUMEN_ORIG_${Formatters.fileTimestampSuffix()}.jpg",
                mimeType = "image/jpeg",
                isVideo = false,
                relativePath = subfolder
            )
        }

        var bmp = CaptureProcessor.decodeOrientedBitmap(file, maxDim = 4096) ?: run {
            file.delete()
            return false
        }
        if (needsCrop) {
            val cropped = CaptureProcessor.cropToAspectRatio(bmp, s.aspectRatio)
            if (cropped !== bmp) {
                bmp.recycle()
                bmp = cropped
            }
        }
        if (needsSoftwareBlur) {
            val blurred = CaptureProcessor.applySoftwarePortraitBlur(bmp, s.portraitBlurIntensity)
            if (blurred !== bmp) {
                bmp.recycle()
                bmp = blurred
            }
        }
        if (needsFilter) {
            val graded = GlPhotoRenderer.render(bmp, s.gradingParams)
            if (graded !== bmp) {
                bmp.recycle()
                bmp = graded
            }
        }

        val res = mediaStore.saveBitmap(
            bitmap = bmp,
            subfolder = subfolder,
            quality = cfg.photoQuality.jpegQuality,
            prefix = "LUMEN",
            exifSourceFile = file
        )
        bmp.recycle()
        file.delete()
        return res.isSuccess
    }

    // --- PANORAMA ---
    private fun startOrCapturePanoramaSlice() {
        panoramaFrames.forEach { it.recycle() }
        panoramaFrames.clear()
        orientationManager.resetPanoramaYaw()
        _uiState.update { it.copy(isCapturingPanorama = true, panoramaFrameCount = 0) }
        viewModelScope.launch { capturePanoramaFrame() }
    }

    private suspend fun capturePanoramaFrame() {
        _uiState.update { it.copy(isCapturing = true, captureStatus = "Capturing frame ${panoramaFrames.size + 1}…") }
        val tmp = File(getApplication<Application>().cacheDir, "pano_${panoramaFrames.size}.jpg")
        engine.takePhotoToFile(tmp).onSuccess { f ->
            CaptureProcessor.decodeOrientedBitmap(f, maxDim = 1600)?.let { bmp ->
                panoramaFrames.add(bmp)
                hapticTick()
                _uiState.update { it.copy(panoramaFrameCount = panoramaFrames.size) }
            }
            f.delete()
        }
        _uiState.update { it.copy(isCapturing = false, captureStatus = null) }
        if (panoramaFrames.size >= 8) {
            finishPanorama()
        }
    }

    fun finishPanorama() {
        orientationManager.stopPanoramaYaw()
        val frames = panoramaFrames.toList()
        panoramaFrames.clear()
        _uiState.update { it.copy(isCapturingPanorama = false, panoramaFrameCount = 0) }
        if (frames.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCapturing = true, captureStatus = "Stitching ${frames.size} frames…") }
            runCatching {
                val pano = CaptureProcessor.stitchPanorama(frames)
                val graded = if (!_uiState.value.gradingParams.isIdentity) {
                    GlPhotoRenderer.render(pano, _uiState.value.gradingParams)
                } else pano
                mediaStore.saveBitmap(
                    bitmap = graded,
                    subfolder = mediaStore.getRelativePathForSubfolder(settings.value.saveSubfolder),
                    quality = settings.value.photoQuality.jpegQuality,
                    prefix = "LUMEN_PANO"
                )
                if (graded !== pano) graded.recycle()
                pano.recycle()
            }.onSuccess {
                _uiState.update { it.copy(toastMessage = "Panorama saved (${frames.size} frames)") }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = "Panorama stitch failed: ${err.message}") }
            }
            frames.forEach { it.recycle() }
            _uiState.update { it.copy(isCapturing = false, captureStatus = null) }
            refreshLatestMedia()
            refreshStorage()
        }
    }

    // --- VIDEO RECORDING ---
    private fun startVideoRecording() {
        val subfolder = mediaStore.getRelativePathForSubfolder(settings.value.saveSubfolder)
        playShutterSound(MediaActionSound.START_VIDEO_RECORDING)
        hapticTick()

        val res = engine.startVideoRecording(
            subfolder = subfolder,
            recordAudio = _uiState.value.recordAudio
        ) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    _uiState.update { it.copy(isRecording = true, isRecordingPaused = false, recordingElapsedMs = 0L) }
                    startRecordTimer()
                }
                is VideoRecordEvent.Pause -> {
                    _uiState.update { it.copy(isRecordingPaused = true) }
                }
                is VideoRecordEvent.Resume -> {
                    _uiState.update { it.copy(isRecordingPaused = false) }
                }
                is VideoRecordEvent.Finalize -> {
                    stopRecordTimer()
                    _uiState.update { it.copy(isRecording = false, isRecordingPaused = false) }
                    playShutterSound(MediaActionSound.STOP_VIDEO_RECORDING)
                    if (event.hasError()) {
                        _uiState.update { it.copy(toastMessage = "Recording error (${event.error})") }
                    } else {
                        _uiState.update { it.copy(toastMessage = "Video saved") }
                        refreshLatestMedia()
                        refreshStorage()
                    }
                }
            }
        }
        res.onFailure { err ->
            _uiState.update { it.copy(toastMessage = "Cannot start recording: ${err.message}") }
        }
    }

    fun togglePauseVideo() {
        if (!_uiState.value.isRecording) return
        if (_uiState.value.isRecordingPaused) engine.resumeRecording() else engine.pauseRecording()
    }

    private fun stopVideoRecording() {
        engine.stopRecording()
        stopRecordTimer()
    }

    private fun startRecordTimer() {
        recordTimerJob?.cancel()
        recordTimerJob = viewModelScope.launch {
            while (true) {
                delay(250L)
                if (!_uiState.value.isRecordingPaused) {
                    _uiState.update { it.copy(recordingElapsedMs = it.recordingElapsedMs + 250L) }
                }
            }
        }
    }

    private fun stopRecordTimer() {
        recordTimerJob?.cancel()
        recordTimerJob = null
    }

    // --- TIME-LAPSE ---
    private fun startTimeLapse() {
        val intervalMs = (_uiState.value.timeLapseIntervalSec * 1000L).toLong().coerceAtLeast(500L)
        val outFps = _uiState.value.timeLapseOutputFps
        val tmpVideo = File(getApplication<Application>().cacheDir, "lumen_lapse_${System.currentTimeMillis()}.mp4")
        val encoder = TimeLapseEncoder(tmpVideo, width = 1280, height = 720, outputFps = outFps)

        runCatching { encoder.start() }.onFailure { err ->
            _uiState.update { it.copy(toastMessage = "Time-lapse encoder error: ${err.message}") }
            return
        }

        _uiState.update { it.copy(isCapturingTimeLapse = true, timeLapseFrameCount = 0) }
        hapticTick()

        timeLapseJob = viewModelScope.launch {
            try {
                while (_uiState.value.isCapturingTimeLapse) {
                    val tmpImg = File(getApplication<Application>().cacheDir, "lapse_f.jpg")
                    engine.takePhotoToFile(tmpImg).onSuccess { f ->
                        CaptureProcessor.decodeOrientedBitmap(f, maxDim = 1280)?.let { bmp ->
                            val finalBmp = if (!_uiState.value.gradingParams.isIdentity) {
                                GlPhotoRenderer.render(bmp, _uiState.value.gradingParams).also {
                                    if (it !== bmp) bmp.recycle()
                                }
                            } else bmp
                            encoder.encodeFrame(finalBmp)
                            finalBmp.recycle()
                            _uiState.update { st -> st.copy(timeLapseFrameCount = st.timeLapseFrameCount + 1) }
                        }
                        f.delete()
                    }
                    delay(intervalMs)
                }
            } finally {
                _uiState.update { it.copy(captureStatus = "Finalizing time-lapse…") }
                val totalFrames = encoder.finish()
                if (totalFrames > 0 && tmpVideo.exists()) {
                    mediaStore.insertMediaFile(
                        sourceFile = tmpVideo,
                        displayName = "LUMEN_LAPSE_${Formatters.fileTimestampSuffix()}.mp4",
                        mimeType = "video/mp4",
                        isVideo = true,
                        relativePath = mediaStore.getRelativePathForSubfolder(settings.value.saveSubfolder)
                    )
                    _uiState.update { it.copy(toastMessage = "Time-lapse saved ($totalFrames frames)") }
                }
                tmpVideo.delete()
                _uiState.update { it.copy(isCapturingTimeLapse = false, captureStatus = null) }
                refreshLatestMedia()
                refreshStorage()
            }
        }
    }

    private fun stopTimeLapse() {
        _uiState.update { it.copy(isCapturingTimeLapse = false) }
    }

    @Suppress("MissingPermission")
    private fun getLastKnownLocationSafe(): Location? {
        return runCatching {
            val lm = getApplication<Application>().getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
            lm.getLastKnownLocation(android.location.LocationManager.PASSIVE_PROVIDER)
                ?: lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
        }.getOrNull()
    }

    private fun hapticTick() {
        if (!settings.value.hapticFeedback) return
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getApplication<Application>().getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getApplication<Application>().getSystemService(android.content.Context.VIBRATOR_SERVICE) as Vibrator
            }
            vib.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun playShutterSound(soundId: Int) {
        if (!settings.value.shutterSound) return
        runCatching { shutterSound?.play(soundId) }
    }

    override fun onCleared() {
        timerJob?.cancel()
        recordTimerJob?.cancel()
        timeLapseJob?.cancel()
        orientationManager.stop()
        runCatching { shutterSound?.release() }
        super.onCleared()
    }

    private fun _dummyFlow() = MutableStateFlow(Unit)
}
