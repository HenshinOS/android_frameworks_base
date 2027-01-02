/*
 * SPDX-FileCopyrightText: 2027 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.screenshot

import android.content.Context
import android.content.res.ColorStateList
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
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.os.UserHandle
import android.provider.Settings
import android.view.CrossWindowBlurListeners
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.henshin.controls.GlassStyle
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.henshin.volume.SolidColors
import com.android.systemui.res.R
import com.kyant.backdrop.effects.GlassRim
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Applies the HenshinOS surface system (Liquid Glass or Solid Mode) to the screenshot preview
 * overlay, action capsule dock, floating close button, and notice container.
 */
object HenshinScreenshot {
    private const val GLASS_INTENSITY_KEY = "henshin_glass_intensity"
    const val PREVIEW_WIDTH_DP = 96f
    private const val BEZEL_WIDTH_DP = 4f
    private val glassRim by lazy { GlassRim() }

    data class Theme(
        val glass: HenshinGlass,
        val density: Float,
        val useBlur: Boolean,
        val blurRadiusPx: Int,
        val bezelCornerPx: Float,
        val previewCornerPx: Float,
    )

    @JvmStatic
    fun resolveTheme(context: Context): Theme {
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
        val cornerSetting =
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
        val style = baseStyle.withCorner(cornerSetting)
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
                corner = HenshinGlass.corner(style.corner),
                isSolid = isSolid,
                style = style,
                solid = solidColors,
            )
        val blurRadiusDp =
            if (style.isClear) maxOf(style.blur, HenshinGlass.TEXT_BLUR.value) else style.blur
        val blurRadiusPx = (blurRadiusDp * density).roundToInt().coerceAtLeast(0)

        val bezelCornerDp = glass.corner.value.coerceIn(14f, 22f)
        val bezelCornerPx = bezelCornerDp * density
        val previewCornerPx = max(bezelCornerDp - BEZEL_WIDTH_DP, 8f) * density

