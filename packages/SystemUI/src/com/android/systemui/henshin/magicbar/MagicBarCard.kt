/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.res.R

/** The colors of a card, which is black, dark or light. */
internal class MagicInk(val isDark: Boolean, isDozing: Boolean = false) {
    val strong = if (isDark) MagicPalette.LightInk else MagicPalette.DarkInk
    val muted = if (isDark) MagicPalette.LightMuted else MagicPalette.DarkMuted
    /** On the dark screen, only the outline of a card is lit. */
    val glass =
        when {
            isDozing -> Color.Black
            isDark -> MagicPalette.DarkGlass
            else -> MagicPalette.LightGlass
        }
    val hairline =
        when {
            isDozing -> Color.White.copy(alpha = .3f)
            isDark -> MagicPalette.HairlineDark
            else -> MagicPalette.HairlineLight
        }
    val fill = strong.copy(alpha = if (isDark) .13f else .07f)
    val track = strong.copy(alpha = .16f)

    fun accent(item: MagicBarItem) = MagicPalette.colorFor(item, isDark)
}

/** Text in one line. Numbers keep their width, so that a running time does not shake. */
@Composable
internal fun MagicText(
    text: String,
    color: Color,
    size: TextUnit,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.SemiBold,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style =
            MaterialTheme.typography.labelLarge.copy(
                color = color,
                fontSize = size,
                lineHeight = TextUnit.Unspecified,
                letterSpacing = TextUnit.Unspecified,
                fontWeight = weight,
                fontFeatureSettings = "tnum",
            ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A button that gives in under the finger. */
internal fun Modifier.magicButton(label: String, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val isPressed by source.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by
        animateFloatAsState(
            if (isPressed) .92f else 1f,
            spring(dampingRatio = .6f, stiffness = Spring.StiffnessMedium),
            label = "press",
        )
    graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(source, indication = null, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        }
        .semantics { contentDescription = label }
}

/** Clean ring that sweeps from 0 to [progress] when it first appears. */
@Composable
internal fun AnimatedRing(
    progress: Float,
    color: Color,
    size: Dp,
    strokeWidth: Dp,
    content: @Composable () -> Unit = {},
) {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val p by
        animateFloatAsState(
            targetValue = if (go) progress.coerceIn(0f, 1f) else 0f,
            animationSpec = tween(750, easing = FastOutSlowInEasing),
            label = "ringSweep",
        )
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val at = Offset(sw / 2f, sw / 2f)
            val arc = Size(this.size.width - sw, this.size.height - sw)
            drawArc(color.copy(alpha = .22f), 0f, 360f, false, at, arc, style = Stroke(sw))
            drawArc(
                color,
                startAngle = -90f,
                sweepAngle = 360f * p,
                useCenter = false,
                topLeft = at,
                size = arc,
                style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Counts from 0 up to [target] once, used for percentages. */
@Composable
internal fun rememberCountUp(target: Int, durationMs: Int = 750): Int {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val v by
        animateIntAsState(
            targetValue = if (go) target else 0,
            animationSpec = tween(durationMs, easing = FastOutSlowInEasing),
            label = "countUp",
        )
    return v
}

@Composable
private fun PlainProgressBar(progress: Float, fill: Color, track: Color) {
    val p by
        animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "barProgress")
    Canvas(Modifier.fillMaxWidth().height(5.dp)) {
        val round = CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = round)
        drawRoundRect(
            fill,
            size = Size((size.width * p).coerceAtLeast(size.height), size.height),
            cornerRadius = round,
        )
    }
}

/**
 * The way of a live notification: the parts that its app gave it, the stops on it and a mark at the
 * place it has reached.
 */
@Composable
private fun TrackBar(
    progress: Float,
    track: MagicBarTrack,
    ink: MagicInk,
    accent: Color,
    ground: Color,
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(600), label = "trackProgress")
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val bar = 6.dp.toPx()
        val gap = 3.dp.toPx()
        val mark = 9.dp.toPx()
        // The mark stays inside at both ends.
        val from = mark
        val width = size.width - 2 * mark
        val top = (size.height - bar) / 2f
        fun color(argb: Int?) =
            argb?.let { Color(MagicBarColors.readable(it, ink.isDark)) } ?: accent
        fun DrawScope.parts(alpha: Float) {
            var at = 0f
            track.segments.forEachIndexed { i, segment ->
                val start = from + width * at + if (i > 0) gap / 2 else -mark
                at += segment.share
                val isLast = i == track.segments.lastIndex
                val end = from + width * at + if (isLast) mark else -gap / 2
                drawRoundRect(
                    color(segment.colorArgb).copy(alpha = alpha),
                    Offset(start, top),
                    Size((end - start).coerceAtLeast(bar), bar),
                    CornerRadius(bar / 2f),
                )
            }
        }
        val reached = from + width * p
        clipRect(left = reached) { parts(alpha = .30f) }
        clipRect(right = reached) { parts(alpha = 1f) }
        val center = size.height / 2f
        for (point in track.points) {
            val x = from + width * point.position
            val isBehind = x <= reached
            drawCircle(ground.copy(alpha = 1f), bar * .85f, Offset(x, center))
            drawCircle(
                color(point.colorArgb).copy(alpha = if (isBehind) 1f else .5f),
                bar * .55f,
                Offset(x, center),
            )
        }
        drawCircle(accent, mark, Offset(reached, center))
        drawCircle(Color.White, mark * .55f, Offset(reached, center))
    }
}

