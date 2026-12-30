/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The pill of a live notification next to the clock. A tap opens its card below. */
@Composable
fun NowBarStatusBarChip(isDark: Boolean, modifier: Modifier = Modifier) {
    val state by MagicBarHub.uiState.collectAsState()
    val assets by MagicBarHub.assets.collectAsState()
    if (!state.showNowBarStatusChip) return
    val item = state.primaryItem ?: return
    val ink = remember(isDark) { MagicInk(isDark) }

    val arrival = remember { Animatable(1f) }
    LaunchedEffect(state.absorbPulseToken, item.id) {
        arrival.snapTo(0f)
        arrival.animateTo(1f, spring(dampingRatio = .7f, stiffness = 360f))
    }

    Box(
        modifier =
            modifier
                .wrapContentHeight(Alignment.CenterVertically)
                .height(22.dp)
                .graphicsLayer {
                    val p = arrival.value
                    translationY = (1f - p) * 12.dp.toPx()
                    scaleX = .76f + .24f * p
                    scaleY = scaleX
                    alpha = p.coerceIn(0f, 1f)
                }
                .magicButton(item.title) { MagicBarHub.toggleExpanded() }
                .animateContentSize(spring(dampingRatio = .85f, stiffness = 420f))
                .clip(CircleShape)
                .background(ink.strong.copy(alpha = if (isDark) .15f else .08f))
                .padding(start = 4.dp, end = 8.dp),
    ) {
        AnimatedContent(
            item,
            contentKey = { it.id },
            contentAlignment = Alignment.CenterStart,
            transitionSpec = {
                (fadeIn(tween(180, delayMillis = 60)) + scaleIn(initialScale = .85f))
                    .togetherWith(fadeOut(tween(100)))
                    .using(SizeTransform(clip = false))
            },
            label = "nowBarChip",
        ) {
            ChipContent(it, assets[it.id], ink)
        }
    }
}

@Composable
private fun ChipContent(item: MagicBarItem, asset: MagicBarAsset?, ink: MagicInk) {
    val accent = ink.accent(item)
    Row(
        Modifier.height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            when {
                item.category == MagicBarCategory.ScreenRecord -> PulsingDot(accent, 7.dp)
                item.category == MagicBarCategory.Charging && item.level != null ->
                    AnimatedRing(item.level / 100f, accent, 15.dp, 1.8.dp) {
                        MagicCategoryIcon(item.category, accent, 8.dp)
                    }
                else ->
                    MagicItemIcon(item, asset, 16.dp, accent, cornerPercent = 32, glyphSize = 13.dp)
            }
        }
        val text =
            when {
                item.category == MagicBarCategory.Charging && item.decimalPercentText.isNotEmpty() ->
                    listOf(item.decimalPercentText, item.wattageText)
                        .filter { it.isNotEmpty() }
                        .joinToString(" · ")
                item.category == MagicBarCategory.BatteryTemp -> item.tempText
                item.isChronometer -> rememberChronometerText(item)
                item.category == MagicBarCategory.Media -> item.title
                else -> item.badgeText.ifEmpty { item.compactText.ifEmpty { item.title } }
            }
        val limit = if (item.category == MagicBarCategory.Charging) 124.dp else 84.dp
        MagicText(text, ink.strong, 11.5.sp, Modifier.weight(1f, false).widthIn(max = limit))
        if (item.category == MagicBarCategory.Media && item.isPlaying) {
            MagicWaveform(true, accent, barCount = 3, barWidth = 1.8.dp, maxHeight = 10.dp)
        }
    }
}

/** The live notifications above the others in the panel, as a stack that opens in its place. */
@Composable
fun NowBarShadeDeck(isDark: Boolean, modifier: Modifier = Modifier) {
    val state by MagicBarHub.uiState.collectAsState()
    var isOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.items.isEmpty()) { if (state.items.isEmpty()) isOpen = false }
    if (!state.showNowBarShade) return
    NowBarStack(
        state,
        isDark,
        isOpen,
        onOpenChange = { isOpen = it },
        modifier = modifier.padding(bottom = 8.dp),
    )
}

/** The part of the lock screen that the Now Bar takes from the notifications above it. */
object NowBarLockscreenSpace {
    /** Where it begins, or a place below the screen while nothing is shown. */
    var topPx by mutableIntStateOf(Int.MAX_VALUE)
        internal set

    /** Whether it is where the hints of the lock screen are otherwise. */
    var isBetweenShortcuts by mutableStateOf(false)
        internal set
}

/** Tells the layout of the lock screen where the Now Bar is. */
fun Modifier.nowBarLockscreenBounds(): Modifier = onPlaced {
    NowBarLockscreenSpace.topPx = it.positionInRoot().y.roundToInt()
}

