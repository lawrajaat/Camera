package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.engine.AspectRatioMode
import com.example.engine.CameraMode
import com.example.engine.FilmPreset
import com.example.engine.LightVisionEngine
import com.example.engine.MediaExporter
import com.example.engine.ProTuningConfig
import com.example.ui.LightVisionScreen
import com.example.ui.theme.LightVisionTheme
import com.example.viewmodel.LightVisionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("LightVision", appName)
    }

    @Test
    fun `lightVision engine processes all modes and film presets cleanly`() {
        val engine = LightVisionEngine()
        val sim = engine.drawSim()
        assertEquals(640, sim.width)
        assertEquals(800, sim.height)

        for (mode in CameraMode.entries) {
            for (preset in FilmPreset.entries) {
                val processed = engine.processFrame(
                    source = sim,
                    zoom = 12.5f,
                    mirrorHorizontal = true,
                    mode = mode,
                    lvEnabled = true,
                    glowEnabled = true,
                    maxLongSide = 320,
                    preset = preset,
                    proTuning = ProTuningConfig(evOffset = 0.5f, kelvin = 6200),
                    applySoftwareExposure = true,
                    focusPeakingEnabled = true,
                    zebraEnabled = true,
                    splitCompareEnabled = true,
                    splitRatio = 0.5f,
                    zebraPhase = 2
                )
                assertTrue(processed.width <= 320 && processed.height <= 320)
                assertEquals(Bitmap.Config.ARGB_8888, processed.config)
            }
        }
    }

    @Test
    fun `lightVision bypass, histogram, stacking, aspect crop, and watermark work`() {
        val engine = LightVisionEngine()
        val src = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(110, 140, 170))
        }
        val bypassed = engine.applyLightVision(
            srcBitmap = src,
            mode = CameraMode.PHOTO,
            lvEnabled = false,
            glowEnabled = true
        )
        assertEquals(src.getPixel(60, 80), bypassed.getPixel(60, 80))

        val enhanced = engine.applyLightVision(
            srcBitmap = src,
            mode = CameraMode.STREET,
            lvEnabled = true,
            glowEnabled = true
        )
        assertNotEquals(src.getPixel(60, 80), enhanced.getPixel(60, 80))

        val hist = engine.computeHistogram(enhanced, bins = 24)
        assertEquals(24, hist.size)
        assertTrue(hist.all { it in 0f..1f })

        val stacked = engine.stackFrames(listOf(src, src, src))
        assertEquals(src.width, stacked.width)
        assertEquals(src.height, stacked.height)

        val square = engine.cropToAspectRatio(src, AspectRatioMode.SQUARE_1_1)
        assertEquals(square.width, square.height)

        val cinema = engine.cropToAspectRatio(src, AspectRatioMode.CINEMA_239)
        assertTrue(abs((cinema.width.toFloat() / cinema.height.toFloat()) - (1f / 2.39f)) < 0.05f)

        val watermarked = engine.applyWatermarkFrame(square, "NIGHT", "10x", "WARM", "ISO 800")
        assertTrue(watermarked.height > square.height)
    }

    @Test
    fun `mediaExporter saves, lists, and deletes studio captures`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val saved = MediaExporter.saveBitmapToCache(context, bmp, "NIGHT", "50x")
        assertTrue(saved.file.exists())

        val listed = MediaExporter.loadSavedCaptures(context)
        assertTrue(listed.any { it.file.absolutePath == saved.file.absolutePath })

        assertTrue(MediaExporter.deleteCapture(saved))
        assertFalse(saved.file.exists())
    }

    @Test
    fun `compose ui renders pro hud, opens pro drawer, toggles tools, and captures photo`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LightVisionViewModel(app)

        composeRule.setContent {
            LightVisionTheme {
                LightVisionScreen(viewModel = vm)
            }
        }

        composeRule.onNodeWithTag("btn_lv_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_pro_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flash_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_timer_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("mode_btn_night").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("zoom_pill_100x").assertIsDisplayed().performClick()

        composeRule.onNodeWithTag("btn_pro_toggle").performClick()
        composeRule.onNodeWithTag("pro_controls_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("pro_tab_color").performClick()
        composeRule.onNodeWithTag("pro_tab_tools").performClick()
        composeRule.onNodeWithTag("tool_peaking").performClick()
        composeRule.onNodeWithTag("tool_zebra").performClick()
        composeRule.onNodeWithTag("tool_split").performClick()
        composeRule.onNodeWithTag("tool_histogram").performClick()
        composeRule.onNodeWithTag("tool_level").performClick()
        composeRule.onNodeWithTag("tool_watermark").performClick()

        composeRule.onNodeWithTag("tool_sound").performClick()
        composeRule.onNodeWithTag("btn_pro_toggle").performClick()
        composeRule.onNodeWithTag("btn_shutter").performClick()
        composeRule.waitUntil(timeoutMillis = 10000L) {
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            vm.uiState.value.lastCapture != null && !vm.uiState.value.isNightStacking
        }
        // Real camera feel: viewfinder stays ready (no blocking modal on snap),
        // and tapping bottom-left thumbnail opens the gallery viewer.
        assertFalse(vm.uiState.value.showExportModal)
        composeRule.onNodeWithTag("btn_last_preview").performClick()
        composeRule.onNodeWithTag("export_modal").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_close_modal").performClick()
    }

    @Test
    fun `high resolution 960p and 100x progressive zoom process cleanly`() {
        val engine = LightVisionEngine()
        val hiRes = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(65, 95, 130))
        }
        val crisp1x = engine.processFrame(
            source = hiRes,
            zoom = 1f,
            mirrorHorizontal = false,
            mode = CameraMode.PHOTO,
            lvEnabled = true,
            glowEnabled = true,
            maxLongSide = 960
        )
        assertEquals(960, crisp1x.height)
        assertEquals(720, crisp1x.width)

        val zoom100x = engine.processFrame(
            source = hiRes,
            zoom = 100f,
            mirrorHorizontal = false,
            mode = CameraMode.PHOTO,
            lvEnabled = true,
            glowEnabled = true,
            maxLongSide = 960
        )
        assertEquals(960, zoom100x.height)
        assertEquals(720, zoom100x.width)
    }
}
