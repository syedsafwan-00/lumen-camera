package com.lumencamera.app.core.util

import kotlin.math.abs

data class HistogramData(
    val luma: FloatArray,
    val red: FloatArray,
    val green: FloatArray,
    val blue: FloatArray,
    val meanLuma: Float,
    val highlightClipPct: Float,
    val shadowClipPct: Float,
    val focusSharpnessScore: Float = 0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HistogramData) return false
        return meanLuma == other.meanLuma &&
            highlightClipPct == other.highlightClipPct &&
            shadowClipPct == other.shadowClipPct &&
            luma.contentEquals(other.luma)
    }

    override fun hashCode(): Int {
        var result = luma.contentHashCode()
        result = 31 * result + meanLuma.hashCode()
        result = 31 * result + highlightClipPct.hashCode()
        result = 31 * result + shadowClipPct.hashCode()
        return result
    }

    companion object {
        val EMPTY = HistogramData(
            luma = FloatArray(64),
            red = FloatArray(64),
            green = FloatArray(64),
            blue = FloatArray(64),
            meanLuma = 0.5f,
            highlightClipPct = 0f,
            shadowClipPct = 0f
        )
    }
}

object ImageAnalysisUtils {

    const val BINS = 64

    /**
     * Computes 64-bin normalized luma + RGB histograms, clipping percentages,
     * and Laplacian edge sharpness metric from subsampled YUV plane buffers.
     */
    fun computeHistogramFromYuv(
        yBytes: ByteArray,
        uBytes: ByteArray,
        vBytes: ByteArray,
        width: Int,
        height: Int,
        yRowStride: Int,
        uvRowStride: Int,
        uvPixelStride: Int,
        step: Int = 4
    ): HistogramData {
        if (width <= 0 || height <= 0 || yBytes.isEmpty()) return HistogramData.EMPTY

        val lumaCounts = IntArray(BINS)
        val rCounts = IntArray(BINS)
        val gCounts = IntArray(BINS)
        val bCounts = IntArray(BINS)

        var totalSamples = 0
        var lumaSum = 0L
        var highlightClip = 0
        var shadowClip = 0
        var edgeAccum = 0L
        var edgeCount = 0

        val safeStep = step.coerceAtLeast(1)

        var y = safeStep
        while (y < height - safeStep) {
            val yRowOffset = y * yRowStride
            val uvRowOffset = (y / 2) * uvRowStride
            var x = safeStep
            while (x < width - safeStep) {
                val yIndex = yRowOffset + x
                if (yIndex >= yBytes.size) break
                val luma = yBytes[yIndex].toInt() and 0xFF

                lumaSum += luma
                if (luma >= 248) highlightClip++
                if (luma <= 7) shadowClip++

                val lBin = (luma * BINS) / 256
                lumaCounts[lBin.coerceIn(0, BINS - 1)]++

                val uvIndex = uvRowOffset + (x / 2) * uvPixelStride
                if (uvIndex in uBytes.indices && uvIndex in vBytes.indices) {
                    val u = (uBytes[uvIndex].toInt() and 0xFF) - 128
                    val v = (vBytes[uvIndex].toInt() and 0xFF) - 128
                    val r = (luma + (1.402f * v)).toInt().coerceIn(0, 255)
                    val g = (luma - (0.344136f * u) - (0.714136f * v)).toInt().coerceIn(0, 255)
                    val b = (luma + (1.772f * u)).toInt().coerceIn(0, 255)
                    rCounts[((r * BINS) / 256).coerceIn(0, BINS - 1)]++
                    gCounts[((g * BINS) / 256).coerceIn(0, BINS - 1)]++
                    bCounts[((b * BINS) / 256).coerceIn(0, BINS - 1)]++
                }

                // Simple gradient sharpness estimate (useful for focus peaking readout & macro guidance)
                if (yIndex - safeStep >= 0 && yIndex + safeStep < yBytes.size) {
                    val gx = abs((yBytes[yIndex + safeStep].toInt() and 0xFF) - (yBytes[yIndex - safeStep].toInt() and 0xFF))
                    val yDown = yIndex + safeStep * yRowStride
                    val yUp = yIndex - safeStep * yRowStride
                    val gy = if (yUp >= 0 && yDown < yBytes.size) {
                        abs((yBytes[yDown].toInt() and 0xFF) - (yBytes[yUp].toInt() and 0xFF))
                    } else 0
                    edgeAccum += (gx + gy)
                    edgeCount++
                }

                totalSamples++
                x += safeStep
            }
            y += safeStep
        }

        if (totalSamples == 0) return HistogramData.EMPTY

        val maxLuma = lumaCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
        val maxRgb = maxOf(
            rCounts.maxOrNull() ?: 1,
            gCounts.maxOrNull() ?: 1,
            bCounts.maxOrNull() ?: 1
        ).coerceAtLeast(1)

        return HistogramData(
            luma = FloatArray(BINS) { lumaCounts[it].toFloat() / maxLuma },
            red = FloatArray(BINS) { rCounts[it].toFloat() / maxRgb },
            green = FloatArray(BINS) { gCounts[it].toFloat() / maxRgb },
            blue = FloatArray(BINS) { bCounts[it].toFloat() / maxRgb },
            meanLuma = (lumaSum.toFloat() / (totalSamples * 255f)).coerceIn(0f, 1f),
            highlightClipPct = (highlightClip * 100f) / totalSamples,
            shadowClipPct = (shadowClip * 100f) / totalSamples,
            focusSharpnessScore = if (edgeCount > 0) (edgeAccum.toFloat() / edgeCount) else 0f
        )
    }

