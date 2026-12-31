/*
 * SPDX-FileCopyrightText: HenshinOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.henshin.lock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import kotlin.math.hypot
import kotlin.math.max

/** The horizon that goes over the screen from the power button when that turns it on. */
class HenshinWakeLight(private val context: Context) {
    private val shader = RuntimeShader(HENSHIN_LIGHT)
    private val paint = Paint().apply { shader = this@HenshinWakeLight.shader }

    /** [amount] is the way of the light, and [y] where the button is on an upright phone. */
    fun draw(canvas: Canvas, width: Int, height: Int, y: Float, amount: Float) {
        if (!canvas.isHardwareAccelerated || height < width) return
        val color = Color.valueOf(context.getColor(android.R.color.system_accent1_200))
        val farthest = hypot(width.toFloat(), max(y, height - y))
        shader.setFloatUniform("origin", width.toFloat(), y)
        shader.setFloatUniform("dp", context.resources.displayMetrics.density)
        shader.setFloatUniform("front", farthest * amount)
        shader.setFloatUniform("strength", minOf(amount / .1f, 1f) * (1f - amount * amount) * .8f)
        shader.setFloatUniform("tint", color.red(), color.green(), color.blue())
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}
