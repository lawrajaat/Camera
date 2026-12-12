package com.example.engine

import java.io.File

enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
    STREET("STREET"),
    NIGHT("NIGHT"),
    VIDEO("VIDEO")
}

enum class CameraFacing {
    REAR,
    FRONT
}

enum class MediaType {
    IMAGE,
    VIDEO
}

enum class FlashMode(val label: String) {
    OFF("OFF"),
    AUTO("AUTO"),
    TORCH("ON")
}

enum class TimerMode(val seconds: Int, val label: String) {
    OFF(0, "OFF"),
    THREE(3, "3s"),
    TEN(10, "10s")
}

enum class AspectRatioMode(val label: String, val ratioWidthOverHeight: Float?) {
    FULL("FULL", null),
    RATIO_4_3("4:3", 3f / 4f),
    RATIO_16_9("16:9", 9f / 16f),
    SQUARE_1_1("1:1", 1f),
    CINEMA_239("2.39:1", 1f / 2.39f)
}

enum class FilmPreset(val label: String) {
    NATURAL("NATURAL"),
    NIGHT("NIGHT"),
    VIVID("VIVID"),
    MONO("MONO"),
    WARM_FILM("WARM"),
    TEAL_ORANGE("CINEMA")
}

enum class ProDrawerTab(val label: String) {
    MANUAL("MANUAL"),
    COLOR("COLOR"),
    TOOLS("TOOLS")
}

data class ProTuningConfig(
    val evOffset: Float = 0f,                 // -2.0f .. +2.0f
    val manualIso: Int? = null,               // null = AUTO, else 100..3200
    val manualShutterDenom: Int? = null,      // null = AUTO, else e.g. 60 -> 1/60s
    val kelvin: Int? = null,                  // null = AUTO, else 2800..7500K
    val contrastOverride: Float? = null,      // null = mode default, else 0.0..1.0
    val saturationOverride: Float? = null,    // null = mode default, else 0.4..2.2
    val bloomOverride: Float? = null,         // null = default 0.42, else 0.0..0.9
    val sharpnessOverride: Float? = null,     // null = mode default, else 0.0..2.0
    val stabilizationEnabled: Boolean = true
)

data class FocusPointState(
    val xFraction: Float,
    val yFraction: Float,
    val timestampMs: Long
)

data class CapturedMedia(
    val file: File,
    val type: MediaType,
    val extension: String,
    val timestampMs: Long,
    val modeLabel: String = "PHOTO",
    val zoomLabel: String = "1x",
    val savedToGallery: Boolean = false,
    val savedUriString: String? = null
)

data class LightVisionUiState(
    val facing: CameraFacing = CameraFacing.REAR,
    val zoom: Float = 1f,
    val remainingDigitalZoom: Float = 1f,
    val mode: CameraMode = CameraMode.PHOTO,
    val lvEnabled: Boolean = true,
    val glowEnabled: Boolean = true,
    val gridEnabled: Boolean = false,
    val showStatusPill: Boolean = false,
    val shutterSoundEnabled: Boolean = true,
    val shutterFlashTick: Long = 0L,
    val usingFallback: Boolean = true,
    val hasCameraPermission: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val isRecording: Boolean = false,
    val recordingDurationSeconds: Long = 0L,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerMode: TimerMode = TimerMode.OFF,
    val countdownSecondsRemaining: Int = 0,
    val aspectRatio: AspectRatioMode = AspectRatioMode.FULL,
    val filmPreset: FilmPreset = FilmPreset.NATURAL,
    val proTuning: ProTuningConfig = ProTuningConfig(),
    val focusPeakingEnabled: Boolean = false,
    val zebraEnabled: Boolean = false,
    val splitCompareEnabled: Boolean = false,
    val splitRatio: Float = 0.5f,
    val histogramEnabled: Boolean = false,
    val levelEnabled: Boolean = false,
    val watermarkEnabled: Boolean = false,
    val micEnabled: Boolean = true,
    val showProDrawer: Boolean = false,
    val selectedProTab: ProDrawerTab = ProDrawerTab.MANUAL,
    val showZoomSlider: Boolean = false,
    val focusPoint: FocusPointState? = null,
    val liveFps: Int = 60,
    val rollDegrees: Float = 0f,
    val lumaHistogram: List<Float> = emptyList(),
    val isNightStacking: Boolean = false,
    val lastCapture: CapturedMedia? = null,
    val galleryItems: List<CapturedMedia> = emptyList(),
    val showExportModal: Boolean = false,
    val showGalleryGrid: Boolean = false,
    val exportMessage: String? = null
)
