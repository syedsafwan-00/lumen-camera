package com.lumencamera.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    // Camera defaults
    val defaultMode: CameraMode = CameraMode.AUTO,
    val defaultLensFacing: CameraLensFacing = CameraLensFacing.BACK,
    val defaultAspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val defaultZoomRatio: Float = 1.0f,
    val defaultFlashMode: FlashModeOption = FlashModeOption.AUTO,
    val defaultFocusMode: FocusModeOption = FocusModeOption.CONTINUOUS,

    // Interface & visual tools
    val gridType: GridType = GridType.RULE_OF_THIRDS,
    val showHistogram: Boolean = false,
    val showLevelIndicator: Boolean = true,
    val showCameraInfo: Boolean = true,
    val showFocusPeaking: Boolean = false,
    val showZebraStripes: Boolean = false,
    val showHighlightClipping: Boolean = false,
    val showShadowClipping: Boolean = false,
    val hapticFeedback: Boolean = true,
    val shutterSound: Boolean = true,
    val volumeButtonShutter: Boolean = true,

    // Capture & formats
    val saveLocationMetadata: Boolean = false,
    val photoFormat: PhotoFormat = PhotoFormat.JPEG,
    val photoQuality: PhotoQuality = PhotoQuality.HIGH,
    val keepOriginalWithFilter: Boolean = true,
    val saveSubfolder: String = "DCIM/LumenCamera",

    // Video defaults
    val videoResolution: VideoResolution = VideoResolution.FHD_1080P,
    val videoFps: Int = 30,
    val videoBitratePreset: VideoBitratePreset = VideoBitratePreset.HIGH,
    val videoStabilization: StabilizationMode = StabilizationMode.EIS,
    val recordAudio: Boolean = true,
    val selectedAudioDeviceId: Int = -1
)

@Serializable
data class CameraPresetConfig(
    val id: String,
    val name: String,
    val mode: CameraMode = CameraMode.PRO,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val flashMode: FlashModeOption = FlashModeOption.OFF,
    val focusMode: FocusModeOption = FocusModeOption.CONTINUOUS,
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val exposureCompensationIndex: Int = 0,
    val whiteBalancePreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val customKelvin: Int = 5200,
    val filterPresetId: String = "natural",
    val gradingParams: ColorGradingParams = ColorGradingParams(),
    val photoFormat: PhotoFormat = PhotoFormat.JPEG,
    val createdAtMs: Long = 0L
)
