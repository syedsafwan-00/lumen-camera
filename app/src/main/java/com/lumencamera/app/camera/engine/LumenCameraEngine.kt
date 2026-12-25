package com.lumencamera.app.camera.engine

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.RggbChannelVector
import android.os.Build
import android.provider.MediaStore
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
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
 * Production CameraX + Camera2Interop engine powering Lumen Camera:
 * - Lifecycle-aware CameraX Preview, ImageCapture, ImageAnalysis, VideoCapture
 * - Camera2Interop for live manual ISO, shutter speed, manual focus distance, WB presets/Kelvin, AE/AF lock, FPS ranges, OIS/EIS
 * - Vendor CameraX Extensions for hardware Portrait (BOKEH), Night, and HDR when supported
 * - Live CaptureResult telemetry (actual ISO, shutter, focus distance, aperture, AE/AF states)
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

    private val _telemetry = MutableStateFlow(LiveTelemetry())
    val telemetry: StateFlow<LiveTelemetry> = _telemetry.asStateFlow()

    private val _histogram = MutableStateFlow(HistogramData.EMPTY)
    val histogram: StateFlow<HistogramData> = _histogram.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError.asStateFlow()

    private var lastTelemetryUpdateMs = 0L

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

    fun unbindAll() {
        runCatching { cameraProvider?.unbindAll() }
        activeCamera = null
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
        manualState: ManualControlState
    ): Result<Unit> = runCatching {
        val provider = cameraProvider ?: error("Camera provider not initialized")
        provider.unbindAll()

        val baseSelector = if (facing == CameraLensFacing.FRONT) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        // Resolve optional CameraX vendor extension
        val extMgr = extensionsManager
        val desiredExtension = when {
            mode == CameraMode.PORTRAIT -> ExtensionMode.BOKEH
            mode == CameraMode.NIGHT -> ExtensionMode.NIGHT
            hdrEnabled && !mode.isVideo -> ExtensionMode.HDR
            else -> ExtensionMode.NONE
        }
        val selector = if (extMgr != null && desiredExtension != ExtensionMode.NONE &&
            runCatching { extMgr.isExtensionAvailable(baseSelector, desiredExtension) }.getOrDefault(false)
        ) {
            extMgr.getExtensionEnabledCameraSelector(baseSelector, desiredExtension)
        } else {
            baseSelector
        }

        val cxAspect = when (aspectRatio) {
            AspectRatioOption.RATIO_16_9 -> AspectRatio.RATIO_16_9
            else -> AspectRatio.RATIO_4_3
        }

        // Preview with Camera2Interop telemetry listener & FPS range when in video mode
        val previewBuilder = Preview.Builder()
            .setTargetAspectRatio(if (mode.isVideo) AspectRatio.RATIO_16_9 else cxAspect)

        val previewExt = Camera2Interop.Extender(previewBuilder)
        if (mode.isVideo) {
            val fps = videoFps.coerceIn(24, 60)
            previewExt.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(fps, fps)
            )
        }
        previewExt.setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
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
        })

        val preview = previewBuilder.build().also {
            it.surfaceProvider = surfaceProvider
        }
        previewUseCase = preview

        // ImageAnalysis for real live histogram, metering, clipping, and sharpness
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .apply {
                setAnalyzer(analysisExecutor, FrameAnalyzer { data ->
                    _histogram.value = data
                    _telemetry.value = _telemetry.value.copy(
                        meanLuma = data.meanLuma,
                        highlightClipPct = data.highlightClipPct,
                        shadowClipPct = data.shadowClipPct
                    )
                })
            }
        imageAnalysisUseCase = analysis

        val useCases = mutableListOf(preview, analysis)

        if (mode.isVideo && mode != CameraMode.TIME_LAPSE) {
            val quality = when (videoResolution) {
                VideoResolution.UHD_4K, VideoResolution.UHD_8K -> Quality.UHD
                VideoResolution.FHD_1080P -> Quality.FHD
                VideoResolution.HD_720P -> Quality.HD
            }
            val bitrateBps = Formatters.estimateVideoBitrateBps(
                videoResolution.width,
                videoResolution.height,
                videoFps,
                videoBitratePreset.mbpsMultiplier
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.higherQualityOrLowerThan(quality)))
                .setTargetVideoEncodingBitRate(bitrateBps)
                .build()

            val videoBuilder = VideoCapture.Builder(recorder)
                .setVideoStabilizationEnabled(stabilization != StabilizationMode.OFF)

            val videoCapture = videoBuilder.build()
            videoCaptureUseCase = videoCapture
            imageCaptureUseCase = null
            useCases.add(videoCapture)
        } else {
            val captureBuilder = ImageCapture.Builder()
                .setCaptureMode(
                    if (photoQuality == PhotoQuality.MAXIMUM) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                    else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                )
                .setJpegQuality(photoQuality.jpegQuality)
                .setTargetAspectRatio(cxAspect)
                .setFlashMode(flashToCameraX(flashMode))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                photoFormat == PhotoFormat.JPEG_ULTRA_HDR
            ) {
                runCatching {
                    captureBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                }
            }

            val capture = captureBuilder.build()
            imageCaptureUseCase = capture
            videoCaptureUseCase = null
            useCases.add(capture)
        }

        val camera = provider.bindToLifecycle(
            lifecycleOwner,
            selector,
            *useCases.toTypedArray()
        )
        activeCamera = camera

        // Match real capabilities object to bound cameraId
        val boundId = runCatching { Camera2CameraInfo.from(camera.cameraInfo).cameraId }.getOrNull()
        val matchedCaps = _allCapabilities.value.firstOrNull { it.cameraId == boundId }
            ?: getCapabilitiesForFacing(facing)
        _activeCapabilities.value = matchedCaps

        // Observe camera errors (camera busy, disconnected, overheating/closed)
        camera.cameraInfo.cameraState.observe(lifecycleOwner) { state ->
            state.error?.let { err ->
                _cameraError.value = when (err.code) {
                    CameraState.ERROR_CAMERA_IN_USE -> "Camera is currently in use by another app."
                    CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Maximum concurrent cameras reached."
                    CameraState.ERROR_CAMERA_DISABLED -> "Camera is disabled by device policy."
                    CameraState.ERROR_CAMERA_FATAL_ERROR -> "Camera hardware encountered a fatal error."
                    CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Disable Do Not Disturb to open camera."
                    CameraState.ERROR_STREAM_CONFIG -> "Unsupported stream configuration selected."
                    else -> "Camera error (${err.code})."
                }
            }
        }

        // Apply flash torch & manual controls
        camera.cameraControl.enableTorch(flashMode == FlashModeOption.TORCH && matchedCaps?.hasFlash == true)
        applyManualControls(manualState, stabilization, videoFps, mode.isVideo)
    }.onFailure { err ->
        _cameraError.value = err.message ?: "Failed to initialize camera"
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

    fun setExposureCompensationIndex(index: Int) {
        val cam = activeCamera ?: return
        val caps = _activeCapabilities.value ?: return
        val clamped = index.coerceIn(caps.exposureCompRange)
        cam.cameraControl.setExposureCompensationIndex(clamped)
    }

    fun applyManualControls(
        state: ManualControlState,
        stabilization: StabilizationMode = StabilizationMode.OFF,
        videoFps: Int = 30,
        isVideo: Boolean = false
    ) {
        val cam = activeCamera ?: return
        val caps = _activeCapabilities.value ?: return

        val c2Control = Camera2CameraControl.from(cam.cameraControl)
        val opts = CaptureRequestOptions.Builder()

        val useManualExposure = caps.supportsManualSensor &&
            (state.manualIso != null || state.manualExposureTimeNs != null)

        if (useManualExposure) {
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val iso = (state.manualIso ?: _telemetry.value.iso ?: 200)
                .let { v -> caps.isoRange?.let { v.coerceIn(it) } ?: v }
            val exp = (state.manualExposureTimeNs ?: _telemetry.value.exposureTimeNs ?: 8_333_333L)
                .let { v -> caps.exposureTimeRangeNs?.let { v.coerceIn(it) } ?: v }
            opts.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            opts.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
        } else {
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.aeLocked && caps.supportsAeLock)
            cam.cameraControl.setExposureCompensationIndex(state.exposureCompensationIndex.coerceIn(caps.exposureCompRange))
        }

        // Focus mode
        if (state.focusMode == FocusModeOption.MANUAL && caps.supportsManualFocus) {
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val dist = (state.manualFocusDiopters ?: 0f).coerceIn(0f, caps.minFocusDistanceDiopters)
            opts.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, dist)
        } else {
            val afMode = if (isVideo) {
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            } else if (state.focusMode == FocusModeOption.SINGLE) {
                CaptureRequest.CONTROL_AF_MODE_AUTO
            } else {
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        // White balance / Custom Kelvin
        if (state.whiteBalancePreset == WhiteBalancePreset.CUSTOM && caps.supportsCustomKelvin) {
            val (rGain, gGain, bGain) = Formatters.kelvinToRgbGains(state.customKelvin)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            opts.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_MODE,
                CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
            )
            opts.setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                RggbChannelVector(rGain, gGain, gGain, bGain)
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

        // Optical / Electronic Stabilization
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

        if (isVideo) {
            val fps = videoFps.coerceIn(24, 60)
            opts.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps, fps))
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
        runCatching { cameraProvider?.unbindAll() }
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
}
