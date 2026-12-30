/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.glass

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.HardwareBufferRenderer
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.util.Log
import android.view.IWindowManager
import android.view.SurfaceControl
import android.window.ScreenCaptureInternal
import android.window.ScreenCaptureInternal.CaptureArgs
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.power.domain.interactor.PowerInteractor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Takes the pictures for [HenshinScreen]. They stay in memory for as long as the panel is open. */
@SysUISingleton
class HenshinScreenCapture
@Inject
constructor(
    private val windowManager: IWindowManager,
    powerInteractor: PowerInteractor,
    @Application scope: CoroutineScope,
    @Background private val background: CoroutineDispatcher,
) {
    private var wakes = 0

    /**
     * Another number each time the phone wakes up, and null while it sleeps. Until it wakes, there
     * is nothing behind the lock screen, or still the app that was open. The windows of a phone
     * that sleeps do not notice that it did, so that it is awake would not be enough to know.
     */
    val wake: StateFlow<Int?> =
        powerInteractor.isAwake
            .map { isAwake -> if (isAwake) ++wakes else null }
            .stateIn(scope, SharingStarted.Eagerly, 0)

    /**
     * The screen without [window] and with [effect], or null when that fails or when an app does
     * not allow pictures of it. While the screen turns on, there may be nothing behind [window] yet.
     * With [isWhole] a picture like that is not taken for one.
     */
    suspend fun take(
        displayId: Int,
        window: SurfaceControl,
        effect: RenderEffect,
        isWhole: Boolean = false,
    ): Bitmap? =
        withContext(background) {
            try {
                val listener = ScreenCaptureInternal.createSyncCaptureListener()
                val args =
                    CaptureArgs.Builder()
                        .setFrameScale(SCALE)
                        .setExcludeLayers(arrayOf(window))
                        .build()
                windowManager.captureDisplay(displayId, args, listener)
                val shot = listener.buffer ?: return@withContext null
                shot.hardwareBuffer.use {
                    if (shot.containsSecureLayers()) null
                    else
                        shot
                            .asBitmap()
                            ?.takeIf { bitmap -> !isWhole || isOpaque(bitmap) }
                            ?.let { bitmap -> draw(bitmap, effect) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "No picture of the screen", e)
                null
            }
        }

    /** Looks at a few places only, as the wallpaper fades in everywhere at once. */
    private fun isOpaque(shot: Bitmap): Boolean {
        val copy = shot.copy(Bitmap.Config.ARGB_8888, false) ?: return false
        return try {
            (1..3).all { Color.alpha(copy.getPixel(copy.width / 2, copy.height * it / 4)) == 255 }
        } finally {
            copy.recycle()
        }
    }

    private suspend fun draw(shot: Bitmap, effect: RenderEffect): Bitmap? {
        val width = shot.width
        val height = shot.height
        val colors = shot.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB)
        val picture = RenderNode("HenshinScreen")
        picture.setPosition(0, 0, width, height)
        picture.setRenderEffect(effect)
        picture.beginRecording(width, height).drawBitmap(shot, 0f, 0f, null)
        picture.endRecording()
        val root = RenderNode("HenshinScreenRoot")
        root.setPosition(0, 0, width, height)
        root.beginRecording(width, height).drawRenderNode(picture)
        root.endRecording()

        val buffer =
            HardwareBuffer.create(
                width,
                height,
                HardwareBuffer.RGBA_8888,
                1,
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
            )
        return buffer.use {
            HardwareBufferRenderer(buffer).use { renderer ->
                renderer.setContentRoot(root)
                val isDone = suspendCancellableCoroutine { next ->
                    renderer.obtainRenderRequest().setColorSpace(colors).draw(Runnable::run) {
                        it.fence.use { fence -> fence.awaitForever() }
                        next.resume(it.status == HardwareBufferRenderer.RenderResult.SUCCESS)
                    }
                }
                if (isDone) Bitmap.wrapHardwareBuffer(buffer, colors) else null
            }
        }
    }

    companion object {
        private const val TAG = "HenshinScreenCapture"
        /** The blur hides that the picture is smaller. */
        const val SCALE = .5f
    }
}