/** The position in a song. It grows while it is held, and the song follows once it is let go. */
@Composable
private fun Scrubber(item: MagicBarItem, ink: MagicInk, accent: Color) {
    var held by remember { mutableStateOf(false) }
    var target by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(item)
    val haptics = LocalHapticFeedback.current
    val shown = if (held) target else (item.progress ?: 0f).coerceIn(0f, 1f)
    val thickness by
        animateDpAsState(
            if (held) 9.dp else 5.dp,
            spring(dampingRatio = .7f, stiffness = Spring.StiffnessMedium),
            label = "scrubber",
        )
    val label = stringResource(R.string.henshin_mb_position)
    fun seek(to: Float) =
        MagicBarHub.seekMedia(current, (current.durationMs * to.coerceIn(0f, 1f)).toLong())
    Column {
        Canvas(
            Modifier.fillMaxWidth()
                .height(22.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                    setProgress {
                        seek(it)
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        fun place(x: Float) = (x / size.width).coerceIn(0f, 1f)
                        target = place(down.position.x)
                        held = true
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        val isDone =
                            horizontalDrag(down.id) {
                                target = place(it.position.x)
                                it.consume()
                            }
                        if (isDone) seek(target)
                        held = false
                    }
                }
        ) {
            val bar = thickness.toPx()
            val top = (size.height - bar) / 2f
            val round = CornerRadius(bar / 2f)
            drawRoundRect(ink.track, Offset(0f, top), Size(size.width, bar), round)
            drawRoundRect(
                if (held) ink.strong else accent,
                Offset(0f, top),
                Size((size.width * shown).coerceAtLeast(bar), bar),
                round,
            )
        }
        val at = if (held) (item.durationMs * target).toLong() else item.positionMs
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MagicText(MagicBarFormat.formatClock(at), ink.muted, 11.sp, weight = FontWeight.Medium)
            MagicText(
                "-" + MagicBarFormat.formatClock(item.durationMs - at),
                ink.muted,
                11.sp,
                weight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun PlayPauseGlyph(playing: Boolean, color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (playing) {
            val bar = Size(w * .22f, h * .68f)
            val r = CornerRadius(w * .07f)
            drawRoundRect(color, Offset(w * .21f, h * .16f), bar, r)
            drawRoundRect(color, Offset(w * .57f, h * .16f), bar, r)
        } else {
            drawPath(
                Path().apply {
                    moveTo(w * .28f, h * .14f)
                    lineTo(w * .86f, h * .50f)
                    lineTo(w * .28f, h * .86f)
                    close()
                },
                color = color,
            )
        }
    }
}

/** The glyph of [item] on a ground in its color. */
@Composable
internal fun MagicGlyphTile(item: MagicBarItem, accent: Color, size: Dp, isRound: Boolean) {
    Box(
        Modifier.size(size)
            .clip(if (isRound) CircleShape else RoundedCornerShape(30))
            .background(accent.copy(alpha = .16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (item.category == MagicBarCategory.ScreenRecord) {
            PulsingDot(accent, size = size * .3f)
        } else {
            MagicCategoryIcon(item.category, accent, size * .5f, privacyFlags = item.privacyFlags)
        }
    }
}

/** What an item is recognized by at the start of a card or pill, [size] wide. */
@Composable
internal fun MagicLeading(
    item: MagicBarItem,
    asset: MagicBarAsset?,
    ink: MagicInk,
    size: Dp,
    ground: Color,
) {
    val accent = ink.accent(item)
    val isCall = item.category == MagicBarCategory.Call
    val artwork = asset?.artwork.takeUnless { item.isRedacted }
    when {
        item.category == MagicBarCategory.Charging && item.level != null ->
            AnimatedRing(item.level / 100f, accent, size, size * .075f) {
                MagicCategoryIcon(item.category, accent, size * .44f)
            }
        item.category == MagicBarCategory.Timer && item.progress != null ->
            AnimatedRing(item.progress, accent, size, size * .075f) {
                MagicCategoryIcon(item.category, accent, size * .44f)
            }
        artwork != null || (asset?.appIcon != null && !isCall) ->
            Box {
                MagicItemIcon(
                    item,
                    asset,
                    size,
                    accent,
                    cornerPercent = if (isCall) 50 else 28,
                )
                // The picture is from the app, so the app is named by its icon.
                if (artwork != null && asset?.appIcon != null) {
                    val badge = size * .42f
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .offset(x = badge * .22f, y = badge * .22f)
                            .clip(RoundedCornerShape(34))
                            .background(ground)
                            .padding(1.5.dp)
                    ) {
                        MagicItemIcon(
                            item.copy(isRedacted = true),
                            asset,
                            badge,
                            accent,
                            cornerPercent = 30,
                        )
                    }
                }
            }
        isCall && !item.isRedacted && item.title.any { it.isLetter() } ->
            Box(
                Modifier.size(size).clip(CircleShape).background(accent.copy(alpha = .18f)),
                contentAlignment = Alignment.Center,
            ) {
                MagicText(initials(item.title), accent, (size.value * .36f).sp)
            }
        else -> MagicGlyphTile(item, accent, size, isRound = isCall)
    }
}

private fun initials(name: String) =
    name
        .split(" ")
        .filter { it.isNotBlank() && it.first().isLetter() }
        .take(2)
        .joinToString("") { it.first().uppercase() }

/** The open card of the island, which is its ground, and of the Now Bar, which it has itself. */
@Composable
fun MagicBarRichCard(
    item: MagicBarItem,
    asset: MagicBarAsset?,
    isIsland: Boolean,
    isDark: Boolean,
    onAction: (MagicBarAction) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    hasDots: Boolean = false,
) {
    val ink = remember(isIsland, isDark) { MagicInk(isIsland || isDark) }
    val accent = ink.accent(item)
    val shape = RoundedCornerShape(28.dp)
    val ground = if (isIsland) MagicPalette.IslandBlack else ink.glass
    val isMedia = item.category == MagicBarCategory.Media
    val openLabel = stringResource(R.string.henshin_mb_open)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (isIsland) Modifier
                    else
                        Modifier.clip(shape)
                            .background(ground)
                            .border(.5.dp, ink.hairline, shape)
                )
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = openLabel,
                    onClick = onOpen,
                )
                .padding(
                    start = 18.dp,
                    top = 16.dp,
                    end = 18.dp,
                    // The dots of the pages are below the content, inside the card.
                    bottom = if (hasDots) 26.dp else 16.dp,
                ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MagicLeading(item, asset, ink, if (isMedia) 56.dp else 48.dp, ground)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MagicText(item.title, ink.strong, 16.sp)
                if (item.subtitle.isNotEmpty()) {
                    MagicText(item.subtitle, ink.muted, 13.sp, weight = FontWeight.Normal)
                }
            }
            CardMeasure(item, ink, accent)
        }

        val progress = item.progress
        if (isMedia && item.durationMs > 0L) {
            Scrubber(item, ink, accent)
        } else if (progress != null && item.category != MagicBarCategory.Timer) {
            if (item.track != null) TrackBar(progress, item.track, ink, accent, ground)
            else PlainProgressBar(progress, accent, ink.track)
        }

        if (isMedia && item.actions.size == 3) {
            MediaControls(item, ink, onAction)
        } else if (item.actions.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item.actions.forEach { ActionPill(it, ink, accent, Modifier.weight(1f), onAction) }
            }
        }
    }
}

