package com.lumencamera.app.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

object Formatters {

    val STANDARD_SHUTTER_SPEEDS_NS: List<Long> = listOf(
        1_000_000_000L / 8000L,
        1_000_000_000L / 4000L,
        1_000_000_000L / 2000L,
        1_000_000_000L / 1000L,
        1_000_000_000L / 500L,
        1_000_000_000L / 250L,
        1_000_000_000L / 125L,
        1_000_000_000L / 60L,
        1_000_000_000L / 30L,
        1_000_000_000L / 15L,
        1_000_000_000L / 8L,
        1_000_000_000L / 4L,
        500_000_000L,
        1_000_000_000L,
        2_000_000_000L,
        4_000_000_000L,
        8_000_000_000L,
        15_000_000_000L,
        30_000_000_000L
    )

    val STANDARD_ISO_VALUES: List<Int> = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400,
        500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
        4000, 5000, 6400, 12800, 25600
    )

    fun formatShutterSpeed(ns: Long?): String {
        if (ns == null || ns <= 0L) return "AUTO"
        val seconds = ns / 1_000_000_000.0
        return if (seconds >= 0.3) {
            if (abs(seconds - seconds.roundToInt()) < 0.05) {
                "${seconds.roundToInt()}s"
            } else {
                String.format(Locale.US, "%.1fs", seconds)
            }
        } else {
            val denom = (1.0 / seconds).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }

    fun formatIso(iso: Int?): String = if (iso == null || iso <= 0) "AUTO" else "ISO $iso"

    fun formatAperture(aperture: Float?): String {
        if (aperture == null || aperture <= 0f) return ""
        return String.format(Locale.US, "ƒ/%.1f", aperture)
    }

    fun formatEv(evIndex: Int, step: Float): String {
        val ev = evIndex * step
        val sign = if (ev > 0.01f) "+" else ""
        return if (abs(ev) < 0.01f) "0.0 EV" else String.format(Locale.US, "%s%.1f EV", sign, ev)
    }

    fun formatFocusDistance(diopters: Float?): String {
        if (diopters == null) return "AF"
        if (diopters <= 0.05f) return "∞"
        val meters = 1.0f / diopters
        return if (meters < 1.0f) {
            "${(meters * 100f).roundToInt()} cm"
        } else {
            String.format(Locale.US, "%.1f m", meters)
        }
    }

    fun formatKelvin(kelvin: Int): String = if (kelvin <= 0) "AWB" else "${kelvin}K"

    fun formatZoomRatio(zoom: Float): String {
        return if (abs(zoom - zoom.roundToInt()) < 0.04f) {
            "${zoom.roundToInt()}×"
        } else {
            String.format(Locale.US, "%.1f×", zoom)
        }
    }

    fun formatStorageBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
            else -> {
                val mb = bytes / (1024.0 * 1024.0)
                String.format(Locale.US, "%.0f MB", mb)
            }
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return "Unknown"
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(ms))
    }

    fun fileTimestampSuffix(ms: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
        return sdf.format(Date(ms))
    }

    /**
     * Converts a linear slider value [0f..1f] logarithmically across a shutter speed range.
     */
    fun sliderToExposureTimeNs(fraction: Float, range: LongRange): Long {
        val t = fraction.coerceIn(0f, 1f).toDouble()
        val minLog = ln(range.first.coerceAtLeast(1L).toDouble())
        val maxLog = ln(range.last.coerceAtLeast(range.first + 1L).toDouble())
        return kotlin.math.exp(minLog + (maxLog - minLog) * t).toLong().coerceIn(range)
    }

    fun exposureTimeNsToSlider(ns: Long, range: LongRange): Float {
        if (range.last <= range.first) return 0f
        val minLog = ln(range.first.coerceAtLeast(1L).toDouble())
        val maxLog = ln(range.last.toDouble())
        val curLog = ln(ns.coerceIn(range).toDouble())
        return ((curLog - minLog) / (maxLog - minLog)).toFloat().coerceIn(0f, 1f)
    }

    fun sliderToIso(fraction: Float, range: IntRange): Int {
        val t = fraction.coerceIn(0f, 1f).toDouble()
        val minLog = ln(range.first.coerceAtLeast(1).toDouble())
        val maxLog = ln(range.last.coerceAtLeast(range.first + 1).toDouble())
        return kotlin.math.exp(minLog + (maxLog - minLog) * t).roundToInt().coerceIn(range)
    }

    fun isoToSlider(iso: Int, range: IntRange): Float {
        if (range.last <= range.first) return 0f
        val minLog = ln(range.first.coerceAtLeast(1).toDouble())
        val maxLog = ln(range.last.toDouble())
        val curLog = ln(iso.coerceIn(range).toDouble())
        return ((curLog - minLog) / (maxLog - minLog)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Converts color temperature in Kelvin (2000K..10000K) to normalized RGB white balance gains
     * using Tanner Helland's blackbody approximation, suitable for Camera2 RggbChannelVector.
     */
    fun kelvinToRgbGains(kelvin: Int): Triple<Float, Float, Float> {
        val temp = (kelvin.coerceIn(2000, 10000)) / 100.0
        val r: Double
        val g: Double
        val b: Double

        if (temp <= 66.0) {
            r = 255.0
            g = (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(0.0, 255.0)
            b = if (temp <= 19.0) 0.0 else (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(0.0, 255.0)
        } else {
            r = (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(0.0, 255.0)
            g = (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(0.0, 255.0)
            b = 255.0
        }

        // Invert illuminant tint into camera white-balance channel gains normalized around green
        val gSafe = g.coerceAtLeast(1.0)
        val gainR = (gSafe / r.coerceAtLeast(1.0)).toFloat().coerceIn(0.5f, 4.0f)
        val gainG = 1.0f
        val gainB = (gSafe / b.coerceAtLeast(1.0)).toFloat().coerceIn(0.5f, 4.0f)
        return Triple(gainR, gainG, gainB)
    }

    /**
     * Computes approximate 35mm-equivalent focal length from physical focal length & sensor diagonal.
     */
    fun computeEquivalent35mm(focalLengthMm: Float, sensorWidthMm: Float, sensorHeightMm: Float): Float {
        if (focalLengthMm <= 0f || sensorWidthMm <= 0f || sensorHeightMm <= 0f) return 0f
        val sensorDiag = kotlin.math.sqrt(sensorWidthMm * sensorWidthMm + sensorHeightMm * sensorHeightMm)
        if (sensorDiag <= 0f) return 0f
        val fullFrameDiag = 43.2666f
        return focalLengthMm * (fullFrameDiag / sensorDiag)
    }

    fun availableShutterSpeedsInRange(range: LongRange?): List<Long> {
        if (range == null) return emptyList()
        val list = STANDARD_SHUTTER_SPEEDS_NS.filter { it in range }.toMutableList()
        if (list.isEmpty()) {
            list.add(range.first)
            list.add((range.first + range.last) / 2L)
            list.add(range.last)
        }
        return list
    }

    fun availableIsoValuesInRange(range: IntRange?): List<Int> {
        if (range == null) return emptyList()
        val list = STANDARD_ISO_VALUES.filter { it in range }.toMutableList()
        if (list.isEmpty()) {
            list.add(range.first)
            list.add(range.last)
        }
        return list
    }

    /**
     * Estimates target video bitrate in bits per second based on resolution, FPS, and quality preset.
     */
    fun estimateVideoBitrateBps(width: Int, height: Int, fps: Int, multiplier: Float): Int {
        val pixels = width.toLong() * height.toLong()
        val baseMbps = when {
            pixels >= 7680L * 4320L -> 80f
            pixels >= 3840L * 2160L -> 42f
            pixels >= 1920L * 1080L -> 16f
            else -> 8f
        }
        val fpsFactor = when {
            fps >= 120 -> 2.2f
            fps >= 60 -> 1.45f
            else -> 1.0f
        }
        return (baseMbps * fpsFactor * multiplier * 1_000_000f).roundToInt().coerceIn(4_000_000, 160_000_000)
    }
}
