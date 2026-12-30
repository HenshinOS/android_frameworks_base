/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.android.systemui.res.R
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the island names what has started. */
private const val ANNOUNCE_MILLIS = 2600L

private val OpenSpring = spring<Float>(dampingRatio = .78f, stiffness = 340f)
private val CloseSpring = spring<Float>(dampingRatio = .9f, stiffness = 420f)

@Composable
internal fun MagicBarOverlayContent(
    state: MagicBarUiState,
    assets: Map<String, MagicBarAsset>,
    geo: IslandCutoutGeometry,
    screenWidthPx: Int,
    onIslandBounds: (Rect) -> Unit,
    onBubbleBounds: (Rect) -> Unit,
) {
    val isOpen = state.isExpanded && state.primaryItem != null
    Box(Modifier.fillMaxSize()) {
        // Everything else waits while a card is open, and a tap on it closes the card.
        AnimatedVisibility(isOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(260))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = .44f)).clickable(
                    interactionSource = null,
                    indication = null,
                ) {
                    MagicBarHub.setExpanded(false)
                }
            )
        }
        if (state.settings.mode.usesNowBar) {
            NowBarFloatingCard(state, assets, isOpen, onIslandBounds)
        } else {
            DynamicIsland(state, assets, geo, screenWidthPx, onIslandBounds, onBubbleBounds)
        }
    }
}

/** What the chip of the status bar opens. */
@Composable
private fun BoxScope.NowBarFloatingCard(
    state: MagicBarUiState,
    assets: Map<String, MagicBarAsset>,
    isOpen: Boolean,
    onBounds: (Rect) -> Unit,
) {
    AnimatedVisibility(
        visible = isOpen,
        modifier =
            Modifier.align(Alignment.TopCenter)
                .padding(top = 44.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 396.dp),
        enter =
            fadeIn(tween(160)) +
                scaleIn(OpenSpring, initialScale = .7f, transformOrigin = TransformOrigin(.2f, 0f)),
        exit =
            fadeOut(tween(160)) +
                scaleOut(tween(200), targetScale = .8f, transformOrigin = TransformOrigin(.2f, 0f)),
    ) {
        val pull = remember { Animatable(0f) }
        CardPager(
            state,
            assets,
            isIsland = false,
            modifier =
                Modifier.graphicsLayer { translationY = pull.value }
                    .onGloballyPositioned { onBounds(it.bounds()) }
                    .cardGestures(
                        onPull = { pull.snapTo(minOf(it, it * .15f)) },
                        onPullEnd = {
                            if (it < -40.dp.toPx()) MagicBarHub.setExpanded(false)
                            else pull.animateTo(0f, OpenSpring)
                        },
                    ),
        )
    }
}

/**
 * The island around the camera: empty, small with an activity on both sides of the camera, or open
 * as a card. One shape goes through all of them, and a finger can hold it on the way.
 */
