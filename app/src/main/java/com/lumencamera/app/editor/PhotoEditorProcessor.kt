package com.lumencamera.app.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.lumencamera.app.camera.gl.GlPhotoRenderer
import com.lumencamera.app.core.model.ColorGradingParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Original", null),
    SQUARE("1:1", 1f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f)
}

/**
 * Non-destructive photo editor processor supporting orientation-aware decoding,
 * crop aspect ratios, rotation, flip, and GPU-accelerated color grading.
 */
object PhotoEditorProcessor {

    suspend fun decodeBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = 2048
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxDimension) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return@withContext null

            val rotationDeg = context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            if (rotationDeg != 0f) {
                val m = Matrix().apply { postRotate(rotationDeg) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else {
                raw
            }
        }.getOrNull()
    }

    suspend fun applyEdits(
        source: Bitmap,
        grading: ColorGradingParams,
        rotationDegrees: Int,
        flipHorizontal: Boolean,
        cropAspect: CropAspect
    ): Bitmap = withContext(Dispatchers.Default) {
        var current = source

        // 1. Rotate / flip
        if (rotationDegrees % 360 != 0 || flipHorizontal) {
            val m = Matrix().apply {
                if (flipHorizontal) postScale(-1f, 1f, current.width / 2f, current.height / 2f)
                if (rotationDegrees % 360 != 0) postRotate(rotationDegrees.toFloat())
            }
            val transformed = Bitmap.createBitmap(current, 0, 0, current.width, current.height, m, true)
            current = transformed
        }

        // 2. Center crop to selected aspect ratio
        val targetRatio = cropAspect.ratio
        if (targetRatio != null && targetRatio > 0f) {
            val w = current.width
            val h = current.height
            val curRatio = w.toFloat() / h.toFloat()
            val (cropW, cropH) = if (curRatio > targetRatio) {
                (h * targetRatio).toInt().coerceIn(1, w) to h
            } else {
                w to (w / targetRatio).toInt().coerceIn(1, h)
            }
            val left = ((w - cropW) / 2).coerceAtLeast(0)
            val top = ((h - cropH) / 2).coerceAtLeast(0)
            if (cropW != w || cropH != h) {
                val cropped = Bitmap.createBitmap(current, left, top, cropW, cropH)
                if (cropped !== current && current !== source) current.recycle()
                current = cropped
            }
        }

        // 3. Apply GPU color grading shader (exact match with live preview)
        if (!grading.isIdentity) {
            val graded = GlPhotoRenderer.render(current, grading)
            if (graded !== current && current !== source) current.recycle()
            current = graded
        }

        current
    }
}
