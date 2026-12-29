/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.controls

import com.android.systemui.henshin.controls.ControlsLayout.Companion.BRIGHTNESS
import com.android.systemui.henshin.controls.ControlsLayout.Companion.CELL
import com.android.systemui.henshin.controls.ControlsLayout.Companion.COLUMNS
import com.android.systemui.henshin.controls.ControlsLayout.Companion.LINKS
import com.android.systemui.henshin.controls.ControlsLayout.Companion.MEDIA
import com.android.systemui.henshin.controls.ControlsLayout.Companion.VOLUME

/** Arrangements to begin with. The user can change every one of them afterwards. */
enum class ControlsTemplate {
    /** Slim sliders on the left, and the cards beside them. */
    HENSHIN,
    /** Two square cards, and below them two lines of tiles beside the sliders. */
    CLASSIC,
    /** Two square cards above sliders, which are as wide as the panel. */
    BARS,
    /** The connections in one line, and the tiles right below them. */
    COMPACT;

    /** The large blocks, with the room for some [tiles] between them. */
    private fun large(tiles: Int): ControlsLayout =
        when (this) {
            HENSHIN -> ControlsLayout.START
            CLASSIC ->
                ControlsLayout(
                    listOf(
                        ControlBlock(LINKS, 0, 0, ControlSize(6, 6)),
                        ControlBlock(MEDIA, 6, 0, ControlSize(6, 6)),
                        ControlBlock(BRIGHTNESS, 6, 6, ControlSize(3, 7)),
                        ControlBlock(VOLUME, 9, 6, ControlSize(3, 7)),
                    )
                )
            BARS -> ControlsLayout.LIST
            COMPACT -> {
                // Only full lines are above the sliders, so that nothing is empty beside a tile.
                val lines = (tiles / (COLUMNS / CELL)).coerceAtMost(2)
                val top = CELL + lines * (CELL + 1)
                ControlsLayout(
                    listOf(
                        ControlBlock(LINKS, 0, 0, ControlSize(COLUMNS, CELL)),
                        ControlBlock(BRIGHTNESS, 0, top, ControlSize(6, CELL)),
                        ControlBlock(VOLUME, 6, top, ControlSize(6, CELL)),
                        ControlBlock(MEDIA, 0, top + CELL, ControlSize(COLUMNS, CELL)),
                    )
                )
            }
        }

    /** With the [tiles] of the user in their order. Those [inLinks] are in the card already. */
    fun layout(tiles: List<String>, inLinks: Set<String>): ControlsLayout =
        large(tiles.count { it !in inLinks }).withTiles(tiles, inLinks)
}