@Composable
private fun BoxScope.DynamicIsland(
    state: MagicBarUiState,
    assets: Map<String, MagicBarAsset>,
    geo: IslandCutoutGeometry,
    screenWidthPx: Int,
    onBounds: (Rect) -> Unit,
    onBubbleBounds: (Rect) -> Unit,
) {
    val isShown = state.showDynamicIsland
    val item = state.primaryItem
    // What was last shown stays until the island has closed or faded.
    var last by remember { mutableStateOf<MagicBarUiState?>(null) }
    if (item != null) last = state
    val shownState = if (item != null) state else last
    val isOpen = isShown && state.isExpanded && item != null
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val screenWidth = (screenWidthPx / density.density).dp
    val cutout = (geo.cutoutWidthPx / density.density).coerceIn(18f, 26f)
    val height =
        if (geo.hasCutout) (geo.cutoutHeightPx / density.density).dp.coerceIn(30.dp, 36.dp)
        else 30.dp
    val maxWidth = (screenWidth.value - 24f).coerceAtLeast(140f)
    val cardWidth = (screenWidth.value - 24f).coerceIn(280f, 400f).dp

    // The name of what has just started, next to its icon.
    var announcedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.arrivedId, state.arrivedAtMs) {
        val arrived = state.primaryItem?.takeIf { it.id == state.arrivedId }
        val age = SystemClock.elapsedRealtime() - state.arrivedAtMs
        if (arrived == null || age > ANNOUNCE_MILLIS || !arrived.category.isNamedOnArrival) {
            announcedId = null
            return@LaunchedEffect
        }
        announcedId = arrived.id
        delay(ANNOUNCE_MILLIS - age)
        announcedId = null
    }
    val isAnnounced = item != null && announcedId == item.id && !isOpen

    var leading by remember { mutableIntStateOf(0) }
    var trailing by remember { mutableIntStateOf(0) }
    val length =
        state.settings.islandLengthDp.coerceIn(
            MagicBarSettings.MIN_ISLAND_LENGTH_DP,
            MagicBarSettings.MAX_ISLAND_LENGTH_DP,
        )
    val compactTarget =
        if (item == null) (cutout + 40f + length).coerceAtMost(maxWidth)
        else
            IslandCutoutGeometry.compactWidth(
                leading = if (leading > 0) leading / density.density else 18f,
                trailing = if (trailing > 0) trailing / density.density else 24f,
                cutout = cutout,
                extra = length.toFloat(),
                max = maxWidth,
            )
    var lastLength by remember { mutableIntStateOf(length) }
    val isTuned = lastLength != length
    SideEffect { lastLength = length }
    val compactWidth by
        animateDpAsState(
            compactTarget.dp,
            // The slider of the settings is followed at once.
            if (isTuned) spring(stiffness = Spring.StiffnessHigh)
            else spring(dampingRatio = .74f, stiffness = 380f),
            label = "islandWidth",
        )

    var cardHeightPx by remember { mutableIntStateOf(0) }
    val cardHeight by
        animateDpAsState(
            if (cardHeightPx > 0) (cardHeightPx / density.density).dp else 160.dp,
            spring(dampingRatio = .86f, stiffness = 420f),
            label = "cardHeight",
        )

    // 0 is small and 1 is open.
    val open = remember { Animatable(0f, visibilityThreshold = .001f) }
    LaunchedEffect(isOpen) { open.animateTo(if (isOpen) 1f else 0f, if (isOpen) OpenSpring else CloseSpring) }
    val hasCard by remember { derivedStateOf { open.value > .02f } }
    val hasCompact by remember { derivedStateOf { open.value < .25f } }

    // It comes out of the camera, and jumps a little when an app has gone into it.
    val presence = remember { Animatable(0f) }
    LaunchedEffect(isShown) {
        presence.animateTo(
            if (isShown) 1f else 0f,
            if (isShown) spring(dampingRatio = .7f, stiffness = 360f) else tween(200),
        )
    }
    val bump = remember { Animatable(0f) }
    LaunchedEffect(state.arrivedAtMs) {
        if (state.arrivedAtMs > 0L && item?.id == state.arrivedId && !isOpen) {
            bump.snapTo(0f)
            bump.animateTo(1f, tween(110))
            bump.animateTo(0f, spring(dampingRatio = .42f, stiffness = 420f))
        }
    }
    var isPressed by remember { mutableStateOf(false) }
    val press by
        animateFloatAsState(
            if (isPressed) .94f else 1f,
            spring(dampingRatio = .55f, stiffness = Spring.StiffnessMedium),
            label = "islandPress",
        )

    // Always around the camera, whatever is on either side of it.
    val centerOffset = geo.centerX - screenWidthPx / 2
    val bubbleGap = 6.dp
    val second = if (isShown && !isOpen) state.secondaryItem else null
    ReportWidth(isShown, compactTarget.dp, if (second != null) height + bubbleGap else 0.dp)

    SecondBubble(
        item = second,
        assets = assets,
        size = height,
        gap = bubbleGap,
        islandWidth = { compactWidth },
        center = IntOffset(centerOffset, geo.topY),
        presence = { presence.value },
        onBounds = onBubbleBounds,
    )

    if (!isShown && !presence.isRunning && presence.value == 0f) return
    val rim = shownState?.primaryItem?.let { MagicPalette.colorFor(it) } ?: Color.White
    Box(
        Modifier.align(Alignment.TopCenter)
            .offset { IntOffset(centerOffset, geo.topY) }
            .graphicsLayer {
                val p = presence.value
                val small = 1f - open.value.coerceIn(0f, 1f)
                scaleX = lerp(.35f, 1f, p) * lerp(1f, press, small) * (1f + .035f * bump.value * small)
                scaleY = lerp(.6f, 1f, p) * lerp(1f, press, small) * (1f + .07f * bump.value * small)
                alpha = (p * 2.5f).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(.5f, if (small > .5f) .5f else 0f)
            }
            .layout { measurable, _ ->
                val p = open.value
                val w = lerp(compactWidth, cardWidth, p).roundToPx()
                val h = lerp(height, cardHeight, p).roundToPx().coerceAtLeast(height.roundToPx())
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .islandGround(
                corner = {
                    val round = lerp(height / 2, 32.dp, open.value.coerceIn(0f, 1f))
                    round.coerceAtMost(lerp(height, cardHeight, open.value) / 2)
                },
                rim = { rim.copy(alpha = .09f + .5f * bump.value.coerceIn(0f, 1f)) },
            )
            .onGloballyPositioned { onBounds(it.bounds()) },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (shownState != null && hasCard) {
            Box(
                Modifier.requiredWidth(cardWidth)
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .graphicsLayer {
                        val p = open.value
                        alpha = ((p - .3f) / .5f).coerceIn(0f, 1f)
                        scaleX = lerp(.8f, 1f, p)
                        scaleY = scaleX
                        transformOrigin = TransformOrigin(.5f, 0f)
                        val blur = (1f - p).coerceIn(0f, 1f) * 14.dp.toPx()
                        renderEffect =
                            if (blur > .5f) BlurEffect(blur, blur, TileMode.Decal) else null
                    }
                    .cardGestures(
                        onPull = { open.snapTo((1f + it / 280.dp.toPx()).coerceIn(.25f, 1.03f)) },
                        onPullEnd = {
                            if (it < -44.dp.toPx()) MagicBarHub.setExpanded(false)
                            else open.animateTo(1f, OpenSpring)
                        },
                    )
            ) {
                CardPager(
                    shownState,
                    assets,
                    isIsland = true,
                    modifier = Modifier.onSizeChanged { if (it.height > 0) cardHeightPx = it.height },
                )
            }
        }

        if (item == null) {
            // The empty island only answers the finger.
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            isPressed = true
                            tryAwaitRelease()
                            isPressed = false
                        }
                    )
                }
            )
        } else if (hasCompact) {
            val openLabel = stringResource(R.string.henshin_mb_open)
            val current by rememberUpdatedState(item)
            Box(
                Modifier.fillMaxWidth()
                    .height(height)
                    .graphicsLayer { alpha = (1f - open.value * 4f).coerceIn(0f, 1f) }
                    .semantics {
                        contentDescription = "${item.title}, ${item.subtitle}"
                        onClick(openLabel) {
                            MagicBarHub.setExpanded(true)
                            true
                        }
                    }
                    .islandGestures(
                        onPressed = { isPressed = it },
                        onTap = {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            MagicBarHub.setExpanded(true)
                        },
                        onLongPress = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            MagicBarHub.openItem(current)
                        },
                        onSwipe = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            MagicBarHub.cycleNext(it)
                        },
                        onPullDown = { scope.launch { MagicBarHub.setExpanded(true) } },
                    )
                    .padding(horizontal = IslandCutoutGeometry.EDGE.dp),
            ) {
                AnimatedContent(
                    targetState = item to isAnnounced,
                    contentKey = { (shown, named) -> shown.compactVisualKey() + named },
                    transitionSpec = {
                        (fadeIn(tween(220, delayMillis = 70)) +
                                scaleIn(spring(.7f, 380f), initialScale = .7f))
                            .togetherWith(
                                fadeOut(tween(110)) + scaleOut(tween(140), targetScale = .8f)
                            )
                            .using(SizeTransform(clip = false))
                    },
                    label = "islandCompact",
                ) { (shown, named) ->
                    // What is on its way out must not set the width.
                    val isCurrent = shown.id == item.id && named == isAnnounced
                    Row(
                        Modifier.fillMaxWidth().height(height),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.onSizeChanged { if (isCurrent) leading = it.width }) {
                            IslandLeading(shown, assets[shown.id])
                        }
                        Box(Modifier.onSizeChanged { if (isCurrent) trailing = it.width }) {
                            if (named) {
                                MagicText(
                                    shown.title,
                                    Color.White,
                                    12.sp,
                                    Modifier.widthIn(max = 84.dp),
                                )
                            } else {
                                IslandTrailing(shown)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Tells the status bar how much room the island takes, with the bubble on both sides of it. */
@Composable
private fun ReportWidth(isShown: Boolean, width: Dp, bubble: Dp) {
    val px = with(LocalDensity.current) { (width + bubble * 2).roundToPx() }
    SideEffect { MagicBarHub.updateIslandWidth(if (isShown) px else 0) }
    DisposableEffect(Unit) { onDispose { MagicBarHub.updateIslandWidth(0) } }
}

/** The next activity, which comes out from behind the start of the island. */
@Composable
private fun BoxScope.SecondBubble(
    item: MagicBarItem?,
    assets: Map<String, MagicBarAsset>,
    size: Dp,
    gap: Dp,
    islandWidth: () -> Dp,
    center: IntOffset,
    presence: () -> Float,
    onBounds: (Rect) -> Unit,
) {
    var last by remember { mutableStateOf<MagicBarItem?>(null) }
    if (item != null) last = item
    val apart = remember { Animatable(0f) }
    LaunchedEffect(item != null) {
        apart.animateTo(
            if (item != null) 1f else 0f,
            if (item != null) spring(dampingRatio = .66f, stiffness = 300f) else CloseSpring,
        )
        if (item == null) {
            last = null
            onBounds(Rect())
        }
    }
    val shown = last ?: return
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.align(Alignment.TopCenter)
            .offset {
                val away = islandWidth() / 2 + gap + size / 2
                val inside = islandWidth() / 2 - size / 2
                IntOffset(center.x - lerp(inside, away, apart.value).roundToPx(), center.y)
            }
            .size(size)
            .graphicsLayer {
                val scale = lerp(.6f, 1f, apart.value) * lerp(.35f, 1f, presence())
                scaleX = scale
                scaleY = scale
                alpha = (apart.value * 2f).coerceIn(0f, 1f) * presence().coerceIn(0f, 1f)
            }
            .magicButton(shown.title) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                MagicBarHub.cycleNext(1)
            }
            .islandGround(corner = { size / 2 }, rim = { MagicPalette.HairlineDark })
            .onGloballyPositioned { if (item != null) onBounds(it.bounds()) },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            shown,
            contentKey = { it.id },
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(initialScale = .6f)) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = .6f))
            },
            label = "bubble",
        ) {
            IslandLeading(it, assets[it.id], isAlone = true)
        }
    }
}

