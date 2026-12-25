package com.lumencamera.app.camera.capability

import androidx.camera.extensions.ExtensionMode
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraHardwareLevel
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.FpsRangeInfo
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.SizeInfo
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoResolution
import kotlin.math.abs

/**
 * Fully resolved, hardware-validated camera session configuration for one bind attempt.
 */
data class ResolvedStreamConfig(
    val label: String,
    val isVideoSession: Boolean,
    val extensionMode: Int,
    val includeImageAnalysis: Boolean,
    val previewSize: SizeInfo?,
    val captureSize: SizeInfo?,
    val analysisSize: SizeInfo?,
    val videoResolution: VideoResolution,
    val videoFps: Int,
    val targetFpsRange: FpsRangeInfo?,
    val stabilization: StabilizationMode,
    val useUltraHdr: Boolean,
    val allowFallbackDefaultSizes: Boolean = false
)

/**
 * Intelligent Camera Configuration Manager.
 *
 * Separates Photo, Pro, and Video stream topologies and produces an ordered
 * fallback chain respecting Camera2 guaranteed stream combination tables,
 * vendor extension constraints, supported preview/capture/video sizes, and
 * real hardware AE FPS ranges.
 */
object CameraConfigurationManager {

    /**
     * Longest exposure time permitted on the repeating live preview stream.
     * Prevents long-shutter still captures (e.g. 1/2s, 1s, 4s, 30s) from blowing out
     * the live viewfinder or freezing preview frame rate.
     */
    const val PREVIEW_MAX_SHUTTER_NS = 66_666_666L // 1/15s

    /**
     * Threshold above which live preview switches to safe capped shutter while still
     * capture retains the exact user-requested long shutter speed.
     */
    fun resolvePreviewExposureNs(requestedExposureNs: Long, maxHardwareNs: Long?): Long {
        val cap = maxHardwareNs?.coerceAtMost(PREVIEW_MAX_SHUTTER_NS) ?: PREVIEW_MAX_SHUTTER_NS
        return requestedExposureNs.coerceAtMost(cap)
    }

    /**
     * Selects the best REAL hardware AE FPS range from [availableRanges] that supports
     * [requestedFps]. Never fabricates an unsupported fixed Range(fps, fps).
     */
    fun pickBestFpsRange(
        availableRanges: List<FpsRangeInfo>,
        requestedFps: Int,
        preferFixed: Boolean
    ): FpsRangeInfo? {
        if (availableRanges.isEmpty()) return null

        // Exact fixed match (e.g. [30, 30], [60, 60], [24, 24])
        val exactFixed = availableRanges.firstOrNull { it.min == requestedFps && it.max == requestedFps }
        if (preferFixed && exactFixed != null) return exactFixed

        // Tightest range whose upper bound matches requestedFps (e.g. [15, 30] or [30, 60])
        val exactUpper = availableRanges
            .filter { it.max == requestedFps }
            .minByOrNull { abs(it.max - it.min) }
        if (exactUpper != null) return exactUpper

        // Any range containing requestedFps (e.g. [24, 60] for 30)
        val containing = availableRanges
            .filter { it.min <= requestedFps && it.max >= requestedFps }
            .minByOrNull { (it.max - requestedFps) + (requestedFps - it.min) }
        if (containing != null) return containing

        // Fallback: closest upper bound <= requestedFps (or lowest available)
        return availableRanges
            .filter { it.max <= requestedFps }
            .maxByOrNull { it.max }
            ?: availableRanges.minByOrNull { abs(it.max - requestedFps) }
    }