/** The same stack at the bottom of the lock screen, between the shortcuts until it is opened. */
@Composable
fun NowBarLockscreenPill(isDark: Boolean, modifier: Modifier = Modifier) {
    val state by MagicBarHub.uiState.collectAsState()
    var isOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.showNowBarLockscreen) { if (!state.showNowBarLockscreen) isOpen = false }
    if (!state.showNowBarLockscreen) return
    val isDozing by MagicBarHub.isDozing.collectAsState()
    // Only the small one stays on the dark screen.
    LaunchedEffect(isDozing) { if (isDozing) isOpen = false }
    SideEffect { NowBarLockscreenSpace.isBetweenShortcuts = !isOpen }
    DisposableEffect(Unit) {
        onDispose {
            NowBarLockscreenSpace.topPx = Int.MAX_VALUE
            NowBarLockscreenSpace.isBetweenShortcuts = false
        }
    }
    val side by animateDpAsState(if (isOpen) 20.dp else BESIDE_SHORTCUTS, label = "nowBarSide")
    val bottom by
        animateDpAsState(if (isOpen) ABOVE_LOCK else IN_LINE, label = "nowBarBottom")
    val light by animateFloatAsState(if (isDozing) .72f else 1f, label = "nowBarLight")
    NowBarStack(
        state,
        isDark,
        isOpen,
        onOpenChange = { isOpen = it },
        modifier =
            modifier
                .padding(start = side, top = 10.dp, end = side, bottom = bottom)
                .graphicsLayer { alpha = light },
        isNarrow = true,
        isDozing = isDozing,
    )
}

/** From the edge of the screen over a shortcut and a gap. */
private val BESIDE_SHORTCUTS = 90.dp

/** In the middle between the upper and the lower edge of the shortcuts. */
private val IN_LINE = 25.dp

/** An open card has its lower edge above the lock. */
private val ABOVE_LOCK = 148.dp

/** How far a card goes before it lets the next one come. */
private const val SWIPE_DP = 56

@Composable
private fun NowBarStack(
    state: MagicBarUiState,
    isDark: Boolean,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isNarrow: Boolean = false,
    isDozing: Boolean = false,
) {
    val assets by MagicBarHub.assets.collectAsState()
    val items = state.items
    val index = state.activeIndex.coerceIn(0, items.lastIndex)
    val current = items[index]
    val ink = remember(isDark, isDozing) { MagicInk(isDark, isDozing) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val swipe = remember { Animatable(0f) }
    val swipeLimit = with(LocalDensity.current) { SWIPE_DP.dp.toPx() }
    var width by remember { mutableIntStateOf(1) }
    val drag = rememberDraggableState { delta ->
        // Alone, it only gives a little.
        val part = if (items.size > 1) 1f else .25f
        scope.launch { swipe.snapTo(swipe.value + delta * part) }
    }

    val arrival = remember { Animatable(1f) }
    LaunchedEffect(state.arrivedAtMs) {
        if (state.arrivedAtMs > 0L && state.arrivedId == current.id) {
            arrival.snapTo(.95f)
            arrival.animateTo(1f, spring(dampingRatio = .6f, stiffness = 360f))
        }
    }

    Column(
        modifier =
            modifier.fillMaxWidth().widthIn(max = 480.dp).graphicsLayer {
                scaleX = arrival.value
                scaleY = arrival.value
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            // The cards below come up while the first one is moved away.
            if (!isOpen) {
                val reveal = { (abs(swipe.value) / width * 2f).coerceIn(0f, 1f) }
                if (items.size >= 3) StackedEdge(ink, depth = 2, reveal)
                if (items.size >= 2) StackedEdge(ink, depth = 1, reveal)
            }
            AnimatedContent(
                targetState = isOpen to current,
                contentKey = { (open, item) -> "$open|${item.id}" },
                modifier =
                    Modifier.onSizeChanged { width = it.width.coerceAtLeast(1) }
                        .draggable(
                            drag,
                            Orientation.Horizontal,
                            onDragStopped = {
                                val at = swipe.value
                                if (items.size > 1 && abs(at) > swipeLimit) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    swipe.animateTo(if (at < 0) -width * 1f else width * 1f, tween(140))
                                    MagicBarHub.cycleNext(if (at < 0) 1 else -1)
                                    swipe.snapTo(0f)
                                } else {
                                    swipe.animateTo(0f, spring(dampingRatio = .7f, stiffness = 420f))
                                }
                            },
                        )
                        .graphicsLayer {
                            translationX = swipe.value
                            alpha = 1f - (abs(swipe.value) / width).coerceIn(0f, 1f) * .7f
                        },
                transitionSpec = {
                    (fadeIn(tween(200, delayMillis = 40)) +
                            scaleIn(spring(.8f, 420f), initialScale = .95f))
                        .togetherWith(fadeOut(tween(140)))
                        .using(SizeTransform(clip = false) { _, _ -> spring(.84f, 420f) })
                },
                contentAlignment = Alignment.TopCenter,
                label = "nowBar",
            ) { (open, item) ->
                if (open) {
                    MagicBarRichCard(
                        item = item,
                        asset = assets[item.id],
                        isIsland = false,
                        isDark = isDark,
                        onAction = { MagicBarHub.performAction(item, it) },
                        onOpen = { MagicBarHub.openItem(item) },
                    )
                } else {
                    NowBarPill(item, assets[item.id], ink, isNarrow) {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        // There is nothing more to see of what is private.
                        if (item.isRedacted) MagicBarHub.openItem(item) else onOpenChange(true)
                    }
                }
            }
        }
        // Between the shortcuts, the edges of the cards below say enough.
        if (isOpen || !isNarrow) Row(verticalAlignment = Alignment.CenterVertically) {
            if (items.size > 1) PageDots(items.size, index, ink.strong)
            AnimatedVisibility(isOpen, enter = fadeIn(), exit = fadeOut()) {
                val close = stringResource(R.string.henshin_mb_close)
                Box(
                    Modifier.magicButton(close) { onOpenChange(false) }
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                ) {
                    MagicText(close, ink.muted, 12.sp)
                }
            }
        }
    }
}

