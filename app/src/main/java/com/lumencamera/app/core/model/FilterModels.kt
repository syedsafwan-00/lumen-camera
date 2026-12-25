package com.lumencamera.app.core.model

import kotlinx.serialization.Serializable

@Serializable
data class ColorGradingParams(
    val brightness: Float = 0f,      // -1f .. +1f (EV-like exposure lift)
    val contrast: Float = 0f,        // -1f .. +1f
    val saturation: Float = 0f,      // -1f .. +1f
    val highlights: Float = 0f,      // -1f .. +1f (recover or boost)
    val shadows: Float = 0f,         // -1f .. +1f (lift or deepen)
    val temperature: Float = 0f,     // -1f (cool) .. +1f (warm)
    val tint: Float = 0f,            // -1f (green) .. +1f (magenta)
    val sharpness: Float = 0f,       // 0f .. 1f
    val fade: Float = 0f,            // 0f .. 1f (lifted matte blacks)
    val vignette: Float = 0f,        // 0f .. 1f
    val grain: Float = 0f,           // 0f .. 1f
    val intensity: Float = 1f,       // 0f .. 1f master mix
    val monochrome: Boolean = false,
    val toneR: Float = 0f,           // subtle split-tone shadow/mid RGB tint
    val toneG: Float = 0f,
    val toneB: Float = 0f
) {
    val isIdentity: Boolean
        get() = intensity <= 0.001f || (
            brightness == 0f && contrast == 0f && saturation == 0f &&
                highlights == 0f && shadows == 0f && temperature == 0f &&
                tint == 0f && sharpness == 0f && fade == 0f &&
                vignette == 0f && grain == 0f && !monochrome &&
                toneR == 0f && toneG == 0f && toneB == 0f
            )

    fun effective(): ColorGradingParams {
        val k = intensity.coerceIn(0f, 1f)
        return copy(
            brightness = brightness * k,
            contrast = contrast * k,
            saturation = if (monochrome) -1f * k + saturation * (1f - k) else saturation * k,
            highlights = highlights * k,
            shadows = shadows * k,
            temperature = temperature * k,
            tint = tint * k,
            sharpness = sharpness * k,
            fade = fade * k,
            vignette = vignette * k,
            grain = grain * k,
            toneR = toneR * k,
            toneG = toneG * k,
            toneB = toneB * k
        )
    }

    fun mergedWithAdjustment(adj: ColorGradingParams): ColorGradingParams {
        return ColorGradingParams(
            brightness = (brightness + adj.brightness).coerceIn(-1f, 1f),
            contrast = (contrast + adj.contrast).coerceIn(-1f, 1f),
            saturation = (saturation + adj.saturation).coerceIn(-1f, 1f),
            highlights = (highlights + adj.highlights).coerceIn(-1f, 1f),
            shadows = (shadows + adj.shadows).coerceIn(-1f, 1f),
            temperature = (temperature + adj.temperature).coerceIn(-1f, 1f),
            tint = (tint + adj.tint).coerceIn(-1f, 1f),
            sharpness = (sharpness + adj.sharpness).coerceIn(0f, 1f),
            fade = (fade + adj.fade).coerceIn(0f, 1f),
            vignette = (vignette + adj.vignette).coerceIn(0f, 1f),
            grain = (grain + adj.grain).coerceIn(0f, 1f),
            intensity = intensity.coerceIn(0f, 1f),
            monochrome = monochrome || adj.monochrome,
            toneR = (toneR + adj.toneR).coerceIn(-0.4f, 0.4f),
            toneG = (toneG + adj.toneG).coerceIn(-0.4f, 0.4f),
            toneB = (toneB + adj.toneB).coerceIn(-0.4f, 0.4f)
        )
    }
}

@Serializable
data class FilterPreset(
    val id: String,
    val name: String,
    val params: ColorGradingParams,
    val isBuiltIn: Boolean = true
)

object BuiltInFilters {
    val NATURAL = FilterPreset(
        id = "natural",
        name = "Natural",
        params = ColorGradingParams()
    )