/** The number at the end of the first row, if the item has one. */
@Composable
private fun CardMeasure(item: MagicBarItem, ink: MagicInk, accent: Color) {
    when {
        item.category == MagicBarCategory.Media ->
            MagicWaveform(item.isPlaying, accent, maxHeight = 20.dp, barWidth = 2.5.dp)
        item.category == MagicBarCategory.Timer ->
            MagicText(rememberChronometerText(item), accent, 32.sp, weight = FontWeight.Medium)
        item.isChronometer -> MagicText(rememberChronometerText(item), accent, 20.sp)
        item.category == MagicBarCategory.Charging && item.level != null ->
            MagicText(
                item.decimalPercentText.ifEmpty { "${rememberCountUp(item.level)}%" },
                ink.strong,
                20.sp,
            )
        item.category == MagicBarCategory.BatteryTemp ->
            MagicText(item.tempText, ink.strong, 22.sp)
        item.badgeText.isNotEmpty() -> MagicText(item.badgeText, accent, 17.sp)
    }
}

@Composable
private fun MediaControls(item: MagicBarItem, ink: MagicInk, onAction: (MagicBarAction) -> Unit) {
    val (previous, toggle, next) = item.actions
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(R.drawable.ic_media_prev, previous, ink, onAction)
        Box(
            Modifier.magicButton(toggle.label) { onAction(toggle) }
                .size(52.dp)
                .clip(CircleShape)
                .background(ink.strong),
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseGlyph(item.isPlaying, if (ink.isDark) Color.Black else Color.White, 22.dp)
        }
        SkipButton(R.drawable.ic_media_next, next, ink, onAction)
    }
}