        return Theme(
            glass = glass,
            density = density,
            useBlur = useBlur,
            blurRadiusPx = blurRadiusPx,
            bezelCornerPx = bezelCornerPx,
            previewCornerPx = previewCornerPx,
        )
    }

    @JvmStatic
    fun apply(
        context: Context,
        bezelView: View,
        previewView: View,
        previewBlurView: View,
        actionsContainer: View,
        closeButton: ImageView,
        messageContainer: View?,
    ): Theme {
        val theme = resolveTheme(context)
        val elevationPx = (if (theme.glass.isSolid) 8f else 10f) * theme.density

        applyGlassSurface(
            view = bezelView,
            theme = theme,
            fixedCornerPx = theme.bezelCornerPx,
            elevationPx = elevationPx,
        )

        val previewOutline =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, theme.previewCornerPx)
                }
            }
        // Keep the thumbnail strictly above the glass bezel surface.
        val previewElevation = elevationPx + theme.density
        previewView.outlineProvider = previewOutline
        previewView.clipToOutline = true
        previewView.elevation = previewElevation
        previewBlurView.outlineProvider = previewOutline
        previewBlurView.clipToOutline = true
        previewBlurView.elevation = previewElevation

        applyGlassSurface(
            view = actionsContainer,
            theme = theme,
            fixedCornerPx = -1f,
            elevationPx = elevationPx,
        )

        applyGlassSurface(
            view = closeButton,
            theme = theme,
            fixedCornerPx = -1f,
            elevationPx = elevationPx + 3f * theme.density,
        )
        closeButton.imageTintList = ColorStateList.valueOf(theme.glass.ink.toArgb())

        messageContainer?.let {
            applyGlassSurface(
                view = it,
                theme = theme,
                fixedCornerPx = theme.bezelCornerPx,
                elevationPx = elevationPx,
            )
        }

        return theme
    }

    @JvmStatic
    fun styleActionChip(
        chipView: View,
        hasText: Boolean,
        shouldTintIcon: Boolean,
        theme: Theme,
    ) {
        val inkColor = theme.glass.ink.toArgb()
        val rippleColor = if (theme.glass.isNight) 0x26FFFFFF else 0x1A0B1220
        val cornerPx = 1000f * theme.density
        val radii = FloatArray(8) { cornerPx }
        val mask = ShapeDrawable(RoundRectShape(radii, null, null))
        chipView.background =
            RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask)

        val vPad = ((if (hasText) 9f else 10f) * theme.density).roundToInt()
        chipView.setPaddingRelative(0, vPad, 0, vPad)

        val iconView = chipView.findViewById<ImageView>(R.id.overlay_action_chip_icon)
        val textView = chipView.findViewById<TextView>(R.id.overlay_action_chip_text)

        if (iconView != null) {
            if (shouldTintIcon) {
                iconView.imageTintList = ColorStateList.valueOf(inkColor)
            }
            val iconSize = (22f * theme.density).roundToInt()
            (iconView.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = iconSize
                lp.height = iconSize
                if (!hasText) {
                    val hPad = (12f * theme.density).roundToInt()
                    lp.marginStart = hPad
                    lp.marginEnd = hPad
                }
                iconView.layoutParams = lp
            }
        }
        if (textView != null) {
            textView.setTextColor(inkColor)
        }
        (chipView.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.topMargin = 0
            lp.bottomMargin = 0
            chipView.layoutParams = lp
        }
    }

    private fun applyGlassSurface(
        view: View,
        theme: Theme,
        fixedCornerPx: Float,
        elevationPx: Float,
    ) {
        (view.background as? HenshinSurfaceDrawable)?.dispose()
        val drawable =
            HenshinSurfaceDrawable(
                hostView = view,
                glass = theme.glass,
                density = theme.density,
                useBlur = theme.useBlur,
                blurRadiusPx = theme.blurRadiusPx,
                fixedCornerPx = fixedCornerPx,
            )
        view.background = drawable
        view.elevation = elevationPx
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        view.clipToOutline = false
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

    /**
     * Per-view glass or solid surface drawable backed by its own [BackgroundBlurDrawable] instance
     * so adjacent panes never overwrite each other's blur bounds.
     */
    private class HenshinSurfaceDrawable(
        private val hostView: View,
        private val glass: HenshinGlass,
        private val density: Float,
        private val useBlur: Boolean,
        private val blurRadiusPx: Int,
        private val fixedCornerPx: Float,
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = glass.volumeGround.toArgb()
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private var blurDrawable: BackgroundBlurDrawable? = null
        private var lastHeight = -1
        private var attachListener: View.OnAttachStateChangeListener? = null

        init {
            if (useBlur && blurRadiusPx > 0) {
                val listener =
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            attachBlur(v)
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            detachBlur()
                        }
                    }
                attachListener = listener
                hostView.addOnAttachStateChangeListener(listener)
                if (hostView.isAttachedToWindow) {
                    attachBlur(hostView)
                }
            }
        }

        private fun attachBlur(view: View) {
            detachBlur()
            blurDrawable =
                view.viewRootImpl?.createBackgroundBlurDrawable()?.apply {
                    setBlurRadius(blurRadiusPx)
                    setVisible(true, false)
                }
            invalidateSelf()
        }

        private fun detachBlur() {
            blurDrawable?.setVisible(false, false)
            blurDrawable = null
        }

        fun dispose() {
            attachListener?.let { hostView.removeOnAttachStateChangeListener(it) }
            attachListener = null
            detachBlur()
        }

        private fun radiusFor(width: Float, height: Float): Float {
            val maxRadius = min(width, height) / 2f
            return if (fixedCornerPx < 0f) maxRadius else min(fixedCornerPx, maxRadius)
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
            val radius = radiusFor(w, h)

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
                    max(radius - halfStroke, 0f),
                    max(radius - halfStroke, 0f),
                    strokePaint,
                )
            }
        }

        override fun getOutline(outline: Outline) {
            if (bounds.isEmpty) return
            val radius = radiusFor(bounds.width().toFloat(), bounds.height().toFloat())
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
