package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.AspectRatioMode
import com.example.engine.FilmPreset
import com.example.engine.LightVisionUiState
import com.example.engine.ProDrawerTab
import com.example.engine.ProTuningConfig
import com.example.ui.theme.AmberGold
import com.example.ui.theme.EmeraldBorder
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun ProControlsDrawer(
    uiState: LightVisionUiState,
    onSelectTab: (ProDrawerTab) -> Unit,
    onUpdateTuning: ((ProTuningConfig) -> ProTuningConfig) -> Unit,
    onResetTuning: () -> Unit,
    onSelectPreset: (FilmPreset) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onToggleFocusPeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLevel: () -> Unit,
    onToggleWatermark: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleShutterSound: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = GlassSurfaceElevated,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("pro_controls_drawer")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header tabs + Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProDrawerTab.entries.forEach { tab ->
                        val active = tab == uiState.selectedProTab
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (active) AmberGold else ObsidianBg.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, if (active) AmberGold else GlassBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onSelectTab(tab) }
                                .testTag("pro_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = tab.label,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = if (active) Color.Black else TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                TextButton(
                    onClick = onResetTuning,
                    modifier = Modifier.testTag("btn_pro_reset")
                ) {
                    Text(
                        text = "RESET",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = AmberGold
                    )
                }
            }

            when (uiState.selectedProTab) {
                ProDrawerTab.MANUAL -> ManualControlsSection(
                    tuning = uiState.proTuning,
                    onUpdateTuning = onUpdateTuning
                )
                ProDrawerTab.COLOR -> ColorTuningSection(
                    selectedPreset = uiState.filmPreset,
                    tuning = uiState.proTuning,
                    onSelectPreset = onSelectPreset,
                    onUpdateTuning = onUpdateTuning
                )
                ProDrawerTab.TOOLS -> ToolsSection(
                    uiState = uiState,
                    onSelectAspectRatio = onSelectAspectRatio,
                    onToggleFocusPeaking = onToggleFocusPeaking,
                    onToggleZebra = onToggleZebra,
                    onToggleSplitCompare = onToggleSplitCompare,
                    onToggleHistogram = onToggleHistogram,
                    onToggleLevel = onToggleLevel,
                    onToggleWatermark = onToggleWatermark,
                    onToggleMic = onToggleMic,
                    onToggleShutterSound = onToggleShutterSound,
                    onToggleStabilization = {
                        onUpdateTuning { it.copy(stabilizationEnabled = !it.stabilizationEnabled) }
                    }
                )
            }
        }
    }
}

@Composable
private fun ManualControlsSection(
    tuning: ProTuningConfig,
    onUpdateTuning: ((ProTuningConfig) -> ProTuningConfig) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // EV Compensation Slider
        LabeledSlider(
            label = "EV",
            valueText = "%+.1f".format(tuning.evOffset),
            value = tuning.evOffset,
            range = -2f..2f,
            onValueChange = { next ->
                val snapped = (next * 10f).roundToInt() / 10f
                if (snapped != tuning.evOffset) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdateTuning { it.copy(evOffset = snapped) }
                }
            }
        )

        // ISO Selector
        val isoSteps = listOf<Int?>(null, 100, 200, 400, 800, 1600, 3200)
        ChipSelectorRow(
            title = "ISO",
            items = isoSteps,
            selected = tuning.manualIso,
            labelOf = { it?.toString() ?: "AUTO" },
            onSelect = { iso ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdateTuning { it.copy(manualIso = iso) }
            }
        )

        // Shutter Speed Selector
        val shutterSteps = listOf<Int?>(null, 1000, 500, 250, 60, 15, 4)
        ChipSelectorRow(
            title = "SHUTTER",
            items = shutterSteps,
            selected = tuning.manualShutterDenom,
            labelOf = { it?.let { d -> "1/${d}s" } ?: "AUTO" },
            onSelect = { denom ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdateTuning { it.copy(manualShutterDenom = denom) }
            }
        )

        // White Balance Kelvin
        val kelvinSteps = listOf<Int?>(null, 3000, 4200, 5500, 6500, 7500)
        ChipSelectorRow(
            title = "WB",
            items = kelvinSteps,
            selected = tuning.kelvin,
            labelOf = { it?.let { k -> "${k}K" } ?: "AUTO" },
            onSelect = { k ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdateTuning { it.copy(kelvin = k) }
            }
        )
    }
}

