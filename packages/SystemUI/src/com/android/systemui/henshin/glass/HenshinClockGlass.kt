/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.henshin.lockscreen.ClockBackdrop
import kotlinx.coroutines.flow.filterNotNull

/** So little that the wallpaper is still known in the digits, while a line in it is not. */
private val BLUR = 7.dp

/**
 * Gives the wallpaper to the clock of the lock screen. The last picture stays, as the next one is
 * mostly the same and comes only after the screen is on.
 */
@Composable
fun HenshinClockGlass(capture: HenshinScreenCapture) {
    val root = LocalView.current.rootView
    val screen =
        rememberHenshinScreen(capture, isWanted = true, BLUR, isLockscreen = true, isForText = false)
            ?: return
    LaunchedEffect(screen, root) {
        snapshotFlow { screen.picture }
            .filterNotNull()
            .collect {
                ClockBackdrop.current =
                    ClockBackdrop.ofWindow(it.asAndroidBitmap(), root, screen.scale)
            }
    }
}
