package com.lumencamera.app.camera.gl

import android.opengl.GLES20
import android.util.Log
import com.lumencamera.app.core.model.ColorGradingParams

/**
 * Shared OpenGL ES 2.0 shader program powering BOTH the live camera viewfinder
 * (`samplerExternalOES`) and offscreen full-resolution photo rendering (`sampler2D`).
 * Ensures saved/exported photos match the live preview 1:1.
 */
class GlShaderProgram(private val isExternalOes: Boolean) {

    var programId: Int = 0
        private set

    private var aPosition = -1
    private var aTexCoord = -1
    private var uTexMatrix = -1
    private var uMvpMatrix = -1
    private var uTexture = -1

    // Grading uniforms
    private var uBrightness = -1
    private var uContrast = -1
    private var uSaturation = -1
    private var uHighlights = -1
    private var uShadows = -1
    private var uTemperature = -1
    private var uTint = -1
    private var uSharpness = -1
    private var uFade = -1
    private var uVignette = -1
    private var uGrain = -1
    private var uToneRgb = -1
    private var uTime = -1
    private var uTexelSize = -1

    // Live analysis overlays (only enabled on viewfinder, never baked into saved photos)
    private var uShowZebra = -1
    private var uShowFocusPeaking = -1
    private var uShowHighlightClip = -1
    private var uShowShadowClip = -1

    fun create(): Boolean {
        val vertexSrc = VERTEX_SHADER
        val fragmentSrc = buildFragmentShader(isExternalOes)

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) return false

        programId = GLES20.glCreateProgram()
        GLES20.glAttachShader(programId, vs)
        GLES20.glAttachShader(programId, fs)
        GLES20.glLinkProgram(programId)

        val linked = IntArray(1)
        GLES20.glGetProgramiv(programId, GLES20.GL_LINK_STATUS, linked, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        if (linked[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(programId)}")
            GLES20.glDeleteProgram(programId)
            programId = 0
            return false
        }

        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uTexMatrix = GLES20.glGetUniformLocation(programId, "uTexMatrix")
        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uTexture = GLES20.glGetUniformLocation(programId, "uTexture")

        uBrightness = GLES20.glGetUniformLocation(programId, "uBrightness")
        uContrast = GLES20.glGetUniformLocation(programId, "uContrast")
        uSaturation = GLES20.glGetUniformLocation(programId, "uSaturation")
        uHighlights = GLES20.glGetUniformLocation(programId, "uHighlights")
        uShadows = GLES20.glGetUniformLocation(programId, "uShadows")
        uTemperature = GLES20.glGetUniformLocation(programId, "uTemperature")
        uTint = GLES20.glGetUniformLocation(programId, "uTint")
        uSharpness = GLES20.glGetUniformLocation(programId, "uSharpness")
        uFade = GLES20.glGetUniformLocation(programId, "uFade")
        uVignette = GLES20.glGetUniformLocation(programId, "uVignette")
        uGrain = GLES20.glGetUniformLocation(programId, "uGrain")
        uToneRgb = GLES20.glGetUniformLocation(programId, "uToneRgb")
        uTime = GLES20.glGetUniformLocation(programId, "uTime")
        uTexelSize = GLES20.glGetUniformLocation(programId, "uTexelSize")

        uShowZebra = GLES20.glGetUniformLocation(programId, "uShowZebra")
        uShowFocusPeaking = GLES20.glGetUniformLocation(programId, "uShowFocusPeaking")
        uShowHighlightClip = GLES20.glGetUniformLocation(programId, "uShowHighlightClip")
        uShowShadowClip = GLES20.glGetUniformLocation(programId, "uShowShadowClip")
        return true
    }

    fun use() {
        GLES20.glUseProgram(programId)
    }

