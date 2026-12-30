/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import android.view.View
import android.view.ViewGroup
import androidx.core.view.updatePaddingRelative
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.henshin.magicbar.MagicBarHub
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.util.boundsOnScreen
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate

/**
 * Keeps the start side of the status bar out of the island, which is wider than the cutout. The
 * notification icons then end in their dot instead of going on below it.
 */
object IslandSpace {
    private const val GAP_DP = 4

    fun bind(bar: ViewGroup) {
        val side = bar.requireViewById<View>(R.id.status_bar_start_side_container)
        val gap = (GAP_DP * bar.resources.displayMetrics.density).roundToInt()
        bar.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                combine(MagicBarHub.islandWidth, side.layouts()) { width, _ -> width }
                    .collect { width ->
                        val start = startOf(bar, width)
                        val bounds = side.boundsOnScreen
                        val end = if (bar.isLayoutRtl) bar.width - bounds.left else bounds.right
                        val covered = if (start == null) 0 else maxOf(0, end - start + gap)
                        if (side.paddingEnd != covered) {
                            // Not during the layout that brought us here.
                            side.post { side.updatePaddingRelative(end = covered) }
                        }
                    }
            }
        }
    }

    /** Where an island of [width] begins, from the edge that the clock is at. */
    fun startOf(bar: View, width: Int): Int? {
        if (width <= 0) return null
        val cutout = bar.rootWindowInsets?.displayCutout?.boundingRectTop
        val center = if (cutout == null || cutout.isEmpty) bar.width / 2 else cutout.centerX()
        return (if (bar.isLayoutRtl) bar.width - center else center) - width / 2
    }
}

/** Emits now and after each change of the horizontal place of this view. */
internal fun View.layouts(): Flow<Unit> =
    callbackFlow {
            val listener =
                View.OnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                    if (left != oldLeft || right != oldRight) trySend(Unit)
                }
            addOnLayoutChangeListener(listener)
            trySend(Unit)
            awaitClose { removeOnLayoutChangeListener(listener) }
        }
        .conflate()
