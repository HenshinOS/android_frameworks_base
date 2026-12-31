/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassStyleTest {
    @Test
    fun emptyText_isTheLiquidGlass() {
        assertEquals(GlassStyle.Liquid, GlassStyle.parse(""))
    }

    @Test
    fun brokenText_isTheLiquidGlass() {
        assertEquals(GlassStyle.Liquid, GlassStyle.parse("{blur:}"))
    }

    @Test
    fun aSavedStyle_readsBackTheSame() {
        val style =
            GlassStyle.Liquid.copy(
                blur = 22.5f,
                saturation = 1.8f,
                tint = 0xFF204060.toInt(),
                tintAlpha = .42f,
                refractionHeight = 10f,
                depth = true,
                pressScale = .9f,
                shadowColor = 0xFF102030.toInt(),
                surfaceColor = 0xFF405060.toInt(),
                highlightColor = 0xFF708090.toInt(),
                borderColor = 0xFFA0B0C0.toInt(),
            )
        assertEquals(style, GlassStyle.parse(style.toText()))
    }

    @Test
    fun aChosenColor_staysNullWhenItIsTheThemeDefault() {
        val text = GlassStyle.Liquid.toText()
        assertTrue(text.contains("\"tint\":null"))
        assertNull(GlassStyle.parse(text).tint)
    }

    @Test
    fun outOfRangeValues_areClamped() {
        val style =
            GlassStyle.parse(
                "{\"blur\":999,\"saturation\":-3,\"corner\":140,\"pressScale\":5,\"stiffness\":1}"
            )
        assertEquals(GlassStyle.MAX_BLUR, style.blur, 0f)
        assertEquals(GlassStyle.MIN_SATURATION, style.saturation, 0f)
        assertEquals(100, style.corner)
        assertEquals(GlassStyle.MAX_PRESS_SCALE, style.pressScale, 0f)
        assertEquals(GlassStyle.MIN_STIFFNESS, style.stiffness, 0f)
    }

    @Test
    fun unknownKeys_areIgnored() {
        assertEquals(18f, GlassStyle.parse("{\"blur\":18,\"future\":true}").blur, 0f)
    }

    @Test
    fun theColorsOfTheParts_areTheThemeWhenNotChosen() {
        val text = GlassStyle.Liquid.toText()
        assertTrue(text.contains("\"surfaceColor\":null"))
        assertTrue(text.contains("\"highlightColor\":null"))
        assertTrue(text.contains("\"borderColor\":null"))
        val style = GlassStyle.parse(text)
        assertNull(style.surfaceColor)
        assertNull(style.highlightColor)
        assertNull(style.borderColor)
    }

    @Test
    fun aChosenPartColor_readsBack() {
        val style = GlassStyle.parse("{\"surfaceColor\":-16777216,\"borderColor\":-65536}")
        assertEquals(0xFF000000.toInt(), style.surfaceColor)
        assertEquals(0xFFFF0000.toInt(), style.borderColor)
        assertNull(style.highlightColor)
    }

    @Test
    fun thePresetName_isKeptAndCanBeChosenAgain() {
        assertEquals(GlassStyle.Vibrant, GlassStyle.parse("{\"preset\":\"vibrant\"}"))
        assertEquals(GlassStyle.Gaussian, GlassStyle.parse("{\"preset\":\"gaussian\"}"))
        assertEquals(GlassStyle.Liquid, GlassStyle.parse("{\"preset\":\"liquid\"}"))
    }

    @Test
    fun aChangedValue_makesItCustom() {
        val style = GlassStyle.Vibrant.copy(blur = 30f)
        assertSame(GlassPreset.Custom, style.preset)
        assertEquals(GlassPreset.Vibrant, GlassStyle.Vibrant.preset)
    }

    @Test
    fun theGaussianPreset_isOnlyABlur() {
        assertEquals(0f, GlassStyle.Gaussian.refractionAmount, 0f)
        assertEquals(0f, GlassStyle.Gaussian.wave, 0f)
        assertTrue(GlassStyle.Gaussian.blur > GlassStyle.Vibrant.blur)
    }

    @Test
    fun theVibrantPreset_isMoreColorfulThanTheLiquidOne() {
        assertTrue(GlassStyle.Vibrant.saturation > GlassStyle.Liquid.saturation)
    }

    @Test
    fun thePresets_areClearGlass() {
        assertTrue(GlassStyle.Liquid.isClear)
        assertTrue(GlassStyle.Vibrant.isClear)
        assertTrue(GlassStyle.Gaussian.isClear)
    }

    @Test
    fun aPresetFromBeforeClearGlass_isTheNewOne() {
        assertEquals(
            GlassStyle.Liquid,
            GlassStyle.parse("{\"preset\":\"liquid\",\"blur\":14.0,\"tintAlpha\":1.0}"),
        )
    }

    @Test
    fun aStyleFromBeforeClearGlass_staysAsItWas() {
        val style = GlassStyle.parse("{\"preset\":\"custom\",\"blur\":9,\"tintAlpha\":0.5}")
        assertEquals(false, style.isClear)
        assertEquals(9f, style.blur, 0f)
        assertEquals(0f, style.wave, 0f)
    }

    @Test
    fun aSlider_readsBackWhatItSet() {
        val style = GlassStyle.Liquid.withBend(.4f).withRim(.3f).withShade(.7f).withBounce(.9f)
        assertEquals(.4f, style.bend, .001f)
        assertEquals(.3f, style.rim, .001f)
        assertEquals(.7f, style.shade, .001f)
        assertEquals(.9f, style.bounce, .001f)
        assertEquals(style, GlassStyle.parse(style.toText()))
    }
}
