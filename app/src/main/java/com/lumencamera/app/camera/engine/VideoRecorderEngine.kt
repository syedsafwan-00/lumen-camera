package com.lumencamera.app.camera.engine

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Real H.264 MP4 encoder using Android MediaCodec + MediaMuxer to compile
 * Time-Lapse sequences captured at user-configured intervals into standard MP4 video.
 */
class TimeLapseEncoder(
    private val outputFile: File,
    private val width: Int,
    private val height: Int,
    private val outputFps: Int = 30,
    private val bitrateBps: Int = 14_000_000
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var frameIndex = 0L
    private val bufferInfo = MediaCodec.BufferInfo()
    private val alignedW = (width / 16) * 16
    private val alignedH = (height / 16) * 16

    fun start() {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, alignedW, alignedH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, outputFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        trackIndex = -1
        muxerStarted = false
        frameIndex = 0L
    }

    suspend fun encodeFrame(bitmap: Bitmap) = withContext(Dispatchers.Default) {
        val enc = codec ?: return@withContext
        val scaled = if (bitmap.width != alignedW || bitmap.height != alignedH) {
            Bitmap.createScaledBitmap(bitmap, alignedW, alignedH, true)
        } else bitmap

        val yuv = bitmapToNv12(scaled, alignedW, alignedH)
        if (scaled !== bitmap) scaled.recycle()

        val inIdx = enc.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
            val buf: ByteBuffer? = enc.getInputBuffer(inIdx)
            buf?.clear()
            buf?.put(yuv, 0, minOf(yuv.size, buf.remaining()))
            val ptsUs = (frameIndex * 1_000_000L) / outputFps.coerceAtLeast(1)
            enc.queueInputBuffer(inIdx, 0, yuv.size, ptsUs, 0)
            frameIndex++
        }
        drain(endOfStream = false)
    }

    suspend fun finish(): Int = withContext(Dispatchers.Default) {
        val enc = codec ?: return@withContext 0
        runCatching {
            val inIdx = enc.dequeueInputBuffer(10_000L)
            if (inIdx >= 0) {
                val ptsUs = (frameIndex * 1_000_000L) / outputFps.coerceAtLeast(1)
                enc.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drain(endOfStream = true)
        }
        release()
        frameIndex.toInt()
    }

    fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        if (muxerStarted) {
            runCatching { muxer?.stop() }
        }
        runCatching { muxer?.release() }
        muxer = null
        muxerStarted = false
    }

    private fun drain(endOfStream: Boolean) {
        val enc = codec ?: return
        val mx = muxer ?: return
        while (true) {
            val outIdx = enc.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = mx.addTrack(enc.outputFormat)
                        mx.start()
                        muxerStarted = true
                    }
                }
                outIdx >= 0 -> {
                    val data = enc.getOutputBuffer(outIdx)
                    if (data != null && bufferInfo.size > 0 && muxerStarted &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        data.position(bufferInfo.offset)
                        data.limit(bufferInfo.offset + bufferInfo.size)
                        mx.writeSampleData(trackIndex, data, bufferInfo)
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun bitmapToNv12(bmp: Bitmap, w: Int, h: Int): ByteArray {
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        val yuv = ByteArray(w * h * 3 / 2)
        var yIdx = 0
        var uvIdx = w * h
        for (j in 0 until h) {
            for (i in 0 until w) {
                val c = argb[j * w + i]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val y = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yuv[yIdx++] = y.toByte()
                if (j % 2 == 0 && i % 2 == 0 && uvIdx + 1 < yuv.size) {
                    val u = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val v = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    yuv[uvIdx++] = u.toByte()
                    yuv[uvIdx++] = v.toByte()
                }
            }
        }
        return yuv
    }
}
