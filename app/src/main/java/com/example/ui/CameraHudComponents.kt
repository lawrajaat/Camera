package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.AspectRatioMode
import com.example.engine.CameraFacing
import com.example.engine.FlashMode
import com.example.engine.FocusPointState
import com.example.engine.LightVisionUiState
import com.example.engine.TimerMode
import com.example.ui.theme.AmberGold
import com.example.ui.theme.EmeraldBorder
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RoseRec
import com.example.ui.theme.RoseSurface
import com.example.ui.theme.SkyGlow
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RuleOfThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val stroke = 1.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.28f)
        val w = size.width
        val h = size.height
        drawLine(lineColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = stroke)
    }
}

@Composable
fun AspectRatioMaskOverlay(
    aspectRatio: AspectRatioMode,
    modifier: Modifier = Modifier
) {
    val targetRatio = aspectRatio.ratioWidthOverHeight ?: return
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val screenRatio = w / h
        val maskColor = Color.Black.copy(alpha = 0.78f)
        val borderColor = Color.White.copy(alpha = 0.28f)
        if (screenRatio > targetRatio) {
            val cropW = h * targetRatio
            val barW = (w - cropW) / 2f
            drawRect(maskColor, Offset.Zero, Size(barW, h))
            drawRect(maskColor, Offset(w - barW, 0f), Size(barW, h))
            drawLine(borderColor, Offset(barW, 0f), Offset(barW, h), strokeWidth = 1.dp.toPx())
            drawLine(borderColor, Offset(w - barW, 0f), Offset(w - barW, h), strokeWidth = 1.dp.toPx())
        } else {
            val cropH = w / targetRatio
            val barH = (h - cropH) / 2f
            drawRect(maskColor, Offset.Zero, Size(w, barH))
            drawRect(maskColor, Offset(0f, h - barH), Size(w, barH))
            drawLine(borderColor, Offset(0f, barH), Offset(w, barH), strokeWidth = 1.dp.toPx())
            drawLine(borderColor, Offset(0f, h - barH), Offset(w, h - barH), strokeWidth = 1.dp.toPx())
        }
    }
}

@Composable
fun HorizonLevelOverlay(
    rollDegrees: Float,
    modifier: Modifier = Modifier
) {
    val isLevel = abs(rollDegrees) <= 1.2f
    val lineColor = if (isLevel) EmeraldLive else AmberGold.copy(alpha = 0.85f)
    Canvas(modifier = modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val span = 84.dp.toPx()
        val gap = 18.dp.toPx()
        val stroke = 2.dp.toPx()

        // Fixed center reference ticks
        drawLine(Color.White.copy(alpha = 0.45f), Offset(center.x - span - 14.dp.toPx(), center.y), Offset(center.x - span, center.y), strokeWidth = stroke)
        drawLine(Color.White.copy(alpha = 0.45f), Offset(center.x + span, center.y), Offset(center.x + span + 14.dp.toPx(), center.y), strokeWidth = stroke)

        rotate(degrees = -rollDegrees, pivot = center) {
            drawLine(lineColor, Offset(center.x - span, center.y), Offset(center.x - gap, center.y), strokeWidth = stroke)
            drawLine(lineColor, Offset(center.x + gap, center.y), Offset(center.x + span, center.y), strokeWidth = stroke)
            drawCircle(lineColor, radius = 3.dp.toPx(), center = center)
        }
    }
}

@Composable
fun FocusReticleOverlay(
    focusPoint: FocusPointState,
    evOffset: Float,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.55f),
        label = "focusReticleScale"
    )
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val px = maxWidth * focusPoint.xFraction
        val py = maxHeight * focusPoint.yFraction
        val density = LocalDensity.current
        val halfBox = 34.dp
        val offsetX = with(density) { (px - halfBox).roundToPx() }
        val offsetY = with(density) { (py - halfBox).roundToPx() }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX, offsetY) }
                .size(68.dp * scale)
                .border(1.8.dp, AmberGold, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(AmberGold)
            )
            if (abs(evOffset) > 0.05f) {
                Text(
                    text = "%+.1f EV".format(evOffset),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = AmberGold,
                    modifier = Modifier.offset(y = 44.dp)
                )
            }
        }
    }
}

