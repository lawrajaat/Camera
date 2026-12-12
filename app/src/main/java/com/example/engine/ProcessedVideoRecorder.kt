package com.example.engine

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Encodes processed LightVision Bitmap frames into an H.264 MP4 file,
 * and optionally muxes live microphone AAC audio when recordAudio is enabled
 * and audio hardware is available.
 */
class ProcessedVideoRecorder(
    private val outputFile: File,
    rawWidth: Int,
    rawHeight: Int,
    private val fps: Int = 30,
    private val recordAudio: Boolean = false
) {
    private val width: Int = ((rawWidth + 15) / 16) * 16
    private val height: Int = ((rawHeight + 15) / 16) * 16

    private var videoEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null

    private var muxer: MediaMuxer? = null
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    private var expectedTrackCount: Int = 1
    private var addedTrackCount: Int = 0
    private var muxerStarted: Boolean = false

    private var lastVideoPtsUs: Long = -1L
    private var lastAudioPtsUs: Long = -1L
    private var frameCount: Int = 0

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()
    private val muxerLock = Any()
    private val videoLock = Any()

    @Volatile
    private var active: Boolean = false

    @SuppressLint("MissingPermission")
    fun start(): Boolean = synchronized(videoLock) {
        try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = vCodec.createInputSurface()
            vCodec.start()

            videoEncoder = vCodec
            inputSurface = surface

            var audioReady = false
            if (recordAudio) {
                audioReady = tryInitAudio()
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            videoTrackIndex = -1
            audioTrackIndex = -1
            expectedTrackCount = if (audioReady) 2 else 1
            addedTrackCount = 0
            muxerStarted = false
            lastVideoPtsUs = -1L
            lastAudioPtsUs = -1L
            frameCount = 0
            active = true

            if (audioReady) {
                startAudioLoop()
            }
            true
        } catch (_: Throwable) {
            releaseInternal()
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryInitAudio(): Boolean {
        return try {
            val sampleRate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return false
            }

            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBuf * 2)
            }
            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()

            audioRecord = recorder
            audioEncoder = aCodec
            true
        } catch (_: Throwable) {
            try { audioRecord?.release() } catch (_: Throwable) {}
            try { audioEncoder?.release() } catch (_: Throwable) {}
            audioRecord = null
            audioEncoder = null
            false
        }
    }

    private fun startAudioLoop() {
        val recorder = audioRecord ?: return
        val aCodec = audioEncoder ?: return
        val startNs = System.nanoTime()
        recorder.startRecording()

        audioThread = thread(start = true, name = "LV-AudioRecorder") {
            val pcmBuf = ByteArray(2048)
            try {
                while (active) {
                    val read = recorder.read(pcmBuf, 0, pcmBuf.size)
                    if (read > 0) {
                        val inIdx = aCodec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = aCodec.getInputBuffer(inIdx)
                            inBuf?.clear()
                            inBuf?.put(pcmBuf, 0, read)
                            val ptsUs = (System.nanoTime() - startNs) / 1000L
                            aCodec.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                        }
                    }
                    drainAudioEncoder(endOfStream = false)
                }
                val endIdx = aCodec.dequeueInputBuffer(10_000L)
                if (endIdx >= 0) {
                    val ptsUs = (System.nanoTime() - startNs) / 1000L
                    aCodec.queueInputBuffer(endIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                drainAudioEncoder(endOfStream = true)
            } catch (_: Throwable) {
            }
        }
    }

    fun encodeFrame(bitmap: Bitmap) {
        if (!active) return
        synchronized(videoLock) {
            if (!active) return
            val surface = inputSurface ?: return
            try {
                val canvas = surface.lockCanvas(null)
                try {
                    canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), null)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                frameCount++
                drainVideoEncoder(endOfStream = false)
            } catch (_: Throwable) {
            }
        }
    }

    fun stop(): File? = synchronized(videoLock) {
        if (!active) return null
        active = false
        var success = false
        try {
            audioThread?.join(800L)
            videoEncoder?.signalEndOfInputStream()
            drainVideoEncoder(endOfStream = true)
            success = muxerStarted && frameCount > 0 && outputFile.exists() && outputFile.length() > 0L
        } catch (_: Throwable) {
            success = false
        } finally {
            releaseInternal()
        }
        if (success) outputFile else null
    }

    private fun drainVideoEncoder(endOfStream: Boolean) {
        val codec = videoEncoder ?: return
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var attempts = 0
        while (attempts < 120) {
            attempts++
            val outIndex = codec.dequeueOutputBuffer(videoBufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex == -1) {
                            videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            if (videoTrackIndex >= 0) addedTrackCount++
                            if (!muxerStarted && addedTrackCount >= expectedTrackCount) {
                                muxer?.start()
                                muxerStarted = true
                            }
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData: ByteBuffer? = codec.getOutputBuffer(outIndex)
                    if (encodedData != null && (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0 && videoBufferInfo.size > 0) {
                                encodedData.position(videoBufferInfo.offset)
                                encodedData.limit(videoBufferInfo.offset + videoBufferInfo.size)
                                if (videoBufferInfo.presentationTimeUs <= lastVideoPtsUs) {
                                    videoBufferInfo.presentationTimeUs = lastVideoPtsUs + (1_000_000L / fps)
                                }
                                lastVideoPtsUs = videoBufferInfo.presentationTimeUs
                                muxer?.writeSampleData(videoTrackIndex, encodedData, videoBufferInfo)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun drainAudioEncoder(endOfStream: Boolean) {
        val codec = audioEncoder ?: return
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var attempts = 0
        while (attempts < 60) {
            attempts++
            val outIndex = codec.dequeueOutputBuffer(audioBufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex == -1) {
                            audioTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            if (audioTrackIndex >= 0) addedTrackCount++
                            if (!muxerStarted && addedTrackCount >= expectedTrackCount) {
                                muxer?.start()
                                muxerStarted = true
                            }
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData: ByteBuffer? = codec.getOutputBuffer(outIndex)
                    if (encodedData != null && (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0 && audioBufferInfo.size > 0) {
                                encodedData.position(audioBufferInfo.offset)
                                encodedData.limit(audioBufferInfo.offset + audioBufferInfo.size)
                                if (audioBufferInfo.presentationTimeUs <= lastAudioPtsUs) {
                                    audioBufferInfo.presentationTimeUs = lastAudioPtsUs + 23_219L
                                }
                                lastAudioPtsUs = audioBufferInfo.presentationTimeUs
                                muxer?.writeSampleData(audioTrackIndex, encodedData, audioBufferInfo)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun releaseInternal() {
        try { audioRecord?.stop() } catch (_: Throwable) {}
        try { audioRecord?.release() } catch (_: Throwable) {}
        try { audioEncoder?.stop() } catch (_: Throwable) {}
        try { audioEncoder?.release() } catch (_: Throwable) {}
        try { videoEncoder?.stop() } catch (_: Throwable) {}
        try { videoEncoder?.release() } catch (_: Throwable) {}
        try { inputSurface?.release() } catch (_: Throwable) {}
        synchronized(muxerLock) {
            try {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            } catch (_: Throwable) {}
            muxer = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
        }
        audioRecord = null
        audioEncoder = null
        audioThread = null
        videoEncoder = null
        inputSurface = null
    }
}