    fun applyUniforms(
        params: ColorGradingParams,
        texMatrix: FloatArray,
        mvpMatrix: FloatArray,
        texWidth: Int,
        texHeight: Int,
        timeSec: Float,
        showZebra: Boolean = false,
        showFocusPeaking: Boolean = false,
        showHighlightClip: Boolean = false,
        showShadowClip: Boolean = false
    ) {
        val eff = params.effective()
        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        GLES20.glUniformMatrix4fv(uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniform1i(uTexture, 0)

        GLES20.glUniform1f(uBrightness, eff.brightness)
        GLES20.glUniform1f(uContrast, eff.contrast)
        GLES20.glUniform1f(uSaturation, eff.saturation)
        GLES20.glUniform1f(uHighlights, eff.highlights)
        GLES20.glUniform1f(uShadows, eff.shadows)
        GLES20.glUniform1f(uTemperature, eff.temperature)
        GLES20.glUniform1f(uTint, eff.tint)
        GLES20.glUniform1f(uSharpness, eff.sharpness)
        GLES20.glUniform1f(uFade, eff.fade)
        GLES20.glUniform1f(uVignette, eff.vignette)
        GLES20.glUniform1f(uGrain, eff.grain)
        GLES20.glUniform3f(uToneRgb, eff.toneR, eff.toneG, eff.toneB)
        GLES20.glUniform1f(uTime, timeSec)
        val tw = if (texWidth > 0) 1f / texWidth else 1f / 1080f
        val th = if (texHeight > 0) 1f / texHeight else 1f / 1920f
        GLES20.glUniform2f(uTexelSize, tw, th)

        GLES20.glUniform1i(uShowZebra, if (showZebra) 1 else 0)
        GLES20.glUniform1i(uShowFocusPeaking, if (showFocusPeaking) 1 else 0)
        GLES20.glUniform1i(uShowHighlightClip, if (showHighlightClip) 1 else 0)
        GLES20.glUniform1i(uShowShadowClip, if (showShadowClip) 1 else 0)
    }

    fun positionHandle(): Int = aPosition
    fun texCoordHandle(): Int = aTexCoord

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val TAG = "GlShaderProgram"

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uMvpMatrix;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
                vScreenUv = aTexCoord.xy;
            }
        """

        private fun buildFragmentShader(isExternalOes: Boolean): String {
            val header = if (isExternalOes) {
                "#extension GL_OES_EGL_image_external : require\nprecision mediump float;\nuniform samplerExternalOES uTexture;\n"
            } else {
                "precision highp float;\nuniform sampler2D uTexture;\n"
            }
            return header + """
                varying vec2 vTexCoord;
                varying vec2 vScreenUv;

                uniform float uBrightness;
                uniform float uContrast;
                uniform float uSaturation;
                uniform float uHighlights;
                uniform float uShadows;
                uniform float uTemperature;
                uniform float uTint;
                uniform float uSharpness;
                uniform float uFade;
                uniform float uVignette;
                uniform float uGrain;
                uniform vec3 uToneRgb;
                uniform float uTime;
                uniform vec2 uTexelSize;

                uniform int uShowZebra;
                uniform int uShowFocusPeaking;
                uniform int uShowHighlightClip;
                uniform int uShowShadowClip;

                const vec3 LUMA_W = vec3(0.2126, 0.7152, 0.0722);

                float hash(vec2 p) {
                    p = fract(p * vec2(123.34, 456.21));
                    p += dot(p, p + 45.32);
                    return fract(p.x * p.y);
                }

