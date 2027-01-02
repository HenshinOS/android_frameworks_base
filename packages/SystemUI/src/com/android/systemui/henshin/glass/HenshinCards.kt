/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.glass

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.UserHandle
import android.provider.Settings
import android.view.CrossWindowBlurListeners
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.henshin.controls.GlassStyle
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.henshin.volume.SolidColors
import com.kyant.backdrop.effects.GlassRim
import com.kyant.backdrop.effects.LensEffect
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The width of the notifications in the middle of a phone that lies on its side. */
val HENSHIN_MIDDLE = 412.dp

/**
 * What the cards of the notifications need to look like the blocks of the control center. They are
 * views of their own, which are made in many places, so they ask here and not in a constructor.
 */
object HenshinCards {
    /** A column of [HENSHIN_MIDDLE], with what is around the cards on both sides or before it. */
    enum class Place {
        MIDDLE,
        END,
    }

    /** What the cards bend, for as long as the panel with the notifications is open. */
    class Glass(
        val picture: Bitmap?,
        /** The width of the window in pixels of the picture. */
        val scale: Float,
        val alpha: Float,
        val surface: Int,
        val isNight: Boolean,
        val isSolid: Boolean = false,
        val style: GlassStyle = GlassStyle.Liquid,
    )

    interface Listener {
        fun onGlassChange() {}

        fun onStyleChange() {}
    }

    private val listeners = mutableSetOf<Listener>()

    private var panelGlass: Glass? = null
    private var lockscreenGlass: Glass? = null

    /** A panel may open above the lock screen, whose cards have a glass of their own. */
    @JvmStatic
    val glass: Glass?
        get() = panelGlass ?: lockscreenGlass

    private var appearance = HenshinCardAppearance()
    private val style = MutableStateFlow(false)
    val isOnFlow = style.asStateFlow()

    private val expandedOverlayOwners = mutableSetOf<Any>()
    private val expandedOverlay = MutableStateFlow(false)
    val expandedOverlayFlow = expandedOverlay.asStateFlow()

    private val expandedProgressOwners = mutableMapOf<Any, MutableStateFlow<Float>>()
    private val expandedProgress = MutableStateFlow(0f)

    /** How far the expanded block is shown. The most of all panels; 0 if none is expanding. */
    val expandedProgressFlow = expandedProgress.asStateFlow()

    @Synchronized
    fun setExpandedOverlayActive(owner: Any, active: Boolean) {
        if (active) expandedOverlayOwners.add(owner) else expandedOverlayOwners.remove(owner)
        expandedOverlay.value = expandedOverlayOwners.isNotEmpty()
        if (active) expandedProgressOwners.getOrPut(owner) { MutableStateFlow(0f) }
        else expandedProgressOwners.remove(owner)
        updateProgress()
    }

    /** Writes the progress of one panel. It goes back to 0 when that panel is disposed. */
    @Synchronized
    fun setExpandedProgress(owner: Any, progress: Float) {
        val flow = expandedProgressOwners[owner] ?: return
        flow.value = progress.coerceIn(0f, 1f)
        updateProgress()
    }

    private fun updateProgress() {
        expandedProgress.value = expandedProgressOwners.values.maxOfOrNull { it.value } ?: 0f
    }

    /** Whether the notifications are cards on their own in a panel of HenshinOS. */
    @JvmStatic
    val isOn: Boolean
        get() = appearance.isOn

    /** Whether a panel of HenshinOS is solid. Then nothing behind it is blurred either. */
    @JvmStatic
    val isSolid: Boolean
        get() = appearance.isSolid

    /** The current glass style configured for HenshinOS surfaces. */
    @JvmStatic
    val glassStyle: GlassStyle
        get() = appearance.style

    private val place = MutableStateFlow<Place?>(null)

    /** Where the notifications are on a phone that lies on its side, or null if Android decides. */
    val placeFlow = place.asStateFlow()

    @JvmStatic
    fun add(listener: Listener) {
        listeners += listener
    }

    @JvmStatic
    fun remove(listener: Listener) {
        listeners -= listener
    }

    fun show(glass: Glass?, isLockscreen: Boolean = false) {
        if (isLockscreen) lockscreenGlass = glass else panelGlass = glass
        listeners.toList().forEach { it.onGlassChange() }
    }

