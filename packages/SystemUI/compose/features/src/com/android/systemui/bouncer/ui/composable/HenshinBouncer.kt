/*
 * SPDX-FileCopyrightText: HenshinOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.bouncer.ui.composable

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.bouncer.ui.viewmodel.PatternDotViewModel
import com.android.systemui.bouncer.ui.viewmodel.PinBouncerViewModel
import com.android.systemui.henshin.glass.HenshinCards
import com.android.systemui.res.R
import kotlinx.coroutines.flow.filter

/**
 * How HenshinOS draws the page on which the PIN, pattern or password is entered. It is dark in both
 * themes, as what is behind it is the wallpaper of the user.
 */
@Immutable
internal object BouncerLook {
    val ink = Color(0xFFF4F6FA)
    val soft = ink.copy(alpha = .74f)
    /** On something that is filled with [ink]. */
    val onInk = Color(0xFF0B1220)
    val glass = Color.White.copy(alpha = .13f)
    val rimTop = Color.White.copy(alpha = .36f)
    val rimBottom = Color.White.copy(alpha = .08f)
    val error = Color(0xFFFF7A70)

    val pinButton = 78.dp
    val pinPad = 288.dp

    private val veil = Color(0xFF07090D).copy(alpha = .44f)
    private val ground = Color(0xFF0B0E14)

    /** What is over the wallpaper. Without a blur the wallpaper would make it hard to read. */
    fun background(original: Color): Color =
        if (HenshinCards.isSolid || original.alpha == 1f) ground else veil
}

/** The look of the page, or null if the user chose that of Android. */
internal val LocalBouncerLook = staticCompositionLocalOf<BouncerLook?> { null }

@Composable
internal fun HenshinBouncerTheme(content: @Composable () -> Unit) {
    val isOn by HenshinCards.isOnFlow.collectAsStateWithLifecycle()
    if (!isOn) {
        content()
        return
    }
    val look = BouncerLook
    val original = MaterialTheme.colorScheme
    val colors =
        remember(original) {
            original.copy(
                primary = look.ink,
                onPrimary = look.onInk,
                secondaryContainer = look.glass,
                onSecondaryContainer = look.ink,
                onSurface = look.ink,
                onSurfaceVariant = look.soft,
                surfaceContainer = Color(0xFF1A1E26),
                surfaceContainerHighest = Color(0xFF2A303B),
                outlineVariant = look.rimTop,
            )
        }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalBouncerLook provides look, content = content)
    }
}

/** The thin edge of what is made of glass. */
internal fun DrawScope.drawRim(radius: Float, alpha: Float = 1f) {
    val line = 1.dp.toPx()
    drawRoundRect(
        Brush.verticalGradient(listOf(BouncerLook.rimTop, BouncerLook.rimBottom)),
        topLeft = Offset(line / 2, line / 2),
        size = Size(size.width - line, size.height - line),
        cornerRadius = CornerRadius(radius - line / 2),
        style = Stroke(line),
        alpha = alpha,
    )
}

/** Shakes what was entered, when it was wrong. */
@Stable
internal class Refusal {
    private val way = Animatable(0f)
    var isShown by mutableStateOf(false)
        private set

    suspend fun show() {
        isShown = true
        try {
            way.animateTo(
                0f,
                keyframes {
                    durationMillis = 460
                    -12f at 60
                    11f at 140
                    -8f at 220
                    5f at 300
                    -2f at 380
                },
            )
        } finally {
            isShown = false
        }
    }

    fun shake(): Modifier = Modifier.graphicsLayer { translationX = way.value * density }
}

@Composable
internal fun HenshinLock(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_henshin_lock),
        contentDescription = null,
        modifier = modifier.size(24.dp),
        tint = BouncerLook.ink,
    )
}

/**
 * A dot for each digit that was entered. If the length of the PIN is known, there are rings for
 * those which are missing.
 */
@Composable
internal fun HenshinPinDots(
    viewModel: PinBouncerViewModel,
    length: Int?,
    minHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val input by viewModel.pinInput.collectAsStateWithLifecycle()
    val entered = input.getPin().size
    val refusal = remember { Refusal() }
    LaunchedEffect(viewModel) { viewModel.animateFailure.filter { it }.collect { refusal.show() } }

    // The input is empty as soon as it is wrong, but its dots are still needed to shake them.
    val history = remember { DotHistory() }
    history.add(entered)
    val shown = if (refusal.isShown && entered == 0) history.last else entered
    val color by
        animateColorAsState(
            if (refusal.isShown) BouncerLook.error else BouncerLook.ink,
            label = "Pin dots",
        )
    val cell by
        animateDpAsState(if ((length ?: shown) > 10) 17.dp else 27.dp, label = "Pin dot cell")
    Box(
        modifier.fillMaxWidth().heightIn(min = minHeight),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = refusal.shake().wrapContentSize(unbounded = true),
        ) {
            // One more than needed, so that the next dot has something to grow from.
            repeat(length ?: (history.most + 1)) { index ->
                key(index) { PinDot(index < shown, length != null, cell) { color } }
            }
        }
    }
}

