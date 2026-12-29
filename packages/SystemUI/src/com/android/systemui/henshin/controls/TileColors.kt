/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import com.android.systemui.henshin.volume.HenshinGlass

/** The ground of a tile that is on, and what is drawn on it. */
internal class TileColors(val ground: Color, val ink: Color)

/** The connections have a color each, by which they are told apart. All other tiles are white. */
internal fun HenshinGlass.onColors(spec: String): TileColors =
    when (spec) {
        "wifi",
        "internet" -> TileColors(accent, Color.White)
        "hotspot" -> TileColors(if (isNight) RED_NIGHT else RED_DAY, Color.White)
        "cell" -> TileColors(if (isNight) GREEN_NIGHT else GREEN_DAY, Color.White)
        "airplane" -> TileColors(GRAY, onInk)
        else -> TileColors(on, onInk)
    }

/**
 * The ground of something that can be switched. The color the user chose for all blocks is only
 * that of what is off, as nothing would show what is on otherwise.
 */
@Composable
internal fun animateGround(
    isOn: Boolean,
    glass: HenshinGlass,
    on: Color = glass.on,
    off: Color = glass.idle,
): State<Color> =
    animateColorAsState(
        if (isOn) on else glass.style.surfaceColor?.let { Color(it) } ?: off,
        label = "ground",
    )

private val RED_NIGHT = Color(0xFFFF453A)
private val RED_DAY = Color(0xFFFF3B30)
private val GREEN_NIGHT = Color(0xFF30D158)
private val GREEN_DAY = Color(0xFF28C152)
private val GRAY = Color(0xFFC3C9D3)