@Composable
private fun SkipButton(
    icon: Int,
    action: MagicBarAction,
    ink: MagicInk,
    onAction: (MagicBarAction) -> Unit,
) {
    Box(
        Modifier.magicButton(action.label) { onAction(action) }.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(ink.strong),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
internal fun ActionPill(
    action: MagicBarAction,
    ink: MagicInk,
    accent: Color,
    modifier: Modifier = Modifier,
    onAction: (MagicBarAction) -> Unit,
) {
    val ground =
        when {
            action.isDestructive -> MagicPalette.Red
            action.isPrimary -> accent
            else -> ink.fill
        }
    val text =
        when {
            action.isDestructive -> Color.White
            action.isPrimary -> if (ink.isDark) Color.Black else Color.White
            else -> ink.strong
        }
    Row(
        modifier
            .magicButton(action.label) { onAction(action) }
            .height(40.dp)
            .clip(CircleShape)
            .background(ground)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (action.kind == MagicBarActionKind.EndCall) {
            Image(
                painter = painterResource(R.drawable.ic_call),
                contentDescription = null,
                colorFilter = ColorFilter.tint(text),
                // The receiver, put down.
                modifier = Modifier.size(18.dp).rotate(135f),
            )
        }
        MagicText(action.label, text, 14.sp)
    }
}
