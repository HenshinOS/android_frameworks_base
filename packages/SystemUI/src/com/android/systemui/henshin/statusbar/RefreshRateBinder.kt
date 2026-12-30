/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import android.content.Context
import android.database.ContentObserver
import android.os.UserHandle
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.internal.os.BackgroundThread
import com.android.systemui.henshin.magicbar.MagicBarHub
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.PhoneStatusBarView
import com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModel
import com.android.systemui.statusbar.policy.Clock
import com.android.systemui.util.boundsOnScreen
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Puts the refresh rate of the screen in the status bar. It is next to the clock, or before the
 * status icons when the pill of Live Notifications has the place next to the clock. While it is
 * off or hidden, nobody asks for the rate.
 */
object RefreshRateBinder {
    private const val GAP_DP = 5
    private const val ISLAND_GAP_DP = 4

    fun bind(bar: PhoneStatusBarView, viewModel: HomeStatusBarViewModel) {
        val context = bar.context
        val gap = (GAP_DP * context.resources.displayMetrics.density).roundToInt()
        val clock = bar.requireViewById<Clock>(R.id.clock)
        val icons = bar.requireViewById<View>(R.id.system_icons)
        val atClock = RefreshRateView(context)
        val atIcons = RefreshRateView(context)
        addBeside(clock, atClock, after = true, gap)
        addBeside(icons, atIcons, after = false, gap)
        val both = listOf(atClock, atIcons)
        both.forEach { it.typeface = clock.typeface }

        bar.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                val display = bar.display ?: return@repeatOnLifecycle
                viewModel.statusBarTuning
                    .map { it.refreshRateStyle }
                    .distinctUntilChanged()
                    .collectLatest { style ->
                        val highest = highestRate(display)
                        if (style == null || !RefreshRateIndicator.isUseful(highest)) {
                            both.forEach { it.isVisible = false }
                            return@collectLatest
                        }
                        both.forEach {
                            it.indicatorStyle = style
                            it.highestRate = highest
                        }
                        coroutineScope {
                            launch {
                                automatic(context, highest).collect { automatic ->
                                    both.forEach { it.automatic = automatic }
                                }
                            }
                            launch {
                                viewModel.areaTint.collect { tints ->
                                    // Both have the ground of the view beside them.
                                    atClock.tint = tints.tint(clock.boundsOnScreen)
                                    atIcons.tint = tints.tint(icons.boundsOnScreen)
                                }
                            }
                            launch {
                                place(bar, viewModel, clock, atClock).collectLatest { place ->
                                    atClock.isVisible = place == Place.Clock
                                    atIcons.isVisible = place == Place.Icons
                                    if (place == Place.Hidden) return@collectLatest
                                    try {
                                        PanelRefreshRate.flow(context, display).collect { rate ->
                                            PanelRefreshRate.drawQuietly(bar, rate < atClock.rate)
                                            both.forEach { it.rate = rate }
                                        }
                                    } finally {
                                        PanelRefreshRate.drawQuietly(bar, isLower = false)
                                    }
                                }
                            }
                        }
                    }
            }
        }
    }

    private enum class Place {
        Clock,
        Icons,
        Hidden,
    }

    private fun addBeside(anchor: View, view: View, after: Boolean, gap: Int) {
        val row = anchor.parent as ViewGroup
        val params =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        params.gravity = Gravity.CENTER_VERTICAL
        params.marginStart = if (after) gap else 0
        params.marginEnd = gap
        view.isVisible = false
        row.addView(view, row.indexOfChild(anchor) + if (after) 1 else 0, params)
    }

    private fun place(
        bar: View,
        viewModel: HomeStatusBarViewModel,
        clock: View,
        indicator: RefreshRateView,
    ): Flow<Place> {
        val density = bar.resources.displayMetrics.density
        val clockVisible =
            combine(viewModel.isClockVisible, viewModel.hideStartSideContentForHeadsUp) {
                clockVisibility,
                headsUp ->
                clockVisibility.visibility == View.VISIBLE && !headsUp
            }
        val pillAtClock =
            MagicBarHub.uiState
                .map { it.settings.mode.usesNowBar && it.settings.nowBarStatusBar }
                .distinctUntilChanged()
        return combine(clockVisible, pillAtClock, MagicBarHub.islandWidth, clock.layouts()) {
                visible,
                pill,
                island,
                _ ->
                val end = clockEnd(bar, clock)
                val room = ((GAP_DP + ISLAND_GAP_DP) * density).roundToInt()
                when {
                    pill -> Place.Icons
                    !visible -> Place.Hidden
                    RefreshRateIndicator.fitsBeforeIsland(
                        end,
                        indicator.indicatorWidth + room,
                        IslandSpace.startOf(bar, island),
                    ) -> Place.Clock
                    else -> Place.Hidden
                }
            }
            .distinctUntilChanged()
    }

    /** How far the clock reaches, from the edge of the screen that it is at. */
    private fun clockEnd(bar: View, clock: View): Int {
        val bounds = if (clock.isVisible) clock.boundsOnScreen else null
        val rtl = bar.isLayoutRtl
        return when {
            bounds != null -> if (rtl) bar.width - bounds.left else bounds.right
            else -> bar.paddingStart
        }
    }

    private fun highestRate(display: Display): Int =
        display.supportedModes.maxOfOrNull { it.refreshRate.roundToInt() } ?: 0

    private fun automatic(context: Context, highestRate: Int): Flow<Boolean> =
        callbackFlow {
                val resolver = context.contentResolver
                fun read(key: String) =
                    Settings.System.getFloatForUser(resolver, key, 0f, UserHandle.USER_CURRENT)
                fun send() {
                    trySend(
                        RefreshRateIndicator.isAutomatic(
                            read(Settings.System.MIN_REFRESH_RATE),
                            read(Settings.System.PEAK_REFRESH_RATE),
                            highestRate,
                        )
                    )
                }
                val observer =
                    object : ContentObserver(BackgroundThread.getHandler()) {
                        override fun onChange(selfChange: Boolean) = send()
                    }
                for (key in
                    listOf(Settings.System.MIN_REFRESH_RATE, Settings.System.PEAK_REFRESH_RATE)) {
                    resolver.registerContentObserver(
                        Settings.System.getUriFor(key),
                        /* notifyForDescendants= */ false,
                        observer,
                        UserHandle.USER_ALL,
                    )
                }
                send()
                awaitClose { resolver.unregisterContentObserver(observer) }
            }
            .distinctUntilChanged()
}
