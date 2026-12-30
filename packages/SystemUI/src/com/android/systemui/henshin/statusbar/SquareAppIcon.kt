/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/**
 * The icon of an app as a square with round corners. At the size of a compact notification icon a
 * circle leaves too little of the picture.
 */
object SquareAppIcon {
    private const val CORNER = .27f

    /** Icons without layers have a shape of their own already, and stay as they are. */
    fun of(icon: Drawable, resources: Resources): Drawable {
        if (icon !is AdaptiveIconDrawable) return icon
        val size =
            resources.getDimensionPixelSize(
                com.android.internal.R.dimen.notification_small_icon_size
            )
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val side = size.toFloat()
        // The icon itself brings this shape onto the canvas, so its edge is a smooth one.
        val outside = (size * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        canvas.clipPath(
            Path().apply {
                addRoundRect(0f, 0f, side, side, side * CORNER, side * CORNER, Path.Direction.CW)
            }
        )
        for (layer in listOfNotNull(icon.background, icon.foreground)) {
            layer.setBounds(-outside, -outside, size + outside, size + outside)
            layer.draw(canvas)
        }
        return BitmapDrawable(resources, bitmap)
    }
}
