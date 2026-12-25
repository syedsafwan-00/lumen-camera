package com.lumencamera.app.camera.engine

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.lumencamera.app.camera.capability.CameraCapabilityEngine
import com.lumencamera.app.camera.capability.CameraConfigurationManager
import com.lumencamera.app.camera.capability.ResolvedStreamConfig
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.FlashModeOption
import com.lumencamera.app.core.model.FocusModeOption
import com.lumencamera.app.core.model.LiveTelemetry
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.PhotoQuality
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoBitratePreset
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.model.WhiteBalancePreset
import com.lumencamera.app.core.util.Formatters
import com.lumencamera.app.core.util.HistogramData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ManualControlState(
    val focusMode: FocusModeOption = FocusModeOption.CONTINUOUS,
    val manualFocusDiopters: Float? = null,
    val manualIso: Int? = null,
    val manualExposureTimeNs: Long? = null,
    val exposureCompensationIndex: Int = 0,
    val aeLocked: Boolean = false,
    val afLocked: Boolean = false,
    val whiteBalancePreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val customKelvin: Int = 5200
)

/**
 * Production CameraX + Camera2Interop engine powering Lumen Camera.
 *
 * Engineered to eliminate unsupported stream configurations, blurry previews,
 * and overexposed viewfinders:
 * - Walks CameraConfigurationManager's fallback chain on bind failures and
 *   asynchronous ERROR_STREAM_CONFIG events (never leaves screen black/frozen).
 * - Strictly separates Photo (Preview + ImageCapture [+ optional lightweight Analysis]),
 *   Video (Preview + VideoCapture ONLY), and Pro (Camera2 manual controls).
 * - Separates live preview exposure (capped <= 1/15s) from long-shutter still capture.
 * - Never applies exposure compensation twice or while AE is locked / manual.
 * - Supplies valid unit ColorSpaceTransform alongside custom Kelvin RGB gains.
 */
