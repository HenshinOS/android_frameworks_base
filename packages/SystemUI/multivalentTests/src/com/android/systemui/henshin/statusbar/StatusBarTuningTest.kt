/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarTuningTest {

    @Test
    fun clamped_keepsDefaultSentinelAndBoundsValues() {
        val raw =
            StatusBarTuning(
                dualRow2HeightDp = 99,
                heightOffsetDp = -50,
                sidePaddingDp = StatusBarTuning.USE_STYLE_SIDE_PADDING,
                topPaddingOffsetDp = 42,
                systemIconSpacingDp = -10,
                notifIconSpacingDp = 25,
            )
        val clamped = raw.clamped()
        assertEquals(StatusBarTuning.MAX_DUAL_ROW2_HEIGHT_DP, clamped.dualRow2HeightDp)
        assertEquals(StatusBarTuning.MIN_HEIGHT_OFFSET_DP, clamped.heightOffsetDp)
        assertEquals(StatusBarTuning.USE_STYLE_SIDE_PADDING, clamped.sidePaddingDp)
        assertEquals(StatusBarTuning.MAX_TOP_OFFSET_DP, clamped.topPaddingOffsetDp)
        assertEquals(StatusBarTuning.MIN_SPACING_DP, clamped.systemIconSpacingDp)
        assertEquals(StatusBarTuning.MAX_SPACING_DP, clamped.notifIconSpacingDp)

        assertEquals(0, raw.copy(sidePaddingDp = -5).clamped().sidePaddingDp)
        assertEquals(20, raw.copy(sidePaddingDp = 99).clamped().sidePaddingDp)
    }

    @Test
    fun effectiveSidePaddingDp_followsStyleOnlyWhenSentinel() {
        val def = StatusBarTuning.Default
        assertEquals(4f, def.effectiveSidePaddingDp(StatusBarStyle.Henshin), 0.001f)
        assertEquals(6f, def.effectiveSidePaddingDp(StatusBarStyle.Ios), 0.001f)
        assertEquals(4f, def.effectiveSidePaddingDp(StatusBarStyle.Oem), 0.001f)

        val custom = def.copy(sidePaddingDp = 12)
        assertEquals(12f, custom.effectiveSidePaddingDp(StatusBarStyle.Henshin), 0.001f)
        assertEquals(12f, custom.effectiveSidePaddingDp(StatusBarStyle.Ios), 0.001f)
    }

    @Test
    fun effectiveRow1HeightPx_shrinksWithoutCutoutAndClampsToCutout() {
        // Density 2.0, baseHeight 32dp (64px), no cutout -> -8dp shrinks cleanly to 24dp (48px).
        val shrink = StatusBarTuning(heightOffsetDp = -8)
        assertEquals(48, shrink.effectiveRow1HeightPx(baseHeightPx = 64, cutoutTopPx = 0, density = 2f))

        // Tall cutout 34dp (68px) blocks shrinking below 68px.
        assertEquals(68, shrink.effectiveRow1HeightPx(baseHeightPx = 68, cutoutTopPx = 68, density = 2f))

        // Growing works on both flat and notched screens.
        val grow = StatusBarTuning(heightOffsetDp = 10)
        assertEquals(88, grow.effectiveRow1HeightPx(baseHeightPx = 68, cutoutTopPx = 68, density = 2f))

        // Never shrinks below 24dp even on tiny baseHeight without cutout.
        assertEquals(48, shrink.effectiveRow1HeightPx(baseHeightPx = 50, cutoutTopPx = 0, density = 2f))
    }

    @Test
    fun dualStatusBar_activeOnlyInPortraitAndAddsRow2Height() {
        val dual = StatusBarTuning(dualStatusBar = true, dualRow2HeightDp = 24)
        assertTrue(dual.isDualBarActive(isLandscape = false))
        assertFalse(dual.isDualBarActive(isLandscape = true))

        // Portrait: base 68px + row2 48px = 116px
        assertEquals(116, dual.effectiveTotalHeightPx(68, 68, 2f, isLandscape = false))
        assertEquals(48, dual.extraHeightForHeadsUpPx(68, 68, 2f, isLandscape = false))

        // Landscape: collapses to 1 row
        assertEquals(68, dual.effectiveTotalHeightPx(68, 0, 2f, isLandscape = true))
        assertEquals(0, dual.extraHeightForHeadsUpPx(68, 0, 2f, isLandscape = true))
    }

    @Test
    fun topCutoutInsetForRotation_mapsAllFourEdges() {
        // Device at ROTATION_0 with top=94, right=10, bottom=20, left=30
        assertEquals(94, StatusBarTuning.topCutoutInsetForRotation(0, 0, 94, 10, 20, 30))
        assertEquals(10, StatusBarTuning.topCutoutInsetForRotation(0, 1, 94, 10, 20, 30))
        assertEquals(20, StatusBarTuning.topCutoutInsetForRotation(0, 2, 94, 10, 20, 30))
        assertEquals(30, StatusBarTuning.topCutoutInsetForRotation(0, 3, 94, 10, 20, 30))

        // Portrait punch-hole rotated to landscape -> top inset becomes 0
        assertEquals(0, StatusBarTuning.topCutoutInsetForRotation(0, 1, 94, 0, 0, 0))
        assertEquals(0, StatusBarTuning.topCutoutInsetForRotation(0, 3, 94, 0, 0, 0))
    }

    @Test
    fun isLandscapeForRotation_handlesPhoneAndTablet() {
        // Portrait-natural phone currently at ROTATION_0 (1080x2400)
        assertFalse(StatusBarTuning.isLandscapeForRotation(0, 0, 1080, 2400))
        assertTrue(StatusBarTuning.isLandscapeForRotation(0, 1, 1080, 2400))
        assertFalse(StatusBarTuning.isLandscapeForRotation(0, 2, 1080, 2400))
        assertTrue(StatusBarTuning.isLandscapeForRotation(0, 3, 1080, 2400))

        // Landscape-natural tablet currently at ROTATION_0 (2560x1600)
        assertTrue(StatusBarTuning.isLandscapeForRotation(0, 0, 2560, 1600))
        assertFalse(StatusBarTuning.isLandscapeForRotation(0, 1, 2560, 1600))
    }

    @Test
    fun verticalPaddingsPx_splitsPositiveAndNegativeOffset() {
        assertEquals(12 to 0, StatusBarTuning(topPaddingOffsetDp = 4).verticalPaddingsPx(4, 2f))
        assertEquals(4 to 6, StatusBarTuning(topPaddingOffsetDp = -3).verticalPaddingsPx(4, 2f))
    }

    @Test
    fun clusterHeightPx_followsSizeUntilTheRowIsTooLow() {
        val def = StatusBarTuning.Default
        // A row of 34dp holds the default size.
        assertEquals(56, def.clusterHeightPx(row1HeightPx = 68, density = 2f))
        // A row of 28dp, as in landscape, keeps 1dp free above and below.
        assertEquals(52, def.clusterHeightPx(row1HeightPx = 56, density = 2f))
        assertEquals(0, def.clusterHeightPx(row1HeightPx = 0, density = 2f))

        assertEquals(20, def.copy(clusterSizeDp = 0).clamped().clusterSizeDp)
        assertEquals(32, def.copy(clusterSizeDp = 99).clamped().clusterSizeDp)
    }

    @Test
    fun shouldUseAppIconForPackage_skipsSystemPackages() {
        assertFalse(StatusBarTuning.shouldUseAppIconForPackage(null))
        assertFalse(StatusBarTuning.shouldUseAppIconForPackage(""))
        assertFalse(StatusBarTuning.shouldUseAppIconForPackage("android"))
        assertFalse(StatusBarTuning.shouldUseAppIconForPackage("com.android.systemui"))
        assertTrue(StatusBarTuning.shouldUseAppIconForPackage("com.whatsapp"))
        assertTrue(StatusBarTuning.shouldUseAppIconForPackage("org.telegram.messenger"))
    }

    @Test
    fun compactNotificationIconsAreCloserAndDoNotTouch() {
        val density = 2.75f
        val slot = 60
        val normal = StatusBarTuning(compactNotifIcons = false)
        val compact = StatusBarTuning(compactNotifIcons = true)
        assertEquals(0, normal.notifIconSpacingPx(slot, density))
        assertEquals(0, normal.notifIconShiftPx(slot))

        val pitch = slot + compact.notifIconSpacingPx(slot, density)
        val icon = 15 * density * StatusBarTuning.COMPACT_SCALE
        assertTrue(pitch < slot * .75f)
        assertTrue(pitch > icon)
        // The tightest spacing that can be set still keeps them apart.
        val tight = compact.copy(notifIconSpacingDp = -2).notifIconSpacingPx(slot, density)
        assertTrue(slot + tight > icon)
        // The first icon does not leave its container.
        assertTrue(compact.notifIconShiftPx(slot) <= (slot - icon) / 2)
    }
}
