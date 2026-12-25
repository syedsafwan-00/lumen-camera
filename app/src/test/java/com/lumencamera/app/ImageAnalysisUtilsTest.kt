package com.lumencamera.app

import com.lumencamera.app.core.util.ImageAnalysisUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ImageAnalysisUtilsTest {

    @Test
    fun histogramDetectsHighlightAndShadowClipping() {
        val w = 64
        val h = 64
        val y = ByteArray(w * h) { idx ->
            when {
                idx < (w * h) / 2 -> 255.toByte() // blown highlight
                else -> 0.toByte() // crushed shadow
            }
        }
        val u = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val v = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val hist = ImageAnalysisUtils.computeHistogramFromYuv(y, u, v, w, h, w, w / 2, 1, step = 2)
        assertTrue(hist.highlightClipPct > 35f)
        assertTrue(hist.shadowClipPct > 35f)
        assertTrue(hist.meanLuma in 0.4f..0.6f)
    }

    @Test
    fun estimateTranslationSadFindsKnownShift() {
        val w = 64
        val h = 64
        val ref = IntArray(w * h)
        val shifted = IntArray(w * h)
        // Bright square landmark at (24..34, 24..34)
        for (y in 24..34) for (x in 24..34) ref[y * w + x] = 220
        // Shift target by (+4, -2)
        for (y in 22..32) for (x in 28..38) shifted[y * w + x] = 220

        val (dx, dy) = ImageAnalysisUtils.estimateTranslationSad(ref, shifted, w, h, maxShift = 10)
        assertTrue("Expected dx near 4, got $dx", abs(dx - 4) <= 1)
        assertTrue("Expected dy near -2, got $dy", abs(dy - (-2)) <= 1)
    }

    @Test
    fun findHorizontalOverlapMatchesKnownSeam() {
        val w = 80
        val h = 32
        val scene = IntArray(132 * h) { i ->
            val x = i % 132
            val y = i / 132
            ((x * 7 + y * 3 + (x * x) % 29) and 0xFF)
        }
        val left = IntArray(w * h)
        val right = IntArray(w * h)
        val trueOverlap = 28
        val rightStart = w - trueOverlap // 52
        for (y in 0 until h) {
            for (x in 0 until w) {
                left[y * w + x] = scene[y * 132 + x]
                right[y * w + x] = scene[y * 132 + (rightStart + x)]
            }
        }
        val found = ImageAnalysisUtils.findHorizontalOverlap(left, w, right, w, h)
        assertEquals(trueOverlap.toDouble(), found.toDouble(), 4.0)
    }
}
