/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
import android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
import android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.android.compose.theme.PlatformTheme

/** Lightweight Lifecycle/SavedState/ViewModel host for standalone WindowManager ComposeViews. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun start() {
        savedStateController.performRestore(Bundle())
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/**
 * The window over all others that holds the Dynamic Island and the card that the Now Bar chip of
 * the status bar opens. It takes no touches beside them and goes away once both have closed.
 */
class DynamicIslandOverlay(private val context: Context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val detachRunnable = Runnable { detach() }

    private var rootView: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var attached = false

    private val touchRectPrimary = Rect()
    private val touchRectSplit = Rect()
    private var expandedFullTouch = false

    private val insetsListener =
        ViewTreeObserver.OnComputeInternalInsetsListener { info ->
            if (expandedFullTouch) {
                info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_FRAME)
            } else {
                val region = Region()
                if (!touchRectPrimary.isEmpty) region.op(touchRectPrimary, Region.Op.UNION)
                if (!touchRectSplit.isEmpty) region.op(touchRectSplit, Region.Op.UNION)
                info.touchableRegion.set(region)
                info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
            }
        }

    fun syncVisibility(uiState: MagicBarUiState) {
        mainHandler.removeCallbacks(detachRunnable)
        val shouldHostOverlay =
            uiState.showDynamicIsland || (uiState.showNowBarStatusChip && uiState.isExpanded)
        expandedFullTouch = uiState.isExpanded && shouldHostOverlay
        if (!shouldHostOverlay) {
            touchRectPrimary.setEmpty()
            touchRectSplit.setEmpty()
            if (attached) {
                mainHandler.postDelayed(detachRunnable, CLOSE_MILLIS)
            }
            return
        }
        attach()
    }

    fun refreshLayout() {
        if (!attached) return
        rootView?.requestLayout()
    }

    private fun computeCutoutGeometry(): Pair<IslandCutoutGeometry, Int> {
        val metrics = windowManager.currentWindowMetrics
        val width = metrics.bounds.width()
        val cutoutRect = metrics.windowInsets.displayCutout?.boundingRectTop ?: Rect()
        val isLandscape =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return IslandCutoutGeometry.compute(
            screenWidthPx = width,
            cutoutLeft = cutoutRect.left,
            cutoutTop = cutoutRect.top,
            cutoutRight = cutoutRect.right,
            cutoutBottom = cutoutRect.bottom,
            density = context.resources.displayMetrics.density,
            isLandscape = isLandscape,
        ) to width
    }

    private fun attach() {
        if (attached) return
        val newOwner = OverlayOwner().apply { start() }
        val view =
            ComposeView(context).apply {
                setViewTreeLifecycleOwner(newOwner)
                setViewTreeSavedStateRegistryOwner(newOwner)
                setViewTreeViewModelStoreOwner(newOwner)
                setContent {
                    val state by MagicBarHub.uiState.collectAsState()
                    val assets by MagicBarHub.assets.collectAsState()
                    val (geo, screenW) =
                        remember(state.isLandscape, state.settings.mode) { computeCutoutGeometry() }
                    PlatformTheme {
                        MagicBarOverlayContent(
                            state = state,
                            assets = assets,
                            geo = geo,
                            screenWidthPx = screenW,
                            onIslandBounds = touchRectPrimary::set,
                            onBubbleBounds = touchRectSplit::set,
                        )
                    }
                }
            }
        val lp =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    TYPE_NAVIGATION_BAR_PANEL,
                    FLAG_NOT_FOCUSABLE or
                        FLAG_NOT_TOUCH_MODAL or
                        FLAG_LAYOUT_IN_SCREEN or
                        FLAG_LAYOUT_NO_LIMITS or
                        FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    title = "HenshinMagicBar"
                }
        try {
            windowManager.addView(view, lp)
            view.viewTreeObserver.addOnComputeInternalInsetsListener(insetsListener)
            rootView = view
            owner = newOwner
            attached = true
        } catch (_: Throwable) {
            newOwner.destroy()
        }
    }

    fun detach() {
        mainHandler.removeCallbacks(detachRunnable)
        if (!attached) return
        val view = rootView
        rootView = null
        attached = false
        try {
            view?.viewTreeObserver?.removeOnComputeInternalInsetsListener(insetsListener)
            if (view != null) {
                windowManager.removeViewImmediate(view)
            }
        } catch (_: Throwable) {}
        owner?.destroy()
        owner = null
    }

    private companion object {
        /** Longer than the island and the card take to close. */
        const val CLOSE_MILLIS = 480L
    }
}
