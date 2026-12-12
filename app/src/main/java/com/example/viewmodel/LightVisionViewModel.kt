package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaActionSound
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.engine.AspectRatioMode
import com.example.engine.CameraFacing
import com.example.engine.CameraFeedController
import com.example.engine.CameraMode
import com.example.engine.CapturedMedia
import com.example.engine.FilmPreset
import com.example.engine.FlashMode
import com.example.engine.FocusPointState
import com.example.engine.HorizonSensorMonitor
import com.example.engine.LightVisionEngine
import com.example.engine.LightVisionUiState
import com.example.engine.MediaExporter
import com.example.engine.MediaType
import com.example.engine.ProDrawerTab
import com.example.engine.ProTuningConfig
import com.example.engine.ProcessedVideoRecorder
import com.example.engine.TimerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

class LightVisionViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = LightVisionEngine()
    private val cameraController = CameraFeedController(application)
    private val horizonMonitor = HorizonSensorMonitor(application)

    private val _uiState = MutableStateFlow(LightVisionUiState())
    val uiState: StateFlow<LightVisionUiState> = _uiState.asStateFlow()

    private val _liveFrame = MutableStateFlow<Bitmap?>(null)
    val liveFrame: StateFlow<Bitmap?> = _liveFrame.asStateFlow()

    private val _lastThumbBitmap = MutableStateFlow<Bitmap?>(null)
    val lastThumbBitmap: StateFlow<Bitmap?> = _lastThumbBitmap.asStateFlow()

    private val actionSound: MediaActionSound? by lazy {
        runCatching {
            MediaActionSound().apply {
                load(MediaActionSound.SHUTTER_CLICK)
                load(MediaActionSound.START_VIDEO_RECORDING)
                load(MediaActionSound.STOP_VIDEO_RECORDING)
            }
        }.getOrNull()
    }

    private var frameLoopJob: Job? = null
    private var recTimerJob: Job? = null
    private var countdownJob: Job? = null
    private var focusClearJob: Job? = null
    private var videoRecorder: ProcessedVideoRecorder? = null
    private var previewViewRef: PreviewView? = null

    @Volatile
    private var appliedHardwareZoom: Float = 1f

    @Volatile
    private var forceFallbackPreview: Boolean = false

    @Volatile
    private var isCameraStreaming: Boolean = false

    private var zebraTick: Int = 0
    private var fpsFrameCount: Int = 0
    private var fpsWindowStartMs: Long = System.currentTimeMillis()

    init {
        refreshGallery()
        startRenderLoop()
    }

    private fun playSound(soundType: Int) {
        if (_uiState.value.shutterSoundEnabled) {
            runCatching { actionSound?.play(soundType) }
        }
    }

    private fun refreshGallery() {
        viewModelScope.launch(Dispatchers.IO) {
            val items = MediaExporter.loadSavedCaptures(getApplication())
            val latest = items.firstOrNull()
            val thumb = latest?.takeIf { it.type == MediaType.IMAGE }?.let {
                BitmapFactory.decodeFile(it.file.absolutePath)
            }
            _uiState.update {
                it.copy(
                    galleryItems = items,
                    lastCapture = it.lastCapture ?: latest
                )
            }
            if (_lastThumbBitmap.value == null && thumb != null) {
                _lastThumbBitmap.value = thumb
            }
        }
    }

    fun onPermissionsUpdated(hasCamera: Boolean, hasAudio: Boolean) {
        _uiState.update {
            it.copy(
                hasCameraPermission = hasCamera,
                hasAudioPermission = hasAudio
            )
        }
        if (!hasCamera) {
            isCameraStreaming = false
            cameraController.unbind()
            _uiState.update { it.copy(usingFallback = true) }
        }
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        previewViewRef = previewView
        val state = _uiState.value
        if (!state.hasCameraPermission || forceFallbackPreview) {
            isCameraStreaming = false
            cameraController.unbind()
            _uiState.update { it.copy(usingFallback = true) }
            return
        }
        cameraController.bind(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            facing = state.facing,
            desiredZoom = state.zoom,
            flashMode = state.flashMode,
            proTuning = state.proTuning,
            onStreamingChanged = { streaming ->
                isCameraStreaming = streaming
                if (streaming) {
                    val currentZoom = _uiState.value.zoom
                    val hwZoom = cameraController.applyHardwareZoom(currentZoom)
                    appliedHardwareZoom = hwZoom
                    val remZoom = max(1f, currentZoom / max(1f, hwZoom))
                    _uiState.update {
                        it.copy(
                            usingFallback = false,
                            remainingDigitalZoom = remZoom
                        )
                    }
                }
            },
            onCameraUnavailable = {
                isCameraStreaming = false
                _uiState.update { it.copy(usingFallback = true, remainingDigitalZoom = it.zoom) }
            }
        )
    }

    private fun startRenderLoop() {
        if (frameLoopJob?.isActive == true) return
        frameLoopJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val useSim = forceFallbackPreview || !state.hasCameraPermission || !isCameraStreaming
                val remainingDigitalZoom = if (!useSim) {
                    max(1f, state.zoom / max(1f, appliedHardwareZoom))
                } else {
                    state.zoom
                }

                // Run PreviewView directly on GPU at 60fps whenever per-pixel CPU overlays
                // (Split, Peaking, Zebra, Video Recording) are not needed.
                val gpuNativeViewfinder = !useSim &&
                    !state.splitCompareEnabled &&
                    !state.focusPeakingEnabled &&
                    !state.zebraEnabled &&
                    !state.isRecording

                if (gpuNativeViewfinder) {
                    if (state.histogramEnabled) {
                        val tinyGrab = cameraController.grabPreviewBitmap(maxLongSide = 140, fullNativeResolution = false)
                        val hist = if (tinyGrab != null) {
                            withContext(Dispatchers.Default) { engine.computeHistogram(tinyGrab) }
                        } else {
                            state.lumaHistogram
                        }
                        _uiState.update {
                            it.copy(
                                usingFallback = false,
                                liveFps = 60,
                                lumaHistogram = hist,
                                remainingDigitalZoom = remainingDigitalZoom
                            )
                        }
                        delay(180L)
                    } else {
                        if (state.usingFallback || state.liveFps != 60 || state.remainingDigitalZoom != remainingDigitalZoom) {
                            _uiState.update {
                                it.copy(
                                    usingFallback = false,
                                    liveFps = 60,
                                    remainingDigitalZoom = remainingDigitalZoom
                                )
                            }
                        }
                        delay(90L)
                    }
                    continue
                }

                val previewGrab = if (!useSim) {
                    cameraController.grabPreviewBitmap(
                        maxLongSide = 960,
                        fullNativeResolution = remainingDigitalZoom > 1.15f
                    )
                } else {
                    null
                }

                if (!useSim && previewGrab == null) {
                    delay(33L)
                    continue
                }

                zebraTick = (zebraTick + 1) % 100
                val isFallbackFrame = previewGrab == null
                val targetLongSide = if (state.isRecording) 720 else 960

                val processed = withContext(Dispatchers.Default) {
                    if (previewGrab != null) {
                        engine.processFrame(
                            source = previewGrab,
                            zoom = remainingDigitalZoom,
                            mirrorHorizontal = false,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            maxLongSide = targetLongSide,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = false,
                            focusPeakingEnabled = state.focusPeakingEnabled,
                            zebraEnabled = state.zebraEnabled,
                            splitCompareEnabled = state.splitCompareEnabled,
                            splitRatio = state.splitRatio,
                            zebraPhase = zebraTick
                        )
                    } else {
                        val sim = engine.drawSim()
                        engine.processFrame(
                            source = sim,
                            zoom = state.zoom,
                            mirrorHorizontal = state.facing == CameraFacing.FRONT,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            maxLongSide = targetLongSide,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = true,
                            focusPeakingEnabled = state.focusPeakingEnabled,
                            zebraEnabled = state.zebraEnabled,
                            splitCompareEnabled = state.splitCompareEnabled,
                            splitRatio = state.splitRatio,
                            zebraPhase = zebraTick
                        )
                    }
                }

                fpsFrameCount++
                val now = System.currentTimeMillis()
                val elapsed = now - fpsWindowStartMs
                if (elapsed >= 1000L) {
                    val fps = ((fpsFrameCount * 1000L) / elapsed).toInt().coerceIn(1, 60)
                    fpsFrameCount = 0
                    fpsWindowStartMs = now
                    val hist = if (state.histogramEnabled) {
                        withContext(Dispatchers.Default) { engine.computeHistogram(processed) }
                    } else {
                        emptyList()
                    }
                    _uiState.update {
                        it.copy(
                            liveFps = fps,
                            lumaHistogram = hist,
                            usingFallback = isFallbackFrame,
                            remainingDigitalZoom = remainingDigitalZoom
                        )
                    }
                } else if (state.usingFallback != isFallbackFrame) {
                    _uiState.update {
                        it.copy(
                            usingFallback = isFallbackFrame,
                            remainingDigitalZoom = remainingDigitalZoom
                        )
                    }
                }

                _liveFrame.value = processed
                if (state.isRecording) {
                    val recBitmap = withContext(Dispatchers.Default) {
                        engine.cropToAspectRatio(processed, state.aspectRatio)
                    }
                    withContext(Dispatchers.Default) {
                        videoRecorder?.encodeFrame(recBitmap)
                    }
                }
                delay(33L)
            }
        }
    }

    fun toggleDemoPreviewFallback(lifecycleOwner: LifecycleOwner) {
        if (_uiState.value.isRecording) return
        forceFallbackPreview = !forceFallbackPreview
        val pv = previewViewRef
        if (forceFallbackPreview) {
            isCameraStreaming = false
            cameraController.unbind()
            _uiState.update { it.copy(usingFallback = true) }
        } else if (pv != null && _uiState.value.hasCameraPermission) {
            bindCamera(lifecycleOwner, pv)
        }
    }

    fun switchCamera(lifecycleOwner: LifecycleOwner) {
        if (_uiState.value.isRecording) return
        val nextFacing = if (_uiState.value.facing == CameraFacing.REAR) {
            CameraFacing.FRONT
        } else {
            CameraFacing.REAR
        }
        _uiState.update { it.copy(facing = nextFacing) }
        val pv = previewViewRef
        if (!forceFallbackPreview && _uiState.value.hasCameraPermission && pv != null) {
            bindCamera(lifecycleOwner, pv)
        }
    }

    fun setZoom(zoom: Float) {
        val clamped = zoom.coerceIn(1f, 100f)
        val hwZoom = if (!_uiState.value.usingFallback) {
            cameraController.applyHardwareZoom(clamped).also { appliedHardwareZoom = it }
        } else {
            1f
        }
        val remZoom = max(1f, clamped / max(1f, hwZoom))
        _uiState.update { it.copy(zoom = clamped, remainingDigitalZoom = remZoom) }
    }

    fun setMode(mode: CameraMode) {
        if (_uiState.value.isRecording) {
            stopRecording()
        }
        cancelCountdown()
        _uiState.update { it.copy(mode = mode) }
    }

    fun stepMode(delta: Int) {
        if (_uiState.value.isRecording) return
        val modes = CameraMode.entries
        val idx = modes.indexOf(_uiState.value.mode)
        val nextIdx = (idx + delta).coerceIn(0, modes.lastIndex)
        if (nextIdx != idx) {
            setMode(modes[nextIdx])
        }
    }

    fun toggleShutterSound() {
        _uiState.update { it.copy(shutterSoundEnabled = !it.shutterSoundEnabled) }
    }

    fun toggleLv() {
        _uiState.update { it.copy(lvEnabled = !it.lvEnabled) }
    }

    fun toggleGlow() {
        _uiState.update { it.copy(glowEnabled = !it.glowEnabled) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(gridEnabled = !it.gridEnabled) }
    }

    fun toggleStatusPill() {
        _uiState.update { it.copy(showStatusPill = !it.showStatusPill) }
    }

    fun cycleFlashMode() {
        val next = when (_uiState.value.flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.OFF
        }
        _uiState.update { it.copy(flashMode = next) }
        cameraController.applyTorch(next)
    }

    fun cycleTimerMode() {
        val next = when (_uiState.value.timerMode) {
            TimerMode.OFF -> TimerMode.THREE
            TimerMode.THREE -> TimerMode.TEN
            TimerMode.TEN -> TimerMode.OFF
        }
        _uiState.update { it.copy(timerMode = next) }
    }

    fun toggleZoomSlider() {
        _uiState.update { it.copy(showZoomSlider = !it.showZoomSlider) }
    }

    fun toggleProDrawer() {
        _uiState.update { it.copy(showProDrawer = !_uiState.value.showProDrawer) }
    }

    fun selectProTab(tab: ProDrawerTab) {
        _uiState.update { it.copy(selectedProTab = tab) }
    }

    fun onTapToFocus(xFraction: Float, yFraction: Float) {
        val now = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                focusPoint = FocusPointState(
                    xFraction = xFraction.coerceIn(0.05f, 0.95f),
                    yFraction = yFraction.coerceIn(0.08f, 0.88f),
                    timestampMs = now
                )
            )
        }
        if (!_uiState.value.usingFallback) {
            cameraController.triggerFocusAndMetering(xFraction, yFraction)
        }
        focusClearJob?.cancel()
        focusClearJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(focusPoint = null) }
        }
    }

    fun updateProTuning(transform: (ProTuningConfig) -> ProTuningConfig) {
        val updated = transform(_uiState.value.proTuning)
        _uiState.update { it.copy(proTuning = updated) }
        if (!_uiState.value.usingFallback) {
            cameraController.applyExposureCompensation(updated.evOffset)
            cameraController.applyCamera2ProControls(updated)
        }
    }

    fun resetProTuning() {
        updateProTuning { ProTuningConfig() }
        _uiState.update { it.copy(filmPreset = FilmPreset.NATURAL) }
    }

    fun setFilmPreset(preset: FilmPreset) {
        _uiState.update { it.copy(filmPreset = preset) }
    }

    fun setAspectRatio(aspectRatio: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatio = aspectRatio) }
    }

    fun toggleFocusPeaking() {
        _uiState.update { it.copy(focusPeakingEnabled = !it.focusPeakingEnabled) }
    }

    fun toggleZebra() {
        _uiState.update { it.copy(zebraEnabled = !it.zebraEnabled) }
    }

    fun toggleSplitCompare() {
        _uiState.update { it.copy(splitCompareEnabled = !it.splitCompareEnabled) }
    }

    fun setSplitRatio(ratio: Float) {
        _uiState.update { it.copy(splitRatio = ratio.coerceIn(0.08f, 0.92f)) }
    }

    fun toggleHistogram() {
        val next = !_uiState.value.histogramEnabled
        _uiState.update {
            it.copy(
                histogramEnabled = next,
                lumaHistogram = if (!next) emptyList() else it.lumaHistogram
            )
        }
    }

    fun toggleLevel() {
        val next = !_uiState.value.levelEnabled
        _uiState.update { it.copy(levelEnabled = next) }
        if (next) {
            horizonMonitor.start { deg ->
                _uiState.update { it.copy(rollDegrees = deg) }
            }
        } else {
            horizonMonitor.stop()
        }
    }

    fun toggleWatermark() {
        _uiState.update { it.copy(watermarkEnabled = !it.watermarkEnabled) }
    }

    fun toggleMic() {
        _uiState.update { it.copy(micEnabled = !it.micEnabled) }
    }

    fun onShutterClick() {
        val state = _uiState.value
        if (state.isRecording) {
            stopRecording()
            return
        }
        if (state.countdownSecondsRemaining > 0) {
            cancelCountdown()
            return
        }

        val delaySecs = state.timerMode.seconds
        if (delaySecs > 0) {
            countdownJob = viewModelScope.launch {
                for (s in delaySecs downTo 1) {
                    _uiState.update { it.copy(countdownSecondsRemaining = s) }
                    delay(1000L)
                }
                _uiState.update { it.copy(countdownSecondsRemaining = 0) }
                executeCaptureNow()
            }
        } else {
            executeCaptureNow()
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        _uiState.update { it.copy(countdownSecondsRemaining = 0) }
    }

    private fun executeCaptureNow() {
        if (_uiState.value.mode == CameraMode.VIDEO) {
            startRecording()
        } else {
            snapPhoto()
        }
    }

    fun snapPhoto() {
        val currentFrame = _liveFrame.value
        val state = _uiState.value
        _uiState.update { it.copy(shutterFlashTick = System.currentTimeMillis()) }
        playSound(MediaActionSound.SHUTTER_CLICK)

        viewModelScope.launch {
            val isNight = state.mode == CameraMode.NIGHT
            if (isNight) {
                _uiState.update { it.copy(isNightStacking = true) }
            }

            val remainingDigitalZoom = if (!state.usingFallback && isCameraStreaming) {
                max(1f, state.zoom / max(1f, appliedHardwareZoom))
            } else {
                state.zoom
            }

            var framesAlreadyCropped = false
            val rawFrames = mutableListOf<Bitmap>()

            if (!state.usingFallback && isCameraStreaming) {
                val fullResCount = if (isNight) 3 else 1
                withContext(Dispatchers.IO) {
                    repeat(fullResCount) { idx ->
                        val shot = cameraController.captureFullResBitmap(
                            remainingDigitalZoom = remainingDigitalZoom,
                            mirrorFront = state.facing == CameraFacing.FRONT,
                            maxOutputLongSide = 2048
                        )
                        if (shot != null) {
                            rawFrames.add(shot)
                        }
                        if (idx < fullResCount - 1) delay(35L)
                    }
                }
                if (rawFrames.isNotEmpty()) {
                    framesAlreadyCropped = true
                } else {
                    val burstCount = if (isNight) 4 else 1
                    repeat(burstCount) { idx ->
                        val grab = cameraController.grabPreviewBitmap(
                            maxLongSide = 1440,
                            fullNativeResolution = true
                        )
                        if (grab != null) {
                            rawFrames.add(grab)
                        }
                        if (idx < burstCount - 1) delay(40L)
                    }
                }
            }

            val captureBitmap = withContext(Dispatchers.Default) {
                val captureEngine = LightVisionEngine()

                val baseProcessed = if (rawFrames.isNotEmpty()) {
                    val stacked = if (rawFrames.size > 1) {
                        captureEngine.stackFrames(rawFrames)
                    } else {
                        rawFrames.first()
                    }
                    if (framesAlreadyCropped) {
                        captureEngine.applyLightVision(
                            srcBitmap = stacked,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = false,
                            digitalZoomFactor = remainingDigitalZoom
                        )
                    } else {
                        captureEngine.processFrame(
                            source = stacked,
                            zoom = remainingDigitalZoom,
                            mirrorHorizontal = false,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            maxLongSide = 1440,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = false
                        )
                    }
                } else {
                    val stackedSim = if (isNight) {
                        val sims = List(4) { captureEngine.drawSim().copy(Bitmap.Config.ARGB_8888, false) }
                        captureEngine.stackFrames(sims)
                    } else {
                        null
                    }
                    if (stackedSim != null) {
                        captureEngine.processFrame(
                            source = stackedSim,
                            zoom = state.zoom,
                            mirrorHorizontal = state.facing == CameraFacing.FRONT,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            maxLongSide = 960,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = true
                        )
                    } else {
                        currentFrame ?: captureEngine.processFrame(
                            source = captureEngine.drawSim(),
                            zoom = state.zoom,
                            mirrorHorizontal = state.facing == CameraFacing.FRONT,
                            mode = state.mode,
                            lvEnabled = state.lvEnabled,
                            glowEnabled = state.glowEnabled,
                            maxLongSide = 960,
                            preset = state.filmPreset,
                            proTuning = state.proTuning,
                            applySoftwareExposure = true
                        )
                    }
                }

                val cropped = captureEngine.cropToAspectRatio(baseProcessed, state.aspectRatio)
                if (state.watermarkEnabled) {
                    val zoomLbl = formatZoomLabel(state.zoom)
                    val isoLbl = state.proTuning.manualIso?.let { "ISO $it" } ?: "AUTO ISO"
                    captureEngine.applyWatermarkFrame(
                        bitmap = cropped,
                        modeLabel = state.mode.label,
                        zoomLabel = zoomLbl,
                        presetLabel = state.filmPreset.label,
                        isoLabel = isoLbl
                    )
                } else {
                    cropped
                }
            }

            val savedMedia = withContext(Dispatchers.IO) {
                val cached = MediaExporter.saveBitmapToCache(
                    context = getApplication(),
                    bitmap = captureBitmap,
                    modeLabel = state.mode.label,
                    zoomLabel = formatZoomLabel(state.zoom)
                )
                val galleryRes = MediaExporter.saveToGalleryWithUri(getApplication(), cached)
                val uri = galleryRes.getOrNull()?.second
                cached.copy(
                    savedToGallery = galleryRes.isSuccess,
                    savedUriString = uri?.toString()
                )
            }
            val updatedList = withContext(Dispatchers.IO) {
                MediaExporter.loadSavedCaptures(getApplication()).map { item ->
                    if (item.file.absolutePath == savedMedia.file.absolutePath) savedMedia else item
                }
            }
            _lastThumbBitmap.value = captureBitmap
            _uiState.update {
                it.copy(
                    isNightStacking = false,
                    lastCapture = savedMedia,
                    galleryItems = updatedList,
                    exportMessage = null
                )
            }
        }
    }

    private fun startRecording() {
        val state = _uiState.value
        val frame = _liveFrame.value
            ?: cameraController.grabPreviewBitmap(maxLongSide = 720, fullNativeResolution = false)
            ?: Bitmap.createBitmap(540, 720, Bitmap.Config.ARGB_8888)
        val croppedFrame = engine.cropToAspectRatio(frame, state.aspectRatio)
        val outFile = MediaExporter.createCaptureFile(getApplication(), "mp4")
        val recorder = ProcessedVideoRecorder(
            outputFile = outFile,
            rawWidth = croppedFrame.width,
            rawHeight = croppedFrame.height,
            fps = 30,
            recordAudio = state.micEnabled && state.hasAudioPermission
        )
        if (!recorder.start()) {
            snapPhoto()
            return
        }
        playSound(MediaActionSound.START_VIDEO_RECORDING)
        videoRecorder = recorder
        _lastThumbBitmap.value = croppedFrame
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingDurationSeconds = 0L
            )
        }
        val startMs = System.currentTimeMillis()
        recTimerJob?.cancel()
        recTimerJob = viewModelScope.launch {
            while (isActive) {
                val secs = (System.currentTimeMillis() - startMs) / 1000L
                _uiState.update { it.copy(recordingDurationSeconds = secs) }
                delay(500L)
            }
        }
    }

    private fun stopRecording() {
        recTimerJob?.cancel()
        recTimerJob = null
        val recorder = videoRecorder
        videoRecorder = null
        val state = _uiState.value
        _uiState.update { it.copy(isRecording = false) }
        playSound(MediaActionSound.STOP_VIDEO_RECORDING)

        if (recorder != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val recordedFile = recorder.stop()
                if (recordedFile != null) {
                    val cached = CapturedMedia(
                        file = recordedFile,
                        type = MediaType.VIDEO,
                        extension = "mp4",
                        timestampMs = System.currentTimeMillis(),
                        modeLabel = state.mode.label,
                        zoomLabel = formatZoomLabel(state.zoom)
                    )
                    val galleryRes = MediaExporter.saveToGalleryWithUri(getApplication(), cached)
                    val media = cached.copy(
                        savedToGallery = galleryRes.isSuccess,
                        savedUriString = galleryRes.getOrNull()?.second?.toString()
                    )
                    val updatedList = MediaExporter.loadSavedCaptures(getApplication()).map { item ->
                        if (item.file.absolutePath == media.file.absolutePath) media else item
                    }
                    _uiState.update {
                        it.copy(
                            lastCapture = media,
                            galleryItems = updatedList,
                            exportMessage = null
                        )
                    }
                }
            }
        }
    }

    fun openLastPreview() {
        if (_uiState.value.lastCapture != null || _uiState.value.galleryItems.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    showExportModal = true,
                    showGalleryGrid = it.lastCapture == null,
                    exportMessage = null
                )
            }
        }
    }

    fun toggleGalleryGrid() {
        _uiState.update { it.copy(showGalleryGrid = !it.showGalleryGrid) }
    }

    fun selectGalleryItem(media: CapturedMedia) {
        _uiState.update {
            it.copy(
                lastCapture = media,
                showGalleryGrid = false,
                exportMessage = null
            )
        }
        if (media.type == MediaType.IMAGE) {
            viewModelScope.launch(Dispatchers.IO) {
                val bmp = BitmapFactory.decodeFile(media.file.absolutePath)
                if (bmp != null) _lastThumbBitmap.value = bmp
            }
        }
    }

    fun deleteCapture(media: CapturedMedia) {
        viewModelScope.launch(Dispatchers.IO) {
            MediaExporter.deleteCapture(media)
            val updated = MediaExporter.loadSavedCaptures(getApplication())
            val nextSelected = updated.firstOrNull()
            val thumb = nextSelected?.takeIf { it.type == MediaType.IMAGE }?.let {
                BitmapFactory.decodeFile(it.file.absolutePath)
            }
            _lastThumbBitmap.value = thumb
            _uiState.update {
                it.copy(
                    galleryItems = updated,
                    lastCapture = nextSelected,
                    showExportModal = updated.isNotEmpty(),
                    exportMessage = null
                )
            }
        }
    }

    fun closeExportModal() {
        _uiState.update { it.copy(showExportModal = false, showGalleryGrid = false, exportMessage = null) }
    }

    fun exportLastCapture() {
        val media = _uiState.value.lastCapture ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                MediaExporter.saveToGallery(getApplication(), media)
            }
            result.onSuccess { filename ->
                _uiState.update { it.copy(exportMessage = "Saved $filename") }
            }.onFailure { err ->
                _uiState.update { it.copy(exportMessage = err.localizedMessage ?: "Export failed") }
            }
        }
    }

    fun shareLastCapture() {
        val media = _uiState.value.lastCapture ?: return
        MediaExporter.shareMedia(getApplication(), media)
    }

    fun openInSystemGallery() {
        val media = _uiState.value.lastCapture ?: return
        MediaExporter.openInSystemGallery(getApplication(), media)
    }

    override fun onCleared() {
        super.onCleared()
        frameLoopJob?.cancel()
        recTimerJob?.cancel()
        countdownJob?.cancel()
        focusClearJob?.cancel()
        horizonMonitor.stop()
        videoRecorder?.stop()
        runCatching { actionSound?.release() }
        cameraController.shutdown()
    }

    companion object {
        fun formatZoomLabel(zoom: Float): String {
            return if (zoom < 10f && (zoom * 10f).roundToInt() % 10 != 0) {
                "%.1fx".format(zoom)
            } else {
                "${zoom.roundToInt()}x"
            }
        }
    }
}
