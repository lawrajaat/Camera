package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Manages CameraX Preview + ImageCapture (full-resolution sensor JPEG capture).
 * Uses TextureView PreviewView for GPU-decoded live preview at full native screen resolution,
 * and ImageCapture + BitmapRegionDecoder for crystal-clear 1x and 100x captured photos.
 */
class CameraFeedController(
    private val context: Context
) {
    private val captureExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var currentPreviewView: PreviewView? = null
    private var streamObserver: Observer<PreviewView.StreamState>? = null

    fun bind(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        facing: CameraFacing,
        desiredZoom: Float,
        flashMode: FlashMode,
        proTuning: ProTuningConfig,
        onStreamingChanged: (Boolean) -> Unit,
        onCameraUnavailable: () -> Unit
    ) {
        currentPreviewView = previewView
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

        streamObserver?.let { old ->
            previewView.previewStreamState.removeObserver(old)
        }
        val observer = Observer<PreviewView.StreamState> { state ->
            onStreamingChanged(state == PreviewView.StreamState.STREAMING)
        }
        streamObserver = observer
        previewView.previewStreamState.observe(lifecycleOwner, observer)

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val selector = if (facing == CameraFacing.FRONT) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                if (!provider.hasCamera(selector)) {
                    onCameraUnavailable()
                    return@addListener
                }

                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                val preview = Preview.Builder()
                    .setTargetRotation(rotation)
                    .build()
                    .apply {
                        surfaceProvider = previewView.surfaceProvider
                    }

                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(95)
                    .setTargetRotation(rotation)
                    .setFlashMode(mapFlashMode(flashMode))
                    .build()
                imageCapture = capture

                provider.unbindAll()
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                boundCamera = camera
                applyHardwareZoom(desiredZoom)
                applyTorch(flashMode)
                applyExposureCompensation(proTuning.evOffset)
                applyCamera2ProControls(proTuning)
            } catch (_: Throwable) {
                onCameraUnavailable()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Captures the current GPU-rendered PreviewView frame on the Main thread.
     * When `fullNativeResolution` is true (used for digital zoom cropping), reads the full
     * TextureView surface resolution BEFORE zooming so pixels aren't discarded prematurely.
     */
    fun grabPreviewBitmap(maxLongSide: Int = 960, fullNativeResolution: Boolean = false): Bitmap? {
        val pv = currentPreviewView ?: return null
        val w = pv.width
        val h = pv.height
        if (w <= 0 || h <= 0) return null

        val tv = findTextureView(pv)
        return if (fullNativeResolution) {
            if (tv != null && tv.isAvailable) tv.bitmap else pv.bitmap
        } else {
            val scale = minOf(1f, maxLongSide.toFloat() / max(w, h))
            val targetW = max(16, (w * scale).roundToInt())
            val targetH = max(16, (h * scale).roundToInt())
            if (tv != null && tv.isAvailable) {
                tv.getBitmap(targetW, targetH)
            } else {
                pv.bitmap
            }
        }
    }

    /**
     * Captures a full-resolution photo via CameraX ImageCapture, crops the center region
     * for any remaining digital zoom using BitmapRegionDecoder (preserving full sensor pixels
     * even on 10x-100x zoom), and applies EXIF orientation & front-camera mirroring.
     */
    suspend fun captureFullResBitmap(
        remainingDigitalZoom: Float,
        mirrorFront: Boolean,
        maxOutputLongSide: Int = 2048
    ): Bitmap? {
        val cap = imageCapture ?: return null
        val tempFile = File(context.cacheDir, "raw_capture_${System.currentTimeMillis()}.jpg")
        val savedOk = suspendCancellableCoroutine { cont ->
            val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
            cap.takePicture(
                options,
                captureExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
            )
        }
        if (!savedOk || !tempFile.exists() || tempFile.length() == 0L) {
            tempFile.delete()
            return null
        }

        return try {
            decodeCroppedAndOriented(
                file = tempFile,
                digitalZoom = remainingDigitalZoom,
                mirrorFront = mirrorFront,
                maxOutputLongSide = maxOutputLongSide
            )
        } finally {
            tempFile.delete()
        }
    }

    private fun decodeCroppedAndOriented(
        file: File,
        digitalZoom: Float,
        mirrorFront: Boolean,
        maxOutputLongSide: Int
    ): Bitmap? {
        val path = file.absolutePath
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        val z = max(1f, digitalZoom)
        val decoded: Bitmap = if (z > 1.08f) {
            val cropW = max(24, (rawW / z).roundToInt()).coerceAtMost(rawW)
            val cropH = max(24, (rawH / z).roundToInt()).coerceAtMost(rawH)
            val left = ((rawW - cropW) / 2).coerceIn(0, rawW - 1)
            val top = ((rawH - cropH) / 2).coerceIn(0, rawH - 1)
            val rect = Rect(left, top, (left + cropW).coerceAtMost(rawW), (top + cropH).coerceAtMost(rawH))

            val sampleSize = computeInSampleSize(cropW, cropH, maxOutputLongSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val regionDecoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(path)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(path, false)
            }
            try {
                regionDecoder?.decodeRegion(rect, opts)
            } finally {
                regionDecoder?.recycle()
            }
        } else {
            val sampleSize = computeInSampleSize(rawW, rawH, maxOutputLongSide)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(path, opts)
        } ?: return null

        val exif = ExifInterface(path)
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }
        if (mirrorFront) {
            matrix.postScale(-1f, 1f)
        }

        val oriented = if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        val ow = oriented.width
        val oh = oriented.height
        val maxDim = max(ow, oh)
        return if (maxDim > maxOutputLongSide) {
            val scale = maxOutputLongSide.toFloat() / maxDim.toFloat()
            val scaled = Bitmap.createScaledBitmap(
                oriented,
                max(16, (ow * scale).roundToInt()),
                max(16, (oh * scale).roundToInt()),
                true
            )
            if (scaled !== oriented) oriented.recycle()
            scaled
        } else {
            oriented
        }
    }

    private fun computeInSampleSize(w: Int, h: Int, targetMax: Int): Int {
        var sample = 1
        val longSide = max(w, h)
        while ((longSide / (sample * 2)) >= targetMax) {
            sample *= 2
        }
        return sample
    }

    private fun findTextureView(group: ViewGroup): TextureView? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is TextureView) return child
            if (child is ViewGroup) {
                val nested = findTextureView(child)
                if (nested != null) return nested
            }
        }
        return null
    }

    fun applyHardwareZoom(desiredZoom: Float): Float {
        val camera = boundCamera ?: return 1f
        val zoomState = camera.cameraInfo.zoomState.value ?: return 1f
        val target = desiredZoom.coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
        camera.cameraControl.setZoomRatio(target)
        return target
    }

    fun triggerFocusAndMetering(xFraction: Float, yFraction: Float) {
        val camera = boundCamera ?: return
        val pv = currentPreviewView ?: return
        if (pv.width <= 0 || pv.height <= 0) return
        try {
            val pt = pv.meteringPointFactory.createPoint(
                xFraction * pv.width.toFloat(),
                yFraction * pv.height.toFloat()
            )
            val action = FocusMeteringAction.Builder(
                pt,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
            )
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            camera.cameraControl.startFocusAndMetering(action)
        } catch (_: Throwable) {
        }
    }

    fun applyExposureCompensation(evOffset: Float) {
        val camera = boundCamera ?: return
        try {
            val expState = camera.cameraInfo.exposureState
            if (!expState.isExposureCompensationSupported) return
            val step = expState.exposureCompensationStep.toFloat()
            if (step <= 0f) return
            val range = expState.exposureCompensationRange
            val index = (evOffset / step).roundToInt().coerceIn(range.lower, range.upper)
            camera.cameraControl.setExposureCompensationIndex(index)
        } catch (_: Throwable) {
        }
    }

    fun applyTorch(flashMode: FlashMode) {
        imageCapture?.flashMode = mapFlashMode(flashMode)
        val camera = boundCamera ?: return
        try {
            if (!camera.cameraInfo.hasFlashUnit()) return
            camera.cameraControl.enableTorch(flashMode == FlashMode.TORCH)
        } catch (_: Throwable) {
        }
    }

    private fun mapFlashMode(flashMode: FlashMode): Int {
        return when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.TORCH -> ImageCapture.FLASH_MODE_ON
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyCamera2ProControls(proTuning: ProTuningConfig) {
        val camera = boundCamera ?: return
        try {
            val c2 = Camera2CameraControl.from(camera.cameraControl)
            val builder = CaptureRequestOptions.Builder()

            val iso = proTuning.manualIso
            val shutterDenom = proTuning.manualShutterDenom
            if (iso != null || shutterDenom != null) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_SENSITIVITY,
                    iso ?: 400
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_EXPOSURE_TIME,
                    shutterDenom?.let { 1_000_000_000L / max(1, it) } ?: 16_666_666L
                )
            } else {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
            }

            builder.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (proTuning.stabilizationEnabled) {
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                } else {
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                }
            )
            c2.setCaptureRequestOptions(builder.build())
        } catch (_: Throwable) {
        }
    }

    fun unbind() {
        try {
            streamObserver?.let { obs ->
                currentPreviewView?.previewStreamState?.removeObserver(obs)
            }
            cameraProvider?.unbindAll()
        } catch (_: Throwable) {
        }
        streamObserver = null
        boundCamera = null
        imageCapture = null
    }

    fun shutdown() {
        unbind()
        currentPreviewView = null
        captureExecutor.shutdown()
    }
}
