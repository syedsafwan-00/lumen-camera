package com.lumencamera.app.camera.engine

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.lumencamera.app.core.util.HistogramData
import com.lumencamera.app.core.util.ImageAnalysisUtils
import java.util.concurrent.atomic.AtomicLong

/**
 * Throttled ImageAnalysis analyzer computing real-time RGB + Luma histograms,
 * clipping percentages, luminance metering, and edge sharpness for Macro/MF guidance.
 */
class FrameAnalyzer(
    private val minIntervalMs: Long = 100L,
    private val onResult: (HistogramData) -> Unit
) : ImageAnalysis.Analyzer {

    private val lastAnalyzedMs = AtomicLong(0L)
    private var yBuf = ByteArray(0)
    private var uBuf = ByteArray(0)
    private var vBuf = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastAnalyzedMs.get() < minIntervalMs) {
            image.close()
            return
        }
        lastAnalyzedMs.set(now)

        try {
            val planes = image.planes
            if (planes.size >= 3) {
                val yPlane = planes[0]
                val uPlane = planes[1]
                val vPlane = planes[2]

                val yRem = yPlane.buffer.remaining()
                val uRem = uPlane.buffer.remaining()
                val vRem = vPlane.buffer.remaining()
                if (yBuf.size < yRem) yBuf = ByteArray(yRem)
                if (uBuf.size < uRem) uBuf = ByteArray(uRem)
                if (vBuf.size < vRem) vBuf = ByteArray(vRem)

                yPlane.buffer.get(yBuf, 0, yRem)
                uPlane.buffer.get(uBuf, 0, uRem)
                vPlane.buffer.get(vBuf, 0, vRem)

                val data = ImageAnalysisUtils.computeHistogramFromYuv(
                    yBytes = yBuf,
                    uBytes = uBuf,
                    vBytes = vBuf,
                    width = image.width,
                    height = image.height,
                    yRowStride = yPlane.rowStride,
                    uvRowStride = uPlane.rowStride,
                    uvPixelStride = uPlane.pixelStride,
                    step = 6
                )
                onResult(data)
            }
        } catch (_: Throwable) {
            // Never crash analyzer stream
        } finally {
            image.close()
        }
    }
}
