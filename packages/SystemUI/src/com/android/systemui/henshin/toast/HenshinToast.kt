/*
 * SPDX-FileCopyrightText: 2027 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.toast

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.provider.Settings
import android.util.TypedValue
import android.view.CrossWindowBlurListeners
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.henshin.controls.GlassStyle
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.henshin.volume.SolidColors
import com.kyant.backdrop.effects.GlassRim
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Applies the HenshinOS capsule surface (Liquid Glass or Solid Mode) to SystemUI text toasts.
 */
object HenshinToast {
    private const val GLASS_INTENSITY_KEY = "henshin_glass_intensity"
    private val glassRim by lazy { GlassRim() }

    @JvmStatic
    fun apply(context: Context, toastView: View, textView: TextView, iconView: ImageView) {
        val resolver = context.contentResolver
        val density = context.resources.displayMetrics.density
        val isNight =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        val intensity =
            Settings.Secure.getIntForUser(
                    resolver,
                    GLASS_INTENSITY_KEY,
                    HenshinGlass.DEFAULT_INTENSITY,
                    UserHandle.USER_CURRENT,
                )
                .coerceIn(0, 100)
        val styleJson =
            Settings.Secure.getStringForUser(
                resolver,
                GlassStyle.KEY,
                UserHandle.USER_CURRENT,
            )
        val corner =
            Settings.Secure.getIntForUser(
                resolver,
                HenshinGlass.CORNER,
                -1,
                UserHandle.USER_CURRENT,
            )
        val baseStyle =
            if (styleJson.isNullOrBlank()) {
                GlassStyle.ofBlur(
                    HenshinGlass.frost(intensity).value,
                    isUsual = intensity == HenshinGlass.DEFAULT_INTENSITY,
                )
            } else {
                GlassStyle.parse(styleJson)
            }
        val style = baseStyle.withCorner(corner)
        val isSolid =
            Settings.Secure.getIntForUser(
                resolver,
                HenshinGlass.MATERIAL,
                0,
                UserHandle.USER_CURRENT,
            ) == HenshinGlass.SOLID

        val isBlurSupported =
            try {
                CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled()
            } catch (_: Throwable) {
                false
            }
        val useBlur = isBlurSupported && !isSolid
        val solidColors = readSolidColors(context, isNight)
        val glass =
            HenshinGlass.of(
                isNight = isNight,
                isBlurred = useBlur,
                intensity = intensity,
                corner = 40.dp,
                isSolid = isSolid,
                style = style,
                solid = solidColors,
            )
        val blurRadiusDp =
            if (style.isClear) maxOf(style.blur, HenshinGlass.TEXT_BLUR.value) else style.blur
        val blurRadiusPx = (blurRadiusDp * density).roundToInt().coerceAtLeast(0)

        val background =
            HenshinToastBackground(
                toastView = toastView,
                glass = glass,
                density = density,
                useBlur = useBlur,
                blurRadiusPx = blurRadiusPx,
            )

        toastView.background = background
        toastView.elevation = (if (isSolid) 8f else 10f) * density
        toastView.outlineProvider = ViewOutlineProvider.BACKGROUND
        toastView.clipToOutline = false

        val hasIcon = iconView.visibility == View.VISIBLE
        val startPad = ((if (hasIcon) 12f else 16f) * density).roundToInt()
        val endPad = (18f * density).roundToInt()
        toastView.setPaddingRelative(startPad, 0, endPad, 0)

        val vPad = (11f * density).roundToInt()
        textView.setTextColor(glass.ink.toArgb())
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        textView.setPadding(0, vPad, 0, vPad)

        if (hasIcon) {
            val iconSize = (20f * density).roundToInt()
            val iconMarginEnd = (10f * density).roundToInt()
            val iconCorner = 6f * density
            (iconView.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.width = iconSize
                lp.height = iconSize
                lp.topMargin = 0
                lp.bottomMargin = 0
                lp.marginEnd = iconMarginEnd
                iconView.layoutParams = lp
            }
            iconView.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, iconCorner)
                    }
                }
            iconView.clipToOutline = true
        }
    }

    private fun readSolidColors(context: Context, isNight: Boolean): SolidColors =
        try {
            fun color(id: Int) = Color(context.getColor(id))
            if (isNight) {
                val block = color(android.R.color.system_accent2_800)
                SolidColors(block, block, lerp(Color.Black, block, 0.32f))
            } else {
                SolidColors(
                    color(android.R.color.system_accent2_10),
                    color(android.R.color.system_accent2_200),
                    color(android.R.color.system_accent2_100),
                )
            }
        } catch (_: Throwable) {
            SolidColors.Usual
        }

    private class HenshinToastBackground(
        private val toastView: View,
        private val glass: HenshinGlass,
        private val density: Float,
        private val useBlur: Boolean,
        private val blurRadiusPx: Int,
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = glass.volumeGround.toArgb() }
        private val strokePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f * density
            }
        private var blurDrawable: BackgroundBlurDrawable? = null
        private var lastHeight = -1

        init {
            if (useBlur && blurRadiusPx > 0) {
                toastView.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            blurDrawable =
                                v.viewRootImpl?.createBackgroundBlurDrawable()?.apply {
                                    setBlurRadius(blurRadiusPx)
                                    setVisible(true, false)
                                }
                            invalidateSelf()
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            blurDrawable?.setVisible(false, false)
                            blurDrawable = null
                        }
                    }
                )
            }
        }

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            if (bounds.height() != lastHeight && bounds.height() > 0) {
                lastHeight = bounds.height()
                val topColor =
                    if (glass.isSolid) (if (glass.isNight) 0x22FFFFFF else 0x180B1220)
                    else glass.rimTop.toArgb()
                val bottomColor =
                    if (glass.isSolid) (if (glass.isNight) 0x14FFFFFF else 0x100B1220)
                    else glass.rimBottom.toArgb()
                strokePaint.shader =
                    LinearGradient(
                        0f,
                        bounds.top.toFloat(),
                        0f,
                        bounds.bottom.toFloat(),
                        topColor,
                        bottomColor,
                        Shader.TileMode.CLAMP,
                    )
            }
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val radius = min(w, h) / 2f

            blurDrawable?.let { blur ->
                blur.setCornerRadius(radius)
                blur.setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                blur.draw(canvas)
            }

            canvas.drawRoundRect(
                bounds.left.toFloat(),
                bounds.top.toFloat(),
                bounds.right.toFloat(),
                bounds.bottom.toFloat(),
                radius,
                radius,
                fillPaint,
            )

            val rim = glass.rim
            if (rim != null) {
                canvas.save()
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                glassRim.draw(canvas, 0f, 0f, w, h, radius, rim, density)
                canvas.restore()
            } else {
                val halfStroke = strokePaint.strokeWidth / 2f
                canvas.drawRoundRect(
                    bounds.left + halfStroke,
                    bounds.top + halfStroke,
                    bounds.right - halfStroke,
                    bounds.bottom - halfStroke,
                    radius - halfStroke,
                    radius - halfStroke,
                    strokePaint,
                )
            }
        }

        override fun getOutline(outline: Outline) {
            if (bounds.isEmpty) return
            val radius = min(bounds.width(), bounds.height()) / 2f
            outline.setRoundRect(bounds, radius)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            strokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            strokePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
