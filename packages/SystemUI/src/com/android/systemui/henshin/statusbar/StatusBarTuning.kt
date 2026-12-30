/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import kotlin.math.roundToInt

/**
 * Device-agnostic status bar customization state for colored notification icons, dual status bar
 * mode, height/padding adjustments, and icon density. Kept free of Android so it can be tested on
 * the host.
 */
data class StatusBarTuning(
    val coloredNotifIcons: Boolean = false,
    val dualStatusBar: Boolean = false,
    /** Height of the second (notification) row in dual status bar mode, in dp. */
    val dualRow2HeightDp: Int = DEFAULT_DUAL_ROW2_HEIGHT_DP,
    /** Adjustment applied to the primary (row 1) status bar height, in dp (-8..16). */
    val heightOffsetDp: Int = 0,
    /** Explicit inner side padding in dp (0..20), or [USE_STYLE_SIDE_PADDING] (-1). */
    val sidePaddingDp: Int = USE_STYLE_SIDE_PADDING,
    /** Vertical content nudge inside row 1, in dp (-4..8). */
    val topPaddingOffsetDp: Int = 0,
    /** Extra spacing applied across system icons, VoLTE/SOS badges, and battery gap, in dp. */
    val systemIconSpacingDp: Int = 0,
    /** Extra spacing between notification icons, in dp. */
    val notifIconSpacingDp: Int = 0,
    /** Whether the notification icons are smaller and closer, so that more of them fit. */
    val compactNotifIcons: Boolean = true,
    /** Unified status+battery cluster mode (0=Off, 1=OrbitalRing, 2=HenshinHalo, 3=DuoPill). */
    val unifiedClusterMode: UnifiedClusterMode = UnifiedClusterMode.Off,
    /** Height of the unified cluster, in dp. The row of the status bar may hold less. */
    val clusterSizeDp: Int = DEFAULT_CLUSTER_SIZE_DP,
    /** How the refresh rate is written, or null while it is not shown. */
    val refreshRateStyle: RefreshRateStyle? = null,
) {
    fun clamped(): StatusBarTuning =
        copy(
            dualRow2HeightDp =
                dualRow2HeightDp.coerceIn(MIN_DUAL_ROW2_HEIGHT_DP, MAX_DUAL_ROW2_HEIGHT_DP),
            heightOffsetDp = heightOffsetDp.coerceIn(MIN_HEIGHT_OFFSET_DP, MAX_HEIGHT_OFFSET_DP),
            sidePaddingDp =
                if (sidePaddingDp == USE_STYLE_SIDE_PADDING) USE_STYLE_SIDE_PADDING
                else sidePaddingDp.coerceIn(MIN_SIDE_PADDING_DP, MAX_SIDE_PADDING_DP),
            topPaddingOffsetDp =
                topPaddingOffsetDp.coerceIn(MIN_TOP_OFFSET_DP, MAX_TOP_OFFSET_DP),
            systemIconSpacingDp = systemIconSpacingDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP),
            notifIconSpacingDp = notifIconSpacingDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP),
            clusterSizeDp = clusterSizeDp.coerceIn(MIN_CLUSTER_SIZE_DP, MAX_CLUSTER_SIZE_DP),
        )

    /** True when the unified status+battery cluster replaces mobile/wifi/battery indicators. */
    fun isUnifiedClusterActive(style: StatusBarStyle): Boolean =
        style != StatusBarStyle.Oem && unifiedClusterMode != UnifiedClusterMode.Off

    /**
     * The height the unified cluster gets in a row of [row1HeightPx], in pixels. A low bar, as in
     * landscape, keeps [CLUSTER_MARGIN_DP] free above and below it.
     */
    fun clusterHeightPx(row1HeightPx: Int, density: Float): Int =
        minOf(clusterSizeDp * density, row1HeightPx - 2 * CLUSTER_MARGIN_DP * density)
            .toInt()
            .coerceAtLeast(0)

    /**
     * The space between the places of two notification icons that are [slotPx] wide, in pixels. The
     * places overlap in the compact layout, and only what is drawn in them does not.
     */
    fun notifIconSpacingPx(slotPx: Int, density: Float): Int {
        val closer = if (compactNotifIcons) slotPx * (COMPACT_PITCH - 1f) else 0f
        return (closer + notifIconSpacingDp * density).roundToInt()
    }

    /** How far the first notification icon moves to the clock, in pixels. */
    fun notifIconShiftPx(slotPx: Int): Int =
        if (compactNotifIcons) (slotPx * COMPACT_SHIFT).roundToInt() else 0

    /** Dual status bar collapses automatically to a single row in landscape. */
    fun isDualBarActive(isLandscape: Boolean): Boolean = dualStatusBar && !isLandscape

    /**
     * Effective height of the primary row in pixels. Always keeps at least [MIN_ROW1_HEIGHT_DP] or
     * the hardware cutout top inset for the target rotation so content is never clipped.
     */
    fun effectiveRow1HeightPx(baseHeightPx: Int, cutoutTopPx: Int, density: Float): Int {
        val minSafePx = maxOf((MIN_ROW1_HEIGHT_DP * density).toInt(), cutoutTopPx.coerceAtLeast(0))
        return (baseHeightPx + (heightOffsetDp * density).toInt()).coerceAtLeast(minSafePx)
    }

    /** Effective total height across row 1 and optional row 2 in pixels. */
    fun effectiveTotalHeightPx(
        baseHeightPx: Int,
        cutoutTopPx: Int,
        density: Float,
        isLandscape: Boolean,
    ): Int {
        val row1 = effectiveRow1HeightPx(baseHeightPx, cutoutTopPx, density)
        val row2 =
            if (isDualBarActive(isLandscape)) (dualRow2HeightDp * density).toInt() else 0
        return row1 + row2
    }

    /** Extra height above/below the stock status bar height (never negative for HUN inset). */
    fun extraHeightForHeadsUpPx(
        baseHeightPx: Int,
        cutoutTopPx: Int,
        density: Float,
        isLandscape: Boolean,
    ): Int =
        (effectiveTotalHeightPx(baseHeightPx, cutoutTopPx, density, isLandscape) - baseHeightPx)
            .coerceAtLeast(0)

    /** Inner horizontal padding in dp for row 1 (and row 2 when dual bar is active). */
    fun effectiveSidePaddingDp(style: StatusBarStyle): Float =
        if (sidePaddingDp >= 0) sidePaddingDp.toFloat()
        else StatusBarLayout.of(style).sideInsetDp

    /** Returns `(paddingTopPx, paddingBottomPx)` so negative offsets nudge upward cleanly. */
    fun verticalPaddingsPx(baseTopPx: Int, density: Float): Pair<Int, Int> {
        val offsetPx = (topPaddingOffsetDp * density).toInt()
        return if (offsetPx >= 0) {
            (baseTopPx + offsetPx) to 0
        } else {
            baseTopPx to (-offsetPx)
        }
    }

    companion object {
        const val KEY_COLORED_NOTIF = "henshin_sb_colored_notifs"
        const val KEY_DUAL_BAR = "henshin_sb_dual_bar"
        const val KEY_DUAL_ROW2_HEIGHT_DP = "henshin_sb_row2_height_dp"
        const val KEY_HEIGHT_OFFSET_DP = "henshin_sb_height_offset_dp"
        const val KEY_SIDE_PADDING_DP = "henshin_sb_padding_side_dp"
        const val KEY_TOP_OFFSET_DP = "henshin_sb_padding_top_dp"
        const val KEY_SYSTEM_ICON_SPACING_DP = "henshin_sb_icon_spacing_dp"
        const val KEY_NOTIF_ICON_SPACING_DP = "henshin_sb_notif_spacing_dp"
        const val KEY_COMPACT_NOTIF = "henshin_sb_compact_notifs"
        const val KEY_UNIFIED_CLUSTER = "henshin_sb_unified_cluster"
        const val KEY_CLUSTER_SIZE_DP = "henshin_sb_cluster_size_dp"

        const val USE_STYLE_SIDE_PADDING = -1
        const val DEFAULT_DUAL_ROW2_HEIGHT_DP = 22
        const val MIN_DUAL_ROW2_HEIGHT_DP = 16
        const val MAX_DUAL_ROW2_HEIGHT_DP = 30
        const val MIN_ROW1_HEIGHT_DP = 24
        const val MIN_HEIGHT_OFFSET_DP = -8
        const val MAX_HEIGHT_OFFSET_DP = 16
        const val MIN_SIDE_PADDING_DP = 0
        const val MAX_SIDE_PADDING_DP = 20
        const val MIN_TOP_OFFSET_DP = -4
        const val MAX_TOP_OFFSET_DP = 8
        const val MIN_SPACING_DP = -2
        const val MAX_SPACING_DP = 8
        const val DEFAULT_CLUSTER_SIZE_DP = 28
        const val MIN_CLUSTER_SIZE_DP = 20
        const val MAX_CLUSTER_SIZE_DP = 32
        const val CLUSTER_MARGIN_DP = 1

        /** The size of a compact notification icon, of the normal one. */
        const val COMPACT_SCALE = .8f
        /** From one compact icon to the next, of the place of a normal one. */
        const val COMPACT_PITCH = .69f
        private const val COMPACT_SHIFT = .14f
        /** The width of the bar is the limit in the compact layout, and not a number. */
        const val COMPACT_MAX_ICONS = 12

        val Default = StatusBarTuning()

        private val EXCLUDED_APP_ICON_PACKAGES = setOf("android", "com.android.systemui")

        /** Returns true if a notification from [packageName] should use its launcher icon. */
        fun shouldUseAppIconForPackage(packageName: String?): Boolean =
            !packageName.isNullOrBlank() && packageName !in EXCLUDED_APP_ICON_PACKAGES

        /**
         * Maps the display cutout safe insets from [currentRotation] to the **top** inset at
         * [targetRotation] (Surface.ROTATION_* values 0..3).
         */
        fun topCutoutInsetForRotation(
            currentRotation: Int,
            targetRotation: Int,
            safeTop: Int,
            safeRight: Int,
            safeBottom: Int,
            safeLeft: Int,
        ): Int {
            val delta = ((targetRotation - currentRotation) % 4 + 4) % 4
            return when (delta) {
                0 -> safeTop
                1 -> safeRight
                2 -> safeBottom
                else -> safeLeft
            }.coerceAtLeast(0)
        }

        /**
         * Returns true if [targetRotation] puts the display in landscape orientation given the
         * current dimensions at [currentRotation]. Handles portrait-natural phones and
         * landscape-natural tablets alike.
         */
        fun isLandscapeForRotation(
            currentRotation: Int,
            targetRotation: Int,
            currentWidth: Int,
            currentHeight: Int,
        ): Boolean {
            val quarterTurnSwap = (((targetRotation - currentRotation) % 2 + 2) % 2) == 1
            val w = if (quarterTurnSwap) currentHeight else currentWidth
            val h = if (quarterTurnSwap) currentWidth else currentHeight
            return w > h
        }
    }
}