    /**
     * Finds horizontal & vertical translation shift (dx, dy) between reference and target
     * grayscale thumbnail arrays via Sum of Absolute Differences (SAD).
     * Used for real multi-frame Night mode alignment and Panorama overlap stitching.
     */
    fun estimateTranslationSad(
        ref: IntArray,
        target: IntArray,
        width: Int,
        height: Int,
        maxShift: Int = 16
    ): Pair<Int, Int> {
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val margin = maxShift.coerceAtLeast(1)
        if (width <= margin * 2 + 4 || height <= margin * 2 + 4) return 0 to 0

        for (dy in -margin..margin step 2) {
            for (dx in -margin..margin step 2) {
                var sad = 0L
                var count = 0
                var y = margin
                while (y < height - margin) {
                    var x = margin
                    while (x < width - margin) {
                        val rVal = ref[y * width + x]
                        val tVal = target[(y + dy) * width + (x + dx)]
                        sad += abs(rVal - tVal)
                        count++
                        x += 2
                    }
                    y += 2
                }
                if (count > 0 && sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }

    /**
     * Estimates best horizontal overlap width in pixels between the right edge of [leftStrip]
     * and left edge of [rightStrip] grayscale luminance profiles (for Panorama stitching).
     */
    fun findHorizontalOverlap(
        leftLuma: IntArray,
        leftW: Int,
        rightLuma: IntArray,
        rightW: Int,
        height: Int,
        minOverlapFrac: Float = 0.12f,
        maxOverlapFrac: Float = 0.55f
    ): Int {
        val minW = leftW.coerceAtMost(rightW)
        val minOverlap = (minW * minOverlapFrac).toInt().coerceAtLeast(8)
        val maxOverlap = (minW * maxOverlapFrac).toInt().coerceAtMost(minW - 4)
        if (maxOverlap <= minOverlap || height <= 4) return minOverlap

        var bestOverlap = minOverlap
        var bestScore = Double.MAX_VALUE

        for (overlap in minOverlap..maxOverlap step 4) {
            var sad = 0L
            var samples = 0
            val startLeftX = leftW - overlap
            var y = 0
            while (y < height) {
                var x = 0
                while (x < overlap) {
                    val l = leftLuma[y * leftW + (startLeftX + x)]
                    val r = rightLuma[y * rightW + x]
                    sad += abs(l - r)
                    samples++
                    x += 2
                }
                y += 2
            }
            if (samples > 0) {
                val meanSad = sad.toDouble() / samples
                if (meanSad < bestScore) {
                    bestScore = meanSad
                    bestOverlap = overlap
                }
            }
        }
        return bestOverlap
    }
}