@Composable
fun SplitCompareDivider(
    splitRatio: Float,
    onSplitRatioChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val totalWidthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val lineX = maxWidth * splitRatio

        Box(
            modifier = Modifier
                .offset(x = lineX - 24.dp)
                .width(48.dp)
                .fillMaxHeight()
                .pointerInput(totalWidthPx) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        onSplitRatioChange(splitRatio + dragAmount / totalWidthPx)
                    }
                }
                .testTag("split_compare_handle"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.85f))
            )
            Surface(
                shape = CircleShape,
                color = GlassSurface,
                border = BorderStroke(1.5.dp, AmberGold),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "⇄",
                        color = AmberGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Left / Right labels
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = GlassSurface,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Text(
                    text = "RAW",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = EmeraldSurface,
                border = BorderStroke(1.dp, EmeraldBorder)
            ) {
                Text(
                    text = "LV 100x",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldLive,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun LiveHistogramWidget(
    bins: List<Float>,
    modifier: Modifier = Modifier
) {
    if (bins.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = GlassSurface,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = modifier.testTag("histogram_widget")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "LUMA HIST",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary
            )
            Canvas(
                modifier = Modifier
                    .width(96.dp)
                    .height(34.dp)
            ) {
                val barW = size.width / bins.size.toFloat()
                bins.forEachIndexed { idx, value ->
                    val bh = (size.height * value).coerceAtLeast(2f)
                    val color = when {
                        idx < bins.size * 0.25 -> SkyGlow.copy(alpha = 0.85f)
                        idx > bins.size * 0.8 -> AmberGold.copy(alpha = 0.9f)
                        else -> Color.White.copy(alpha = 0.85f)
                    }
                    drawRect(
                        color = color,
                        topLeft = Offset(idx * barW, size.height - bh),
                        size = Size((barW - 1.dp.toPx()).coerceAtLeast(1f), bh)
                    )
                }
            }
        }
    }
}

@Composable
fun TopHudBar(
    uiState: LightVisionUiState,
    onToggleLv: () -> Unit,
    onToggleGlow: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleInfo: () -> Unit,
    onToggleSource: () -> Unit,
    onCycleFlash: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleProDrawer: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Primary row: Info + LV 100x on left, Flash + Timer + Pro Drawer on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HudIconCircle(
                    selected = uiState.showStatusPill,
                    onClick = onToggleInfo,
                    tag = "btn_info_toggle"
                ) {
                    Icon(
                        imageVector = if (uiState.showStatusPill) Icons.Filled.Info else Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.cd_toggle_info),
                        tint = if (uiState.showStatusPill) AmberGold else TextSecondary
                    )
                }

                LvTogglePill(
                    lvEnabled = uiState.lvEnabled,
                    onClick = onToggleLv
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HudIconCircle(
                    selected = uiState.flashMode != FlashMode.OFF,
                    onClick = onCycleFlash,
                    tag = "btn_flash_toggle"
                ) {
                    Icon(
                        imageVector = when (uiState.flashMode) {
                            FlashMode.OFF -> Icons.Filled.FlashOff
                            FlashMode.AUTO -> Icons.Filled.FlashAuto
                            FlashMode.TORCH -> Icons.Filled.FlashOn
                        },
                        contentDescription = stringResource(R.string.cd_toggle_flash),
                        tint = if (uiState.flashMode != FlashMode.OFF) AmberGold else TextSecondary
                    )
                }

                HudIconCircle(
                    selected = uiState.timerMode != TimerMode.OFF,
                    onClick = onCycleTimer,
                    tag = "btn_timer_toggle"
                ) {
                    if (uiState.timerMode == TimerMode.OFF) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = stringResource(R.string.cd_toggle_timer),
                            tint = TextSecondary
                        )
                    } else {
                        Text(
                            text = uiState.timerMode.label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = AmberGold
                        )
                    }
                }

                HudIconCircle(
                    selected = uiState.showProDrawer,
                    onClick = onToggleProDrawer,
                    tag = "btn_pro_toggle"
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = stringResource(R.string.cd_toggle_pro),
                        tint = if (uiState.showProDrawer) AmberGold else TextPrimary
                    )
                }
            }
        }

        // Secondary row: Telemetry status pill + Glow + Grid quick toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (uiState.showStatusPill) {
                val sourceName = when {
                    uiState.usingFallback -> stringResource(R.string.status_live_preview)
                    uiState.facing == CameraFacing.FRONT -> stringResource(R.string.status_live_front)
                    else -> stringResource(R.string.status_live_rear)
                }
                val isoStr = uiState.proTuning.manualIso?.let { "ISO$it" } ?: "AUTO"
                val evStr = "%+.1fEV".format(uiState.proTuning.evOffset)
                val telemetry = "$sourceName • ${uiState.liveFps}FPS • $isoStr • $evStr"

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = uiState.hasCameraPermission, onClick = onToggleSource)
                            .testTag("cam_status_pill")
                    ) {
                        Text(
                            text = telemetry,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    if (!uiState.hasCameraPermission) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = AmberGold.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onRequestCameraPermission)
                                .testTag("btn_enable_camera")
                        ) {
                            Text(
                                text = stringResource(R.string.btn_grant_camera),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 6.dp)
            ) {
                HudIconCircle(
                    selected = uiState.glowEnabled,
                    onClick = onToggleGlow,
                    tag = "btn_glow_toggle"
                ) {
                    Icon(
                        imageVector = if (uiState.glowEnabled) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome,
                        contentDescription = stringResource(R.string.cd_toggle_glow),
                        tint = if (uiState.glowEnabled) AmberGold else TextMuted
                    )
                }

                HudIconCircle(
                    selected = uiState.gridEnabled,
                    onClick = onToggleGrid,
                    tag = "btn_grid_toggle"
                ) {
                    Icon(
                        imageVector = if (uiState.gridEnabled) Icons.Filled.GridOn else Icons.Outlined.GridOn,
                        contentDescription = stringResource(R.string.cd_toggle_grid),
                        tint = if (uiState.gridEnabled) AmberGold else TextSecondary
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.histogramEnabled && uiState.lumaHistogram.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.End)
        ) {
            LiveHistogramWidget(bins = uiState.lumaHistogram)
        }
    }
}

