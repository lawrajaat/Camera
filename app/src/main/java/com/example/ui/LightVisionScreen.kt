package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.engine.CameraMode
import com.example.engine.FilmPreset
import com.example.engine.LightVisionUiState
import com.example.ui.theme.AmberGold
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.viewmodel.LightVisionViewModel
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun LightVisionScreen(
    viewModel: LightVisionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val liveFrame by viewModel.liveFrame.collectAsStateWithLifecycle()
    val lastThumbBitmap by viewModel.lastThumbBitmap.collectAsStateWithLifecycle()
    val latestUiState by rememberUpdatedState(uiState)

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    var showShutterBlink by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.shutterFlashTick) {
        if (uiState.shutterFlashTick > 0L) {
            showShutterBlink = true
            delay(85L)
            showShutterBlink = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val camGranted = results[Manifest.permission.CAMERA]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val audioGranted = results[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        viewModel.onPermissionsUpdated(camGranted, audioGranted)
        if (camGranted) {
            viewModel.bindCamera(lifecycleOwner, previewView)
        }
    }

    LaunchedEffect(Unit) {
        val camGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val audioGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionsUpdated(camGranted, audioGranted)
        if (camGranted) {
            viewModel.bindCamera(lifecycleOwner, previewView)
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO
                )
            )
        }
    }

    val animatedDigitalZoom by animateFloatAsState(
        targetValue = uiState.remainingDigitalZoom.coerceIn(1f, 50f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "gpuDigitalZoom"
    )

    val gpuRenderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        remember(
            uiState.lvEnabled,
            uiState.mode,
            uiState.filmPreset,
            uiState.proTuning
        ) {
            buildGpuColorRenderEffect(uiState)
        }
    } else {
        null
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isLandscapeExpanded = maxWidth > 680.dp && maxWidth > maxHeight

        // Full-bleed live viewfinder with pinch-to-zoom, swipe-to-switch-mode, tap-to-focus & quick EV drag
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var panAccumX = 0f
                    var lastSwipeAtMs = 0L
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        val cur = latestUiState
                        if (abs(zoomChange - 1f) > 0.008f) {
                            viewModel.setZoom(cur.zoom * zoomChange)
                            panAccumX = 0f
                        } else if (!cur.splitCompareEnabled && !cur.showProDrawer) {
                            if (cur.focusPoint != null && abs(pan.y) > abs(pan.x) * 1.4f && abs(pan.y) > 2f) {
                                val deltaEv = -pan.y / 320f
                                viewModel.updateProTuning { cfg ->
                                    cfg.copy(evOffset = (cfg.evOffset + deltaEv).coerceIn(-2f, 2f))
                                }
                            } else {
                                panAccumX += pan.x
                                val now = System.currentTimeMillis()
                                if (abs(panAccumX) > 120f && (now - lastSwipeAtMs) > 360L) {
                                    lastSwipeAtMs = now
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.stepMode(if (panAccumX < 0f) 1 else -1)
                                    panAccumX = 0f
                                }
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        viewModel.onTapToFocus(offset.x / w, offset.y / h)
                    }
                }
        ) {
            val showNativePassthrough = !uiState.usingFallback &&
                uiState.hasCameraPermission &&
                !uiState.splitCompareEnabled &&
                !uiState.focusPeakingEnabled &&
                !uiState.zebraEnabled &&
                !uiState.isRecording

            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        clip = true
                        if (showNativePassthrough) {
                            scaleX = animatedDigitalZoom
                            scaleY = animatedDigitalZoom
                            if (gpuRenderEffect != null) {
                                renderEffect = gpuRenderEffect
                            }
                        } else {
                            scaleX = 1f
                            scaleY = 1f
                            renderEffect = null
                        }
                    }
            )

            val frame = liveFrame
            if (!showNativePassthrough && frame != null && !frame.isRecycled) {
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_live_viewfinder),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("live_canvas")
                )
            }

            if (showShutterBlink) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.85f))
                )
            }

            AspectRatioMaskOverlay(aspectRatio = uiState.aspectRatio)

            if (uiState.gridEnabled) {
                RuleOfThirdsGrid(modifier = Modifier.testTag("camera_grid"))
            }

            if (uiState.levelEnabled) {
                HorizonLevelOverlay(
                    rollDegrees = uiState.rollDegrees,
                    modifier = Modifier.testTag("horizon_level")
                )
            }

            if (uiState.splitCompareEnabled) {
                SplitCompareDivider(
                    splitRatio = uiState.splitRatio,
                    onSplitRatioChange = viewModel::setSplitRatio
                )
            }

            uiState.focusPoint?.let { fp ->
                FocusReticleOverlay(
                    focusPoint = fp,
                    evOffset = uiState.proTuning.evOffset
                )
            }

            // Center countdown or night stacking indicator
            if (uiState.countdownSecondsRemaining > 0 || uiState.isNightStacking) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, AmberGold),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = if (uiState.isNightStacking) {
                            "NIGHT STACKING..."
                        } else {
                            "${uiState.countdownSecondsRemaining}"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (uiState.isNightStacking) 14.sp else 44.sp,
                        color = AmberGold,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Black.copy(alpha = 0.25f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.40f),
                                Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
        }

        if (isLandscapeExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TopHudBar(
                        uiState = uiState,
                        onToggleLv = viewModel::toggleLv,
                        onToggleGlow = viewModel::toggleGlow,
                        onToggleGrid = viewModel::toggleGrid,
                        onToggleInfo = viewModel::toggleStatusPill,
                        onToggleSource = { viewModel.toggleDemoPreviewFallback(lifecycleOwner) },
                        onCycleFlash = viewModel::cycleFlashMode,
                        onCycleTimer = viewModel::cycleTimerMode,
                        onToggleProDrawer = viewModel::toggleProDrawer,
                        onRequestCameraPermission = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                            )
                        }
                    )

                    if (uiState.isRecording) {
                        RecordingTimerBadge(durationSeconds = uiState.recordingDurationSeconds)
                    } else {
                        Spacer(modifier = Modifier.height(1.dp))
                    }

                    ZoomControlDeck(
                        selectedZoom = uiState.zoom,
                        showSlider = uiState.showZoomSlider,
                        onSelectZoom = viewModel::setZoom,
                        onToggleSlider = viewModel::toggleZoomSlider
                    )
                }

                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxHeight()
                        .padding(start = 16.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedVisibility(visible = uiState.showProDrawer) {
                        ProControlsDrawer(
                            uiState = uiState,
                            onSelectTab = viewModel::selectProTab,
                            onUpdateTuning = viewModel::updateProTuning,
                            onResetTuning = viewModel::resetProTuning,
                            onSelectPreset = viewModel::setFilmPreset,
                            onSelectAspectRatio = viewModel::setAspectRatio,
                            onToggleFocusPeaking = viewModel::toggleFocusPeaking,
                            onToggleZebra = viewModel::toggleZebra,
                            onToggleSplitCompare = viewModel::toggleSplitCompare,
                            onToggleHistogram = viewModel::toggleHistogram,
                            onToggleLevel = viewModel::toggleLevel,
                            onToggleWatermark = viewModel::toggleWatermark,
                            onToggleMic = viewModel::toggleMic,
                            onToggleShutterSound = viewModel::toggleShutterSound,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                    ModeSelectorRow(
                        selectedMode = uiState.mode,
                        onSelectMode = { mode ->
                            if (mode == CameraMode.VIDEO && !uiState.hasAudioPermission) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                            viewModel.setMode(mode)
                        }
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    CaptureActionRow(
                        mode = uiState.mode,
                        isRecording = uiState.isRecording,
                        countdownSeconds = uiState.countdownSecondsRemaining,
                        galleryCount = uiState.galleryItems.size,
                        lastCapture = uiState.lastCapture,
                        lastThumbBitmap = lastThumbBitmap,
                        onOpenLastPreview = viewModel::openLastPreview,
                        onShutterClick = viewModel::onShutterClick,
                        onSwitchCamera = { viewModel.switchCamera(lifecycleOwner) }
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TopHudBar(
                        uiState = uiState,
                        onToggleLv = viewModel::toggleLv,
                        onToggleGlow = viewModel::toggleGlow,
                        onToggleGrid = viewModel::toggleGrid,
                        onToggleInfo = viewModel::toggleStatusPill,
                        onToggleSource = { viewModel.toggleDemoPreviewFallback(lifecycleOwner) },
                        onCycleFlash = viewModel::cycleFlashMode,
                        onCycleTimer = viewModel::cycleTimerMode,
                        onToggleProDrawer = viewModel::toggleProDrawer,
                        onRequestCameraPermission = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                            )
                        }
                    )

                    AnimatedVisibility(
                        visible = uiState.isRecording,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        RecordingTimerBadge(
                            durationSeconds = uiState.recordingDurationSeconds,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AnimatedVisibility(visible = uiState.showProDrawer) {
                        ProControlsDrawer(
                            uiState = uiState,
                            onSelectTab = viewModel::selectProTab,
                            onUpdateTuning = viewModel::updateProTuning,
                            onResetTuning = viewModel::resetProTuning,
                            onSelectPreset = viewModel::setFilmPreset,
                            onSelectAspectRatio = viewModel::setAspectRatio,
                            onToggleFocusPeaking = viewModel::toggleFocusPeaking,
                            onToggleZebra = viewModel::toggleZebra,
                            onToggleSplitCompare = viewModel::toggleSplitCompare,
                            onToggleHistogram = viewModel::toggleHistogram,
                            onToggleLevel = viewModel::toggleLevel,
                            onToggleWatermark = viewModel::toggleWatermark,
                            onToggleMic = viewModel::toggleMic,
                            onToggleShutterSound = viewModel::toggleShutterSound
                        )
                    }

                    ZoomControlDeck(
                        selectedZoom = uiState.zoom,
                        showSlider = uiState.showZoomSlider,
                        onSelectZoom = viewModel::setZoom,
                        onToggleSlider = viewModel::toggleZoomSlider
                    )

                    ModeSelectorRow(
                        selectedMode = uiState.mode,
                        onSelectMode = { mode ->
                            if (mode == CameraMode.VIDEO && !uiState.hasAudioPermission) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                            viewModel.setMode(mode)
                        }
                    )

                    CaptureActionRow(
                        mode = uiState.mode,
                        isRecording = uiState.isRecording,
                        countdownSeconds = uiState.countdownSecondsRemaining,
                        galleryCount = uiState.galleryItems.size,
                        lastCapture = uiState.lastCapture,
                        lastThumbBitmap = lastThumbBitmap,
                        onOpenLastPreview = viewModel::openLastPreview,
                        onShutterClick = viewModel::onShutterClick,
                        onSwitchCamera = { viewModel.switchCamera(lifecycleOwner) },
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.showExportModal,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            ExportPreviewModal(
                media = uiState.lastCapture,
                galleryItems = uiState.galleryItems,
                showGalleryGrid = uiState.showGalleryGrid,
                exportMessage = uiState.exportMessage,
                onClose = viewModel::closeExportModal,
                onToggleGalleryGrid = viewModel::toggleGalleryGrid,
                onSelectGalleryItem = viewModel::selectGalleryItem,
                onDeleteCapture = viewModel::deleteCapture,
                onExport = viewModel::exportLastCapture,
                onOpenSystemGallery = viewModel::openInSystemGallery,
                onShare = viewModel::shareLastCapture
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun buildGpuColorRenderEffect(uiState: LightVisionUiState): androidx.compose.ui.graphics.RenderEffect? {
    val tuning = uiState.proTuning
    val preset = uiState.filmPreset
    val lv = uiState.lvEnabled

    if (!lv && preset == FilmPreset.NATURAL && tuning.contrastOverride == null &&
        tuning.saturationOverride == null && tuning.kelvin == null
    ) {
        return null
    }

    val matrix = ColorMatrix()
    var sat = tuning.saturationOverride ?: when {
        !lv -> 1f
        uiState.mode == CameraMode.STREET -> 1.18f
        uiState.mode == CameraMode.PORTRAIT -> 1.08f
        else -> 1.14f
    }
    var contrast = if (lv) 1.08f else 1f
    tuning.contrastOverride?.let { c ->
        contrast = 0.78f + c * 0.55f
    }

    when (preset) {
        FilmPreset.VIVID -> {
            sat *= 1.18f
            contrast *= 1.08f
        }
        FilmPreset.MONO -> {
            sat = 0f
            contrast *= 1.12f
        }
        FilmPreset.NIGHT -> {
            contrast *= 0.96f
        }
        FilmPreset.WARM_FILM -> {
            sat *= 0.95f
        }
        FilmPreset.TEAL_ORANGE -> {
            sat *= 1.06f
            contrast *= 1.06f
        }
        FilmPreset.NATURAL -> Unit
    }

    val satMatrix = ColorMatrix().apply { setSaturation(sat.coerceIn(0f, 2f)) }
    matrix.postConcat(satMatrix)

    val translate = (-0.5f * contrast + 0.5f) * 255f
    val kelvinDelta = tuning.kelvin?.let { (it - 5500f) / 3000f } ?: 0f
    val rScale = (1f + kelvinDelta * 0.14f).coerceIn(0.8f, 1.25f)
    val bScale = (1f - kelvinDelta * 0.14f).coerceIn(0.8f, 1.25f)
    val gradeMatrix = ColorMatrix(
        floatArrayOf(
            contrast * rScale, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast * bScale, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    )
    matrix.postConcat(gradeMatrix)

    return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix)).asComposeRenderEffect()
}