/** The open item. A swipe goes to the next one, and dots tell how many there are. */
@Composable
private fun CardPager(
    state: MagicBarUiState,
    assets: Map<String, MagicBarAsset>,
    isIsland: Boolean,
    modifier: Modifier = Modifier,
) {
    val item = state.primaryItem ?: return
    val count = state.visibleItems.size
    Box(modifier) {
        AnimatedContent(
            targetState = item to state.activeIndex,
            contentKey = { it.first.id },
            transitionSpec = {
                val forward = if (targetState.second > initialState.second) 1 else -1
                (slideInHorizontally(spring(.86f, 420f)) { it / 3 * forward } +
                        fadeIn(tween(200, delayMillis = 50)))
                    .togetherWith(
                        slideOutHorizontally(tween(200)) { -it / 4 * forward } + fadeOut(tween(120))
                    )
                    .using(SizeTransform(clip = false) { _, _ -> spring(.86f, 420f) })
            },
            label = "magicCard",
        ) { (shown, _) ->
            MagicBarRichCard(
                item = shown,
                asset = assets[shown.id],
                isIsland = isIsland,
                isDark = true,
                onAction = { MagicBarHub.performAction(shown, it) },
                onOpen = {
                    MagicBarHub.setExpanded(false)
                    MagicBarHub.openItem(shown)
                },
                hasDots = count > 1,
            )
        }
        if (count > 1) {
            PageDots(
                count,
                state.activeIndex,
                Color.White,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
            )
        }
    }
}

