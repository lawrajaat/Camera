package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.example.ui.theme.AmberGold
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.viewmodel.LightVisionViewModel

@Composable
fun LightVisionScreen(
    viewModel: LightVisionViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val liveFrame by viewModel.liveFrame.collectAsStateWithLifecycle()
    val lastThumbBitmap by viewModel.lastThumbBitmap.collectAsStateWithLifecycle()

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isLandscapeExpanded = maxWidth > 680.dp && maxWidth > maxHeight

        // Full-bleed live processed viewfinder with pinch-to-zoom and tap-to-focus
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (zoomChange != 1f) {
                            viewModel.setZoom(uiState.zoom * zoomChange)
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
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            val frame = liveFrame
            if (frame != null && !frame.isRecycled) {
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_live_viewfinder),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("live_canvas")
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
                    .height(176.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.80f),
                                Color.Black.copy(alpha = 0.35f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.45f),
                                Color.Black.copy(alpha = 0.90f)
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
                            onToggleMic = viewModel::toggleMic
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
                onShare = viewModel::shareLastCapture
            )
        }
    }
}