                void main() {
                    vec3 orig = texture2D(uTexture, vTexCoord).rgb;
                    vec3 c = orig;
                    float rawLuma = dot(orig, LUMA_W);

                    // 1. Optional unsharp mask for sharpness
                    if (uSharpness > 0.005) {
                        vec3 blur = (
                            texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb +
                            texture2D(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb +
                            texture2D(uTexture, vTexCoord + vec2(0.0, uTexelSize.y)).rgb +
                            texture2D(uTexture, vTexCoord - vec2(0.0, uTexelSize.y)).rgb
                        ) * 0.25;
                        c = clamp(c + (c - blur) * (uSharpness * 1.4), 0.0, 1.0);
                    }

                    // 2. Brightness / EV lift
                    c = clamp(c * (1.0 + uBrightness * 0.65) + uBrightness * 0.14, 0.0, 1.0);

                    // 3. White balance temperature & tint
                    c.r += uTemperature * 0.14;
                    c.b -= uTemperature * 0.14;
                    c.g -= uTint * 0.10;
                    c.r += uTint * 0.04;
                    c.b += uTint * 0.04;
                    c = clamp(c, 0.0, 1.0);

                    // 4. Highlights & Shadows recovery
                    float l = dot(c, LUMA_W);
                    float shadowMask = pow(1.0 - l, 2.0);
                    float highlightMask = pow(l, 2.0);
                    c = clamp(c + uShadows * shadowMask * 0.35 + uHighlights * highlightMask * 0.35, 0.0, 1.0);

                    // 5. Contrast around 0.5 pivot
                    float contrastFactor = 1.0 + uContrast * 0.85;
                    c = clamp((c - 0.5) * contrastFactor + 0.5, 0.0, 1.0);

                    // 6. Split tone RGB shift
                    c = clamp(c + uToneRgb * (0.4 + 0.6 * (1.0 - l)), 0.0, 1.0);

                    // 7. Saturation
                    float postLuma = dot(c, LUMA_W);
                    c = clamp(mix(vec3(postLuma), c, 1.0 + uSaturation), 0.0, 1.0);

                    // 8. Matte Fade (lift blacks smoothly)
                    if (uFade > 0.005) {
                        c = c * (1.0 - uFade * 0.18) + vec3(uFade * 0.11);
                    }

                    // 9. Optical Vignette
                    if (uVignette > 0.005) {
                        vec2 centered = vScreenUv - 0.5;
                        float dist = length(centered) * 1.4142;
                        float vig = smoothstep(0.45, 1.25, dist);
                        c *= (1.0 - vig * uVignette * 0.72);
                    }

                    // 10. Subtle Film Grain
                    if (uGrain > 0.005) {
                        float n = hash(vScreenUv * vec2(1280.0, 720.0) + fract(uTime) * 17.3) - 0.5;
                        c = clamp(c + n * uGrain * 0.16, 0.0, 1.0);
                    }

                    // --- Live Viewfinder Visual Tools (never active during photo export) ---
                    if (uShowHighlightClip == 1 && rawLuma >= 0.97) {
                        c = mix(c, vec3(1.0, 0.22, 0.18), 0.65);
                    } else if (uShowShadowClip == 1 && rawLuma <= 0.03) {
                        c = mix(c, vec3(0.18, 0.45, 1.0), 0.65);
                    }

                    if (uShowZebra == 1 && rawLuma >= 0.94) {
                        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) * 0.08 + uTime * 2.5));
                        if (stripe > 0.5) {
                            c = vec3(0.95, 0.95, 0.95);
                        } else {
                            c = c * 0.3;
                        }
                    }

                    if (uShowFocusPeaking == 1) {
                        float lL = dot(texture2D(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb, LUMA_W);
                        float lR = dot(texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb, LUMA_W);
                        float lU = dot(texture2D(uTexture, vTexCoord - vec2(0.0, uTexelSize.y)).rgb, LUMA_W);
                        float lD = dot(texture2D(uTexture, vTexCoord + vec2(0.0, uTexelSize.y)).rgb, LUMA_W);
                        float edge = abs(lR - lL) + abs(lD - lU);
                        if (edge > 0.16) {
                            c = mix(c, vec3(0.90, 0.66, 0.24), clamp((edge - 0.16) * 5.0, 0.35, 0.95));
                        }
                    }

                    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
                }
            """
        }
    }
}
