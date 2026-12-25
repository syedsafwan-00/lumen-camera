package com.lumencamera.app.camera.gl

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.lumencamera.app.core.model.ColorGradingParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Offscreen EGL Pbuffer GPU renderer so saved/exported photos match the live GLSL preview
 * shader 1:1. Includes a pure-Kotlin pixel fallback if an exotic GPU rejects EGL Pbuffer sizes.
 */
object GlPhotoRenderer {

    suspend fun render(source: Bitmap, params: ColorGradingParams): Bitmap =
        withContext(Dispatchers.Default) {
            if (params.isIdentity) return@withContext source
            runCatching { renderWithEgl(source, params) }
                .getOrElse { renderSoftwareFallback(source, params) }
        }

    private fun renderWithEgl(source: Bitmap, params: ColorGradingParams): Bitmap {
        val width = source.width
        val height = source.height
        val eglDisplay: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(eglDisplay !== EGL14.EGL_NO_DISPLAY) { "No EGL display" }

        val version = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize failed" }

        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
            "No EGL config"
        }
        val config = configs[0]!!

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val eglContext: EGLContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        check(eglContext !== EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

        val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
        val eglSurface: EGLSurface = EGL14.eglCreatePbufferSurface(eglDisplay, config, pbufferAttribs, 0)
        check(eglSurface !== EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }

        try {
            check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed" }

            // Check hardware max texture size
            val maxTex = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
            check(width <= maxTex[0] && height <= maxTex[0]) { "Image exceeds GPU max texture size" }

            val shader = GlShaderProgram(isExternalOes = false)
            check(shader.create()) { "Shader creation failed" }

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)

            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
            shader.use()
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texIds[0])
            shader.applyUniforms(
                params = params,
                texMatrix = identity,
                mvpMatrix = identity,
                texWidth = width,
                texHeight = height,
                timeSec = 1.23f,
                showZebra = false,
                showFocusPeaking = false,
                showHighlightClip = false,
                showShadowClip = false
            )

            val quad = floatBuf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            // Keep Y-oriented upright matching glReadPixels
            val uv = floatBuf(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            val pos = shader.positionHandle()
            val tc = shader.texCoordHandle()
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glEnableVertexAttribArray(tc)
            GLES20.glVertexAttribPointer(tc, 2, GLES20.GL_FLOAT, false, 0, uv)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(pos)
            GLES20.glDisableVertexAttribArray(tc)
            GLES20.glFinish()

            val pixelBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelBuf)
            pixelBuf.rewind()

            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            out.copyPixelsFromBuffer(pixelBuf)

            GLES20.glDeleteTextures(1, texIds, 0)
            shader.release()
            return out
        } finally {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
    }

    /**
     * Exact Kotlin mirror of our GLSL fragment math for deterministic JVM testing and GPU fallback.
     */
    fun applyPixelGrading(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        u: Float,
        v: Float,
        params: ColorGradingParams
    ): Triple<Float, Float, Float> {
        val eff = params.effective()
        var r = (rIn * (1f + eff.brightness * 0.65f) + eff.brightness * 0.14f).coerceIn(0f, 1f)
        var g = (gIn * (1f + eff.brightness * 0.65f) + eff.brightness * 0.14f).coerceIn(0f, 1f)
        var b = (bIn * (1f + eff.brightness * 0.65f) + eff.brightness * 0.14f).coerceIn(0f, 1f)

        r = (r + eff.temperature * 0.14f + eff.tint * 0.04f).coerceIn(0f, 1f)
        g = (g - eff.tint * 0.10f).coerceIn(0f, 1f)
        b = (b - eff.temperature * 0.14f + eff.tint * 0.04f).coerceIn(0f, 1f)

        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val shadowMask = (1f - l).pow(2f)
        val hiMask = l.pow(2f)
        val hsDelta = eff.shadows * shadowMask * 0.35f + eff.highlights * hiMask * 0.35f
        r = (r + hsDelta).coerceIn(0f, 1f)
        g = (g + hsDelta).coerceIn(0f, 1f)
        b = (b + hsDelta).coerceIn(0f, 1f)

        val cFactor = 1f + eff.contrast * 0.85f
        r = ((r - 0.5f) * cFactor + 0.5f).coerceIn(0f, 1f)
        g = ((g - 0.5f) * cFactor + 0.5f).coerceIn(0f, 1f)
        b = ((b - 0.5f) * cFactor + 0.5f).coerceIn(0f, 1f)

        val toneWeight = 0.4f + 0.6f * (1f - l)
        r = (r + eff.toneR * toneWeight).coerceIn(0f, 1f)
        g = (g + eff.toneG * toneWeight).coerceIn(0f, 1f)
        b = (b + eff.toneB * toneWeight).coerceIn(0f, 1f)

        val postL = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val sat = 1f + eff.saturation
        r = (postL + (r - postL) * sat).coerceIn(0f, 1f)
        g = (postL + (g - postL) * sat).coerceIn(0f, 1f)
        b = (postL + (b - postL) * sat).coerceIn(0f, 1f)

        if (eff.fade > 0.005f) {
            r = r * (1f - eff.fade * 0.18f) + eff.fade * 0.11f
            g = g * (1f - eff.fade * 0.18f) + eff.fade * 0.11f
            b = b * (1f - eff.fade * 0.18f) + eff.fade * 0.11f
        }

        if (eff.vignette > 0.005f) {
            val dx = u - 0.5f
            val dy = v - 0.5f
            val dist = sqrt(dx * dx + dy * dy) * 1.4142f
            val t = ((dist - 0.45f) / (1.25f - 0.45f)).coerceIn(0f, 1f)
            val vig = t * t * (3f - 2f * t)
            val mul = 1f - vig * eff.vignette * 0.72f
            r *= mul; g *= mul; b *= mul
        }

        return Triple(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun renderSoftwareFallback(source: Bitmap, params: ColorGradingParams): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val eff = params.effective()
        val hasGrain = eff.grain > 0.005f

        for (y in 0 until h) {
            val v = y.toFloat() / h
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val px = pixels[idx]
                val a = px and -0x1000000
                val rIn = ((px ushr 16) and 0xFF) / 255f
                val gIn = ((px ushr 8) and 0xFF) / 255f
                val bIn = (px and 0xFF) / 255f
                var (r, g, b) = applyPixelGrading(rIn, gIn, bIn, x.toFloat() / w, v, params)
                if (hasGrain) {
                    val hVal = (((x * 374761393 + y * 668265263) xor (x * y)) and 0xFF) / 255f - 0.5f
                    val n = hVal * eff.grain * 0.16f
                    r = (r + n).coerceIn(0f, 1f)
                    g = (g + n).coerceIn(0f, 1f)
                    b = (b + n).coerceIn(0f, 1f)
                }
                val ri = (r * 255f).toInt().coerceIn(0, 255)
                val gi = (g * 255f).toInt().coerceIn(0, 255)
                val bi = (b * 255f).toInt().coerceIn(0, 255)
                pixels[idx] = a or (ri shl 16) or (gi shl 8) or bi
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun floatBuf(arr: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(arr)
                position(0)
            }
}