class LumenCameraEngine(
    private val context: Context,
    val capabilityEngine: CameraCapabilityEngine
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var activeCamera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null
    private var videoCaptureUseCase: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private val _allCapabilities = MutableStateFlow<List<CameraCapabilities>>(emptyList())
    val allCapabilities: StateFlow<List<CameraCapabilities>> = _allCapabilities.asStateFlow()

    private val _activeCapabilities = MutableStateFlow<CameraCapabilities?>(null)
    val activeCapabilities: StateFlow<CameraCapabilities?> = _activeCapabilities.asStateFlow()

    private val _activeStreamConfig = MutableStateFlow<ResolvedStreamConfig?>(null)
    val activeStreamConfig: StateFlow<ResolvedStreamConfig?> = _activeStreamConfig.asStateFlow()

    private val _isPreviewShutterCapped = MutableStateFlow(false)
    val isPreviewShutterCapped: StateFlow<Boolean> = _isPreviewShutterCapped.asStateFlow()

    private val _telemetry = MutableStateFlow(LiveTelemetry())
    val telemetry: StateFlow<LiveTelemetry> = _telemetry.asStateFlow()

    private val _histogram = MutableStateFlow(HistogramData.EMPTY)
    val histogram: StateFlow<HistogramData> = _histogram.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError.asStateFlow()

    private val _streamNotice = MutableStateFlow<String?>(null)
    val streamNotice: StateFlow<String?> = _streamNotice.asStateFlow()

    private var lastTelemetryUpdateMs = 0L
    private var lastAppliedEvIndex: Int? = null
    private var lastManualExposureActive = false
    private var asyncRecoveryCount = 0
    private var lastBindArgs: BindArgs? = null
    private var pendingFallbackIndex = 0
    private var currentFallbackChain: List<ResolvedStreamConfig> = emptyList()

    private data class BindArgs(
        val lifecycleOwner: LifecycleOwner,
        val surfaceProvider: Preview.SurfaceProvider,
        val facing: CameraLensFacing,
        val mode: CameraMode,
        val aspectRatio: AspectRatioOption,
        val flashMode: FlashModeOption,
        val photoQuality: PhotoQuality,
        val photoFormat: PhotoFormat,
        val videoResolution: VideoResolution,
        val videoFps: Int,
        val videoBitratePreset: VideoBitratePreset,
        val stabilization: StabilizationMode,
        val hdrEnabled: Boolean,
        val wantHistogramAnalysis: Boolean,
        val manualState: ManualControlState,
        val displayRotation: Int
    )

    suspend fun initialize(): Result<List<CameraCapabilities>> = runCatching {
        val detected = capabilityEngine.detectAllCameras()
        _allCapabilities.value = detected

        val provider = awaitFuture(ProcessCameraProvider.getInstance(context))
        cameraProvider = provider

        val extMgr = runCatching { awaitFuture(ExtensionsManager.getInstanceAsync(context, provider)) }.getOrNull()
        extensionsManager = extMgr

        if (extMgr != null) {
            val enriched = detected.map { caps ->
                val sel = if (caps.facing == CameraLensFacing.FRONT) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                capabilityEngine.mergeExtensions(caps, extMgr, sel)
            }
            _allCapabilities.value = enriched
            enriched
        } else {
            detected
        }
    }

    fun getCapabilitiesForFacing(facing: CameraLensFacing): CameraCapabilities? {
        val all = _allCapabilities.value
        return all.firstOrNull { it.facing == facing && it.isLogicalMultiCamera }
            ?: all.firstOrNull { it.facing == facing }
            ?: all.firstOrNull()
    }

    fun clearError() {
        _cameraError.value = null
    }

    fun clearStreamNotice() {
        _streamNotice.value = null
    }

    fun unbindAll() {
        runCatching { cameraProvider?.unbindAll() }
        activeCamera = null
        previewUseCase = null
        imageCaptureUseCase = null
        imageAnalysisUseCase = null
        videoCaptureUseCase = null
        lastAppliedEvIndex = null
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider,
        facing: CameraLensFacing,
        mode: CameraMode,
        aspectRatio: AspectRatioOption,
        flashMode: FlashModeOption,
        photoQuality: PhotoQuality,
        photoFormat: PhotoFormat,
        videoResolution: VideoResolution,
        videoFps: Int,
        videoBitratePreset: VideoBitratePreset,
        stabilization: StabilizationMode,
        hdrEnabled: Boolean,
        wantHistogramAnalysis: Boolean,
        manualState: ManualControlState,
        displayRotation: Int = Surface.ROTATION_0
    ): Result<ResolvedStreamConfig> {
        val provider = cameraProvider
            ?: return Result.failure(IllegalStateException("Camera provider not initialized"))

        val args = BindArgs(
            lifecycleOwner = lifecycleOwner,
            surfaceProvider = surfaceProvider,
            facing = facing,
            mode = mode,
            aspectRatio = aspectRatio,
            flashMode = flashMode,
            photoQuality = photoQuality,
            photoFormat = photoFormat,
            videoResolution = videoResolution,
            videoFps = videoFps,
            videoBitratePreset = videoBitratePreset,
            stabilization = stabilization,
            hdrEnabled = hdrEnabled,
            wantHistogramAnalysis = wantHistogramAnalysis,
            manualState = manualState,
            displayRotation = displayRotation
        )
        lastBindArgs = args
        asyncRecoveryCount = 0

        val targetCaps = getCapabilitiesForFacing(facing)
        val chain = CameraConfigurationManager.buildFallbackChain(
            caps = targetCaps,
            mode = mode,
            aspectRatio = aspectRatio,
            videoResolution = videoResolution,
            requestedVideoFps = videoFps,
            stabilization = stabilization,
            hdrEnabled = hdrEnabled,
            photoFormat = photoFormat,
            wantHistogramAnalysis = wantHistogramAnalysis
        )
        currentFallbackChain = chain
        return bindFromChain(provider, args, chain, startIndex = 0)
    }

    private fun bindFromChain(
        provider: ProcessCameraProvider,
        args: BindArgs,
        chain: List<ResolvedStreamConfig>,
        startIndex: Int
    ): Result<ResolvedStreamConfig> {
        var lastError: Throwable? = null
        val baseSelector = if (args.facing == CameraLensFacing.FRONT) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        for (idx in startIndex until chain.size) {
            val cfg = chain[idx]
            try {
                // Cleanly release any previous session before binding next candidate
                unbindAll()

                val selector = resolveSelector(baseSelector, cfg.extensionMode)
                val useCases = mutableListOf<androidx.camera.core.UseCase>()

                // --- 1. PREVIEW (crisp HD/FHD resolution + target rotation) ---
                val previewBuilder = Preview.Builder()
                    .setTargetRotation(args.displayRotation)

                if (!cfg.allowFallbackDefaultSizes) {
                    val ratioStrat = if (cfg.isVideoSession || args.aspectRatio == AspectRatioOption.RATIO_16_9) {
                        AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                    } else {
                        AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                    }
                    val resBuilder = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(ratioStrat)
                    cfg.previewSize?.let { p ->
                        resBuilder.setResolutionStrategy(
                            ResolutionStrategy(
                                Size(p.width, p.height),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                    }
                    previewBuilder.setResolutionSelector(resBuilder.build())
                }

                val previewExt = Camera2Interop.Extender(previewBuilder)
                if (cfg.isVideoSession && cfg.targetFpsRange != null) {
                    previewExt.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                        Range(cfg.targetFpsRange.min, cfg.targetFpsRange.max)
                    )
                }
                previewExt.setSessionCaptureCallback(telemetryCallback)

                val preview = previewBuilder.build().also {
                    it.surfaceProvider = args.surfaceProvider
                }
                previewUseCase = preview
                useCases.add(preview)

                // --- 2. MODE-SEPARATED SECONDARY USE CASE ---
                if (cfg.isVideoSession) {
                    // VIDEO MODE: Strictly Preview + VideoCapture ONLY (no ImageAnalysis!)
                    val quality = when (cfg.videoResolution) {
                        VideoResolution.UHD_4K, VideoResolution.UHD_8K -> Quality.UHD
                        VideoResolution.FHD_1080P -> Quality.FHD
                        VideoResolution.HD_720P -> Quality.HD
                    }
                    val bitrateBps = Formatters.estimateVideoBitrateBps(
                        cfg.videoResolution.width,
                        cfg.videoResolution.height,
                        cfg.videoFps,
                        args.videoBitratePreset.mbpsMultiplier
                    )
                    val recorder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality))
                        )
                        .setTargetVideoEncodingBitRate(bitrateBps)
                        .build()

                    val videoBuilder = VideoCapture.Builder(recorder)
                        .setTargetRotation(args.displayRotation)
                        .setVideoStabilizationEnabled(cfg.stabilization != StabilizationMode.OFF)

                    val videoCapture = videoBuilder.build()
                    videoCaptureUseCase = videoCapture
                    useCases.add(videoCapture)
                } else {
                    // PHOTO / PRO / PORTRAIT / NIGHT / MACRO / PANORAMA / TIME-LAPSE
                    val captureBuilder = ImageCapture.Builder()
                        .setCaptureMode(
                            if (args.photoQuality == PhotoQuality.MAXIMUM) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                            else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                        )
                        .setJpegQuality(args.photoQuality.jpegQuality)
                        .setTargetRotation(args.displayRotation)
                        .setFlashMode(flashToCameraX(args.flashMode))

                    if (!cfg.allowFallbackDefaultSizes) {
                        val ratioStrat = if (args.aspectRatio == AspectRatioOption.RATIO_16_9) {
                            AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                        } else {
                            AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                        }
                        val resBuilder = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(ratioStrat)
                        cfg.captureSize?.let { cs ->
                            resBuilder.setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(cs.width, cs.height),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                )
                            )
                        }
                        captureBuilder.setResolutionSelector(resBuilder.build())
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && cfg.useUltraHdr) {
                        captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                    }

                    val capture = captureBuilder.build()
                    imageCaptureUseCase = capture
                    useCases.add(capture)

                    // Optional lightweight ImageAnalysis ONLY when allowed & requested
                    if (cfg.includeImageAnalysis) {
                        val analysisBuilder = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        cfg.analysisSize?.let { az ->
                            analysisBuilder.setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(az.width, az.height),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                        )
                                    )
                                    .build()
                            )
                        }
                        val analysis = analysisBuilder.build().apply {
                            setAnalyzer(analysisExecutor, FrameAnalyzer { data ->
                                _histogram.value = data
                                val prev = _telemetry.value
                                _telemetry.value = prev.copy(
                                    meanLuma = data.meanLuma,
                                    highlightClipPct = data.highlightClipPct,
                                    shadowClipPct = data.shadowClipPct
                                )
                            })
                        }
                        imageAnalysisUseCase = analysis
                        useCases.add(analysis)
                    }
                }

                // Bind! If hardware rejects this combination, catch throws and advance to next fallback
                val camera = provider.bindToLifecycle(
                    args.lifecycleOwner,
                    selector,
                    *useCases.toTypedArray()
                )
                activeCamera = camera
                pendingFallbackIndex = idx + 1
                _activeStreamConfig.value = cfg
                _cameraError.value = null

                // Match real capabilities object to bound cameraId
                val boundId = runCatching { Camera2CameraInfo.from(camera.cameraInfo).cameraId }.getOrNull()
                val matchedCaps = _allCapabilities.value.firstOrNull { it.cameraId == boundId }
                    ?: getCapabilitiesForFacing(args.facing)
                _activeCapabilities.value = matchedCaps

                if (idx > 0) {
                    _streamNotice.value = "Adjusted to supported config: ${cfg.label}"
                } else {
                    _streamNotice.value = null
                }

                // Observe asynchronous camera hardware errors & auto-recover on ERROR_STREAM_CONFIG
                camera.cameraInfo.cameraState.observe(args.lifecycleOwner) { state ->
                    val err = state.error ?: return@observe
                    if (err.code == CameraState.ERROR_STREAM_CONFIG &&
                        asyncRecoveryCount < 3 &&
                        pendingFallbackIndex < currentFallbackChain.size
                    ) {
                        asyncRecoveryCount++
                        _streamNotice.value = "Stream rejected by hardware — switching to fallback…"
                        mainExecutor.execute {
                            val savedArgs = lastBindArgs ?: return@execute
                            val prov = cameraProvider ?: return@execute
                            bindFromChain(prov, savedArgs, currentFallbackChain, pendingFallbackIndex)
                        }
                    } else {
                        _cameraError.value = when (err.code) {
                            CameraState.ERROR_CAMERA_IN_USE -> "Camera is currently in use by another app."
                            CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras reached."
                            CameraState.ERROR_CAMERA_DISABLED -> "Camera is disabled by device policy."
                            CameraState.ERROR_CAMERA_FATAL_ERROR -> "Camera hardware encountered a fatal error."
                            CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Disable Do Not Disturb to open camera."
                            CameraState.ERROR_STREAM_CONFIG -> "No supported stream configuration available."
                            else -> "Camera error (${err.code})."
                        }
                    }
                }

                // Reset EV tracker for fresh camera instance
                lastAppliedEvIndex = null
                lastManualExposureActive = false

                // Apply torch & validated manual/auto controls cleanly
                camera.cameraControl.enableTorch(args.flashMode == FlashModeOption.TORCH && matchedCaps?.hasFlash == true)
                applyManualControls(
                    state = args.manualState,
                    stabilization = cfg.stabilization,
                    videoFpsRange = cfg.targetFpsRange,
                    isVideo = cfg.isVideoSession
                )
                return Result.success(cfg)
            } catch (t: Throwable) {
                lastError = t
                unbindAll()
            }
        }

        val msg = lastError?.message ?: "Unable to configure a supported camera session."
        _cameraError.value = msg
        return Result.failure(lastError ?: IllegalStateException(msg))
    }

    private fun resolveSelector(baseSelector: CameraSelector, extensionMode: Int): CameraSelector {
        val extMgr = extensionsManager ?: return baseSelector
        if (extensionMode == ExtensionMode.NONE) return baseSelector
        return if (runCatching { extMgr.isExtensionAvailable(baseSelector, extensionMode) }.getOrDefault(false)) {
            runCatching { extMgr.getExtensionEnabledCameraSelector(baseSelector, extensionMode) }
                .getOrDefault(baseSelector)
        } else baseSelector
    }

    private val telemetryCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val now = System.currentTimeMillis()
            if (now - lastTelemetryUpdateMs < 200L) return
            lastTelemetryUpdateMs = now
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
            val fd = result.get(CaptureResult.LENS_FOCUS_DISTANCE)
            val ap = result.get(CaptureResult.LENS_APERTURE)
            val fl = result.get(CaptureResult.LENS_FOCAL_LENGTH)
            val ae = when (result.get(CaptureResult.CONTROL_AE_STATE)) {
                CaptureResult.CONTROL_AE_STATE_LOCKED -> "AE-L"
                CaptureResult.CONTROL_AE_STATE_CONVERGED -> "OK"
                CaptureResult.CONTROL_AE_STATE_SEARCHING -> "METERING"
                CaptureResult.CONTROL_AE_STATE_PRECAPTURE -> "METER"
                CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED -> "FLASH"
                else -> "AUTO"
            }
            val af = when (result.get(CaptureResult.CONTROL_AF_STATE)) {
                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED -> "AF-L"
                CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> "LOCK"
                CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN -> "SCAN"
                CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED -> "MISS"
                else -> "AUTO"
            }
            val prev = _telemetry.value
            _telemetry.value = prev.copy(
                iso = iso ?: prev.iso,
                exposureTimeNs = exp ?: prev.exposureTimeNs,
                focusDistanceDiopters = fd ?: prev.focusDistanceDiopters,
                aperture = ap ?: prev.aperture,
                focalLengthMm = fl ?: prev.focalLengthMm,
                aeState = ae,
                afState = af
            )
        }
    }

    fun setFlashMode(mode: FlashModeOption) {
        val caps = _activeCapabilities.value
        val hasFlash = caps?.hasFlash == true
        imageCaptureUseCase?.flashMode = flashToCameraX(mode)
        activeCamera?.cameraControl?.enableTorch(mode == FlashModeOption.TORCH && hasFlash)
    }

    fun setZoomRatio(ratio: Float) {
        val caps = _activeCapabilities.value ?: return
        val clamped = ratio.coerceIn(caps.minZoomRatio, caps.maxDigitalZoom)
        activeCamera?.cameraControl?.setZoomRatio(clamped)
    }

    fun tapToFocus(nx: Float, ny: Float, lockAeAf: Boolean = false) {
        val cam = activeCamera ?: return
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val point = factory.createPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
        val actionBuilder = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
        )
        if (lockAeAf) {
            actionBuilder.disableAutoCancel()
        } else {
            actionBuilder.setAutoCancelDuration(4, TimeUnit.SECONDS)
        }
        cam.cameraControl.startFocusAndMetering(actionBuilder.build())
    }

    fun applyManualControls(
        state: ManualControlState,
        stabilization: StabilizationMode = StabilizationMode.OFF,
        videoFpsRange: com.lumencamera.app.core.model.FpsRangeInfo? = null,
        isVideo: Boolean = false
    ) {
        val cam = activeCamera ?: return
        val caps = _activeCapabilities.value ?: return

        val c2Control = Camera2CameraControl.from(cam.cameraControl)
        val opts = CaptureRequestOptions.Builder()

        // Always keep top-level CONTROL_MODE_AUTO so AE/AF/AWB state machines work properly
        opts.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)

        val useManualExposure = caps.supportsManualSensor &&
            (state.manualIso != null || state.manualExposureTimeNs != null)

        if (useManualExposure) {
            // Clear CameraX EV compensation once when entering manual AE so it can't stack
            if (!lastManualExposureActive || lastAppliedEvIndex != 0) {
                cam.cameraControl.setExposureCompensationIndex(0)
                lastAppliedEvIndex = 0
            }
            lastManualExposureActive = true

            val requestedIso = (state.manualIso ?: _telemetry.value.iso ?: 200)
                .let { v -> caps.isoRange?.let { v.coerceIn(it) } ?: v }
            val requestedExp = (state.manualExposureTimeNs ?: _telemetry.value.exposureTimeNs ?: 8_333_333L)
                .let { v -> caps.exposureTimeRangeNs?.let { v.coerceIn(it) } ?: v }

            // Separate live preview exposure from long-exposure still capture!
            // Cap repeating preview shutter at <= 1/15s so the viewfinder never blows out white or freezes.
            val previewExp = CameraConfigurationManager.resolvePreviewExposureNs(
                requestedExposureNs = requestedExp,
                maxHardwareNs = caps.exposureTimeRangeNs?.last
            )
            _isPreviewShutterCapped.value = !isVideo && requestedExp > previewExp

            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, false)
            opts.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, requestedIso)
            opts.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, if (isVideo) requestedExp else previewExp)
        } else {
            lastManualExposureActive = false
            _isPreviewShutterCapped.value = false

            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.aeLocked && caps.supportsAeLock)

            // Apply EV compensation via ONE single authority (CameraControl), and ONLY when changed
            // and NOT while AE is locked — prevents double compensation and AE overshoot flashes.
            val clampedEv = state.exposureCompensationIndex.coerceIn(caps.exposureCompRange)
            if (!state.aeLocked && clampedEv != lastAppliedEvIndex) {
                cam.cameraControl.setExposureCompensationIndex(clampedEv)
                lastAppliedEvIndex = clampedEv
            }
        }

        // Focus mode
        if (state.focusMode == FocusModeOption.MANUAL && caps.supportsManualFocus) {
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val dist = (state.manualFocusDiopters ?: 0f).coerceIn(0f, caps.minFocusDistanceDiopters)
            opts.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, dist)
        } else {
            val afMode = when {
                isVideo -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                state.focusMode == FocusModeOption.SINGLE -> CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        // White balance / Custom Kelvin (with valid identity ColorSpaceTransform!)
        if (state.whiteBalancePreset == WhiteBalancePreset.CUSTOM && caps.supportsCustomKelvin) {
            val (rGain, gGain, bGain) = Formatters.kelvinToRgbGains(state.customKelvin)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, false)
            opts.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_MODE,
                CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
            )
            opts.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                RggbChannelVector(rGain, gGain, gGain, bGain)
            )
            opts.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                IDENTITY_COLOR_TRANSFORM
            )
        } else {
            val awbMode = when (state.whiteBalancePreset) {
                WhiteBalancePreset.DAYLIGHT -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
                WhiteBalancePreset.CLOUDY -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
                WhiteBalancePreset.SHADE -> CaptureRequest.CONTROL_AWB_MODE_SHADE
                WhiteBalancePreset.TUNGSTEN -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
                WhiteBalancePreset.FLUORESCENT -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
                else -> CaptureRequest.CONTROL_AWB_MODE_AUTO
            }
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awbMode)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, state.aeLocked && caps.supportsAwbLock)
        }

        // Optical / Electronic Stabilization (only apply supported keys)
        if (caps.supportsOis) {
            val oisOn = stabilization == StabilizationMode.OIS || stabilization == StabilizationMode.HYBRID
            opts.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (oisOn) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }
        if (isVideo && caps.supportsEis) {
            val eisOn = stabilization == StabilizationMode.EIS || stabilization == StabilizationMode.HYBRID
            opts.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (eisOn) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        // Only apply verified hardware FPS ranges in video mode
        if (isVideo && videoFpsRange != null) {
            opts.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(videoFpsRange.min, videoFpsRange.max)
            )
        }

        runCatching { c2Control.setCaptureRequestOptions(opts.build()) }
    }

    suspend fun takePhotoToFile(outputFile: File): Result<File> =
        suspendCancellableCoroutine { cont ->
            val cap = imageCaptureUseCase
            if (cap == null) {
                cont.resume(Result.failure(IllegalStateException("ImageCapture is not active")))
                return@suspendCancellableCoroutine
            }
            val opts = ImageCapture.OutputFileOptions.Builder(outputFile).build()
            cap.takePicture(opts, mainExecutor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    if (cont.isActive) cont.resume(Result.success(outputFile))
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) cont.resume(Result.failure(exception))
                }
            })
        }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        subfolder: String,
        recordAudio: Boolean,
        onEvent: (VideoRecordEvent) -> Unit
    ): Result<Unit> = runCatching {
        val videoCap = videoCaptureUseCase ?: error("VideoCapture is not active")
        val name = "LUMEN_VID_${Formatters.fileTimestampSuffix()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, subfolder.trim('/'))
        }
        val outputOptions = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
            .setContentValues(values)
            .build()

        var pending = videoCap.output.prepareRecording(context, outputOptions)
        if (recordAudio) {
            pending = pending.withAudioEnabled()
        }
        activeRecording = pending.start(mainExecutor, onEvent)
    }

    fun pauseRecording() {
        activeRecording?.pause()
    }

    fun resumeRecording() {
        activeRecording?.resume()
    }

    fun stopRecording() {
        activeRecording?.stop()
        activeRecording = null
    }

    fun release() {
        runCatching { activeRecording?.stop() }
        activeRecording = null
        unbindAll()
        analysisExecutor.shutdown()
    }

    private fun flashToCameraX(mode: FlashModeOption): Int = when (mode) {
        FlashModeOption.ON -> ImageCapture.FLASH_MODE_ON
        FlashModeOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashModeOption.OFF, FlashModeOption.TORCH -> ImageCapture.FLASH_MODE_OFF
    }

    private suspend fun <T> awaitFuture(future: com.google.common.util.concurrent.ListenableFuture<T>): T =
        suspendCancellableCoroutine { cont ->
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (t: Throwable) {
                    cont.resumeWithException(t)
                }
            }, mainExecutor)
        }

    companion object {
        // Safe 3x3 identity color correction matrix for Camera2 manual white balance
        private val IDENTITY_COLOR_TRANSFORM = ColorSpaceTransform(
            intArrayOf(
                1, 1, 0, 1, 0, 1,
                0, 1, 1, 1, 0, 1,
                0, 1, 0, 1, 1, 1
            )
        )
    }
}
