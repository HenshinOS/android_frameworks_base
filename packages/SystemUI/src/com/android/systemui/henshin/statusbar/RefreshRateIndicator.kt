/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

/** How the status bar writes the refresh rate of the screen. */
enum class RefreshRateStyle(val value: Int) {
    /** Leaning digits with the unit behind them. */
    Classic(0),
    /** Three speed lines in front of the digits, lit by how high the rate is. */
    Lines(1),
    /** The digits cut out of a leaning badge. */
    Badge(2);

    companion object {
        const val KEY_ENABLED = "henshin_refresh_rate_indicator"
        const val KEY_STYLE = "henshin_refresh_rate_style"

        fun from(value: Int): RefreshRateStyle = entries.firstOrNull { it.value == value } ?: Classic
    }
}

/**
 * The rules of the refresh rate indicator. Kept free of Android so that it can be tested on the
 * host.
 */
object RefreshRateIndicator {
    private const val STANDARD_RATE = 60
    private const val LINES = 3

    /** A panel that never leaves 60 Hz has nothing to tell. */
    fun isUseful(highestRate: Int): Boolean = highestRate > STANDARD_RATE

    /** How many of the three speed lines are lit. */
    fun litLines(rate: Int, highestRate: Int): Int =
        when {
            rate <= STANDARD_RATE -> 1
            rate >= highestRate -> LINES
            else -> 2
        }

    /** Whether the system may choose any rate of the panel, from the two settings in Hz. */
    fun isAutomatic(minRate: Float, peakRate: Float, highestRate: Int): Boolean =
        minRate < highestRate - 1 && (peakRate == 0f || peakRate >= highestRate - 1)

    /**
     * Whether the indicator fits between the clock and the island. All values are in pixels from
     * the edge that the clock is at, and [islandStart] is null when there is no island.
     */
    fun fitsBeforeIsland(clockEnd: Int, width: Int, islandStart: Int?): Boolean =
        islandStart == null || clockEnd + width <= islandStart
}
