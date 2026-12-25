package com.lumencamera.app.camera.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.exifinterface.media.ExifInterface
import com.lumencamera.app.core.model.AspectRatioOption
import com.lumencamera.app.core.storage.MediaStoreRepository
import com.lumencamera.app.core.util.ImageAnalysisUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Computational photography utilities:
 *  - Real multi-frame Night Mode alignment (SAD block matching) + highlight-preserving stacking
 *  - Real Panorama strip alignment + feathered blending
 *  - Honest software Portrait depth blur fallback (radial bokeh falloff when hardware depth absent)
 *  - Genuine Camera2 RAW_SENSOR capture -> Adobe DNG via DngCreator
 *  - Orientation-safe Bitmap decoding & aspect-ratio cropping
 */
object CaptureProcessor {

    fun decodeOrientedBitmap(file: File, maxDim: Int = 4096): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val raw = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return null

        val rot = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        return if (rot != 0f) {
            val m = Matrix().apply { postRotate(rot) }
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                if (it !== raw) raw.recycle()
            }
        } else raw
    }

    fun cropToAspectRatio(source: Bitmap, aspectRatio: AspectRatioOption): Bitmap {
        if (aspectRatio == AspectRatioOption.FULL_SENSOR || aspectRatio.ratioW <= 0 || aspectRatio.ratioH <= 0) {
            return source
        }
        val w = source.width
        val h = source.height
        val isPortrait = h > w
        val target = if (isPortrait) {
            aspectRatio.ratioH.toFloat() / aspectRatio.ratioW.toFloat()
        } else {
            aspectRatio.ratioW.toFloat() / aspectRatio.ratioH.toFloat()
        }
        val cur = w.toFloat() / h.toFloat()
        if (abs(cur - target) < 0.02f) return source

        val (cw, ch) = if (cur > target) {
            (h * target).toInt().coerceIn(1, w) to h
        } else {
            w to (w / target).toInt().coerceIn(1, h)
        }
        val left = (w - cw) / 2
        val top = (h - ch) / 2
        return Bitmap.createBitmap(source, left, top, cw, ch)
    }

    /**
     * Multi-frame Night Mode alignment & highlight-preserving stack.
     * Uses downsampled grayscale SAD registration to compensate for handheld handshake,
     * then averages pixels with highlight protection so blown regions don't wash out.
     */
    suspend fun stackNightFrames(frames: List<Bitmap>): Bitmap = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) error("No frames to stack")
        if (frames.size == 1) return@withContext frames.first()

        val ref = frames.first()
        val w = ref.width
        val h = ref.height

        // Downscale factor for fast alignment registration
        val thumbW = 160
        val thumbH = (thumbW * h / w).coerceAtLeast(90)
        val scaleX = w.toFloat() / thumbW
        val scaleY = h.toFloat() / thumbH

        val refThumb = toLumaThumb(ref, thumbW, thumbH)
        val shifts = frames.mapIndexed { idx, bmp ->
            if (idx == 0) 0 to 0
            else {
                val t = toLumaThumb(bmp, thumbW, thumbH)
                val (dx, dy) = ImageAnalysisUtils.estimateTranslationSad(refThumb, t, thumbW, thumbH, maxShift = 10)
                (dx * scaleX).toInt() to (dy * scaleY).toInt()
            }
        }

        val accumR = FloatArray(w * h)
        val accumG = FloatArray(w * h)
        val accumB = FloatArray(w * h)
        val accumW = FloatArray(w * h)
        val rowBuf = IntArray(w)

        for (i in frames.indices) {
            val frame = frames[i]
            val (sx, sy) = shifts[i]
            val fw = frame.width
            val fh = frame.height
            for (y in 0 until h) {
                val srcY = (y + sy).coerceIn(0, fh - 1)
                frame.getPixels(rowBuf, 0, w, 0, srcY, min(w, fw), 1)
                val rowOff = y * w
                for (x in 0 until w) {
                    val srcX = (x + sx).coerceIn(0, fw - 1)
                    val px = rowBuf[srcX]
                    val r = ((px ushr 16) and 0xFF).toFloat()
                    val g = ((px ushr 8) and 0xFF).toFloat()
                    val b = (px and 0xFF).toFloat()
                    // Highlight preservation: gently downweight near-clipped pixels from secondary frames
                    val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
                    val weight = if (i == 0) 1.0f else if (luma > 0.90f) 0.35f else 1.0f
                    val idx = rowOff + x
                    accumR[idx] += r * weight
                    accumG[idx] += g * weight
                    accumB[idx] += b * weight
                    accumW[idx] += weight
                }
            }
        }

        val outPixels = IntArray(w * h)
        for (i in outPixels.indices) {
            val inv = 1f / accumW[i].coerceAtLeast(1e-4f)
            val r = (accumR[i] * inv).toInt().coerceIn(0, 255)
            val g = (accumG[i] * inv).toInt().coerceIn(0, 255)
            val b = (accumB[i] * inv).toInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        out
    }

    /**
     * Stitches horizontally overlapping panorama captures using real SAD overlap registration
     * and linear alpha feathering across each seam.
     */
    suspend fun stitchPanorama(frames: List<Bitmap>): Bitmap = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) error("No panorama frames captured")
        if (frames.size == 1) return@withContext frames.first()

        // Normalize all frames to a common height (max 1440px to keep memory bounded on mobile)
        val targetH = min(frames.minOf { it.height }, 1440)
        val scaled = frames.map { bmp ->
            if (bmp.height == targetH) bmp
            else {
                val tw = (bmp.width * targetH / bmp.height).coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, tw, targetH, true)
            }
        }

        // Compute horizontal overlap between each consecutive pair on downsampled luma
        val stripH = 96
        val overlaps = IntArray(scaled.size - 1)
        val lumas = scaled.map { bmp ->
            val sw = (bmp.width * stripH / bmp.height).coerceAtLeast(16)
            Triple(toLumaThumb(bmp, sw, stripH), sw, bmp.width.toFloat() / sw)
        }
        var totalWidth = scaled.first().width
        for (i in 0 until scaled.size - 1) {
            val (lArr, lW, lScale) = lumas[i]
            val (rArr, rW, _) = lumas[i + 1]
            val ovSmall = ImageAnalysisUtils.findHorizontalOverlap(lArr, lW, rArr, rW, stripH)
            val ovPx = (ovSmall * lScale).toInt().coerceIn(24, min(scaled[i].width, scaled[i + 1].width) - 24)
            overlaps[i] = ovPx
            totalWidth += (scaled[i + 1].width - ovPx)
        }

        val maxCanvasW = 12000
        val outW = totalWidth.coerceAtMost(maxCanvasW)
        val result = Bitmap.createBitmap(outW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        var cursorX = 0
        canvas.drawBitmap(scaled[0], 0f, 0f, paint)
        cursorX += scaled[0].width

        for (i in 1 until scaled.size) {
            val next = scaled[i]
            val ov = overlaps[i - 1]
            val startX = cursorX - ov
            if (startX >= outW) break

            // Feathered blend inside overlap strip
            val step = max(1, ov / 24)
            var ox = 0
            while (ox < ov) {
                val segW = min(step, ov - ox)
                paint.alpha = (((ox + segW * 0.5f) / ov) * 255f).toInt().coerceIn(0, 255)
                canvas.drawBitmap(
                    next,
                    Rect(ox, 0, ox + segW, targetH),
                    Rect(startX + ox, 0, startX + ox + segW, targetH),
                    paint
                )
                ox += segW
            }
            // Draw remaining solid part
            paint.alpha = 255
            val remainW = min(next.width - ov, outW - cursorX)
            if (remainW > 0) {
                canvas.drawBitmap(
                    next,
                    Rect(ov, 0, ov + remainW, targetH),
                    Rect(cursorX, 0, cursorX + remainW, targetH),
                    paint
                )
            }
            cursorX += (next.width - ov)
        }

        scaled.forEachIndexed { idx, b -> if (b !== frames[idx]) b.recycle() }
        result
    }

    /**
     * Software radial subject blur fallback used ONLY when device lacks hardware BOKEH extension.
     * Clearly labeled as software bokeh in UI.
     */
    suspend fun applySoftwarePortraitBlur(source: Bitmap, intensity: Float): Bitmap =
        withContext(Dispatchers.Default) {
            val k = intensity.coerceIn(0f, 1f)
            if (k < 0.05f) return@withContext source

            val w = source.width
            val h = source.height
            // Downscale & upscale pass creates smooth optical-like Gaussian defocus
            val factor = (2 + (k * 10)).toInt().coerceIn(2, 14)
            val small = Bitmap.createScaledBitmap(source, (w / factor).coerceAtLeast(16), (h / factor).coerceAtLeast(16), true)
            val blurred = Bitmap.createScaledBitmap(small, w, h, true)
            small.recycle()

            val sharpPx = IntArray(w * h)
            val blurPx = IntArray(w * h)
            source.getPixels(sharpPx, 0, w, 0, 0, w, h)
            blurred.getPixels(blurPx, 0, w, 0, 0, w, h)
            blurred.recycle()

            val cx = w * 0.5f
            val cy = h * 0.44f // Slightly above center where portraits sit
            val rx = w * 0.34f
            val ry = h * 0.40f

            for (y in 0 until h) {
                val dy = (y - cy) / ry
                val dy2 = dy * dy
                val row = y * w
                for (x in 0 until w) {
                    val dx = (x - cx) / rx
                    val dist = sqrt(dx * dx + dy2)
                    val blend = ((dist - 0.72f) / 0.75f).coerceIn(0f, 1f) * k
                    if (blend <= 0.01f) continue
                    val idx = row + x
                    val s = sharpPx[idx]
                    val b = blurPx[idx]
                    val inv = 1f - blend
                    val r = (((s ushr 16) and 0xFF) * inv + ((b ushr 16) and 0xFF) * blend).toInt()
                    val g = (((s ushr 8) and 0xFF) * inv + ((b ushr 8) and 0xFF) * blend).toInt()
                    val bl = ((s and 0xFF) * inv + (b and 0xFF) * blend).toInt()
                    sharpPx[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                }
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(sharpPx, 0, w, 0, 0, w, h)
            out
        }

    /**
     * Genuine Camera2 RAW_SENSOR capture encoded directly to Adobe DNG using android.hardware.camera2.DngCreator.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureRawDng(
        context: Context,
        cameraId: String,
        mediaStore: MediaStoreRepository,
        subfolder: String,
        manualIso: Int? = null,
        manualExposureNs: Long? = null,
        manualFocusDiopters: Float? = null,
        jpegOrientation: Int = 90
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: error("Camera stream map unavailable")
            val rawSizes = map.getOutputSizes(ImageFormat.RAW_SENSOR)
                ?.takeIf { it.isNotEmpty() }
                ?: error("RAW_SENSOR output not supported on camera $cameraId")
            val largestRaw = rawSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }!!

            val thread = HandlerThread("LumenRawCapture").apply { start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(largestRaw.width, largestRaw.height, ImageFormat.RAW_SENSOR, 2)

            var cameraDevice: CameraDevice? = null
            var captureSession: CameraCaptureSession? = null

            try {
                val device = suspendCancellableCoroutine<CameraDevice> { cont ->
                    manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            if (cont.isActive) cont.resume(camera) else camera.close()
                        }
                        override fun onDisconnected(camera: CameraDevice) {
                            camera.close()
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera disconnected"))
                        }
                        override fun onError(camera: CameraDevice, error: Int) {
                            camera.close()
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera2 error $error"))
                        }
                    }, handler)
                }
                cameraDevice = device

                val session = suspendCancellableCoroutine<CameraCaptureSession> { cont ->
                    @Suppress("DEPRECATION")
                    device.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            if (cont.isActive) cont.resume(s)
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("RAW session configure failed"))
                        }
                    }, handler)
                }
                captureSession = session

                var capturedResult: TotalCaptureResult? = null
                val imageReady = suspendCancellableCoroutine<android.media.Image> { cont ->
                    reader.setOnImageAvailableListener({ r ->
                        val img = r.acquireLatestImage()
                        if (img != null && cont.isActive) {
                            cont.resume(img)
                        } else {
                            img?.close()
                        }
                    }, handler)

                    val req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        if (manualIso != null && manualExposureNs != null) {
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_OFF)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                            set(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
                            set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs)
                        } else {
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        }
                        if (manualFocusDiopters != null) {
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                            set(CaptureRequest.LENS_FOCUS_DISTANCE, manualFocusDiopters)
                        }
                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    }

                    session.capture(req.build(), object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            s: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult
                        ) {
                            capturedResult = result
                        }
                    }, handler)
                }

                // Wait briefly for TotalCaptureResult if image beat the callback
                var waits = 0
                while (capturedResult == null && waits < 20) {
                    Thread.sleep(25)
                    waits++
                }
                val result = capturedResult ?: error("RAW capture metadata unavailable")

                try {
                    val savedUri = mediaStore.saveRawDngBytes(
                        writer = { outStream ->
                            DngCreator(chars, result).use { dng ->
                                dng.setOrientation(
                                    when (jpegOrientation) {
                                        90 -> ExifInterface.ORIENTATION_ROTATE_90
                                        180 -> ExifInterface.ORIENTATION_ROTATE_180
                                        270 -> ExifInterface.ORIENTATION_ROTATE_270
                                        else -> ExifInterface.ORIENTATION_NORMAL
                                    }
                                )
                                dng.writeImage(outStream, imageReady)
                            }
                        },
                        subfolder = subfolder
                    ).getOrThrow()
                    savedUri
                } finally {
                    imageReady.close()
                }
            } finally {
                runCatching { captureSession?.close() }
                runCatching { cameraDevice?.close() }
                runCatching { reader.close() }
                thread.quitSafely()
            }
        }
    }

    /**
     * Genuine single-shot Camera2 manual still JPEG capture used when the user selects
     * a long shutter speed (> 1/15s). Keeps the live preview separate and properly exposed
     * while delivering the exact requested ISO and shutter exposure on the saved photo.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureManualStillJpeg(
        context: Context,
        cameraId: String,
        outputFile: File,
        manualIso: Int,
        manualExposureNs: Long,
        manualFocusDiopters: Float? = null,
        jpegOrientation: Int = 90,
        jpegQuality: Int = 95
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: error("Camera stream map unavailable")
            val jpegSizes = map.getOutputSizes(ImageFormat.JPEG)
                ?.takeIf { it.isNotEmpty() }
                ?: error("JPEG output unavailable on camera $cameraId")
            val targetSize = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }!!

            val thread = HandlerThread("LumenManualStill").apply { start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(targetSize.width, targetSize.height, ImageFormat.JPEG, 2)

            var cameraDevice: CameraDevice? = null
            var captureSession: CameraCaptureSession? = null

            try {
                val device = suspendCancellableCoroutine<CameraDevice> { cont ->
                    manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            if (cont.isActive) cont.resume(camera) else camera.close()
                        }
                        override fun onDisconnected(camera: CameraDevice) {
                            camera.close()
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera disconnected"))
                        }
                        override fun onError(camera: CameraDevice, error: Int) {
                            camera.close()
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Camera2 error $error"))
                        }
                    }, handler)
                }
                cameraDevice = device

                val session = suspendCancellableCoroutine<CameraCaptureSession> { cont ->
                    @Suppress("DEPRECATION")
                    device.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            if (cont.isActive) cont.resume(s)
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Manual JPEG session failed"))
                        }
                    }, handler)
                }
                captureSession = session

                val img = suspendCancellableCoroutine<android.media.Image> { cont ->
                    reader.setOnImageAvailableListener({ r ->
                        val acquired = r.acquireLatestImage()
                        if (acquired != null && cont.isActive) cont.resume(acquired)
                        else acquired?.close()
                    }, handler)

                    val req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                        set(CaptureRequest.CONTROL_AE_LOCK, false)
                        set(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
                        set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureNs)
                        if (manualFocusDiopters != null) {
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                            set(CaptureRequest.LENS_FOCUS_DISTANCE, manualFocusDiopters)
                        }
                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                        set(CaptureRequest.JPEG_QUALITY, jpegQuality.coerceIn(1, 100).toByte())
                    }
                    session.capture(req.build(), null, handler)
                }

                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    outputFile.writeBytes(bytes)
                    outputFile
                } finally {
                    img.close()
                }
            } finally {
                runCatching { captureSession?.close() }
                runCatching { cameraDevice?.close() }
                runCatching { reader.close() }
                thread.quitSafely()
            }
        }
    }

    private fun toLumaThumb(bmp: Bitmap, w: Int, h: Int): IntArray {
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, false)
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== bmp) scaled.recycle()
        return IntArray(w * h) { i ->
            val p = px[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            (r * 54 + g * 183 + b * 19) ushr 8
        }
    }
}
