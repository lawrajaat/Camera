package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Native Kotlin implementation of the LightVision 100x real-time imaging pipeline.
 * Optimized with multi-core row parallelization for crisp 960p-2048p rendering,
 * progressive telephoto upscaling + anti-block smoothing for 10x-100x zoom,
 * and halo-clamped edge-preserving sharpening.
 */
class LightVisionEngine {

    private var simBitmap: Bitmap? = null
    private var simCanvas: Canvas? = null
    private val simBgPaint = Paint()
    private val simOrbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var simTick = 0f

    private var croppedBitmap: Bitmap? = null
    private var outputBitmap: Bitmap? = null
    private var bloomFullBitmap: Bitmap? = null
    private var bloomSmallBitmap: Bitmap? = null
    private var bloomUpBitmap: Bitmap? = null
    private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private var srcPixels = IntArray(0)
    private var dstPixels = IntArray(0)
    private var bloomPixels = IntArray(0)
    private var blurTempPixels = IntArray(0)
    private var blurOutPixels = IntArray(0)
    private var finPixels = IntArray(0)
    private var smoothPixels = IntArray(0)

    private val lut = IntArray(256)
    private val hiTable = FloatArray(1025) { idx ->
        val nLum = idx / 1024f
        1f - nLum.pow(2.4f) * 0.75f
    }