@Composable
internal fun PageDots(count: Int, selected: Int, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            val width by
                animateDpAsState(if (i == selected) 14.dp else 5.dp, spring(.7f, 420f), label = "dot")
            Box(
                Modifier.width(width)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = if (i == selected) .85f else .25f))
            )
        }
    }
}

private fun LayoutCoordinates.bounds(): Rect =
    boundsInWindow().let {
        Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
    }

/** The black shape of the island. It is clipped and drawn without composing anything again. */
private fun Modifier.islandGround(corner: () -> Dp, rim: () -> Color): Modifier =
    graphicsLayer {
            shape = RoundedCornerShape(corner())
            clip = true
        }
        .background(MagicPalette.IslandBlack)
        .drawBehind {
            // A hairline keeps the shape visible on a black wallpaper.
            val line = .75.dp.toPx()
            val round = corner().toPx() - line / 2
            drawRoundRect(
                rim(),
                Offset(line / 2, line / 2),
                Size(size.width - line, size.height - line),
                CornerRadius(round.coerceAtLeast(0f)),
                style = Stroke(line),
            )
        }

/** Tap, hold, a swipe to a side for the next item and one down to open. */
private fun Modifier.islandGestures(
    onPressed: (Boolean) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onSwipe: (Int) -> Unit,
    onPullDown: () -> Unit,
): Modifier =
    pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    onPressed(true)
                    tryAwaitRelease()
                    onPressed(false)
                },
                onTap = { onTap() },
                onLongPress = { onLongPress() },
            )
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start =
                    awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                var total = start.position - down.position
                drag(start.id) {
                    total = it.position - down.position
                    it.consume()
                }
                when {
                    abs(total.x) > abs(total.y) && abs(total.x) > 16.dp.toPx() ->
                        onSwipe(if (total.x < 0) 1 else -1)
                    total.y > 10.dp.toPx() -> onPullDown()
                }
            }
        }