    fun setPlace(place: Place?) {
        this.place.value = place
    }

    fun setStyle(isOn: Boolean, glassStyle: GlassStyle, isSolid: Boolean) {
        val updated = appearance.update(isOn, glassStyle, isSolid)
        if (updated == appearance) return
        appearance = updated
        style.value = isOn
        listeners.toList().forEach { it.onStyleChange() }
    }

    /** The largest corner of a card in pixels. */
    @JvmStatic
    fun radius(context: Context, original: Float): Float =
        if (isOn)
            HenshinGlass.corner(appearance.style.corner).value *
                context.resources.displayMetrics.density
        else original

    /** The space between two cards, beside the line which Android has there. */
    @JvmStatic fun gap(context: Context): Float = 8 * context.resources.displayMetrics.density
}

/** Gives the cards the glass or the color of the panel, or the lock screen, while it is shown. */
@Composable
fun HenshinCardsGlass(glass: HenshinGlass, isLockscreen: Boolean = false) {
    val screen = glass.screen
    if (screen == null && !glass.isSolid) return
    LaunchedEffect(screen, glass) {
        val surface = glass.block.toArgb()
        try {
            if (screen == null) {
                HenshinCards.show(
                    HenshinCards.Glass(
                        null,
                        1f,
                        1f,
                        surface,
                        glass.isNight,
                        isSolid = true,
                        style = glass.style,
                    ),
                    isLockscreen,
                )
                awaitCancellation()
            }
            snapshotFlow { screen.picture to screen.alpha }
                .collect { (picture, alpha) ->
                    HenshinCards.show(
                        HenshinCards.Glass(
                            picture?.asAndroidBitmap(),
                            screen.scale,
                            alpha,
                            surface,
                            glass.isNight,
                            style = glass.style,
                        ),
                        isLockscreen,
                    )
                }
        } finally {
            HenshinCards.show(null, isLockscreen)
        }
    }
}