@Composable
private fun ColorTuningSection(
    selectedPreset: FilmPreset,
    tuning: ProTuningConfig,
    onSelectPreset: (FilmPreset) -> Unit,
    onUpdateTuning: ((ProTuningConfig) -> ProTuningConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipSelectorRow(
            title = "PRESET",
            items = FilmPreset.entries,
            selected = selectedPreset,
            labelOf = { it.label },
            onSelect = onSelectPreset
        )

        LabeledSlider(
            label = "CONTRAST",
            valueText = tuning.contrastOverride?.let { "%.2f".format(it) } ?: "AUTO",
            value = tuning.contrastOverride ?: 0.54f,
            range = 0.1f..0.95f,
            onValueChange = { v -> onUpdateTuning { it.copy(contrastOverride = v) } }
        )

        LabeledSlider(
            label = "SATURATION",
            valueText = tuning.saturationOverride?.let { "%.2f".format(it) } ?: "AUTO",
            value = tuning.saturationOverride ?: 1.46f,
            range = 0.5f..2.1f,
            onValueChange = { v -> onUpdateTuning { it.copy(saturationOverride = v) } }
        )

        LabeledSlider(
            label = "BLOOM",
            valueText = tuning.bloomOverride?.let { "%.2f".format(it) } ?: "AUTO",
            value = tuning.bloomOverride ?: 0.42f,
            range = 0f..0.85f,
            onValueChange = { v -> onUpdateTuning { it.copy(bloomOverride = v) } }
        )

        LabeledSlider(
            label = "SHARP",
            valueText = tuning.sharpnessOverride?.let { "%.2f".format(it) } ?: "AUTO",
            value = tuning.sharpnessOverride ?: 0.92f,
            range = 0f..1.8f,
            onValueChange = { v -> onUpdateTuning { it.copy(sharpnessOverride = v) } }
        )
    }
}

@Composable
private fun ToolsSection(
    uiState: LightVisionUiState,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onToggleFocusPeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleSplitCompare: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLevel: () -> Unit,
    onToggleWatermark: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleShutterSound: () -> Unit,
    onToggleStabilization: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipSelectorRow(
            title = "FRAME",
            items = AspectRatioMode.entries,
            selected = uiState.aspectRatio,
            labelOf = { it.label },
            onSelect = onSelectAspectRatio
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolToggleChip("SOUND", uiState.shutterSoundEnabled, onToggleShutterSound, "tool_sound")
            ToolToggleChip("PEAKING", uiState.focusPeakingEnabled, onToggleFocusPeaking, "tool_peaking")
            ToolToggleChip("ZEBRA", uiState.zebraEnabled, onToggleZebra, "tool_zebra")
            ToolToggleChip("SPLIT", uiState.splitCompareEnabled, onToggleSplitCompare, "tool_split")
            ToolToggleChip("HISTOGRAM", uiState.histogramEnabled, onToggleHistogram, "tool_histogram")
            ToolToggleChip("LEVEL", uiState.levelEnabled, onToggleLevel, "tool_level")
            ToolToggleChip("WATERMARK", uiState.watermarkEnabled, onToggleWatermark, "tool_watermark")
            ToolToggleChip("EIS", uiState.proTuning.stabilizationEnabled, onToggleStabilization, "tool_eis")
            ToolToggleChip("MIC", uiState.micEnabled, onToggleMic, "tool_mic")
        }
    }
}

@Composable
private fun ToolToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) EmeraldSurface else ObsidianBg.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, if (active) EmeraldBorder else GlassBorder),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (active) EmeraldLive else TextSecondary
            )
        }
    }
}

@Composable
private fun <T> ChipSelectorRow(
    title: String,
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = TextSecondary,
            modifier = Modifier.padding(end = 2.dp)
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) AmberGold else ObsidianBg.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, if (isSelected) AmberGold else GlassBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(item) }
                ) {
                    Text(
                        text = labelOf(item),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = if (isSelected) Color.Black else TextPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.weight(0.24f)
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AmberGold,
                activeTrackColor = AmberGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f)
            ),
            modifier = Modifier.weight(0.58f)
        )
        Text(
            text = valueText,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = AmberGold,
            modifier = Modifier.weight(0.18f)
        )
    }
}
