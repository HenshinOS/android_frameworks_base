/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.DisplayAddress
import android.view.Surface
import android.view.SurfaceControl
import android.view.View
import com.android.internal.os.BackgroundThread
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The refresh rate that the panel runs at.
 *
 * SurfaceFlinger lowers the rate of a still screen without telling anyone, so that apps do not
 * draw again because of it. The listeners of DisplayManager and [Display.getRefreshRate] therefore
 * keep the higher rate, and SurfaceFlinger itself has to be asked.
 */
object PanelRefreshRate {
    private const val INTERVAL_MILLIS = 500L

    /** The rate in Hz. It is only read while the screen is on. */
    fun flow(context: Context, display: Display): Flow<Int> =
        callbackFlow {
                val manager = context.getSystemService(DisplayManager::class.java)
                val handler = BackgroundThread.getHandler()
                var isReading = false
                val read =
                    object : Runnable {
                        override fun run() {
                            if (!isReading) return
                            trySend(read(display))
                            handler.postDelayed(this, INTERVAL_MILLIS)
                        }
                    }
                fun update() {
                    val isOn = display.state == Display.STATE_ON
                    if (isOn == isReading) return
                    isReading = isOn
                    handler.removeCallbacks(read)
                    if (isOn) handler.post(read)
                }
                val listener =
                    object : DisplayManager.DisplayListener {
                        override fun onDisplayAdded(displayId: Int) {}

                        override fun onDisplayRemoved(displayId: Int) {}

                        override fun onDisplayChanged(displayId: Int) {
                            if (displayId == display.displayId) update()
                        }
                    }
                manager.registerDisplayListener(
                    listener,
                    handler,
                    DisplayManager.EVENT_TYPE_DISPLAY_CHANGED or
                        DisplayManager.EVENT_TYPE_DISPLAY_STATE,
                )
                handler.post { update() }
                awaitClose {
                    manager.unregisterDisplayListener(listener)
                    handler.post {
                        isReading = false
                        handler.removeCallbacks(read)
                    }
                }
            }
            .conflate()
            .distinctUntilChanged()

    private fun read(display: Display): Int {
        val id =
            when (val address = display.address) {
                is DisplayAddress.StablePhysical -> address.physicalDisplayId
                is DisplayAddress.Physical -> address.physicalDisplayId
                else -> null
            }
        val rate =
            id?.let { SurfaceControl.getDynamicDisplayInfo(it) }?.renderFrameRate
                ?: display.refreshRate
        return rate.roundToInt()
    }

    /**
     * Makes the next frame of the window of [view] one that does not raise the refresh rate, or
     * showing a lower rate would end it. The votes of the window come back once [isLower] is false.
     */
    fun drawQuietly(view: View, isLower: Boolean) {
        val root = view.viewRootImpl ?: return
        // Views ask for a rate at their first frame after a pause, in a transaction of its own.
        root.mWindowAttributes.setFrameRatePowerSavingsBalanced(!isLower)
        val surface = root.surfaceControl
        if (surface == null || !surface.isValid) return
        SurfaceControl.Transaction().use {
            // Without a vote, SurfaceFlinger would take the highest rate when nothing else has one.
            it.setFrameRateCategory(
                surface,
                if (isLower) Surface.FRAME_RATE_CATEGORY_NO_PREFERENCE
                else Surface.FRAME_RATE_CATEGORY_DEFAULT,
                /* smoothSwitchOnly= */ false,
            )
            root.applyTransactionOnDraw(it)
        }
    }
}
