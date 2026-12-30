/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.statusbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import android.view.View
import kotlin.math.ceil

/**
 * The refresh rate in the status bar. It has the same width for every rate, so nothing beside it
 * moves when the rate changes.
 */
class RefreshRateView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val cut = PorterDuffXfermode(PorterDuff.Mode.CLEAR)

    var indicatorStyle = RefreshRateStyle.Classic
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    var rate = 0
        set(value) = change(field != value) { field = value }

    var highestRate = 0
        set(value) = change(field != value) { field = value }

    /** Shows the mark of the automatic mode. */
    var automatic = false
        set(value) = change(field != value) { field = value }

    var tint = Color.WHITE
        set(value) = change(field != value) { field = value }

    var typeface: Typeface? = null
        set(value) =
            change(field != value) {
                field = value
                paint.typeface = Typeface.create(value, WEIGHT, /* italic= */ false)
            }

    init {
        // It would interrupt a screen reader at every change of the rate.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        paint.typeface = Typeface.create(null as Typeface?, WEIGHT, false)
    }

    private inline fun change(changed: Boolean, apply: () -> Unit) {
        if (!changed) return
        apply()
        invalidate()
    }

    /** The width of the current style in pixels, also before the first layout. */
    val indicatorWidth: Int
        get() = ceil(widthDp() * resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = ceil(HEIGHT * resources.displayMetrics.density).toInt()
        setMeasuredDimension(indicatorWidth, height)
    }

    private fun widthDp(): Float =
        LEAN_WIDTH +
            when (indicatorStyle) {
                RefreshRateStyle.Classic -> DIGITS + 1f + MARK_WIDTH
                RefreshRateStyle.Lines -> LINES_WIDTH + 3f + DIGITS + 1f + MARK_SIZE
                RefreshRateStyle.Badge -> BADGE_WIDTH + 2f + MARK_WIDTH
            }

    override fun onDraw(canvas: Canvas) {
        if (rate <= 0) return
        val density = resources.displayMetrics.density
        val saved = canvas.save()
        canvas.scale(density, density)
        canvas.translate(0f, BASELINE)
        canvas.skew(-LEAN, 0f)
        // From here on, y is 0 at the feet of the digits and everything is in dp.
        paint.color = tint
        paint.style = Paint.Style.FILL
        when (indicatorStyle) {
            RefreshRateStyle.Classic -> {
                drawDigits(canvas, DIGITS / 2)
                drawUnit(canvas, DIGITS + 1f + MARK_WIDTH / 2)
            }
            RefreshRateStyle.Lines -> {
                drawLines(canvas)
                val digits = LINES_WIDTH + 3f
                drawDigits(canvas, digits + DIGITS / 2)
                drawMark(canvas, digits + DIGITS + 1f + MARK_SIZE / 2)
            }
            RefreshRateStyle.Badge -> {
                drawBadge(canvas)
                drawUnit(canvas, BADGE_WIDTH + 2f + MARK_WIDTH / 2)
            }
        }
        canvas.restoreToCount(saved)
    }

    private fun drawDigits(canvas: Canvas, center: Float, size: Float = 15f, feet: Float = 0f) {
        paint.textSize = size
        paint.letterSpacing = -.03f
        paint.fontFeatureSettings = "tnum"
        canvas.drawText(rate.toString(), center, feet, paint)
    }

    private fun drawUnit(canvas: Canvas, center: Float) {
        drawMark(canvas, center)
        paint.textSize = 7.4f
        paint.letterSpacing = 0f
        canvas.drawText("HZ", center, 0f, paint)
    }

    /** An A in a ring at the top, only in the automatic mode. */
    private fun drawMark(canvas: Canvas, center: Float) {
        if (!automatic) return
        val y = -BASELINE + MARK_SIZE / 2
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .9f
        canvas.drawCircle(center, y, MARK_SIZE / 2 - .5f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 5.6f
        paint.letterSpacing = 0f
        canvas.drawText("A", center, y + 2f, paint)
    }

    private fun drawLines(canvas: Canvas) {
        val lit = RefreshRateIndicator.litLines(rate, highestRate)
        for (index in 0 until 3) {
            val left = index * (LINE + LINE_GAP)
            paint.alpha = if (index < lit) Color.alpha(tint) else (Color.alpha(tint) * .28f).toInt()
            canvas.drawRoundRect(left, -10.8f, left + LINE, .1f, .8f, .8f, paint)
        }
        paint.color = tint
    }

    private fun drawBadge(canvas: Canvas) {
        val top = -BASELINE + .4f
        val bottom = HEIGHT - BASELINE - .4f
        val layer = canvas.saveLayer(-LEAN_WIDTH, top, BADGE_WIDTH + LEAN_WIDTH, bottom, null)
        canvas.drawRoundRect(0f, top, BADGE_WIDTH, bottom, 4f, 4f, paint)
        paint.xfermode = cut
        drawDigits(canvas, BADGE_WIDTH / 2, size = 13.5f, feet = (top + bottom) / 2 + 4.8f)
        paint.xfermode = null
        canvas.restoreToCount(layer)
    }

    private companion object {
        const val WEIGHT = 700
        // Everything below is in dp.
        const val HEIGHT = 16.5f
        const val BASELINE = 13.5f
        /** The tangent of 10 degrees. */
        const val LEAN = .176f
        const val LEAN_WIDTH = 2.5f
        const val DIGITS = 27f
        const val MARK_SIZE = 8f
        const val MARK_WIDTH = 12f
        const val LINE = 2.6f
        const val LINE_GAP = 1.8f
        const val LINES_WIDTH = 3 * LINE + 2 * LINE_GAP
        const val BADGE_WIDTH = 32f
    }
}
