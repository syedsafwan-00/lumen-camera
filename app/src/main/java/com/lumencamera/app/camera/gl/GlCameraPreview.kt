package com.lumencamera.app.camera.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import com.lumencamera.app.core.model.ColorGradingParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware-accelerated OpenGL ES 2.0 camera preview view that implements CameraX's
 * Preview.SurfaceProvider directly onto a SurfaceTexture, rendering live filters,
 * color grading, zebra warnings, clipping indicators, and focus peaking at 60 FPS.
 */
class GlCameraPreview(context: Context) : GLSurfaceView(context) {

    private val renderer = CameraGlRenderer()

    @Volatile
    var gradingParams: ColorGradingParams = ColorGradingParams()
        set(value) {
            field = value
            renderer.gradingParams = value
        }

    @Volatile
    var showZebra: Boolean = false
        set(value) {
            field = value
            renderer.showZebra = value
        }

    @Volatile
    var showFocusPeaking: Boolean = false
        set(value) {
            field = value
            renderer.showFocusPeaking = value
        }

    @Volatile
    var showHighlightClip: Boolean = false
        set(value) {
            field = value
            renderer.showHighlightClip = value
        }

    @Volatile
    var showShadowClip: Boolean = false
        set(value) {
            field = value
            renderer.showShadowClip = value
        }

    @Volatile
    var mirrorFrontCamera: Boolean = false
        set(value) {
            field = value
            renderer.mirrorHorizontal = value
        }

    val surfaceProvider: Preview.SurfaceProvider = Preview.SurfaceProvider { request ->
        queueEvent {
            renderer.attachSurfaceRequest(request) { surface ->
                request.provideSurface(surface, ContextCompat.getMainExecutor(context)) {
                    queueEvent {
                        renderer.releaseCameraSurface()
                    }
                }
            }
        }
    }

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onDetachedFromWindow() {
        queueEvent { renderer.release() }
        super.onDetachedFromWindow()
    }

    private class CameraGlRenderer : Renderer, SurfaceTexture.OnFrameAvailableListener {

        private val shader = GlShaderProgram(isExternalOes = true)
        private var oesTextureId = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var cameraSurface: Surface? = null
        private var pendingRequest: Pair<SurfaceRequest, (Surface) -> Unit>? = null

        private val frameAvailable = AtomicBoolean(false)
        private val texMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)

        private var viewWidth = 1080
        private var viewHeight = 1920
        private var bufferWidth = 1080
        private var bufferHeight = 1440
        private var sensorRotation = 0
        private var startTimeNs = System.nanoTime()

        @Volatile var gradingParams: ColorGradingParams = ColorGradingParams()
        @Volatile var showZebra: Boolean = false
        @Volatile var showFocusPeaking: Boolean = false
        @Volatile var showHighlightClip: Boolean = false
        @Volatile var showShadowClip: Boolean = false
        @Volatile var mirrorHorizontal: Boolean = false

        private val quadVertices: FloatBuffer = createFloatBuffer(
            floatArrayOf(
                -1f, -1f,
                 1f, -1f,
                -1f,  1f,
                 1f,  1f
            )
        )

        private val texCoords: FloatBuffer = createFloatBuffer(
            floatArrayOf(
                0f, 0f,
                1f, 0f,
                0f, 1f,
                1f, 1f
            )
        )

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            Matrix.setIdentityM(texMatrix, 0)
            Matrix.setIdentityM(mvpMatrix, 0)

            shader.create()

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            oesTextureId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            surfaceTexture = SurfaceTexture(oesTextureId).apply {
                setOnFrameAvailableListener(this@CameraGlRenderer)
            }

            pendingRequest?.let { (req, cb) ->
                pendingRequest = null
                attachSurfaceRequest(req, cb)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewWidth, viewHeight)
            updateMvpMatrix()
        }

        fun attachSurfaceRequest(request: SurfaceRequest, onSurfaceReady: (Surface) -> Unit) {
            val st = surfaceTexture
            if (st == null) {
                pendingRequest = request to onSurfaceReady
                return
            }
            bufferWidth = request.resolution.width.coerceAtLeast(1)
            bufferHeight = request.resolution.height.coerceAtLeast(1)
            st.setDefaultBufferSize(bufferWidth, bufferHeight)
            cameraSurface?.release()
            val surface = Surface(st)
            cameraSurface = surface
            updateMvpMatrix()
            onSurfaceReady(surface)
        }

        fun releaseCameraSurface() {
            cameraSurface?.release()
            cameraSurface = null
        }

        override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
            frameAvailable.set(true)
        }

        override fun onDrawFrame(gl: GL10?) {
            val st = surfaceTexture ?: return
            if (frameAvailable.compareAndSet(true, false)) {
                runCatching {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                }
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            if (shader.programId == 0) return

            updateMvpMatrix()
            shader.use()
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

            val timeSec = (System.nanoTime() - startTimeNs) * 1e-9f
            shader.applyUniforms(
                params = gradingParams,
                texMatrix = texMatrix,
                mvpMatrix = mvpMatrix,
                texWidth = viewWidth,
                texHeight = viewHeight,
                timeSec = timeSec,
                showZebra = showZebra,
                showFocusPeaking = showFocusPeaking,
                showHighlightClip = showHighlightClip,
                showShadowClip = showShadowClip
            )

            val pos = shader.positionHandle()
            val tex = shader.texCoordHandle()
            GLES20.glEnableVertexAttribArray(pos)
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, quadVertices)
            GLES20.glEnableVertexAttribArray(tex)
            GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, 0, texCoords)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(pos)
            GLES20.glDisableVertexAttribArray(tex)
        }

        private fun updateMvpMatrix() {
            Matrix.setIdentityM(mvpMatrix, 0)
            if (viewWidth <= 0 || viewHeight <= 0 || bufferWidth <= 0 || bufferHeight <= 0) return

            // Portrait phone usually receives landscape sensor buffers (w > h), rotated via texMatrix
            val effBufW = if (viewHeight >= viewWidth && bufferWidth > bufferHeight) bufferHeight else bufferWidth
            val effBufH = if (viewHeight >= viewWidth && bufferWidth > bufferHeight) bufferWidth else bufferHeight

            val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
            val bufAspect = effBufW.toFloat() / effBufH.toFloat()

            var scaleX = 1f
            var scaleY = 1f
            if (bufAspect > viewAspect) {
                scaleX = bufAspect / viewAspect
            } else {
                scaleY = viewAspect / bufAspect
            }
            if (mirrorHorizontal) {
                scaleX = -scaleX
            }
            Matrix.scaleM(mvpMatrix, 0, scaleX, scaleY, 1f)
        }

        fun release() {
            releaseCameraSurface()
            surfaceTexture?.release()
            surfaceTexture = null
            if (oesTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                oesTextureId = 0
            }
            shader.release()
        }

        private fun createFloatBuffer(data: FloatArray): FloatBuffer {
            return ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(data)
                    position(0)
                }
        }
    }
}