    private val simBgShader by lazy {
        LinearGradient(
            0f, 0f, 640f, 800f,
            intArrayOf(
                Color.parseColor("#1F2937"),
                Color.parseColor("#374151"),
                Color.parseColor("#111827")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    fun drawSim(): Bitmap {
        val w = 640
        val h = 800
        val bmp = simBitmap ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            simBitmap = it
            simCanvas = Canvas(it)
        }
        val canvas = simCanvas!!
        simTick += 0.03f

        simBgPaint.shader = simBgShader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), simBgPaint)

        for (i in 0 until 4) {
            val x = 320f + cos(simTick + i * 1.5f) * 150f
            val y = 380f + sin(simTick * 1.2f + i * 1.5f) * 160f
            val centerColor = if (i % 2 == 0) {
                Color.argb(191, 251, 191, 36)
            } else {
                Color.argb(179, 56, 189, 248)
            }
            simOrbPaint.shader = RadialGradient(
                x, y, 130f,
                intArrayOf(centerColor, Color.TRANSPARENT),
                floatArrayOf(10f / 130f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, y, 130f, simOrbPaint)
        }
        return bmp
    }

    fun processFrame(
        source: Bitmap,
        zoom: Float,
        mirrorHorizontal: Boolean,
        mode: CameraMode,
        lvEnabled: Boolean,
        glowEnabled: Boolean,
        maxLongSide: Int = 960,
        preset: FilmPreset = FilmPreset.NATURAL,
        proTuning: ProTuningConfig = ProTuningConfig(),
        applySoftwareExposure: Boolean = false,
        focusPeakingEnabled: Boolean = false,
        zebraEnabled: Boolean = false,
        splitCompareEnabled: Boolean = false,
        splitRatio: Float = 0.5f,
        zebraPhase: Int = 0
    ): Bitmap {
        val cropped = drawCropped(
            src = source,
            zoom = zoom,
            mirrorHorizontal = mirrorHorizontal,
            maxLongSide = maxLongSide
        )
        return applyLightVision(
            srcBitmap = cropped,
            mode = mode,
            lvEnabled = lvEnabled,
            glowEnabled = glowEnabled,
            preset = preset,
            proTuning = proTuning,
            applySoftwareExposure = applySoftwareExposure,
            focusPeakingEnabled = focusPeakingEnabled,
            zebraEnabled = zebraEnabled,
            splitCompareEnabled = splitCompareEnabled,
            splitRatio = splitRatio,
            zebraPhase = zebraPhase,
            digitalZoomFactor = zoom
        )
    }

    fun drawCropped(
        src: Bitmap,
        zoom: Float,
        mirrorHorizontal: Boolean,
        maxLongSide: Int = 960
    ): Bitmap {
        val sw = src.width
        val sh = src.height
        var cw = sw
        var ch = sh
        if (cw > maxLongSide || ch > maxLongSide) {
            val r = min(maxLongSide.toFloat() / cw, maxLongSide.toFloat() / ch)
            cw = max(16, (cw * r).roundToInt())
            ch = max(16, (ch * r).roundToInt())
        }

        val z = max(1f, zoom)
        val cropW = max(12f, sw / z)
        val cropH = max(12f, sh / z)
        val sx = ((sw - cropW) / 2f).roundToInt().coerceIn(0, sw - 1)
        val sy = ((sh - cropH) / 2f).roundToInt().coerceIn(0, sh - 1)
        val sxEnd = (sx + cropW.roundToInt()).coerceIn(sx + 1, sw)
        val syEnd = (sy + cropH.roundToInt()).coerceIn(sy + 1, sh)

        val rawCropW = sxEnd - sx
        val rawCropH = syEnd - sy

        // If heavy digital zoom upscaling (> 2.5x scale ratio), use 2-stage progressive upscale
        // so telephoto edges remain smooth instead of jagged blocks.
        val target = ensureBitmap(croppedBitmap, cw, ch).also { croppedBitmap = it }
        val canvas = Canvas(target)

        if (cw > rawCropW * 2.5f && ch > rawCropH * 2.5f) {
            val midW = ((rawCropW + cw) * 0.5f).roundToInt().coerceAtLeast(rawCropW + 1)
            val midH = ((rawCropH + ch) * 0.5f).roundToInt().coerceAtLeast(rawCropH + 1)
            val midBmp = Bitmap.createBitmap(midW, midH, Bitmap.Config.ARGB_8888)
            val midCanvas = Canvas(midBmp)
            midCanvas.save()
            if (mirrorHorizontal) {
                midCanvas.translate(midW.toFloat(), 0f)
                midCanvas.scale(-1f, 1f)
            }
            midCanvas.drawBitmap(
                src,
                Rect(sx, sy, sxEnd, syEnd),
                RectF(0f, 0f, midW.toFloat(), midH.toFloat()),
                filterPaint
            )
            midCanvas.restore()

            canvas.drawBitmap(
                midBmp,
                Rect(0, 0, midW, midH),
                RectF(0f, 0f, cw.toFloat(), ch.toFloat()),
                filterPaint
            )
            midBmp.recycle()
        } else {
            canvas.save()
            if (mirrorHorizontal) {
                canvas.translate(cw.toFloat(), 0f)
                canvas.scale(-1f, 1f)
            }
            canvas.drawBitmap(
                src,
                Rect(sx, sy, sxEnd, syEnd),
                RectF(0f, 0f, cw.toFloat(), ch.toFloat()),
                filterPaint
            )
            canvas.restore()
        }
        return target
    }

    fun applyLightVision(
        srcBitmap: Bitmap,
        mode: CameraMode,
        lvEnabled: Boolean,
        glowEnabled: Boolean,
        preset: FilmPreset = FilmPreset.NATURAL,
        proTuning: ProTuningConfig = ProTuningConfig(),
        applySoftwareExposure: Boolean = false,
        focusPeakingEnabled: Boolean = false,
        zebraEnabled: Boolean = false,
        splitCompareEnabled: Boolean = false,
        splitRatio: Float = 0.5f,
        zebraPhase: Int = 0,
        digitalZoomFactor: Float = 1f
    ): Bitmap {
        val w = srcBitmap.width
        val h = srcBitmap.height
        val outBmp = ensureBitmap(outputBitmap, w, h).also { outputBitmap = it }

        val total = w * h
        if (srcPixels.size < total) {
            srcPixels = IntArray(total)
            dstPixels = IntArray(total)
            bloomPixels = IntArray(total)
            finPixels = IntArray(total)
            smoothPixels = IntArray(total)
        }
        srcBitmap.getPixels(srcPixels, 0, w, 0, 0, w, h)

        if (!lvEnabled) {
            System.arraycopy(srcPixels, 0, finPixels, 0, total)
            if (focusPeakingEnabled || zebraEnabled) {
                applyPreviewDiagnostics(
                    pixels = finPixels,
                    w = w,
                    h = h,
                    focusPeaking = focusPeakingEnabled,
                    zebra = zebraEnabled,
                    zebraPhase = zebraPhase
                )
            }
            outBmp.setPixels(finPixels, 0, w, 0, 0, w, h)
            return outBmp.copy(Bitmap.Config.ARGB_8888, false)
        }

        // Gentle 3x3 chroma/block smoothing when heavily zoomed digitally (>2x) so zoom stays clean
        val inputPixels = if (digitalZoomFactor > 2.2f) {
            softAntiBlockSmooth(srcPixels, smoothPixels, w, h)
            smoothPixels
        } else {
            srcPixels
        }

        val defaultC = when (mode) {
            CameraMode.STREET -> 0.56f
            CameraMode.PORTRAIT -> 0.42f
            CameraMode.NIGHT -> 0.48f
            else -> 0.48f
        }
        val defaultSat = when (mode) {
            CameraMode.STREET -> 1.48f
            CameraMode.PORTRAIT -> 1.28f
            CameraMode.NIGHT -> 1.35f
            else -> 1.38f
        }
        val defaultSharp = when (mode) {
            CameraMode.STREET -> 0.88f
            CameraMode.PORTRAIT -> 0.55f
            CameraMode.NIGHT -> 0.72f
            else -> 0.74f
        }

        var cAmt = (proTuning.contrastOverride ?: defaultC).coerceIn(0f, 1f)
        var satAmt = (proTuning.saturationOverride ?: defaultSat).coerceIn(0f, 2.4f)
        var sharpAmt = (proTuning.sharpnessOverride ?: defaultSharp).coerceIn(0f, 2.2f)
        if (digitalZoomFactor > 3f && proTuning.sharpnessOverride == null) {
            // Soften sharpening slightly at extreme digital zoom to avoid amplifying block edges
            sharpAmt *= 0.72f
        }
        val bloomStrength = (proTuning.bloomOverride ?: 0.38f).coerceIn(0f, 0.95f)

        when (preset) {
            FilmPreset.VIVID -> {
                cAmt = min(1f, cAmt + 0.12f)
                satAmt = min(2.3f, satAmt * 1.18f)
            }
            FilmPreset.MONO -> {
                cAmt = min(1f, cAmt + 0.16f)
                satAmt = 0f
            }
            FilmPreset.NIGHT -> {
                cAmt = max(0.25f, cAmt - 0.08f)
            }
            FilmPreset.WARM_FILM -> {
                satAmt *= 0.95f
            }
            FilmPreset.TEAL_ORANGE -> {
                cAmt = min(1f, cAmt + 0.08f)
                satAmt = min(2.2f, satAmt * 1.08f)
            }
            FilmPreset.NATURAL -> Unit
        }

        val evGain = if (applySoftwareExposure) {
            val isoBoost = proTuning.manualIso?.let { (it / 400f).coerceIn(0.55f, 2.1f) } ?: 1f
            2f.pow(proTuning.evOffset) * isoBoost
        } else {
            1f
        }

        val kelvinDelta = proTuning.kelvin?.let { (it - 5500f) / 2500f } ?: 0f
        val wbR = (1f + kelvinDelta * 0.14f).coerceIn(0.75f, 1.30f)
        val wbB = (1f - kelvinDelta * 0.14f).coerceIn(0.75f, 1.30f)

        val knee = 228f / 255f
        val blackLift = if (preset == FilmPreset.WARM_FILM) 0.025f else if (preset == FilmPreset.NIGHT || mode == CameraMode.NIGHT) 0.015f else 0.040f
        for (i in 0 until 256) {
            var x = (i / 255f) * evGain
            x = max(0f, (x - blackLift) / (1f - blackLift))
            if (preset == FilmPreset.NIGHT || mode == CameraMode.NIGHT) {
                x = x.pow(0.88f)
            }
            val s = x * x * (3f - 2f * x)
            x = x * (1f - cAmt) + s * cAmt
            if (x > knee) {
                val o = (x - knee) / (1f - knee)
                x = knee + (o / (1f + o * 2.1f)) * (1f - knee) * 0.85f
            }
            lut[i] = (x * 255f).roundToInt().coerceIn(0, 255)
        }

        val satDelta = satAmt - 1f
        val extractBloom = glowEnabled && bloomStrength > 0.01f

        // Pass 1: Parallel per-pixel LUT + color grading + bloom extraction
        runRowParallel(h) { yStart, yEnd ->
            val pStart = yStart * w
            val pEnd = yEnd * w
            for (p in pStart until pEnd) {
                val px = inputPixels[p]
                var r = lut[(px ushr 16) and 0xFF] * wbR
                var g = lut[(px ushr 8) and 0xFF].toFloat()
                var b = lut[px and 0xFF] * wbB

                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val nLum = (lum / 255f).coerceIn(0f, 1f)
                val hi = hiTable[(nLum * 1024f).toInt().coerceIn(0, 1024)]

                if (preset == FilmPreset.MONO) {
                    r = lum
                    g = lum
                    b = lum
                } else {
                    val satFactor = 1f + satDelta * hi
                    r = lum + (r - lum) * satFactor
                    g = lum + (g - lum) * satFactor
                    b = lum + (b - lum) * satFactor

                    when (preset) {
                        FilmPreset.TEAL_ORANGE -> {
                            if (nLum > 0.35f) {
                                r += 16f * hi
                                g += 5f * hi
                                b -= 10f * hi
                            } else {
                                g += 8f * (1f - nLum * 2f)
                                b += 16f * (1f - nLum * 2f)
                                r -= 6f * (1f - nLum * 2f)
                            }
                        }
                        FilmPreset.WARM_FILM -> {
                            r += 14f * hi
                            g += 7f * hi
                            b -= 6f * hi
                        }
                        else -> {
                            if (nLum > 0.22f && nLum < 0.88f) {
                                r += 10f * hi
                                g += 4f * hi
                            } else if (nLum <= 0.22f) {
                                b += 8f * (1f - nLum * 3.5f)
                            }
                        }
                    }
                }

                val ir = r.roundToInt().coerceIn(0, 255)
                val ig = g.roundToInt().coerceIn(0, 255)
                val ib = b.roundToInt().coerceIn(0, 255)
                dstPixels[p] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib

                if (extractBloom) {
                    val peak = max(lum, max(ir, max(ig, ib)) * 0.9f)
                    if (peak > 175f) {
                        val wt = min(1f, (peak - 175f) / 80f)
                        val br = (ir * wt).roundToInt().coerceIn(0, 255)
                        val bg = (ig * wt).roundToInt().coerceIn(0, 255)
                        val bb = (ib * wt).roundToInt().coerceIn(0, 255)
                        bloomPixels[p] = (0xFF shl 24) or (br shl 16) or (bg shl 8) or bb
                    } else {
                        bloomPixels[p] = 0xFF000000.toInt()
                    }
                }
            }
        }

        if (extractBloom) {
            val bw = max(48, (w * 0.25f).roundToInt())
            val bh = max(48, (h * 0.25f).roundToInt())

            val bFull = ensureBitmap(bloomFullBitmap, w, h).also { bloomFullBitmap = it }
            bFull.setPixels(bloomPixels, 0, w, 0, 0, w, h)

            val bSmall = ensureBitmap(bloomSmallBitmap, bw, bh).also { bloomSmallBitmap = it }
            Canvas(bSmall).drawBitmap(
                bFull,
                Rect(0, 0, w, h),
                RectF(0f, 0f, bw.toFloat(), bh.toFloat()),
                filterPaint
            )

            val smallTotal = bw * bh
            if (blurTempPixels.size < smallTotal) {
                blurTempPixels = IntArray(smallTotal)
                blurOutPixels = IntArray(smallTotal)
            }
            bSmall.getPixels(blurOutPixels, 0, bw, 0, 0, bw, bh)
            boxBlur2Pass(blurOutPixels, blurTempPixels, bw, bh, radius = 3)
            bSmall.setPixels(blurOutPixels, 0, bw, 0, 0, bw, bh)

            val bUp = ensureBitmap(bloomUpBitmap, w, h).also { bloomUpBitmap = it }
            Canvas(bUp).drawBitmap(
                bSmall,
                Rect(0, 0, bw, bh),
                RectF(0f, 0f, w.toFloat(), h.toFloat()),
                filterPaint
            )
            bUp.getPixels(bloomPixels, 0, w, 0, 0, w, h)

            runRowParallel(h) { yStart, yEnd ->
                val pStart = yStart * w
                val pEnd = yEnd * w
                for (p in pStart until pEnd) {
                    val basePx = dstPixels[p]
                    val glwPx = bloomPixels[p]
                    val r = screenBlend((basePx ushr 16) and 0xFF, (glwPx ushr 16) and 0xFF, bloomStrength)
                    val g = screenBlend((basePx ushr 8) and 0xFF, (glwPx ushr 8) and 0xFF, bloomStrength)
                    val b = screenBlend(basePx and 0xFF, glwPx and 0xFF, bloomStrength)
                    dstPixels[p] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }

        // Pass 2: Parallel edge-preserving halo-clamped 4-neighbor unsharp mask
        runRowParallel(h) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val row = y * w
                val rowU = (if (y > 0) y - 1 else y) * w
                val rowD = (if (y < h - 1) y + 1 else y) * w
                for (x in 0 until w) {
                    val xL = if (x > 0) x - 1 else x
                    val xR = if (x < w - 1) x + 1 else x
                    val idx = row + x
                    val pC = dstPixels[idx]
                    val pU = dstPixels[rowU + x]
                    val pD = dstPixels[rowD + x]
                    val pL = dstPixels[row + xL]
                    val pR = dstPixels[row + xR]

                    val r = sharpen((pC ushr 16) and 0xFF, (pU ushr 16) and 0xFF, (pD ushr 16) and 0xFF, (pL ushr 16) and 0xFF, (pR ushr 16) and 0xFF, sharpAmt)
                    val g = sharpen((pC ushr 8) and 0xFF, (pU ushr 8) and 0xFF, (pD ushr 8) and 0xFF, (pL ushr 8) and 0xFF, (pR ushr 8) and 0xFF, sharpAmt)
                    val b = sharpen(pC and 0xFF, pU and 0xFF, pD and 0xFF, pL and 0xFF, pR and 0xFF, sharpAmt)
                    finPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }

        if (splitCompareEnabled) {
            val splitX = (w * splitRatio.coerceIn(0.05f, 0.95f)).roundToInt()
            for (y in 0 until h) {
                val row = y * w
                System.arraycopy(srcPixels, row, finPixels, row, splitX)
            }
        }

        if (focusPeakingEnabled || zebraEnabled) {
            applyPreviewDiagnostics(
                pixels = finPixels,
                w = w,
                h = h,
                focusPeaking = focusPeakingEnabled,
                zebra = zebraEnabled,
                zebraPhase = zebraPhase
            )
        }

        outBmp.setPixels(finPixels, 0, w, 0, 0, w, h)
        return outBmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun softAntiBlockSmooth(src: IntArray, dst: IntArray, w: Int, h: Int) {
        System.arraycopy(src, 0, dst, 0, w * h)
        runRowParallel(h) { yStart, yEnd ->
            val ys = max(1, yStart)
            val ye = min(h - 1, yEnd)
            for (y in ys until ye) {
                val row = y * w
                val rowU = (y - 1) * w
                val rowD = (y + 1) * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    val c = src[idx]
                    val u = src[rowU + x]
                    val d = src[rowD + x]
                    val l = src[row + x - 1]
                    val r = src[row + x + 1]
                    // 4-2-1 center-weighted kernel removes blocky zoom edges while preserving detail
                    val cr = ((((c ushr 16) and 0xFF) * 4) + ((u ushr 16) and 0xFF) + ((d ushr 16) and 0xFF) + ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF)) / 8
                    val cg = ((((c ushr 8) and 0xFF) * 4) + ((u ushr 8) and 0xFF) + ((d ushr 8) and 0xFF) + ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF)) / 8
                    val cb = (((c and 0xFF) * 4) + (u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) / 8
                    dst[idx] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
                }
            }
        }
    }

    private fun applyPreviewDiagnostics(
        pixels: IntArray,
        w: Int,
        h: Int,
        focusPeaking: Boolean,
        zebra: Boolean,
        zebraPhase: Int
    ) {
        val snapshot = if (focusPeaking) pixels.copyOf() else pixels
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val px = snapshot[idx]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b)

                if (zebra && lum > 240f) {
                    val stripe = ((x + y + zebraPhase) / 5) % 2 == 0
                    if (stripe) {
                        pixels[idx] = Color.rgb(244, 63, 94)
                        continue
                    }
                }

                if (focusPeaking) {
                    val lumL = lumaAt(snapshot[row + x - 1])
                    val lumR = lumaAt(snapshot[row + x + 1])
                    val lumU = lumaAt(snapshot[(y - 1) * w + x])
                    val lumD = lumaAt(snapshot[(y + 1) * w + x])
                    val edge = abs(lumR - lumL) + abs(lumD - lumU)
                    if (edge > 56f) {
                        pixels[idx] = Color.rgb(52, 211, 153)
                    }
                }
            }
        }
    }

    private fun lumaAt(px: Int): Float {
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun computeHistogram(bitmap: Bitmap, bins: Int = 24): List<Float> {
        val w = bitmap.width
        val h = bitmap.height
        val total = w * h
        val px = IntArray(total)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val counts = IntArray(bins)
        var maxCount = 1
        var i = 0
        while (i < total) {
            val c = px[i]
            val l = (0.2126f * ((c ushr 16) and 0xFF) +
                0.7152f * ((c ushr 8) and 0xFF) +
                0.0722f * (c and 0xFF))
            val bin = ((l / 255f) * (bins - 1)).roundToInt().coerceIn(0, bins - 1)
            counts[bin]++
            if (counts[bin] > maxCount) maxCount = counts[bin]
            i += 4
        }
        return counts.map { (it.toFloat() / maxCount.toFloat()).coerceIn(0.05f, 1f) }
    }

    fun stackFrames(frames: List<Bitmap>): Bitmap {
        if (frames.isEmpty()) error("Cannot stack empty frame list")
        if (frames.size == 1) return frames.first()
        val base = frames.first()
        val w = base.width
        val h = base.height
        val total = w * h
        val sumR = IntArray(total)
        val sumG = IntArray(total)
        val sumB = IntArray(total)
        val buf = IntArray(total)

        var usedCount = 0
        for (bmp in frames) {
            if (bmp.width == w && bmp.height == h) {
                bmp.getPixels(buf, 0, w, 0, 0, w, h)
                for (i in 0 until total) {
                    val p = buf[i]
                    sumR[i] += (p ushr 16) and 0xFF
                    sumG[i] += (p ushr 8) and 0xFF
                    sumB[i] += p and 0xFF
                }
                usedCount++
            }
        }
        if (usedCount == 0) return base
        for (i in 0 until total) {
            val r = (sumR[i] / usedCount).coerceIn(0, 255)
            val g = (sumG[i] / usedCount).coerceIn(0, 255)
            val b = (sumB[i] / usedCount).coerceIn(0, 255)
            buf[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(buf, w, h, Bitmap.Config.ARGB_8888)
    }

    fun cropToAspectRatio(bitmap: Bitmap, aspectMode: AspectRatioMode): Bitmap {
        val targetRatio = aspectMode.ratioWidthOverHeight ?: return bitmap
        val w = bitmap.width
        val h = bitmap.height
        val currentRatio = w.toFloat() / h.toFloat()
        if (abs(currentRatio - targetRatio) < 0.01f) return bitmap

        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatio) {
            cropH = h
            cropW = max(16, (h * targetRatio).roundToInt()).coerceAtMost(w)
        } else {
            cropW = w
            cropH = max(16, (w / targetRatio).roundToInt()).coerceAtMost(h)
        }
        val left = (w - cropW) / 2
        val top = (h - cropH) / 2
        return Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
    }

    fun applyWatermarkFrame(
        bitmap: Bitmap,
        modeLabel: String,
        zoomLabel: String,
        presetLabel: String,
        isoLabel: String
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val barH = max(56, (h * 0.10f).roundToInt())
        val framed = Bitmap.createBitmap(w, h + barH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(framed)
        canvas.drawColor(Color.parseColor("#0A0D12"))
        canvas.drawBitmap(bitmap, 0f, 0f, null)

        val textSizeTitle = max(16f, barH * 0.34f)
        val textSizeMeta = max(12f, barH * 0.25f)
        val pad = max(16f, w * 0.04f)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = textSizeTitle
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FBBF24")
            textSize = textSizeMeta
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.RIGHT
        }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#26FFFFFF")
            strokeWidth = 2f
        }
        canvas.drawLine(0f, h.toFloat(), w.toFloat(), h.toFloat(), dividerPaint)

        val centerY = h + barH * 0.6f
        canvas.drawText("LIGHTVISION 100x", pad, centerY, titlePaint)
        canvas.drawText(
            "$modeLabel • $zoomLabel • $presetLabel • $isoLabel",
            w - pad,
            centerY,
            accentPaint
        )
        return framed
    }

    private fun screenBlend(baseByte: Int, glowByte: Int, bloomStrength: Float): Int {
        val base = baseByte / 255f
        val g = (glowByte / 255f) * bloomStrength
        val ceil = if (base > 0.88f) 0.35f else 1f
        return ((1f - (1f - base) * (1f - g * ceil)) * 255f).roundToInt().coerceIn(0, 255)
    }

    private fun sharpen(cen: Int, u: Int, d: Int, l: Int, r: Int, sharpAmt: Float): Int {
        val avg = (u + d + l + r) * 0.25f
        val dif = cen - avg
        return if (abs(dif) < 2.2f) {
            cen
        } else {
            val clampedDif = dif.coerceIn(-26f, 26f)
            val damp = if (cen > 228) 0.25f else 1f
            (cen + clampedDif * sharpAmt * damp).roundToInt().coerceIn(0, 255)
        }
    }

    private fun boxBlur2Pass(pixels: IntArray, temp: IntArray, w: Int, h: Int, radius: Int) {
        repeat(2) {
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    var count = 0
                    val xStart = max(0, x - radius)
                    val xEnd = min(w - 1, x + radius)
                    for (kx in xStart..xEnd) {
                        val px = pixels[row + kx]
                        sumR += (px ushr 16) and 0xFF
                        sumG += (px ushr 8) and 0xFF
                        sumB += px and 0xFF
                        count++
                    }
                    temp[row + x] = (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                }
            }
            for (y in 0 until h) {
                val yStart = max(0, y - radius)
                val yEnd = min(h - 1, y + radius)
                val count = yEnd - yStart + 1
                val row = y * w
                for (x in 0 until w) {
                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    for (ky in yStart..yEnd) {
                        val px = temp[ky * w + x]
                        sumR += (px ushr 16) and 0xFF
                        sumG += (px ushr 8) and 0xFF
                        sumB += px and 0xFF
                    }
                    pixels[row + x] = (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                }
            }
        }
    }

    private fun ensureBitmap(existing: Bitmap?, w: Int, h: Int): Bitmap {
        return if (existing != null && existing.width == w && existing.height == h && existing.isMutable) {
            existing
        } else {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
    }

    private inline fun runRowParallel(totalRows: Int, crossinline block: (Int, Int) -> Unit) {
        if (totalRows < 120 || WORKER_COUNT <= 1) {
            block(0, totalRows)
            return
        }
        val chunkSize = (totalRows + WORKER_COUNT - 1) / WORKER_COUNT
        val tasks = ArrayList<Callable<Unit>>(WORKER_COUNT)
        var start = 0
        while (start < totalRows) {
            val s = start
            val e = min(totalRows, s + chunkSize)
            tasks.add(Callable { block(s, e) })
            start = e
        }
        POOL.invokeAll(tasks)
    }

    companion object {
        private val WORKER_COUNT = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        private val POOL = Executors.newFixedThreadPool(WORKER_COUNT)
    }
}
