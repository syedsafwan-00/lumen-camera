package com.lumencamera.app

import com.lumencamera.app.core.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FormattersTest {

    @Test
    fun formatShutterSpeed_fractionsAndSeconds() {
        assertEquals("AUTO", Formatters.formatShutterSpeed(null))
        assertEquals("1/1000s", Formatters.formatShutterSpeed(1_000_000L))
        assertEquals("1/250s", Formatters.formatShutterSpeed(4_000_000L))
        assertEquals("1/30s", Formatters.formatShutterSpeed(33_333_333L))
        assertEquals("0.5s", Formatters.formatShutterSpeed(500_000_000L))
        assertEquals("2s", Formatters.formatShutterSpeed(2_000_000_000L))
        assertEquals("30s", Formatters.formatShutterSpeed(30_000_000_000L))
    }

    @Test
    fun formatIsoAndEvAndFocus() {
        assertEquals("AUTO", Formatters.formatIso(null))
        assertEquals("ISO 800", Formatters.formatIso(800))
        assertEquals("0.0 EV", Formatters.formatEv(0, 0.33f))
        assertTrue(Formatters.formatEv(3, 0.33f).startsWith("+"))
        assertTrue(Formatters.formatEv(-3, 0.33f).startsWith("-"))
        assertEquals("∞", Formatters.formatFocusDistance(0f))
        assertEquals("20 cm", Formatters.formatFocusDistance(5f))
        assertEquals("2.0 m", Formatters.formatFocusDistance(0.5f))
    }

    @Test
    fun sliderRoundTrip_isoAndShutter() {
        val isoRange = 50..6400
        for (iso in listOf(50, 100, 400, 1600, 6400)) {
            val f = Formatters.isoToSlider(iso, isoRange)
            val recovered = Formatters.sliderToIso(f, isoRange)
            assertTrue("ISO $iso recovered as $recovered", abs(iso - recovered) <= 2)
        }
        val expRange = 100_000L..10_000_000_000L
        val mid = 10_000_000L
        val f = Formatters.exposureTimeNsToSlider(mid, expRange)
        val rec = Formatters.sliderToExposureTimeNs(f, expRange)
        assertTrue(abs(rec - mid) < 50_000L)
    }

    @Test
    fun kelvinToRgbGains_validRangeAndDirection() {
        val (rWarm, gWarm, bWarm) = Formatters.kelvinToRgbGains(3000)
        val (rCool, gCool, bCool) = Formatters.kelvinToRgbGains(8500)
        assertEquals(1.0f, gWarm, 0.001f)
        assertEquals(1.0f, gCool, 0.001f)
        assertTrue(rWarm in 0.5f..4.0f && bWarm in 0.5f..4.0f)
        assertTrue(rCool in 0.5f..4.0f && bCool in 0.5f..4.0f)
        // At 3000K illuminant is warm (reddish), so blue gain exceeds red gain to neutralize
        assertTrue(bWarm > rWarm)
        assertTrue(rCool > bCool)
    }

    @Test
    fun storageDurationZoomBitrate() {
        assertEquals("512 MB", Formatters.formatStorageBytes(512L * 1024 * 1024))
        assertEquals("12.5 GB", Formatters.formatStorageBytes((12.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("01:05", Formatters.formatDuration(65_000L))
        assertEquals("1:01:01", Formatters.formatDuration(3661_000L))
        assertEquals("1×", Formatters.formatZoomRatio(1.0f))
        assertEquals("0.5×", Formatters.formatZoomRatio(0.5f))
        val eq35 = Formatters.computeEquivalent35mm(4.5f, 6.4f, 4.8f)
        assertTrue(eq35 in 20f..30f)
        assertTrue(Formatters.estimateVideoBitrateBps(3840, 2160, 60, 1.5f) >
            Formatters.estimateVideoBitrateBps(1920, 1080, 30, 1.0f))
    }
}
