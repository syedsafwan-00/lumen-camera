package com.lumencamera.app

import com.lumencamera.app.camera.gl.GlPhotoRenderer
import com.lumencamera.app.core.model.BuiltInFilters
import com.lumencamera.app.core.model.ColorGradingParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorGradingMathTest {

    @Test
    fun allTwelveBuiltInPresetsExistAndNaturalIsIdentity() {
        assertEquals(12, BuiltInFilters.ALL.size)
        assertTrue(BuiltInFilters.NATURAL.params.isIdentity)
        BuiltInFilters.ALL.drop(1).forEach { preset ->
            assertFalse("${preset.name} should modify image", preset.params.isIdentity)
        }
    }

    @Test
    fun zeroIntensityProducesIdentity() {
        val params = BuiltInFilters.DRAMATIC.params.copy(intensity = 0f)
        assertTrue(params.isIdentity)
        val (r, g, b) = GlPhotoRenderer.applyPixelGrading(0.4f, 0.5f, 0.6f, 0.5f, 0.5f, params)
        assertEquals(0.4f, r, 0.002f)
        assertEquals(0.5f, g, 0.002f)
        assertEquals(0.6f, b, 0.002f)
    }

    @Test
    fun monochromePresetOutputsNeutralGrey() {
        val (r, g, b) = GlPhotoRenderer.applyPixelGrading(0.9f, 0.2f, 0.1f, 0.5f, 0.5f, BuiltInFilters.BLACK_AND_WHITE.params)
        assertEquals(r, g, 0.01f)
        assertEquals(g, b, 0.01f)
    }

    @Test
    fun warmShiftsRedUpAndBlueDown() {
        val warm = ColorGradingParams(temperature = 0.8f)
        val (r, _, b) = GlPhotoRenderer.applyPixelGrading(0.5f, 0.5f, 0.5f, 0.5f, 0.5f, warm)
        assertTrue(r > 0.5f)
        assertTrue(b < 0.5f)
    }

    @Test
    fun vignetteDarkensCornersMoreThanCenter() {
        val vig = ColorGradingParams(vignette = 0.9f)
        val (rc, _, _) = GlPhotoRenderer.applyPixelGrading(0.7f, 0.7f, 0.7f, 0.5f, 0.5f, vig)
        val (re, _, _) = GlPhotoRenderer.applyPixelGrading(0.7f, 0.7f, 0.7f, 0.0f, 0.0f, vig)
        assertTrue("Edge $re should be darker than center $rc", re < rc)
    }

    @Test
    fun fadeLiftsPureBlack() {
        val fade = ColorGradingParams(fade = 0.8f)
        val (r, g, b) = GlPhotoRenderer.applyPixelGrading(0f, 0f, 0f, 0.5f, 0.5f, fade)
        assertTrue(r > 0.05f && g > 0.05f && b > 0.05f)
    }
}
