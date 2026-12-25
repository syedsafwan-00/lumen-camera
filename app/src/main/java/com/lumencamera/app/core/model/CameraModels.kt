package com.lumencamera.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CameraLensFacing {
    BACK, FRONT
}

@Serializable
enum class CameraHardwareLevel(val label: String, val rank: Int) {
    LEGACY("LEGACY", 0),
    EXTERNAL("EXTERNAL", 1),
    LIMITED("LIMITED", 2),
    FULL("FULL", 3),
    LEVEL_3("LEVEL 3", 4)
}

@Serializable
enum class CameraMode(val label: String, val shortLabel: String, val isVideo: Boolean = false) {
    AUTO("Auto", "AUTO"),
    PRO("Pro", "PRO"),
    PORTRAIT("Portrait", "PORT"),
    NIGHT("Night", "NIGHT"),
    MACRO("Macro", "MACRO"),
    PANORAMA("Panorama", "PANO"),
    VIDEO("Video", "VIDEO", isVideo = true),
    SLOW_MOTION("Slow Motion", "SLO-MO", isVideo = true),
    TIME_LAPSE("Time-Lapse", "LAPSE", isVideo = true)
}

@Serializable
enum class AspectRatioOption(val label: String, val ratioW: Int, val ratioH: Int) {
    RATIO_4_3("4:3", 4, 3),
    RATIO_16_9("16:9", 16, 9),
    RATIO_1_1("1:1", 1, 1),
    FULL_SENSOR("Full", 0, 0)
}

@Serializable
enum class FlashModeOption(val label: String) {
    AUTO("Auto"),
    ON("On"),
    OFF("Off"),
    TORCH("Torch")
}

@Serializable
enum class FocusModeOption(val label: String) {
    CONTINUOUS("AF-C"),
    SINGLE("AF-S"),
    MANUAL("MF")
}

@Serializable
enum class WhiteBalancePreset(val label: String, val kelvin: Int) {
    AUTO("Auto", 0),
    DAYLIGHT("Daylight", 5500),
    CLOUDY("Cloudy", 6500),
    SHADE("Shade", 7500),
    TUNGSTEN("Tungsten", 3200),
    FLUORESCENT("Fluorescent", 4000),
    CUSTOM("Kelvin", 5200)
}

@Serializable
enum class PhotoFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    JPEG_ULTRA_HDR("Ultra HDR", "jpg", "image/jpeg"),
    HEIF("HEIF", "heic", "image/heic"),
    RAW_DNG("RAW (DNG)", "dng", "image/x-adobe-dng"),
    RAW_PLUS_JPEG("RAW+JPEG", "dng", "image/x-adobe-dng")
}

@Serializable
enum class PhotoQuality(val label: String, val jpegQuality: Int) {
    STANDARD("Standard", 85),
    HIGH("High", 94),
    MAXIMUM("Maximum", 100)
}

@Serializable
enum class CaptureTimer(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    SEC_2(2, "2s"),
    SEC_5(5, "5s"),
    SEC_10(10, "10s")
}

@Serializable
enum class VideoResolution(val label: String, val width: Int, val height: Int) {
    HD_720P("720p", 1280, 720),
    FHD_1080P("1080p", 1920, 1080),
    UHD_4K("4K", 3840, 2160),
    UHD_8K("8K", 7680, 4320)
}

@Serializable
enum class VideoBitratePreset(val label: String, val mbpsMultiplier: Float) {
    STANDARD("Standard", 1.0f),
    HIGH("High", 1.5f),
    CINEMA("Cinema", 2.2f)
}

@Serializable
enum class StabilizationMode(val label: String) {
    OFF("Off"),
    EIS("EIS"),
    OIS("OIS"),
    HYBRID("Hybrid")
}

@Serializable
enum class GridType(val label: String) {
    NONE("Off"),
    RULE_OF_THIRDS("3×3"),
    GOLDEN_RATIO("Golden"),
    CROSSHAIR("Crosshair")
}

data class SizeInfo(val width: Int, val height: Int) {
    val megapixels: Float get() = (width.toLong() * height.toLong()) / 1_000_000f
    val aspectRatio: Float get() = if (height > 0) width.toFloat() / height else 4f / 3f
    override fun toString(): String = "${width}×${height}"
}

data class FpsRangeInfo(val min: Int, val max: Int) {
    override fun toString(): String = if (min == max) "$max FPS" else "$min–$max FPS"
}

data class HighSpeedProfile(
    val size: SizeInfo,
    val fpsRanges: List<FpsRangeInfo>
)

data class PhysicalLensInfo(
    val cameraId: String,
    val logicalCameraId: String,
    val facing: CameraLensFacing,
    val focalLengthMm: Float,
    val equivalent35mm: Float,
    val relativeZoomRatio: Float,
    val displayLabel: String, // e.g. "0.5×", "1×", "2×", "3×", "5×"
    val aperture: Float,
    val minFocusDistanceDiopters: Float,
    val isUltraWide: Boolean,
    val isTelephoto: Boolean,
    val isMacroCapable: Boolean
)

data class AudioInputInfo(
    val id: Int,
    val name: String,
    val typeLabel: String
)

data class ExtensionSupport(
    val bokehSupported: Boolean = false,
    val nightSupported: Boolean = false,
    val hdrSupported: Boolean = false,
    val autoSupported: Boolean = false,
    val faceRetouchSupported: Boolean = false
)

