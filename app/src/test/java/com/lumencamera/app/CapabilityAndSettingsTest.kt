package com.lumencamera.app

import com.lumencamera.app.core.model.AppSettings
import com.lumencamera.app.core.model.CameraCapabilities
import com.lumencamera.app.core.model.CameraHardwareLevel
import com.lumencamera.app.core.model.CameraLensFacing
import com.lumencamera.app.core.model.CameraMode
import com.lumencamera.app.core.model.CameraPresetConfig
import com.lumencamera.app.core.model.PhotoFormat
import com.lumencamera.app.core.model.VideoResolution
import com.lumencamera.app.core.model.WhiteBalancePreset
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CapabilityAndSettingsTest {

    private fun limitedCaps() = CameraCapabilities(
        cameraId = "0",
        facing = CameraLensFacing.BACK,
        hardwareLevel = CameraHardwareLevel.LIMITED,
        isLogicalMultiCamera = false,
        physicalLenses = emptyList(),
        focalLengthsMm = listOf(4.2f),
        apertures = listOf(1.8f),
        sensorWidthMm = 5.6f,
        sensorHeightMm = 4.2f,
        activeArrayWidth = 4000,
        activeArrayHeight = 3000,
        hasFlash = true,
        supportsManualSensor = false,
        supportsManualPostProcessing = false,
        supportsRaw = false,
        supportsBurst = true,
        supportsAeLock = true,
        supportsAwbLock = true,
        supportsManualFocus = false,
        minFocusDistanceDiopters = 0f,
        focusDistanceCalibration = "Uncalibrated",
        isoRange = null,
        exposureTimeRangeNs = null,
        exposureCompRange = -6..6,
        exposureCompStep = 0.33f,
        maxDigitalZoom = 8f,
        minZoomRatio = 1f,
        supportedAwbModes = listOf(WhiteBalancePreset.AUTO),
        supportsCustomKelvin = false,
        supportsOis = false,
        supportsEis = true,
        supportsHeif = false,
        supportsUltraHdr = false,
        supportsTenBitVideo = false,
        jpegSizes = emptyList(),
        rawSizes = emptyList(),
        videoResolutions = listOf(VideoResolution.FHD_1080P),
        videoFpsByResolution = mapOf(VideoResolution.FHD_1080P to listOf(30)),
        highSpeedProfiles = emptyList()
    )

    @Test
    fun limitedHardwareReportsHonestReasons() {
        val caps = limitedCaps()
        assertFalse(caps.supportsFullPro)
        assertFalse(caps.supportsSlowMotion)
        assertNotNull(caps.supportedReasonFor("RAW"))
        assertNotNull(caps.supportedReasonFor("MANUAL_ISO"))
        assertNotNull(caps.supportedReasonFor("MANUAL_FOCUS"))
        assertNotNull(caps.supportedReasonFor("OIS"))
        assertNotNull(caps.supportedReasonFor("SLOW_MOTION"))
        assertNull(caps.supportedReasonFor("EIS"))
        assertNull(caps.supportedReasonFor("FLASH"))
    }

    @Test
    fun settingsAndPresetsSerializeCleanly() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val settings = AppSettings(
            defaultMode = CameraMode.PRO,
            photoFormat = PhotoFormat.RAW_PLUS_JPEG,
            showHistogram = true,
            showFocusPeaking = true,
            videoResolution = VideoResolution.UHD_4K,
            videoFps = 60
        )
        val encoded = json.encodeToString(settings)
        val decoded = json.decodeFromString<AppSettings>(encoded)
        assertEquals(settings, decoded)

        val preset = CameraPresetConfig(
            id = "p1",
            name = "Night Street",
            mode = CameraMode.PRO,
            iso = 1600,
            exposureTimeNs = 16_666_666L,
            whiteBalancePreset = WhiteBalancePreset.CUSTOM,
            customKelvin = 4200
        )
        val decodedPreset = json.decodeFromString<CameraPresetConfig>(json.encodeToString(preset))
        assertEquals(preset, decodedPreset)
    }
}
