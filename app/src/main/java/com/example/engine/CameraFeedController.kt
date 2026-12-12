package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CaptureRequest
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Manages CameraX Preview binding via a COMPATIBLE (TextureView-backed) PreviewView,
 * plus Tap-to-Focus, Exposure Compensation, Torch/Flash, Continuous Zoom, and Camera2
 * manual ISO / Shutter / Video Stabilization controls.
 */
class CameraFeedController(
    private val context: Context
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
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

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                provider.unbindAll()
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview)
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

    fun grabPreviewBitmap(maxLongSide: Int = 540): Bitmap? {
        val pv = currentPreviewView ?: return null
        val w = pv.width
        val h = pv.height
        if (w <= 0 || h <= 0) return null

        val scale = minOf(1f, maxLongSide.toFloat() / max(w, h))
        val targetW = max(16, (w * scale).roundToInt())
        val targetH = max(16, (h * scale).roundToInt())

        val tv = findTextureView(pv)
        return if (tv != null && tv.isAvailable) {
            tv.getBitmap(targetW, targetH)
        } else {
            pv.bitmap
        }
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
        val camera = boundCamera ?: return
        try {
            if (!camera.cameraInfo.hasFlashUnit()) return
            camera.cameraControl.enableTorch(flashMode == FlashMode.TORCH)
        } catch (_: Throwable) {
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
    }

    fun shutdown() {
        unbind()
        currentPreviewView = null
    }
}