    val CINEMATIC = FilterPreset(
        id = "cinematic",
        name = "Cinematic",
        params = ColorGradingParams(
            contrast = 0.24f,
            saturation = -0.14f,
            highlights = -0.22f,
            shadows = -0.08f,
            temperature = -0.06f,
            fade = 0.08f,
            vignette = 0.28f,
            grain = 0.14f,
            toneR = -0.04f,
            toneG = 0.01f,
            toneB = 0.06f
        )
    )

    val VINTAGE = FilterPreset(
        id = "vintage",
        name = "Vintage",
        params = ColorGradingParams(
            contrast = -0.08f,
            saturation = -0.28f,
            temperature = 0.22f,
            tint = 0.06f,
            fade = 0.28f,
            vignette = 0.34f,
            grain = 0.30f,
            toneR = 0.06f,
            toneG = 0.03f,
            toneB = -0.05f
        )
    )

    val FILM = FilterPreset(
        id = "film",
        name = "Film",
        params = ColorGradingParams(
            contrast = 0.16f,
            saturation = -0.08f,
            highlights = -0.18f,
            shadows = 0.12f,
            temperature = 0.08f,
            sharpness = 0.12f,
            fade = 0.16f,
            vignette = 0.18f,
            grain = 0.24f,
            toneR = 0.03f,
            toneG = 0.02f,
            toneB = -0.02f
        )
    )

    val WARM = FilterPreset(
        id = "warm",
        name = "Warm",
        params = ColorGradingParams(
            brightness = 0.04f,
            contrast = 0.08f,
            saturation = 0.14f,
            temperature = 0.34f,
            tint = 0.04f,
            highlights = -0.08f
        )
    )

    val COOL = FilterPreset(
        id = "cool",
        name = "Cool",
        params = ColorGradingParams(
            contrast = 0.10f,
            saturation = -0.06f,
            temperature = -0.34f,
            tint = -0.04f,
            shadows = 0.04f
        )
    )

    val MOODY = FilterPreset(
        id = "moody",
        name = "Moody",
        params = ColorGradingParams(
            brightness = -0.12f,
            contrast = 0.30f,
            saturation = -0.32f,
            highlights = -0.26f,
            shadows = -0.20f,
            temperature = -0.10f,
            fade = 0.10f,
            vignette = 0.42f,
            grain = 0.16f
        )
    )

    val DRAMATIC = FilterPreset(
        id = "dramatic",
        name = "Dramatic",
        params = ColorGradingParams(
            brightness = -0.04f,
            contrast = 0.46f,
            saturation = 0.08f,
            highlights = -0.20f,
            shadows = -0.30f,
            sharpness = 0.32f,
            vignette = 0.45f
        )
    )

    val BLACK_AND_WHITE = FilterPreset(
        id = "bw",
        name = "B&W",
        params = ColorGradingParams(
            contrast = 0.32f,
            highlights = -0.14f,
            shadows = -0.10f,
            sharpness = 0.22f,
            vignette = 0.22f,
            grain = 0.20f,
            monochrome = true
        )
    )

    val PORTRAIT = FilterPreset(
        id = "portrait",
        name = "Portrait",
        params = ColorGradingParams(
            brightness = 0.06f,
            contrast = -0.06f,
            saturation = -0.05f,
            highlights = -0.16f,
            shadows = 0.18f,
            temperature = 0.12f,
            tint = 0.05f,
            fade = 0.06f
        )
    )

    val LANDSCAPE = FilterPreset(
        id = "landscape",
        name = "Landscape",
        params = ColorGradingParams(
            contrast = 0.20f,
            saturation = 0.26f,
            highlights = -0.28f,
            shadows = 0.20f,
            sharpness = 0.30f,
            temperature = 0.04f
        )
    )

    val RETRO = FilterPreset(
        id = "retro",
        name = "Retro",
        params = ColorGradingParams(
            brightness = 0.03f,
            contrast = -0.12f,
            saturation = -0.22f,
            temperature = 0.28f,
            tint = -0.08f,
            fade = 0.34f,
            vignette = 0.38f,
            grain = 0.38f,
            toneR = 0.07f,
            toneG = 0.05f,
            toneB = -0.08f
        )
    )

    val ALL: List<FilterPreset> = listOf(
        NATURAL, CINEMATIC, VINTAGE, FILM, WARM, COOL,
        MOODY, DRAMATIC, BLACK_AND_WHITE, PORTRAIT, LANDSCAPE, RETRO
    )
}