/** The lower edge of a card that is [depth] cards below the first one. */
@Composable
private fun StackedEdge(ink: MagicInk, depth: Int, reveal: () -> Float) {
    val shape = RoundedCornerShape(30.dp)
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                val at = depth - reveal()
                scaleX = 1f - .055f * at
                scaleY = scaleX
                translationY = at * 7.dp.toPx()
                alpha = (1f - .28f * at).coerceIn(0f, 1f)
            }
            .height(PILL_DP.dp)
            .clip(shape)
            .background(ink.glass)
            .border(.5.dp, ink.hairline, shape)
    )
}

private const val PILL_DP = 60

@Composable
private fun NowBarPill(
    item: MagicBarItem,
    asset: MagicBarAsset?,
    ink: MagicInk,
    isNarrow: Boolean,
    onClick: () -> Unit,
) {
    val accent = ink.accent(item)
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .height(PILL_DP.dp)
                .clip(shape)
                .background(ink.glass)
                .border(.5.dp, ink.hairline, shape)
                .clickable(interactionSource = null, indication = null, onClick = onClick)
                .padding(start = 11.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MagicLeading(item, asset, ink, 38.dp, ink.glass)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            MagicText(item.title, ink.strong, 14.5.sp)
            if (item.subtitle.isNotEmpty()) {
                MagicText(item.subtitle, ink.muted, 12.sp, weight = FontWeight.Normal)
            }
        }
        PillEnd(item, ink, accent, isNarrow)
    }
}

/** The one thing to know or do, at the end of the pill. */
@Composable
private fun PillEnd(item: MagicBarItem, ink: MagicInk, accent: Color, isNarrow: Boolean) {
    val toggle = item.actions.firstOrNull { it.kind == MagicBarActionKind.MediaPlayPause }
    when {
        toggle != null -> {
            if (!isNarrow) MagicWaveform(item.isPlaying, accent, maxHeight = 15.dp)
            Box(
                Modifier.magicButton(toggle.label) { MagicBarHub.performAction(item, toggle) }
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(ink.fill),
                contentAlignment = Alignment.Center,
            ) {
                PlayPauseGlyph(item.isPlaying, ink.strong, 16.dp)
            }
        }
        item.isChronometer -> MagicText(rememberChronometerText(item), accent, 17.sp)
        item.category == MagicBarCategory.Charging && item.level != null ->
            MagicText(
                item.decimalPercentText.ifEmpty { "${rememberCountUp(item.level)}%" },
                ink.strong,
                16.sp,
            )
        item.category == MagicBarCategory.BatteryTemp -> MagicText(item.tempText, ink.strong, 17.sp)
        item.category == MagicBarCategory.LiveUpdate && item.badgeText.isNotEmpty() ->
            MagicText(item.badgeText, accent, 15.sp)
        item.progress != null -> AnimatedRing(item.progress, accent, 26.dp, 3.dp)
        item.primaryAction != null ->
            ActionPill(
                item.primaryAction,
                ink,
                accent,
                Modifier.height(34.dp),
                onAction = { MagicBarHub.performAction(item, it) },
            )
        item.badgeText.isNotEmpty() -> MagicText(item.badgeText, accent, 15.sp)
    }
}
