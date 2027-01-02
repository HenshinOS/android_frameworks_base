/*
 * SPDX-FileCopyrightText: 2027 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.dialog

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
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.UserHandle
import android.provider.Settings
import android.util.TypedValue
import android.view.CrossWindowBlurListeners
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.henshin.controls.GlassStyle
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.henshin.volume.SolidColors
import com.kyant.backdrop.effects.GlassRim
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Applies the unified HenshinOS alert dialog styling (300dp centered card, 28dp rounded surface,
 * centered header/message, equal-width capsule buttons) matching Settings' Henshin alert dialogs,
 * dynamically linked to [GlassStyle] (Liquid Glass with live blur and [GlassRim], or Solid Mode).
 */
object HenshinSystemDialog {
    private const val GLASS_INTENSITY_KEY = "henshin_glass_intensity"
    private const val CARD_WIDTH_DP = 300f
    private const val DIM_AMOUNT = 0.30f
    private val glassRim by lazy { GlassRim() }

    private data class DialogTheme(
        val glass: HenshinGlass,
        val density: Float,
        val useBlur: Boolean,
        val blurRadiusPx: Int,
        val cornerPx: Float,
    )

    @JvmStatic
    fun applyIfStandardDialog(context: Context, window: Window?) {
        if (window == null) return
        val decor = window.peekDecorView() ?: return
        val attrs = window.attributes
        if (attrs.width == ViewGroup.LayoutParams.MATCH_PARENT &&
            attrs.height == ViewGroup.LayoutParams.MATCH_PARENT
        ) {
            return
        }
        if ((attrs.gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) {
            return
        }
        val parentPanel = decor.findViewById<View>(com.android.internal.R.id.parentPanel) ?: return
        val buttonPanel = decor.findViewById<View>(com.android.internal.R.id.buttonPanel) ?: return

        applyInternal(context, window, decor, parentPanel, buttonPanel)
    }

    @JvmStatic
    fun apply(context: Context, window: Window?) {
        if (window == null) return
        val decor = window.peekDecorView() ?: return
        val parentPanel = decor.findViewById<View>(com.android.internal.R.id.parentPanel) ?: return
        val buttonPanel = decor.findViewById<View>(com.android.internal.R.id.buttonPanel)
        applyInternal(context, window, decor, parentPanel, buttonPanel)
    }

    @JvmStatic
    fun refreshButtons(context: Context, window: Window?) {
        if (window == null) return
        val decor = window.peekDecorView() ?: return
        val buttonPanel = decor.findViewById<View>(com.android.internal.R.id.buttonPanel) ?: return
        if (decor.background !is HenshinDialogBackground) return
        styleButtons(buttonPanel, resolveTheme(context))
    }

    private fun applyInternal(
        context: Context,
        window: Window,
        decor: View,
        parentPanel: View,
        buttonPanel: View?,
    ) {
        val theme = resolveTheme(context)
        val density = theme.density

        // Keep wide custom-content dialogs (e.g. pickers or media lists) at their requested width.
        val customContainer =
            decor.findViewById<ViewGroup>(com.android.internal.R.id.custom)
        val hasCustomContent = customContainer != null && customContainer.childCount > 0
        if (!hasCustomContent) {
            val targetWidth = (CARD_WIDTH_DP * density).roundToInt()
            val maxWidth = (context.resources.displayMetrics.widthPixels - (32f * density).roundToInt())
            val width = min(targetWidth, maxWidth)
            val attrs = window.attributes
            if (attrs.width <= 0 || attrs.width > width) {
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(DIM_AMOUNT)
        window.setElevation(if (theme.glass.isSolid) 12f * density else 0f)

        (decor.background as? HenshinDialogBackground)?.dispose()
        decor.background =
            HenshinDialogBackground(
                hostView = decor,
                glass = theme.glass,
                density = density,
                useBlur = theme.useBlur,
                blurRadiusPx = theme.blurRadiusPx,
                cornerPx = theme.cornerPx,
            )
        decor.clipToOutline = false

        val topPad = (20f * density).roundToInt()
        val sidePad = (20f * density).roundToInt()
        parentPanel.setPaddingRelative(0, topPad, 0, 0)

        val inkColor = theme.glass.ink.toArgb()
        val detailColor =
            (inkColor and 0x00FFFFFF) or (if (theme.glass.isNight) 0xD9000000.toInt() else 0xCC000000.toInt())

        decor.findViewById<View>(com.android.internal.R.id.topPanel)?.setPaddingRelative(
            sidePad,
            0,
            sidePad,
            0,
        )
        decor.findViewById<View>(com.android.internal.R.id.contentPanel)?.setPaddingRelative(
            sidePad,
            0,
            sidePad,
            0,
        )
        decor.findViewById<LinearLayout>(com.android.internal.R.id.title_template)?.let { template ->
            template.gravity = Gravity.CENTER
        }

        decor.findViewById<ImageView>(com.android.internal.R.id.icon)?.let { icon ->
            icon.imageTintList = ColorStateList.valueOf(theme.glass.accent.toArgb())
            (icon.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = (8f * density).roundToInt()
                icon.layoutParams = lp
            }
        }

        decor.findViewById<TextView>(com.android.internal.R.id.alertTitle)?.let { title ->
            title.setTextColor(inkColor)
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            title.textAlignment = View.TEXT_ALIGNMENT_CENTER
            title.gravity = Gravity.CENTER_HORIZONTAL
            (title.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.bottomMargin = (4f * density).roundToInt()
                title.layoutParams = lp
            }
        }

        decor.findViewById<TextView>(com.android.internal.R.id.message)?.let { msg ->
            msg.setTextColor(detailColor)
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            msg.textAlignment = View.TEXT_ALIGNMENT_CENTER
            msg.gravity = Gravity.CENTER_HORIZONTAL
            msg.setPadding(0, (4f * density).roundToInt(), 0, 0)
        }

        buttonPanel?.let { styleButtons(it, theme) }
    }

    private fun styleButtons(buttonPanel: View, theme: DialogTheme) {
        val density = theme.density
        val barContainer = buttonPanel.parent as? View
        barContainer?.setPaddingRelative(0, 0, 0, 0)
        buttonPanel.background = null

        val spacer = buttonPanel.findViewById<Space>(com.android.internal.R.id.spacer)
        spacer?.visibility = View.GONE

        val btn1 = buttonPanel.findViewById<Button>(android.R.id.button1)
        val btn2 = buttonPanel.findViewById<Button>(android.R.id.button2)
        val btn3 = buttonPanel.findViewById<Button>(android.R.id.button3)
        val bar = btn1?.parent as? LinearLayout
        bar?.apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            val hPad = (12f * density).roundToInt()
            val vPad = (16f * density).roundToInt()
            setPaddingRelative(hPad, vPad, hPad, vPad)
        }

        val buttons = listOfNotNull(btn3, btn2, btn1)
        val accentColor = theme.glass.accent.toArgb()
        val secondaryFill =
            when {
                theme.glass.isSolid && theme.glass.isNight -> 0xFF3A3A3C.toInt()
                theme.glass.isSolid -> 0xFFE3E3E8.toInt()
                theme.glass.isNight -> 0x24FFFFFF
                else -> 0x160B1220
            }
        val rippleColor = if (theme.glass.isNight) 0x29FFFFFF else 0x1F000000
        val inkColor = theme.glass.ink.toArgb()
        val disabledText =
            (inkColor and 0x00FFFFFF) or (if (theme.glass.isNight) 0x66000000 else 0x59000000)
        val gapMargin = (4f * density).roundToInt()
        val minHeight = (48f * density).roundToInt()
        val hPad = (8f * density).roundToInt()
        val vPad = (8f * density).roundToInt()

        for (btn in buttons) {
            val isPrimary = btn.id == android.R.id.button1
            val fill = if (isPrimary && btn.isEnabled) accentColor else secondaryFill
            val textColor =
                when {
                    !btn.isEnabled -> disabledText
                    isPrimary -> 0xFFFFFFFF.toInt()
                    else -> inkColor
                }
            val bg =
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 100f * density
                    setColor(fill)
                }
            val mask =
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 100f * density
                    setColor(0xFFFFFFFF.toInt())
                }
            btn.background = RippleDrawable(ColorStateList.valueOf(rippleColor), bg, mask)
            btn.backgroundTintList = null
            btn.setTextColor(textColor)
            btn.isAllCaps = false
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            btn.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            btn.minHeight = minHeight
            btn.minWidth = 0
            btn.stateListAnimator = null
            btn.setPaddingRelative(hPad, vPad, hPad, vPad)

            if (btn.visibility != View.GONE) {
                (btn.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.width = 0
                    lp.weight = 1f
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    lp.marginStart = gapMargin
                    lp.marginEnd = gapMargin
                    btn.layoutParams = lp
                }
            }
        }
    }

    private fun resolveTheme(context: Context): DialogTheme {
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
        val cornerPx = glass.corner.value.coerceIn(22f, 32f) * density

        return DialogTheme(
            glass = glass,
            density = density,
            useBlur = useBlur,
            blurRadiusPx = blurRadiusPx,
            cornerPx = cornerPx,
        )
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
     * Per-dialog surface drawable backed by its own [BackgroundBlurDrawable] in Liquid Glass mode
     * and an opaque wallpaper-derived block in Solid Mode.
     */
    private class HenshinDialogBackground(
        private val hostView: View,
        private val glass: HenshinGlass,
        private val density: Float,
        private val useBlur: Boolean,
        private val blurRadiusPx: Int,
        private val cornerPx: Float,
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
            val radius = min(cornerPx, min(w, h) / 2f)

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
            val radius = min(cornerPx, min(bounds.width(), bounds.height()) / 2f)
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