@Composable
private fun HudIconCircle(
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = GlassSurface,
        border = BorderStroke(
            1.dp,
            if (selected) AmberGold.copy(alpha = 0.5f) else GlassBorder
        )
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(44.dp)
                .minimumInteractiveComponentSize()
                .testTag(tag),
            content = content
        )
    }
}

@Composable
private fun LvTogglePill(
    lvEnabled: Boolean,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "lvPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lvPulseAlpha"
    )

    Surface(
        shape = RoundedCornerShape(50),
        color = if (lvEnabled) EmeraldSurface else GlassSurface,
        border = BorderStroke(1.dp, if (lvEnabled) EmeraldBorder else GlassBorder),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag("btn_lv_toggle")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (lvEnabled) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(EmeraldLive)
                )
            }
            Text(
                text = if (lvEnabled) stringResource(R.string.lv_on) else stringResource(R.string.lv_off),
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (lvEnabled) EmeraldLive else TextSecondary
            )
        }
    }
}

@Composable
fun RecordingTimerBadge(
    durationSeconds: Long,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recPulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recDotAlpha"
    )
    val mins = durationSeconds / 60L
    val secs = durationSeconds % 60L
    val formatted = "%02d:%02d".format(mins, secs)

    Surface(
        shape = RoundedCornerShape(50),
        color = RoseSurface,
        border = BorderStroke(1.dp, RoseRec.copy(alpha = 0.7f)),
        modifier = modifier.testTag("rec_badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(RoseRec)
            )
            Text(
                text = "REC $formatted",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = TextPrimary,
                modifier = Modifier.testTag("rec_timer")
            )
        }
    }
}
