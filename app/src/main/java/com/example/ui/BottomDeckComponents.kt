package com.example.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.CameraMode
import com.example.engine.CapturedMedia
import com.example.engine.MediaType
import com.example.ui.theme.AmberGold
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RoseRec
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.LightVisionViewModel
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

@Composable
fun ZoomControlDeck(
    selectedZoom: Float,
    showSlider: Boolean,
    onSelectZoom: (Float) -> Unit,
    onToggleSlider: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val zoomSteps = listOf(1, 2, 5, 10, 50, 100)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(visible = showSlider) {
            Surface(
                shape = RoundedCornerShape(50),
                color = GlassSurfaceElevated,
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = LightVisionViewModel.formatZoomLabel(selectedZoom),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = AmberGold
                    )
                    // Logarithmic slider 0f..1f mapped to 1x..100x for precision at low & high zoom
                    val sliderVal = (ln(selectedZoom.coerceIn(1f, 100f)) / ln(100f))
                    Slider(
                        value = sliderVal,
                        onValueChange = { t ->
                            val nextZoom = exp(t * ln(100f)).coerceIn(1f, 100f)
                            if (abs(nextZoom - selectedZoom) >= 0.3f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectZoom(nextZoom)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = AmberGold,
                            activeTrackColor = AmberGold,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("zoom_slider")
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = GlassSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                zoomSteps.forEach { zoomVal ->
                    val isSelected = abs(selectedZoom - zoomVal.toFloat()) < 0.4f
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) AmberGold else Color.Transparent,
                        label = "zoomBg"
                    )
                    val fgColor by animateColorAsState(
                        targetValue = if (isSelected) Color.Black else TextPrimary,
                        label = "zoomFg"
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(bgColor)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isSelected) {
                                    onToggleSlider()
                                } else {
                                    onSelectZoom(zoomVal.toFloat())
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 8.dp)
                            .testTag("zoom_pill_${zoomVal}x")
                    ) {
                        Text(
                            text = "${zoomVal}x",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = fgColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ModeSelectorRow(
    selectedMode: CameraMode,
    onSelectMode: (CameraMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(50),
        color = GlassSurface,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraMode.entries.forEach { mode ->
                val isSelected = mode == selectedMode
                val color by animateColorAsState(
                    targetValue = if (isSelected) AmberGold else TextPrimary.copy(alpha = 0.78f),
                    label = "modeColor"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMode(mode)
                        }
                        .padding(horizontal = 9.dp, vertical = 8.dp)
                        .testTag("mode_btn_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = mode.label,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp,
                        letterSpacing = 0.6.sp,
                        color = color
                    )
                }
            }
        }
    }
}

@Composable
fun CaptureActionRow(
    mode: CameraMode,
    isRecording: Boolean,
    countdownSeconds: Int,
    galleryCount: Int,
    lastCapture: CapturedMedia?,
    lastThumbBitmap: Bitmap?,
    onOpenLastPreview: () -> Unit,
    onShutterClick: () -> Unit,
    onSwitchCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val infiniteTransition = rememberInfiniteTransition(label = "shutterPulse")
    val recScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.86f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shutterScale"
    )

    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 34.dp else 62.dp,
        animationSpec = spring(),
        label = "shutterInnerSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 10.dp else 31.dp,
        animationSpec = spring(),
        label = "shutterInnerCorner"
    )
    val innerColor by animateColorAsState(
        targetValue = when {
            isRecording -> RoseRec
            mode == CameraMode.VIDEO -> RoseRec.copy(alpha = 0.92f)
            mode == CameraMode.NIGHT -> AmberGold
            else -> Color.White
        },
        label = "shutterInnerColor"
    )

    val thumbPop = remember { Animatable(1f) }
    LaunchedEffect(lastCapture?.timestampMs) {
        if (lastCapture != null) {
            thumbPop.snapTo(1.22f)
            thumbPop.animateTo(1f, animationSpec = spring(dampingRatio = 0.5f, stiffness = 420f))
        }
    }

    var flipAngle by remember { mutableFloatStateOf(0f) }
    val animatedFlip by animateFloatAsState(
        targetValue = flipAngle,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f),
        label = "camSwitchFlip"
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Gallery / Last capture thumbnail button (pops when saved directly to Gallery)
        Box(
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier.scale(thumbPop.value)
        ) {
            Surface(
                shape = CircleShape,
                color = GlassSurfaceElevated,
                border = BorderStroke(
                    2.dp,
                    if (lastCapture != null) AmberGold.copy(alpha = 0.8f) else GlassBorder
                ),
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = lastCapture != null || galleryCount > 0,
                        onClick = onOpenLastPreview
                    )
                    .testTag("btn_last_preview")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (lastCapture != null && lastThumbBitmap != null && !lastThumbBitmap.isRecycled) {
                        Image(
                            bitmap = lastThumbBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_last_preview),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (lastCapture.type == MediaType.VIDEO) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_last_preview),
                            tint = TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
            if (galleryCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = AmberGold,
                    modifier = Modifier.padding(1.dp)
                ) {
                    Text(
                        text = galleryCount.toString(),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        color = Color.Black,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }

        // Shutter button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .border(3.5.dp, Color.White, CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onShutterClick()
                }
                .testTag("btn_shutter")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(innerSize)
                    .scale(if (isRecording) recScale else 1f)
                    .clip(RoundedCornerShape(innerCorner))
                    .background(innerColor)
                    .testTag("shutter_inner")
            ) {
                if (countdownSeconds > 0) {
                    Text(
                        text = countdownSeconds.toString(),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = Color.Black
                    )
                }
            }
        }

        // Switch camera button
        Surface(
            shape = CircleShape,
            color = GlassSurfaceElevated,
            border = BorderStroke(1.dp, GlassBorder),
            modifier = Modifier
                .size(54.dp)
                .alpha(if (isRecording) 0.4f else 1f)
        ) {
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    flipAngle += 180f
                    onSwitchCamera()
                },
                enabled = !isRecording,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("btn_switch_cam")
            ) {
                Icon(
                    imageVector = Icons.Filled.Cameraswitch,
                    contentDescription = stringResource(R.string.cd_switch_camera),
                    tint = TextPrimary,
                    modifier = Modifier.graphicsLayer { rotationZ = animatedFlip }
                )
            }
        }
    }
}