    /**
     * Selects the crispest preview size (targeting FHD 1080p for sharpness, never exceeding
     * 1920x1440 so we avoid GPU overdraw / bandwidth starvation on mobile HALs).
     */
    fun pickBestPreviewSize(
        caps: CameraCapabilities?,
        aspectRatio: AspectRatioOption,
        isVideo: Boolean
    ): SizeInfo? {
        val list = caps?.previewSizes.orEmpty()
        if (list.isEmpty()) return null

        val targetAspect = when {
            isVideo -> 16f / 9f
            aspectRatio == AspectRatioOption.RATIO_16_9 -> 16f / 9f
            aspectRatio == AspectRatioOption.RATIO_1_1 -> 4f / 3f
            else -> 4f / 3f
        }

        // Keep preview sharp (at least 1080p-ish if available) while staying within safe bandwidth
        val maxPixels = 1920L * 1440L
        val candidates = list.filter { sz ->
            val w = maxOf(sz.width, sz.height)
            val h = minOf(sz.width, sz.height)
            val pixels = w.toLong() * h.toLong()
            pixels in (960L * 540L)..maxPixels && w <= 1920 && h <= 1440
        }.ifEmpty { list.filter { maxOf(it.width, it.height) <= 1920 } }
            .ifEmpty { list }

        val aspectMatched = candidates.filter { sz ->
            val w = maxOf(sz.width, sz.height).toFloat()
            val h = minOf(sz.width, sz.height).coerceAtLeast(1).toFloat()
            abs((w / h) - targetAspect) < 0.08f
        }

        return (aspectMatched.ifEmpty { candidates })
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    /**
     * Selects the highest compatible still JPEG capture size matching the requested aspect ratio.
     * For FULL_SENSOR, picks the true maximum sensor output resolution.
     */
    fun pickBestPhotoSize(
        caps: CameraCapabilities?,
        aspectRatio: AspectRatioOption
    ): SizeInfo? {
        val list = caps?.jpegSizes.orEmpty()
        if (list.isEmpty()) return null
        if (aspectRatio == AspectRatioOption.FULL_SENSOR) {
            return list.maxByOrNull { it.width.toLong() * it.height.toLong() }
        }
        val targetAspect = when (aspectRatio) {
            AspectRatioOption.RATIO_16_9 -> 16f / 9f
            AspectRatioOption.RATIO_1_1 -> 4f / 3f // crop to 1:1 after capture to preserve max width
            else -> 4f / 3f
        }
        val matched = list.filter { sz ->
            val w = maxOf(sz.width, sz.height).toFloat()
            val h = minOf(sz.width, sz.height).coerceAtLeast(1).toFloat()
            abs((w / h) - targetAspect) < 0.08f
        }
        return (matched.ifEmpty { list }).maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    /**
     * Selects a lightweight, guaranteed-compatible YUV analysis size (<= 640x480)
     * for live histogram/clipping telemetry without hogging ISP bandwidth.
     */
    fun pickSafeAnalysisSize(caps: CameraCapabilities?): SizeInfo? {
        val list = caps?.yuvAnalysisSizes.orEmpty()
        if (list.isEmpty()) return SizeInfo(640, 480)
        return list.firstOrNull {
            maxOf(it.width, it.height) in 480..720 && minOf(it.width, it.height) in 320..540
        } ?: list.filter { maxOf(it.width, it.height) <= 1280 }
            .minByOrNull { abs(maxOf(it.width, it.height) - 640) }
            ?: SizeInfo(640, 480)
    }

    /**
     * Builds an ordered list of candidate stream configurations from highest quality
     * to guaranteed-safe baseline. LumenCameraEngine walks this list on failure so
     * the viewfinder never remains black or frozen.
     */
    fun buildFallbackChain(
        caps: CameraCapabilities?,
        mode: CameraMode,
        aspectRatio: AspectRatioOption,
        videoResolution: VideoResolution,
        requestedVideoFps: Int,
        stabilization: StabilizationMode,
        hdrEnabled: Boolean,
        photoFormat: PhotoFormat,
        wantHistogramAnalysis: Boolean
    ): List<ResolvedStreamConfig> {
        val chain = mutableListOf<ResolvedStreamConfig>()
        val isVideoSession = mode.isVideo && mode != CameraMode.TIME_LAPSE

        if (isVideoSession) {
            // VIDEO MODE: Strictly Preview + VideoCapture ONLY (never ImageAnalysis!)
            val supportedRes = caps?.videoResolutions?.ifEmpty { listOf(VideoResolution.HD_720P) }
                ?: listOf(VideoResolution.FHD_1080P, VideoResolution.HD_720P)
            val orderedRes = buildList {
                if (videoResolution in supportedRes) add(videoResolution)
                for (r in listOf(VideoResolution.UHD_4K, VideoResolution.FHD_1080P, VideoResolution.HD_720P)) {
                    if (r in supportedRes && r.width <= videoResolution.width && r !in this) add(r)
                }
                if (isEmpty()) add(supportedRes.first())
            }

            val previewBest = pickBestPreviewSize(caps, AspectRatioOption.RATIO_16_9, isVideo = true)
            val previewSafe = SizeInfo(1280, 720)

            for (res in orderedRes) {
                val supportedFps = caps?.videoFpsByResolution?.get(res) ?: listOf(30)
                val targetFps = if (requestedVideoFps in supportedFps) {
                    requestedVideoFps
                } else {
                    supportedFps.filter { it <= requestedVideoFps }.maxOrNull() ?: supportedFps.first()
                }
                val fpsRange = pickBestFpsRange(
                    availableRanges = caps?.availableFpsRanges.orEmpty(),
                    requestedFps = targetFps,
                    preferFixed = res != VideoResolution.UHD_4K || targetFps <= 60
                )

                val stabAllowed = when (stabilization) {
                    StabilizationMode.OIS -> caps?.supportsOis != false
                    StabilizationMode.EIS -> caps?.supportsEis != false
                    StabilizationMode.HYBRID -> caps?.supportsOis == true || caps?.supportsEis == true
                    StabilizationMode.OFF -> true
                }
                val effectiveStab = if (stabAllowed) stabilization else StabilizationMode.OFF

                // Attempt 1: Requested resolution + FPS + stabilization + crisp preview
                chain.add(
                    ResolvedStreamConfig(
                        label = "Video ${res.label}@${targetFps} (${effectiveStab.label})",
                        isVideoSession = true,
                        extensionMode = ExtensionMode.NONE,
                        includeImageAnalysis = false,
                        previewSize = previewBest,
                        captureSize = null,
                        analysisSize = null,
                        videoResolution = res,
                        videoFps = targetFps,
                        targetFpsRange = fpsRange,
                        stabilization = effectiveStab,
                        useUltraHdr = false
                    )
                )

                // Attempt 2: Same resolution/FPS without EIS/OIS (many HALs reject 4K60 + EIS)
                if (effectiveStab != StabilizationMode.OFF) {
                    chain.add(
                        ResolvedStreamConfig(
                            label = "Video ${res.label}@${targetFps} (No Stab)",
                            isVideoSession = true,
                            extensionMode = ExtensionMode.NONE,
                            includeImageAnalysis = false,
                            previewSize = previewBest,
                            captureSize = null,
                            analysisSize = null,
                            videoResolution = res,
                            videoFps = targetFps,
                            targetFpsRange = fpsRange,
                            stabilization = StabilizationMode.OFF,
                            useUltraHdr = false
                        )
                    )
                }

                // Attempt 3: Same resolution letting CameraX pick AE FPS range automatically
                if (fpsRange != null) {
                    chain.add(
                        ResolvedStreamConfig(
                            label = "Video ${res.label} (Auto FPS)",
                            isVideoSession = true,
                            extensionMode = ExtensionMode.NONE,
                            includeImageAnalysis = false,
                            previewSize = previewSafe,
                            captureSize = null,
                            analysisSize = null,
                            videoResolution = res,
                            videoFps = targetFps.coerceAtMost(30),
                            targetFpsRange = null,
                            stabilization = StabilizationMode.OFF,
                            useUltraHdr = false
                        )
                    )
                }
            }

            // Final safe video baseline: let CameraX negotiate default Preview + VideoCapture
            chain.add(
                ResolvedStreamConfig(
                    label = "Video Safe Baseline",
                    isVideoSession = true,
                    extensionMode = ExtensionMode.NONE,
                    includeImageAnalysis = false,
                    previewSize = null,
                    captureSize = null,
                    analysisSize = null,
                    videoResolution = VideoResolution.FHD_1080P.takeIf { it in supportedRes } ?: VideoResolution.HD_720P,
                    videoFps = 30,
                    targetFpsRange = null,
                    stabilization = StabilizationMode.OFF,
                    useUltraHdr = false,
                    allowFallbackDefaultSizes = true
                )
            )
            return chain.distinctBy {
                Triple(it.videoResolution, it.videoFps, Triple(it.stabilization, it.targetFpsRange, it.allowFallbackDefaultSizes))
            }
        }

        // PHOTO / PRO / PORTRAIT / NIGHT / MACRO / PANORAMA / TIME-LAPSE
        val desiredExtension = when {
            mode == CameraMode.PORTRAIT && caps?.extensions?.bokehSupported == true -> ExtensionMode.BOKEH
            mode == CameraMode.NIGHT && caps?.extensions?.nightSupported == true -> ExtensionMode.NIGHT
            hdrEnabled && caps?.extensions?.hdrSupported == true -> ExtensionMode.HDR
            else -> ExtensionMode.NONE
        }

        val wantUltraHdr = photoFormat == PhotoFormat.JPEG_ULTRA_HDR && caps?.supportsUltraHdr == true
        val bestPreview = pickBestPreviewSize(caps, aspectRatio, isVideo = false)
        val bestPhoto = pickBestPhotoSize(caps, aspectRatio)
        val safeAnalysis = pickSafeAnalysisSize(caps)

        val analysisAllowed = wantHistogramAnalysis &&
            desiredExtension == ExtensionMode.NONE &&
            mode != CameraMode.TIME_LAPSE &&
            mode != CameraMode.PANORAMA &&
            (caps == null || caps.supportsAnalysisWithPhoto)

        // 1. Primary optimal configuration (crisp preview + highest compatible photo + optional YUV analysis)
        chain.add(
            ResolvedStreamConfig(
                label = "${mode.label} Primary" + (if (desiredExtension != ExtensionMode.NONE) " (EXT)" else "") +
                    (if (analysisAllowed) " + Analysis" else ""),
                isVideoSession = false,
                extensionMode = desiredExtension,
                includeImageAnalysis = analysisAllowed,
                previewSize = bestPreview,
                captureSize = bestPhoto,
                analysisSize = if (analysisAllowed) safeAnalysis else null,
                videoResolution = videoResolution,
                videoFps = 30,
                targetFpsRange = null,
                stabilization = if (caps?.supportsOis == true) StabilizationMode.OIS else StabilizationMode.OFF,
                useUltraHdr = wantUltraHdr
            )
        )

        // 2. Drop ImageAnalysis first if it was included (Preview + ImageCapture is universally supported)
        if (analysisAllowed) {
            chain.add(
                ResolvedStreamConfig(
                    label = "${mode.label} (Preview + Capture)",
                    isVideoSession = false,
                    extensionMode = desiredExtension,
                    includeImageAnalysis = false,
                    previewSize = bestPreview,
                    captureSize = bestPhoto,
                    analysisSize = null,
                    videoResolution = videoResolution,
                    videoFps = 30,
                    targetFpsRange = null,
                    stabilization = if (caps?.supportsOis == true) StabilizationMode.OIS else StabilizationMode.OFF,
                    useUltraHdr = wantUltraHdr
                )
            )
        }

        // 3. Drop Ultra HDR if enabled (some HALs fail JPEG_R combined with custom preview sizes)
        if (wantUltraHdr) {
            chain.add(
                ResolvedStreamConfig(
                    label = "${mode.label} (Standard JPEG)",
                    isVideoSession = false,
                    extensionMode = desiredExtension,
                    includeImageAnalysis = false,
                    previewSize = bestPreview,
                    captureSize = bestPhoto,
                    analysisSize = null,
                    videoResolution = videoResolution,
                    videoFps = 30,
                    targetFpsRange = null,
                    stabilization = StabilizationMode.OFF,
                    useUltraHdr = false
                )
            )
        }

        // 4. Drop vendor Extension if it failed to bind alongside desired resolutions
        if (desiredExtension != ExtensionMode.NONE) {
            chain.add(
                ResolvedStreamConfig(
                    label = "${mode.label} (No Extension)",
                    isVideoSession = false,
                    extensionMode = ExtensionMode.NONE,
                    includeImageAnalysis = false,
                    previewSize = bestPreview,
                    captureSize = bestPhoto,
                    analysisSize = null,
                    videoResolution = videoResolution,
                    videoFps = 30,
                    targetFpsRange = null,
                    stabilization = StabilizationMode.OFF,
                    useUltraHdr = false
                )
            )
        }

        // 5. Guaranteed CameraX baseline letting CameraX negotiate optimal compatible sizes
        chain.add(
            ResolvedStreamConfig(
                label = "${mode.label} Safe Baseline",
                isVideoSession = false,
                extensionMode = ExtensionMode.NONE,
                includeImageAnalysis = false,
                previewSize = null,
                captureSize = null,
                analysisSize = null,
                videoResolution = videoResolution,
                videoFps = 30,
                targetFpsRange = null,
                stabilization = StabilizationMode.OFF,
                useUltraHdr = false,
                allowFallbackDefaultSizes = true
            )
        )

        return chain.distinctBy {
            listOf(
                it.extensionMode,
                it.includeImageAnalysis,
                it.useUltraHdr,
                it.allowFallbackDefaultSizes
            )
        }
    }

    /**
     * Human-readable note for hardware level stream limitations.
     */
    fun hardwareStreamNote(caps: CameraCapabilities?): String? {
        if (caps == null) return null
        return when (caps.hardwareLevel) {
            CameraHardwareLevel.LEGACY ->
                "LEGACY hardware: histogram analysis disabled to preserve reliable Preview + Photo/Video streams."
            else -> null
        }
    }
}
