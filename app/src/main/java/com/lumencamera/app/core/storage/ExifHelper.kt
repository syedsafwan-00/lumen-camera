package com.lumencamera.app.core.storage

import android.content.Context
import android.location.Location
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.lumencamera.app.core.model.MediaItem
import com.lumencamera.app.core.model.MediaMetadata
import com.lumencamera.app.core.util.Formatters
import java.io.File
import java.util.Locale

object ExifHelper {

    fun writeMetadataToFile(
        file: File,
        iso: Int? = null,
        exposureTimeNs: Long? = null,
        aperture: Float? = null,
        focalLengthMm: Float? = null,
        location: Location? = null,
        orientation: Int? = null
    ) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Lumen Camera")
            orientation?.let { exif.setAttribute(ExifInterface.TAG_ORIENTATION, it.toString()) }
            iso?.let { exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it.toString()) }
            exposureTimeNs?.let {
                exif.setAttribute(
                    ExifInterface.TAG_EXPOSURE_TIME,
                    String.format(Locale.US, "%.8f", it / 1_000_000_000.0)
                )
            }
            aperture?.let {
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", it))
            }
            focalLengthMm?.let {
                val num = (it * 100f).toInt()
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$num/100")
            }
            location?.let { exif.setGpsInfo(it) }
            exif.saveAttributes()
        }
    }

    fun copyExif(sourcePath: String, destPath: String) {
        runCatching {
            val src = ExifInterface(sourcePath)
            val dst = ExifInterface(destPath)
            val tags = listOf(
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_FLASH,
                ExifInterface.TAG_GPS_LATITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LONGITUDE_REF
            )
            for (tag in tags) {
                src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
            }
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "Lumen Camera")
            dst.saveAttributes()
        }
    }

    fun readMetadata(context: Context, item: MediaItem): MediaMetadata {
        val uri = Uri.parse(item.uriString)
        var makeModel: String? = null
        var aperture: String? = null
        var shutter: String? = null
        var iso: String? = null
        var focalLength: String? = null
        var exposureBias: String? = null
        var whiteBalance: String? = null
        var flash: String? = null
        var location: String? = null
        var colorSpace: String? = null

        if (item.type == com.lumencamera.app.core.model.MediaType.PHOTO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()
                    makeModel = listOfNotNull(make, model)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")
                        .takeIf { it.isNotBlank() }

                    exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                        .takeIf { it > 0 }
                        ?.let { aperture = String.format(Locale.US, "ƒ/%.1f", it) }

                    exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                        .takeIf { it > 0 }
                        ?.let { shutter = Formatters.formatShutterSpeed((it * 1_000_000_000.0).toLong()) }

                    exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { iso = "ISO $it" }

                    exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                        .takeIf { it > 0 }
                        ?.let {
                            val eq35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
                            focalLength = if (eq35 > 0) {
                                String.format(Locale.US, "%.2f mm (%dmm eq)", it, eq35)
                            } else {
                                String.format(Locale.US, "%.2f mm", it)
                            }
                        }

                    exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN)
                        .takeIf { !it.isNaN() }
                        ?.let { exposureBias = String.format(Locale.US, "%+.1f EV", it) }

                    whiteBalance = when (exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)) {
                        ExifInterface.WHITE_BALANCE_AUTO.toInt() -> "Auto"
                        ExifInterface.WHITE_BALANCE_MANUAL.toInt() -> "Manual"
                        else -> null
                    }

                    flash = when (exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)) {
                        -1 -> null
                        0 -> "Did not fire"
                        else -> if ((exif.getAttributeInt(ExifInterface.TAG_FLASH, 0) and 1) != 0) "Fired" else "Did not fire"
                    }

                    exif.latLong?.let { latLng ->
                        location = String.format(Locale.US, "%.5f, %.5f", latLng[0], latLng[1])
                    }

                    colorSpace = when (exif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, -1)) {
                        1 -> "sRGB"
                        65535 -> "Uncalibrated / Wide"
                        else -> null
                    }
                }
            }
        }

        val mp = if (item.width > 0 && item.height > 0) {
            String.format(Locale.US, "%.1f MP", (item.width.toLong() * item.height.toLong()) / 1_000_000.0)
        } else null

        return MediaMetadata(
            fileName = item.displayName,
            mimeType = item.mimeType,
            dimensions = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height}" else "Unknown",
            megapixels = mp,
            fileSize = Formatters.formatStorageBytes(item.sizeBytes),
            dateTaken = Formatters.formatTimestamp(item.dateTakenMs),
            cameraMakeModel = makeModel,
            aperture = aperture,
            shutterSpeed = shutter,
            iso = iso,
            focalLength = focalLength,
            exposureBias = exposureBias,
            whiteBalance = whiteBalance,
            flash = flash,
            location = location,
            duration = if (item.durationMs > 0) Formatters.formatDuration(item.durationMs) else null,
            colorSpace = colorSpace,
            storagePath = item.relativePath.takeIf { it.isNotBlank() }
        )
    }
}