/** Pulls the open card along, or goes to the next item with a swipe to a side. */
private fun Modifier.cardGestures(
    onPull: suspend Density.(Float) -> Unit,
    onPullEnd: suspend Density.(Float) -> Unit,
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    pointerInput(Unit) {
        val density = this
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start =
                awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
            var total = start.position - down.position
            val isVertical = abs(total.y) > abs(total.x)
            drag(start.id) {
                total = it.position - down.position
                it.consume()
                if (isVertical) scope.launch { density.onPull(total.y) }
            }
            if (isVertical) {
                scope.launch { density.onPullEnd(total.y) }
            } else if (abs(total.x) > 36.dp.toPx()) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                MagicBarHub.cycleNext(if (total.x < 0) 1 else -1)
            }
        }
    }
}

/** What is before the camera, or in the bubble where it is alone. */
@Composable
private fun IslandLeading(item: MagicBarItem, asset: MagicBarAsset?, isAlone: Boolean = false) {
    val accent = MagicPalette.colorFor(item)
    when {
        item.category == MagicBarCategory.ScreenRecord ->
            if (isAlone || !item.isChronometer) PulsingDot(accent, size = 9.dp)
            else MagicText(rememberChronometerText(item), accent, 12.sp)
        item.category == MagicBarCategory.Charging && item.level != null ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                AnimatedRing(item.level / 100f, accent, 18.dp, 2.dp) {
                    MagicCategoryIcon(item.category, accent, 10.dp)
                }
                if (!isAlone && item.wattageText.isNotEmpty()) {
                    MagicText(item.wattageText, Color.White, 11.sp, weight = FontWeight.Medium)
                }
            }
        item.category == MagicBarCategory.LiveUpdate && isAlone && item.progress != null ->
            AnimatedRing(item.progress, accent, 24.dp, 2.dp) {
                MagicItemIcon(item, asset, 14.dp, accent, cornerPercent = 50, glyphSize = 13.dp)
            }
        else -> MagicItemIcon(item, asset, 20.dp, accent, glyphSize = 16.dp)
    }
}

/** What is after the camera: the one thing to know about the activity. */
@Composable
private fun IslandTrailing(item: MagicBarItem) {
    val accent = MagicPalette.colorFor(item)
    val short = Modifier.widthIn(max = 76.dp)
    when {
        item.category == MagicBarCategory.Media -> MagicWaveform(item.isPlaying, accent)
        item.category == MagicBarCategory.ScreenRecord && item.isChronometer ->
            PulsingDot(accent, size = 8.dp)
        item.isChronometer -> MagicText(rememberChronometerText(item), accent, 12.sp)
        item.category == MagicBarCategory.Charging && item.level != null ->
            MagicText(
                item.decimalPercentText.ifEmpty { "${rememberCountUp(item.level)}%" },
                accent,
                11.5.sp,
            )
        item.badgeText.isNotEmpty() -> MagicText(item.badgeText, Color.White, 12.sp, short)
        item.progress != null -> AnimatedRing(item.progress, accent, 17.dp, 2.5.dp)
        item.compactText.isNotEmpty() -> MagicText(item.compactText, Color.White, 12.sp, short)
        else -> PulsingDot(accent, size = 7.dp)
    }
}