/** The glass of one card, which [view] draws as its ground. */
class HenshinCard(private val view: View) :
    HenshinCards.Listener, ViewTreeObserver.OnPreDrawListener {
    private val density = view.resources.displayMetrics.density
    private val node = RenderNode("HenshinCard").apply { clipToBounds = true }
    private val lens by lazy { LensEffect() }
    private val rim by lazy { GlassRim() }
    private val path = Path()
    private val edge =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            // Half of the line is outside of the card, which is clipped.
            strokeWidth = 2 * density
        }
    private val bounds = Rect()
    private var radius = -1f
    private var edges: IntArray? = null
    private var cardStyle: GlassStyle? = null
    private var night = false
    private var solid = false
    private var surface = 0
    private var ground = 0
    private val place = IntArray(2)
    private val drawnAt = IntArray(2)
    private var isHeadsUp = false
    private var hunBlur: BackgroundBlurDrawable? = null
    private var hunBlurRadiusPx = -1
    private var hunIntensity = HenshinGlass.DEFAULT_INTENSITY
    private var hunSolidNight: Boolean? = null
    private var hunSolidColors: SolidColors = SolidColors.Usual

    fun setHeadsUp(headsUp: Boolean) {
        if (isHeadsUp == headsUp) return
        isHeadsUp = headsUp
        if (headsUp) {
            refreshHunSettings()
        } else {
            detachHunBlur()
        }
        view.invalidate()
    }

    private fun refreshHunSettings() {
        val context = view.context
        hunIntensity =
            Settings.Secure.getIntForUser(
                    context.contentResolver,
                    GLASS_INTENSITY_KEY,
                    HenshinGlass.DEFAULT_INTENSITY,
                    UserHandle.USER_CURRENT,
                )
                .coerceIn(0, 100)
        val isNight =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        hunSolidNight = isNight
        hunSolidColors = readSolidColors(context, isNight)
    }

    /** True when this card should render a floating heads-up surface while the shade is closed. */
    fun canDrawHeadsUp(): Boolean = isHeadsUp && HenshinCards.isOn && HenshinCards.glass == null

    fun attach() {
        HenshinCards.add(this)
        view.viewTreeObserver.addOnPreDrawListener(this)
    }

    fun detach() {
        HenshinCards.remove(this)
        view.viewTreeObserver.removeOnPreDrawListener(this)
        node.discardDisplayList()
        detachHunBlur()
    }

    override fun onGlassChange() {
        if (HenshinCards.glass != null) detachHunBlur()
        view.invalidate()
    }

    override fun onStyleChange() {
        if (!HenshinCards.isOn || HenshinCards.isSolid) detachHunBlur()
        if (isHeadsUp) refreshHunSettings()
        view.invalidate()
    }

    private fun detachHunBlur() {
        hunBlur?.setVisible(false, false)
        hunBlur = null
        hunBlurRadiusPx = -1
    }

    private fun ensureHunBlur(radiusPx: Int): BackgroundBlurDrawable? {
        if (radiusPx <= 0 || !view.isAttachedToWindow) {
            detachHunBlur()
            return null
        }
        val existing = hunBlur
        if (existing != null) {
            if (hunBlurRadiusPx != radiusPx) {
                existing.setBlurRadius(radiusPx)
                hunBlurRadiusPx = radiusPx
            }
            return existing
        }
        return view.viewRootImpl?.createBackgroundBlurDrawable()?.apply {
            setBlurRadius(radiusPx)
            setVisible(true, false)
            hunBlur = this
            hunBlurRadiusPx = radiusPx
        }
    }

    /** The card moves over the screen without being drawn anew, but not what is seen through it. */
    override fun onPreDraw(): Boolean {
        if (!node.hasDisplayList() || HenshinCards.glass?.picture == null) return true
        view.getLocationInWindow(place)
        if (!place.contentEquals(drawnAt)) record()
        return true
    }

    /**
     * False where the card has no glass, and has to be drawn as before. The [color] which an app
     * chose is nearly opaque, as its text depends on that.
     */
    fun draw(canvas: Canvas, bounds: Rect, radii: FloatArray, color: Int): Boolean {
        val glass = HenshinCards.glass
        if (!canvas.isHardwareAccelerated || bounds.isEmpty) {
            if (node.hasDisplayList()) node.discardDisplayList()
            detachHunBlur()
            return false
        }
        if (glass == null) {
            if (node.hasDisplayList()) node.discardDisplayList()
            if (isHeadsUp && HenshinCards.isOn) {
                return drawFloatingHeadsUp(canvas, bounds, radii, color)
            }
            detachHunBlur()
            return false
        }
        detachHunBlur()
        // The lens knows one radius. The path has those of both ends.
        val radius = maxOf(radii.first(), radii.last())
        val style = glass.style
        val styleChanged = style != cardStyle || glass.isNight != night || glass.isSolid != solid
        val edges =
            if (styleChanged || this.edges == null) style.cardEdgeColors(glass.isNight, glass.isSolid)
            else this.edges
        if (glass.surface != surface || styleChanged) {
            surface = glass.surface
            ground = style.cardSurface(surface, glass.isNight)
        }
        if (bounds != this.bounds || radius != this.radius || styleChanged) {
            this.bounds.set(bounds)
            this.radius = radius
            this.edges = edges
            cardStyle = style
            night = glass.isNight
            this.solid = glass.isSolid
            val width = bounds.width().toFloat()
            val height = bounds.height().toFloat()
            node.setPosition(bounds)
            node.setRenderEffect(
                if (glass.isSolid) null
                else {
                    val refraction = style.cardRefraction(density)
                    lens.of(
                        width,
                        height,
                        radius,
                        refraction[0],
                        refraction[1],
                        refraction[2],
                        density,
                    )
                }
            )
            edge.shader =
                edges?.let {
                    LinearGradient(
                        bounds.left.toFloat(),
                        bounds.top.toFloat(),
                        bounds.left + minOf(width, height * 2),
                        bounds.bottom.toFloat(),
                        it,
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
        }
        path.rewind()
        path.addRoundRect(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            radii,
            Path.Direction.CW,
        )
        canvas.save()
        canvas.clipPath(path)
        if (glass.picture != null) {
            view.getLocationInWindow(place)
            record()
            node.alpha = glass.alpha
            canvas.drawRenderNode(node)
        }
        val isChosen = Color.alpha(color) > CHOSEN
        if (!isChosen || glass.isSolid) canvas.drawColor(ground)
        if (isChosen) canvas.drawColor(color)
        if (style.rim >= 0f && !glass.isSolid) {
            rim.draw(
                canvas,
                bounds.left.toFloat(),
                bounds.top.toFloat(),
                bounds.right.toFloat(),
                bounds.bottom.toFloat(),
                radii.first(),
                if (glass.isNight) style.rim * .8f else style.rim,
                density,
                bottomRadius = radii.last(),
            )
        } else if (edges != null) canvas.drawPath(path, edge)
        canvas.restore()
        return true
    }

    private fun record() {
        val glass = HenshinCards.glass ?: return
        val picture = glass.picture ?: return
        place.copyInto(drawnAt)
        val canvas = node.beginRecording()
        canvas.translate(-(place[0] + bounds.left).toFloat(), -(place[1] + bounds.top).toFloat())
        canvas.scale(glass.scale, glass.scale)
        canvas.drawBitmap(picture, 0f, 0f, null)
        node.endRecording()
    }

    /**
     * Renders a floating heads-up notification card using a live [BackgroundBlurDrawable] (or
     * opaque wallpaper-based surface in Solid Mode) when no shade/lockscreen glass snapshot exists.
     */
    private fun drawFloatingHeadsUp(
        canvas: Canvas,
        bounds: Rect,
        radii: FloatArray,
        color: Int,
    ): Boolean {
        val context = view.context
        val isNight =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val isSolid = HenshinCards.isSolid
        val style = HenshinCards.glassStyle
        if (hunSolidNight != isNight) {
            hunSolidNight = isNight
            hunSolidColors = readSolidColors(context, isNight)
        }
        val intensity = hunIntensity
        val isBlurSupported =
            try {
                CrossWindowBlurListeners.getInstance().isCrossWindowBlurEnabled()
            } catch (_: Throwable) {
                false
            }
        val useBlur = isBlurSupported && !isSolid
        val solidColors = hunSolidColors
        val hunGlass =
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
        val blurPx = if (useBlur) (blurRadiusDp * density).roundToInt().coerceAtLeast(0) else 0
        val blur = if (useBlur) ensureHunBlur(blurPx) else null.also { detachHunBlur() }

        val topRadius = radii.first()
        val bottomRadius = radii.last()
        val maxRadius = maxOf(topRadius, bottomRadius)
        val styleChanged = style != cardStyle || isNight != night || isSolid != solid
        val edges =
            if (styleChanged || this.edges == null) style.cardEdgeColors(isNight, isSolid)
            else this.edges
        if (bounds != this.bounds || maxRadius != this.radius || styleChanged) {
            this.bounds.set(bounds)
            this.radius = maxRadius
            this.edges = edges
            cardStyle = style
            night = isNight
            this.solid = isSolid
            val width = bounds.width().toFloat()
            val height = bounds.height().toFloat()
            edge.shader =
                edges?.let {
                    LinearGradient(
                        bounds.left.toFloat(),
                        bounds.top.toFloat(),
                        bounds.left + minOf(width, height * 2),
                        bounds.bottom.toFloat(),
                        it,
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
        }

        path.rewind()
        path.addRoundRect(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            radii,
            Path.Direction.CW,
        )

        canvas.save()
        canvas.clipPath(path)
        blur?.let {
            it.setCornerRadius(maxRadius)
            it.setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
            it.draw(canvas)
        }
        val isChosen = Color.alpha(color) > CHOSEN
        val fill = hunGlass.volumeGround.toArgb()
        if (!isChosen || isSolid) canvas.drawColor(fill)
        if (isChosen) canvas.drawColor(color)
        if (style.rim >= 0f && !isSolid) {
            rim.draw(
                canvas,
                bounds.left.toFloat(),
                bounds.top.toFloat(),
                bounds.right.toFloat(),
                bounds.bottom.toFloat(),
                topRadius,
                if (isNight) style.rim * .8f else style.rim,
                density,
                bottomRadius = bottomRadius,
            )
        } else if (edges != null) {
            canvas.drawPath(path, edge)
        }
        canvas.restore()
        return true
    }

    private fun readSolidColors(context: Context, isNight: Boolean): SolidColors =
        try {
            fun color(id: Int) = ComposeColor(context.getColor(id))
            if (isNight) {
                val block = color(android.R.color.system_accent2_800)
                SolidColors(block, block, lerp(ComposeColor.Black, block, 0.32f))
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

    private companion object {
        const val CHOSEN = 200
        const val GLASS_INTENSITY_KEY = "henshin_glass_intensity"
    }
}
