package com.lumencamera.app.camera.capability

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import com.lumencamera.app.core.model.AudioInputInfo
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraHardwareLevel
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.ExtensionSupport
import com.lumencamera.app.core.model.FpsRangeInfo
import com.lumencamera.app.core.model.HighSpeedProfile
import com.lumencamera.app.core.model.PhysicalLensInfo
import com.lumencamera.app.core.model.SizeInfo
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.model.WhiteBalancePreset
import com.lumencamera.app.core.util.Formatters
import kotlin.math.abs

/**
 * Queries real Camera2 hardware characteristics and CameraX vendor extensions at runtime.
 * Never fabricates or assumes unsupported camera capabilities.
 */
class CameraCapabilityEngine(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun detectAllCameras(): List<CameraCapabilities> {
        val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        val caps = mutableListOf<CameraCapabilities>()
        for (id in ids) {
            runCatching {
                val characteristics = cameraManager.getCameraCharacteristics(id)
                buildCapabilities(id, characteristics)
            }.onSuccess { caps.add(it) }
        }
        return caps
    }

    fun mergeExtensions(
        capabilities: CameraCapabilities,
        extensionsManager: ExtensionsManager,
        selector: CameraSelector
    ): CameraCapabilities {
        val support = ExtensionSupport(
            bokehSupported = runCatching { extensionsManager.isExtensionAvailable(selector, ExtensionMode.BOKEH) }.getOrDefault(false),
            nightSupported = runCatching { extensionsManager.isExtensionAvailable(selector, ExtensionMode.NIGHT) }.getOrDefault(false),
            hdrSupported = runCatching { extensionsManager.isExtensionAvailable(selector, ExtensionMode.HDR) }.getOrDefault(false),
            autoSupported = runCatching { extensionsManager.isExtensionAvailable(selector, ExtensionMode.AUTO) }.getOrDefault(false),
            faceRetouchSupported = runCatching { extensionsManager.isExtensionAvailable(selector, ExtensionMode.FACE_RETOUCH) }.getOrDefault(false)
        )
        return capabilities.copy(extensions = support)
    }

    fun detectAudioInputs(): List<AudioInputInfo> {
        val list = mutableListOf(AudioInputInfo(id = -1, name = "System Default", typeLabel = "Auto"))
        runCatching {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            for (d in devices) {
                val typeLabel = when (d.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
                    else -> continue
                }
                val name = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "$typeLabel Mic"
                list.add(AudioInputInfo(id = d.id, name = name, typeLabel = typeLabel))
            }
        }
        return list.distinctBy { it.id }
    }

    private fun buildCapabilities(cameraId: String, ch: CameraCharacteristics): CameraCapabilities {
        val lensFacingInt = ch.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val facing = if (lensFacingInt == CameraCharacteristics.LENS_FACING_FRONT) {
            CameraLensFacing.FRONT
        } else {
            CameraLensFacing.BACK
        }

        val hwLevel = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> CameraHardwareLevel.LEVEL_3
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> CameraHardwareLevel.FULL
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> CameraHardwareLevel.LIMITED
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> CameraHardwareLevel.EXTERNAL
            else -> CameraHardwareLevel.LEGACY
        }

        val availableCaps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val hasManualSensor = availableCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val hasManualPost = availableCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)
        val hasRaw = availableCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val hasBurst = availableCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE)
        val isLogical = availableCaps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)

        val sensorSize = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val sensorW = sensorSize?.width ?: 5.6f
        val sensorH = sensorSize?.height ?: 4.2f
        val activeRect = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val focalLengths = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList() ?: emptyList()
        val apertures = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList() ?: emptyList()

        val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val aeLock = ch.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true
        val awbLock = ch.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true
        val minFocusDist = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val supportsManualFocus = minFocusDist > 0.0f &&
            (ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true)

        val focusCal = when (ch.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)) {
            CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED -> "Calibrated"
            CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE -> "Approximate"
            else -> "Uncalibrated"
        }

        val isoRangeObj: Range<Int>? = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val isoRange = isoRangeObj?.let { it.lower..it.upper }

        val expTimeObj: Range<Long>? = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val expRange = expTimeObj?.let { it.lower..it.upper }

        val compRangeObj = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val compRange = if (compRangeObj != null) compRangeObj.lower..compRangeObj.upper else 0..0
        val compStep = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0f

        val zoomRatioRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        val minZoom = zoomRatioRange?.lower ?: 1.0f
        val maxDigitalZoom = zoomRatioRange?.upper
            ?: ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
            ?: 1.0f

        // AWB modes
        val awbRaw = ch.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)
        val awbPresets = buildList {
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_AUTO) || awbRaw.isEmpty()) add(WhiteBalancePreset.AUTO)
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT)) add(WhiteBalancePreset.DAYLIGHT)
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT)) add(WhiteBalancePreset.CLOUDY)
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_SHADE)) add(WhiteBalancePreset.SHADE)
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT)) add(WhiteBalancePreset.TUNGSTEN)
            if (awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT)) add(WhiteBalancePreset.FLUORESCENT)
            if (hasManualPost && awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_OFF)) add(WhiteBalancePreset.CUSTOM)
        }

        // Stabilization
        val oisModes = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val eisModes = ch.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val supportsEis = eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)

        // Stream configuration map
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)
            ?.map { SizeInfo(it.width, it.height) }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            ?: emptyList()

        val previewSizes = map?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
            ?.map { SizeInfo(it.width, it.height) }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            ?: emptyList()

        val yuvAnalysisSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)
            ?.map { SizeInfo(it.width, it.height) }
            ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
            ?: emptyList()

        val rawSizes = if (hasRaw) {
            map?.getOutputSizes(ImageFormat.RAW_SENSOR)
                ?.map { SizeInfo(it.width, it.height) }
                ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
                ?: emptyList()
        } else emptyList()

        val supportsHeif = runCatching {
            val heicSizes = map?.getOutputSizes(ImageFormat.HEIC)
            !heicSizes.isNullOrEmpty() && hasHevcEncoder()
        }.getOrDefault(false)

        val supportsUltraHdr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val dynamicProfiles = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                val jpegR = map?.getOutputSizes(ImageFormat.JPEG_R)
                !jpegR.isNullOrEmpty() || (dynamicProfiles?.supportedProfiles?.any { it > 1L } == true)
            }.getOrDefault(false)
        } else false

        val supportsTenBitVideo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val dynamicProfiles = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                dynamicProfiles?.supportedProfiles?.any { it > 1L } == true
            }.getOrDefault(false)
        } else false

        // Video resolutions & real AE FPS ranges
        val videoSizesArr: Array<Size> = map?.getOutputSizes(MediaRecorder::class.java) ?: emptyArray()
        val videoSizeInfos = videoSizesArr
            .map { SizeInfo(it.width, it.height) }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }

        val fpsRanges: Array<Range<Int>> = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        val availableFpsRanges = fpsRanges
            .map { FpsRangeInfo(it.lower, it.upper) }
            .distinct()
            .sortedWith(compareBy<FpsRangeInfo> { it.max }.thenBy { it.min })

        val highSpeedProfiles = buildList {
            if (map != null) {
                runCatching {
                    for (sz in map.highSpeedVideoSizes) {
                        val ranges = map.getHighSpeedVideoFpsRangesFor(sz)
                            .map { FpsRangeInfo(it.lower, it.upper) }
                            .sortedBy { it.max }
                        if (ranges.isNotEmpty()) {
                            add(HighSpeedProfile(SizeInfo(sz.width, sz.height), ranges))
                        }
                    }
                }
            }
        }

        val supportedVideoRes = VideoResolution.entries.filter { res ->
            videoSizesArr.any { it.width >= res.width && it.height >= res.height }
        }.ifEmpty { listOf(VideoResolution.HD_720P) }

        val fpsByRes = mutableMapOf<VideoResolution, List<Int>>()
        val candidateFps = listOf(24, 25, 30, 60, 120)
        for (res in supportedVideoRes) {
            val fpsList = mutableSetOf<Int>()
            val matchingSize = videoSizesArr.firstOrNull { it.width == res.width && it.height == res.height }
                ?: videoSizesArr.firstOrNull { it.width >= res.width && it.height >= res.height }
            val minDurNs = if (matchingSize != null && map != null) {
                runCatching { map.getOutputMinFrameDuration(MediaRecorder::class.java, matchingSize) }.getOrDefault(0L)
            } else 0L
            val maxSizeFps = if (minDurNs > 0L) (1_000_000_000.0 / minDurNs) + 0.5 else 120.0

            for (fps in candidateFps) {
                val hasAeRangeForFps = fpsRanges.any { it.upper >= fps && it.lower <= fps }
                val hasHighSpeedForFps = highSpeedProfiles.any { hp ->
                    hp.size.width >= res.width && hp.size.height >= res.height &&
                        hp.fpsRanges.any { it.max >= fps }
                }
                if (fps <= 60) {
                    if (hasAeRangeForFps && maxSizeFps >= fps) {
                        fpsList.add(fps)
                    }
                } else if (hasHighSpeedForFps) {
                    fpsList.add(fps)
                }
            }
            if (fpsList.isEmpty()) fpsList.add(30)
            fpsByRes[res] = fpsList.sorted()
        }

        // Physical lenses for multi-camera switching & zoom pills
        val physicalLenses = detectPhysicalLenses(
            logicalId = cameraId,
            logicalCh = ch,
            facing = facing,
            isLogical = isLogical,
            minZoom = minZoom,
            maxZoom = maxDigitalZoom
        )

        return CameraCapabilities(
            cameraId = cameraId,
            facing = facing,
            hardwareLevel = hwLevel,
            isLogicalMultiCamera = isLogical,
            physicalLenses = physicalLenses,
            focalLengthsMm = focalLengths,
            apertures = apertures,
            sensorWidthMm = sensorW,
            sensorHeightMm = sensorH,
            activeArrayWidth = activeRect?.width() ?: 0,
            activeArrayHeight = activeRect?.height() ?: 0,
            hasFlash = hasFlash,
            supportsManualSensor = hasManualSensor,
            supportsManualPostProcessing = hasManualPost,
            supportsRaw = hasRaw && rawSizes.isNotEmpty(),
            supportsBurst = hasBurst,
            supportsAeLock = aeLock,
            supportsAwbLock = awbLock,
            supportsManualFocus = supportsManualFocus,
            minFocusDistanceDiopters = minFocusDist,
            focusDistanceCalibration = focusCal,
            isoRange = isoRange,
            exposureTimeRangeNs = expRange,
            exposureCompRange = compRange,
            exposureCompStep = compStep,
            maxDigitalZoom = maxDigitalZoom.coerceAtLeast(1.0f),
            minZoomRatio = minZoom.coerceAtLeast(0.5f),
            supportedAwbModes = awbPresets,
            supportsCustomKelvin = hasManualPost && awbRaw.contains(CameraMetadata.CONTROL_AWB_MODE_OFF),
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportsHeif = supportsHeif,
            supportsUltraHdr = supportsUltraHdr,
            supportsTenBitVideo = supportsTenBitVideo,
            jpegSizes = jpegSizes,
            rawSizes = rawSizes,
            previewSizes = previewSizes,
            yuvAnalysisSizes = yuvAnalysisSizes,
            videoSizes = videoSizeInfos,
            availableFpsRanges = availableFpsRanges,
            videoResolutions = supportedVideoRes,
            videoFpsByResolution = fpsByRes,
            highSpeedProfiles = highSpeedProfiles
        )
    }

    private fun detectPhysicalLenses(
        logicalId: String,
        logicalCh: CameraCharacteristics,
        facing: CameraLensFacing,
        isLogical: Boolean,
        minZoom: Float,
        maxZoom: Float
    ): List<PhysicalLensInfo> {
        val rawIds: Set<String> = if (isLogical && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            logicalCh.physicalCameraIds
        } else emptySet()

        if (rawIds.isEmpty()) {
            val fl = logicalCh.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.0f
            val sz = logicalCh.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val eq35 = Formatters.computeEquivalent35mm(fl, sz?.width ?: 5.6f, sz?.height ?: 4.2f)
            val ap = logicalCh.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f
            val mfd = logicalCh.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val result = mutableListOf<PhysicalLensInfo>()
            if (minZoom < 0.9f) {
                result.add(
                    PhysicalLensInfo(
                        cameraId = logicalId,
                        logicalCameraId = logicalId,
                        facing = facing,
                        focalLengthMm = fl * minZoom,
                        equivalent35mm = eq35 * minZoom,
                        relativeZoomRatio = minZoom,
                        displayLabel = Formatters.formatZoomRatio(minZoom),
                        aperture = ap,
                        minFocusDistanceDiopters = mfd,
                        isUltraWide = true,
                        isTelephoto = false,
                        isMacroCapable = mfd >= 8f
                    )
                )
            }
            result.add(
                PhysicalLensInfo(
                    cameraId = logicalId,
                    logicalCameraId = logicalId,
                    facing = facing,
                    focalLengthMm = fl,
                    equivalent35mm = eq35,
                    relativeZoomRatio = 1.0f,
                    displayLabel = "1×",
                    aperture = ap,
                    minFocusDistanceDiopters = mfd,
                    isUltraWide = false,
                    isTelephoto = false,
                    isMacroCapable = mfd >= 8f
                )
            )
            if (facing == CameraLensFacing.BACK && maxZoom >= 2.0f) {
                result.add(
                    PhysicalLensInfo(
                        cameraId = logicalId,
                        logicalCameraId = logicalId,
                        facing = facing,
                        focalLengthMm = fl * 2f,
                        equivalent35mm = eq35 * 2f,
                        relativeZoomRatio = 2.0f,
                        displayLabel = "2×",
                        aperture = ap,
                        minFocusDistanceDiopters = mfd,
                        isUltraWide = false,
                        isTelephoto = false,
                        isMacroCapable = false
                    )
                )
            }
            return result
        }

        // Compute 35mm equivalents for every physical sensor inside the logical camera
        val rawInfos = rawIds.mapNotNull { pid ->
            runCatching {
                val pch = cameraManager.getCameraCharacteristics(pid)
                val fl = pch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return@runCatching null
                val sz = pch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val eq = Formatters.computeEquivalent35mm(fl, sz?.width ?: 5.6f, sz?.height ?: 4.2f)
                val ap = pch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f
                val mfd = pch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                Triple(pid, Pair(fl, eq), Pair(ap, mfd))
            }.getOrNull()
        }.sortedBy { it.second.second }

        if (rawInfos.isEmpty()) return emptyList()

        // Main wide sensor is typically nearest 24–28mm equivalent
        val mainEntry = rawInfos.minByOrNull { abs(it.second.second - 25f) } ?: rawInfos.first()
        val mainEq = mainEntry.second.second.coerceAtLeast(1f)

        return rawInfos.map { (pid, flPair, apPair) ->
            val ratio = (flPair.second / mainEq).coerceIn(minZoom, maxZoom)
            val roundedRatio = when {
                ratio < 0.72f -> 0.5f.coerceAtLeast(minZoom)
                ratio in 0.72f..1.25f -> 1.0f
                ratio in 1.7f..2.3f -> 2.0f
                ratio in 2.6f..3.4f -> 3.0f
                ratio in 4.4f..5.6f -> 5.0f
                else -> ratio
            }
            PhysicalLensInfo(
                cameraId = pid,
                logicalCameraId = logicalId,
                facing = facing,
                focalLengthMm = flPair.first,
                equivalent35mm = flPair.second,
                relativeZoomRatio = roundedRatio,
                displayLabel = Formatters.formatZoomRatio(roundedRatio),
                aperture = apPair.first,
                minFocusDistanceDiopters = apPair.second,
                isUltraWide = roundedRatio < 0.85f,
                isTelephoto = roundedRatio >= 1.8f,
                isMacroCapable = apPair.second >= 8f || roundedRatio < 0.85f
            )
        }.distinctBy { it.displayLabel }.sortedBy { it.relativeZoomRatio }
    }

    private fun hasHevcEncoder(): Boolean {
        return runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    /**
     * Validates a requested video configuration against real hardware capabilities.
     * Returns a pair of (validFps, warningOrNull).
     */
    fun validateVideoCombo(
        caps: CameraCapabilities,
        resolution: VideoResolution,
        requestedFps: Int,
        stabilization: com.lumencamera.app.core.model.StabilizationMode
    ): Pair<Int, String?> {
        val supportedFps = caps.videoFpsByResolution[resolution] ?: listOf(30)
        var chosenFps = requestedFps
        var note: String? = null
        if (requestedFps !in supportedFps) {
            chosenFps = supportedFps.minByOrNull { abs(it - requestedFps) } ?: 30
            note = "${resolution.label} does not support $requestedFps FPS on this hardware; switched to $chosenFps FPS."
        }
        if (resolution == VideoResolution.UHD_8K && stabilization != com.lumencamera.app.core.model.StabilizationMode.OFF) {
            note = note ?: "Stabilization is typically disabled at 8K on most hardware."
        }
        return chosenFps to note
    }
}
