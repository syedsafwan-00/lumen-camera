package com.lumencamera.app

import androidx.camera.extensions.ExtensionMode
import com.lumencamera.app.camera.capability.CameraConfigurationManager
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraHardwareLevel
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.ExtensionSupport
import com.lumencamera.app.core.model.FpsRangeInfo
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.SizeInfo
import com.lumencamera.app.core.model.StabilizationMode
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.model.WhiteBalancePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraConfigurationManagerTest {

    private fun buildCaps(
        hwLevel: CameraHardwareLevel = CameraHardwareLevel.FULL,
        fpsRanges: List<FpsRangeInfo> = listOf(FpsRangeInfo(15, 30), FpsRangeInfo(30, 30), FpsRangeInfo(30, 60)),
        videoRes: List<VideoResolution> = listOf(VideoResolution.HD_720P, VideoResolution.FHD_1080P, VideoResolution.UHD_4K),
        fpsByRes: Map<VideoResolution, List<Int>> = mapOf(
            VideoResolution.HD_720P to listOf(30, 60),
            VideoResolution.FHD_1080P to listOf(30, 60),
            VideoResolution.UHD_4K to listOf(30, 60)
        ),
        extensions: ExtensionSupport = ExtensionSupport(nightSupported = true, bokehSupported = true)
    ) = CameraCapabilities(
        cameraId = "0",
        facing = CameraLensFacing.BACK,
        hardwareLevel = hwLevel,
        isLogicalMultiCamera = true,
        physicalLenses = emptyList(),
        focalLengthsMm = listOf(4.5f),
        apertures = listOf(1.8f),
        sensorWidthMm = 6.4f,
        sensorHeightMm = 4.8f,
        activeArrayWidth = 4080,
        activeArrayHeight = 3072,
        hasFlash = true,
        supportsManualSensor = hwLevel.rank >= CameraHardwareLevel.FULL.rank,
        supportsManualPostProcessing = hwLevel.rank >= CameraHardwareLevel.FULL.rank,
        supportsRaw = hwLevel == CameraHardwareLevel.LEVEL_3 || hwLevel == CameraHardwareLevel.FULL,
        supportsBurst = true,
        supportsAeLock = true,
        supportsAwbLock = true,
        supportsManualFocus = true,
        minFocusDistanceDiopters = 10f,
        focusDistanceCalibration = "Calibrated",
        isoRange = 50..6400,
        exposureTimeRangeNs = 100_000L..10_000_000_000L,
        exposureCompRange = -6..6,
        exposureCompStep = 0.33f,
        maxDigitalZoom = 8f,
        minZoomRatio = 0.5f,
        supportedAwbModes = listOf(WhiteBalancePreset.AUTO, WhiteBalancePreset.CUSTOM),
        supportsCustomKelvin = true,
        supportsOis = true,
        supportsEis = true,
        supportsHeif = false,
        supportsUltraHdr = false,
        supportsTenBitVideo = false,
        jpegSizes = listOf(SizeInfo(4080, 3072), SizeInfo(3840, 2160), SizeInfo(1920, 1440)),
        rawSizes = listOf(SizeInfo(4080, 3072)),
        previewSizes = listOf(SizeInfo(640, 480), SizeInfo(1280, 720), SizeInfo(1440, 1080), SizeInfo(1920, 1080)),
        yuvAnalysisSizes = listOf(SizeInfo(640, 480), SizeInfo(1280, 720)),
        videoSizes = listOf(SizeInfo(3840, 2160), SizeInfo(1920, 1080), SizeInfo(1280, 720)),
        availableFpsRanges = fpsRanges,
        videoResolutions = videoRes,
        videoFpsByResolution = fpsByRes,
        highSpeedProfiles = emptyList(),
        extensions = extensions
    )

    @Test
    fun videoModeNeverIncludesImageAnalysisAndSupports4k60FallbackChain() {
        val caps = buildCaps()
        val chain = CameraConfigurationManager.buildFallbackChain(
            caps = caps,
            mode = CameraMode.VIDEO,
            aspectRatio = AspectRatioOption.RATIO_16_9,
            videoResolution = VideoResolution.UHD_4K,
            requestedVideoFps = 60,
            stabilization = StabilizationMode.EIS,
            hdrEnabled = false,
            photoFormat = PhotoFormat.JPEG,
            wantHistogramAnalysis = true // must STILL be excluded in video mode
        )
        assertTrue(chain.isNotEmpty())
        chain.forEach { cfg ->
            assertTrue(cfg.isVideoSession)
            assertFalse("Video must not bind ImageAnalysis", cfg.includeImageAnalysis)
        }
        assertEquals(VideoResolution.UHD_4K, chain.first().videoResolution)
        assertEquals(60, chain.first().videoFps)
        // Must have a non-stabilized fallback and a safe baseline
        assertTrue(chain.any { it.videoResolution == VideoResolution.UHD_4K && it.stabilization == StabilizationMode.OFF })
        assertTrue(chain.last().allowFallbackDefaultSizes)
    }

    @Test
    fun pickBestFpsRangeNeverInventsUnsupportedRange() {
        val ranges = listOf(FpsRangeInfo(15, 30), FpsRangeInfo(24, 60))
        val picked60 = CameraConfigurationManager.pickBestFpsRange(ranges, 60, preferFixed = true)
        assertEquals(FpsRangeInfo(24, 60), picked60)
        val picked30 = CameraConfigurationManager.pickBestFpsRange(ranges, 30, preferFixed = true)
        assertEquals(FpsRangeInfo(15, 30), picked30)
        assertNull(CameraConfigurationManager.pickBestFpsRange(emptyList(), 60, preferFixed = true))
    }

    @Test
    fun photoModeRespectsHardwareLevelAndExtensionsForAnalysis() {
        // LEGACY hardware never binds ImageAnalysis
        val legacyChain = CameraConfigurationManager.buildFallbackChain(
            caps = buildCaps(hwLevel = CameraHardwareLevel.LEGACY, extensions = ExtensionSupport()),
            mode = CameraMode.AUTO,
            aspectRatio = AspectRatioOption.RATIO_4_3,
            videoResolution = VideoResolution.FHD_1080P,
            requestedVideoFps = 30,
            stabilization = StabilizationMode.OFF,
            hdrEnabled = false,
            photoFormat = PhotoFormat.JPEG,
            wantHistogramAnalysis = true
        )
        assertFalse(legacyChain.first().includeImageAnalysis)

        // FULL hardware + histogram OFF => no unnecessary analysis stream
        val noHistChain = CameraConfigurationManager.buildFallbackChain(
            caps = buildCaps(hwLevel = CameraHardwareLevel.FULL, extensions = ExtensionSupport()),
            mode = CameraMode.AUTO,
            aspectRatio = AspectRatioOption.RATIO_4_3,
            videoResolution = VideoResolution.FHD_1080P,
            requestedVideoFps = 30,
            stabilization = StabilizationMode.OFF,
            hdrEnabled = false,
            photoFormat = PhotoFormat.JPEG,
            wantHistogramAnalysis = false
        )
        assertFalse(noHistChain.first().includeImageAnalysis)

        // FULL hardware + histogram ON => primary binds lightweight analysis, fallback drops it
        val histChain = CameraConfigurationManager.buildFallbackChain(
            caps = buildCaps(hwLevel = CameraHardwareLevel.FULL, extensions = ExtensionSupport()),
            mode = CameraMode.PRO,
            aspectRatio = AspectRatioOption.RATIO_4_3,
            videoResolution = VideoResolution.FHD_1080P,
            requestedVideoFps = 30,
            stabilization = StabilizationMode.OFF,
            hdrEnabled = false,
            photoFormat = PhotoFormat.JPEG,
            wantHistogramAnalysis = true
        )
        assertTrue(histChain.first().includeImageAnalysis)
        assertFalse(histChain[1].includeImageAnalysis)

        // Vendor extension NIGHT never binds ImageAnalysis
        val nightExtChain = CameraConfigurationManager.buildFallbackChain(
            caps = buildCaps(hwLevel = CameraHardwareLevel.FULL, extensions = ExtensionSupport(nightSupported = true)),
            mode = CameraMode.NIGHT,
            aspectRatio = AspectRatioOption.RATIO_4_3,
            videoResolution = VideoResolution.FHD_1080P,
            requestedVideoFps = 30,
            stabilization = StabilizationMode.OFF,
            hdrEnabled = false,
            photoFormat = PhotoFormat.JPEG,
            wantHistogramAnalysis = true
        )
        assertEquals(ExtensionMode.NIGHT, nightExtChain.first().extensionMode)
        assertFalse(nightExtChain.first().includeImageAnalysis)
    }

    @Test
    fun longShutterIsCappedForPreviewOnly() {
        val fast = 4_000_000L // 1/250s
        val slow = 2_000_000_000L // 2s
        assertEquals(fast, CameraConfigurationManager.resolvePreviewExposureNs(fast, 10_000_000_000L))
        assertEquals(
            CameraConfigurationManager.PREVIEW_MAX_SHUTTER_NS,
            CameraConfigurationManager.resolvePreviewExposureNs(slow, 10_000_000_000L)
        )
    }

    @Test
    fun picksCrispPreviewAndMaxSensorPhotoSizes() {
        val caps = buildCaps()
        val prev16x9 = CameraConfigurationManager.pickBestPreviewSize(caps, AspectRatioOption.RATIO_16_9, isVideo = true)
        assertNotNull(prev16x9)
        assertEquals(1920, prev16x9!!.width)
        assertEquals(1080, prev16x9.height)

        val prev4x3 = CameraConfigurationManager.pickBestPreviewSize(caps, AspectRatioOption.RATIO_4_3, isVideo = false)
        assertNotNull(prev4x3)
        assertEquals(1440, prev4x3!!.width)
        assertEquals(1080, prev4x3.height)

        val maxPhoto = CameraConfigurationManager.pickBestPhotoSize(caps, AspectRatioOption.FULL_SENSOR)
        assertEquals(SizeInfo(4080, 3072), maxPhoto)
    }
}