private class DotHistory {
    var last = 0
        private set

    var most = 0
        private set

    fun add(count: Int) {
        if (count > 0) last = count
        if (count > most) most = count
    }
}

@Composable
private fun PinDot(isFilled: Boolean, hasPlace: Boolean, cell: Dp, color: () -> Color) {
    val part by
        animateFloatAsState(
            if (isFilled) 1f else 0f,
            spring(dampingRatio = .62f, stiffness = 700f),
            label = "Pin dot",
        )
    val width = if (hasPlace) cell else cell * part.coerceIn(0f, 1f)
    Canvas(Modifier.width(width).height(27.dp)) {
        val radius = 6.5.dp.toPx()
        if (hasPlace) {
            val line = 1.5.dp.toPx()
            val alpha = .55f * (1f - part).coerceIn(0f, 1f)
            drawCircle(color(), radius - line / 2, style = Stroke(line), alpha = alpha)
        }
        if (part > 0f) drawCircle(color(), radius * part)
    }
}

/** Sends the password, for those who do not look for it on the keyboard. */
@Composable
internal fun HenshinSendButton(isReady: Boolean, onClick: () -> Unit) {
    val ground by
        animateColorAsState(
            if (isReady) BouncerLook.ink else BouncerLook.glass,
            label = "Send button",
        )
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.padding(end = 6.dp)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(isReady, role = Role.Button, onClick = onClick)
                .padding(3.dp)
                .background(ground, CircleShape),
    ) {
        Icon(
            painterResource(R.drawable.ic_henshin_confirm),
            contentDescription = stringResource(R.string.keyboardview_keycode_enter),
            modifier = Modifier.size(20.dp),
            tint = if (isReady) BouncerLook.onInk else BouncerLook.soft,
        )
    }
}

/** What of a pattern is drawn, and how far each of its dots is. */
@Stable
internal class PatternInk(
    val rings: Map<PatternDotViewModel, State<Float>>,
    /** The dots that are connected. They stay for a moment after the finger is lifted. */
    val way: List<PatternDotViewModel>,
    val color: State<Color>,
)

@Composable
internal fun rememberPatternInk(
    dots: List<PatternDotViewModel>,
    selected: List<PatternDotViewModel>,
    isWrong: Boolean,
    isVisible: Boolean,
): PatternInk {
    val last = remember { arrayOf(emptyList<PatternDotViewModel>()) }
    if (!isVisible) last[0] = emptyList() else if (selected.isNotEmpty()) last[0] = selected
    val way = last[0]
    val lit = if (!isVisible) emptyList() else if (isWrong) way else selected
    val color =
        animateColorAsState(
            if (isWrong) BouncerLook.error else BouncerLook.ink,
            label = "Pattern ink",
        )
    val rings =
        dots.associateWith { dot ->
            key(dot) {
                animateFloatAsState(
                    if (dot in lit) 1f else 0f,
                    spring(dampingRatio = .7f, stiffness = 500f),
                    label = "Pattern ring",
                )
            }
        }
    return PatternInk(rings, way, color)
}

/** The lines are below the rings, which are below the dots. */
internal fun DrawScope.drawPattern(
    ink: PatternInk,
    position: (PatternDotViewModel) -> Offset,
    appeared: (PatternDotViewModel) -> Float,
    offset: (PatternDotViewModel) -> Float,
    current: PatternDotViewModel?,
    finger: Offset?,
    fingerAlpha: (Offset, Offset) -> Float,
) {
    val color = ink.color.value
    val line = 4.dp.toPx()
    fun ring(dot: PatternDotViewModel) = ink.rings[dot]?.value?.coerceIn(0f, 1f) ?: 0f

    ink.way.zipWithNext { from, to ->
        val alpha = minOf(ring(from), ring(to))
        if (alpha > 0f)
            drawLine(color, position(from), position(to), line, StrokeCap.Round, alpha = alpha * .85f)
    }
    if (finger != null && current != null) {
        val from = position(current)
        drawLine(
            color,
            from,
            finger,
            line,
            StrokeCap.Round,
            alpha = fingerAlpha(from, finger) * .85f,
        )
    }
    ink.rings.forEach { (dot, state) ->
        val center = position(dot).let { it.copy(y = it.y + offset(dot)) }
        val part = state.value
        if (part > 0f) {
            val radius = 25.dp.toPx() * (.5f + .5f * part)
            val alpha = part.coerceIn(0f, 1f)
            drawCircle(color, radius, center, alpha = .16f * alpha)
            drawCircle(color, radius, center, alpha = .45f * alpha, style = Stroke(1.dp.toPx()))
        }
        drawCircle(
            color,
            6.dp.toPx() * (1f + .35f * part.coerceAtLeast(0f)),
            center,
            alpha = appeared(dot),
        )
    }
}