data class CameraCapabilities(
    val cameraId: String,
    val facing: CameraLensFacing,
    val hardwareLevel: CameraHardwareLevel,
    val isLogicalMultiCamera: Boolean,
    val physicalLenses: List<PhysicalLensInfo>,
    val focalLengthsMm: List<Float>,
    val apertures: List<Float>,
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val activeArrayWidth: Int,
    val activeArrayHeight: Int,
    val hasFlash: Boolean,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val supportsRaw: Boolean,
    val supportsBurst: Boolean,
    val supportsAeLock: Boolean,
    val supportsAwbLock: Boolean,
    val supportsManualFocus: Boolean,
    val minFocusDistanceDiopters: Float,
    val focusDistanceCalibration: String,
    val isoRange: IntRange?,
    val exposureTimeRangeNs: LongRange?,
    val exposureCompRange: IntRange,
    val exposureCompStep: Float,
    val maxDigitalZoom: Float,
    val minZoomRatio: Float,
    val supportedAwbModes: List<WhiteBalancePreset>,
    val supportsCustomKelvin: Boolean,
    val supportsOis: Boolean,
    val supportsEis: Boolean,
    val supportsHeif: Boolean,
    val supportsUltraHdr: Boolean,
    val supportsTenBitVideo: Boolean,
    val jpegSizes: List<SizeInfo>,
    val rawSizes: List<SizeInfo>,
    val previewSizes: List<SizeInfo> = emptyList(),
    val yuvAnalysisSizes: List<SizeInfo> = emptyList(),
    val videoSizes: List<SizeInfo> = emptyList(),
    val availableFpsRanges: List<FpsRangeInfo> = emptyList(),
    val videoResolutions: List<VideoResolution>,
    val videoFpsByResolution: Map<VideoResolution, List<Int>>,
    val highSpeedProfiles: List<HighSpeedProfile>,
    val extensions: ExtensionSupport = ExtensionSupport()
) {
    val maxPhotoSize: SizeInfo? get() = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
    val maxSensorSize: SizeInfo?
        get() = if (activeArrayWidth > 0 && activeArrayHeight > 0) {
            SizeInfo(activeArrayWidth, activeArrayHeight)
        } else maxPhotoSize
    val supportsFullPro: Boolean get() = supportsManualSensor && isoRange != null && exposureTimeRangeNs != null
    val supportsSlowMotion: Boolean get() = highSpeedProfiles.any { p -> p.fpsRanges.any { it.max >= 120 } }
    val supports4k60: Boolean get() = videoFpsByResolution[VideoResolution.UHD_4K]?.contains(60) == true
    val supportsAnalysisWithPhoto: Boolean
        get() = hardwareLevel.rank >= CameraHardwareLevel.LIMITED.rank &&
            (yuvAnalysisSizes.isEmpty() || yuvAnalysisSizes.any { it.width >= 640 && it.height >= 480 })
    val supportsSequentialNightStacking: Boolean
        get() = hardwareLevel != CameraHardwareLevel.LEGACY || maxPhotoSize != null
    val supportsMacroCloseFocus: Boolean get() =
        minFocusDistanceDiopters >= 8f || physicalLenses.any { it.isMacroCapable }
    val supportsHdr: Boolean get() = extensions.hdrSupported || supportsUltraHdr

    fun supportedReasonFor(feature: String): String? = when (feature) {
        "RAW" -> if (!supportsRaw) "Device sensor does not report RAW_SENSOR capability." else null
        "HEIF" -> if (!supportsHeif) "Device camera HAL does not advertise HEIC output." else null
        "ULTRA_HDR" -> if (!supportsUltraHdr) "Requires Android 14+ (API 34) and Ultra HDR hardware support." else null
        "MANUAL_ISO" -> if (!supportsManualSensor || isoRange == null) "Hardware level ${hardwareLevel.label} does not expose MANUAL_SENSOR capability." else null
        "MANUAL_SHUTTER" -> if (!supportsManualSensor || exposureTimeRangeNs == null) "Hardware level ${hardwareLevel.label} does not expose manual exposure time." else null
        "MANUAL_FOCUS" -> if (!supportsManualFocus) "Fixed-focus lens (minimum focus distance = 0)." else null
        "CUSTOM_KELVIN" -> if (!supportsCustomKelvin) "Camera HAL does not advertise MANUAL_POST_PROCESSING for custom WB gains." else null
        "OIS" -> if (!supportsOis) "No optical image stabilization hardware on this lens." else null
        "EIS" -> if (!supportsEis) "Electronic video stabilization not reported by HAL." else null
        "SLOW_MOTION" -> if (!supportsSlowMotion) "No 120+ FPS constrained high-speed video profiles detected." else null
        "PORTRAIT_DEPTH" -> if (!extensions.bokehSupported) "Vendor BOKEH depth extension unavailable; using software blur." else null
        "NIGHT_EXT" -> if (!extensions.nightSupported) "Vendor NIGHT extension unavailable; using multi-frame stacking." else null
        "FLASH" -> if (!hasFlash) "No flash unit on this camera." else null
        else -> null
    }
}

data class LiveTelemetry(
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val focusDistanceDiopters: Float? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val awbKelvinApprox: Int? = null,
    val aeState: String = "AUTO",
    val afState: String = "AUTO",
    val meanLuma: Float = 0.5f,
    val highlightClipPct: Float = 0f,
    val shadowClipPct: Float = 0f
)
