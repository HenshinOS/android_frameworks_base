/*
 * SPDX-FileCopyrightText: 2027 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.power

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.android.compose.theme.PlatformTheme
import com.android.systemui.henshin.controls.GlassStyle
import com.android.systemui.henshin.volume.HenshinGlass
import com.android.systemui.henshin.volume.henshinGlass
import com.android.systemui.henshin.volume.rememberBackgroundBlur
import com.android.systemui.henshin.volume.rememberHenshinGlass
import com.android.systemui.henshin.volume.solidColors
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * HenshinOS slide power menu with expandable Advanced Restart card,
 * linked directly to [GlassStyle] (Liquid Glass & Solid Mode).
 */
object HenshinPowerMenu {
    private const val GLASS_INTENSITY_KEY = "henshin_glass_intensity"
    private const val TRIGGER_THRESHOLD = 0.82f

    interface Callbacks {
        fun onPowerOff()
        fun onRestartSystem()
        fun onRestartRecovery()
        fun onRestartFastboot()
        fun onRestartFastbootd()
        fun onEmergency()
        fun onLockdown()
        fun onDismiss()
        fun onInteraction()
    }

    /** Handle returned to Java so Back presses exit Advanced Restart before closing. */
    class Handle(
        val view: View,
        private val onBackAction: () -> Boolean,
    ) {
        fun handleBack(): Boolean = onBackAction()
    }

    @JvmStatic
    fun createHandle(
        dialog: SystemUIDialog,
        blurInteractor: WindowRootViewBlurInteractor,
        showEmergency: Boolean,
        showLockdown: Boolean,
        callbacks: Callbacks,
    ): Handle {
        val lifecycleOwner = PowerMenuLifecycleOwner().apply { onCreate() }
        dialog.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(lifecycleOwner)
            decor.setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            decor.setViewTreeViewModelStoreOwner(lifecycleOwner)
        }
        var backHandler: (() -> Boolean)? = null
        val composeView =
            ComposeView(dialog.context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            lifecycleOwner.onAttach()
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            lifecycleOwner.onDetach()
                        }
                    }
                )
                setContent {
                    PlatformTheme {
                        PowerMenuScreen(
                            blurInteractor = blurInteractor,
                            showEmergency = showEmergency,
                            showLockdown = showLockdown,
                            callbacks = callbacks,
                            registerBackHandler = { backHandler = it },
                        )
                    }
                }
            }
        return Handle(
            view = composeView,
            onBackAction = { backHandler?.invoke() ?: false },
        )
    }

    private class PowerMenuLifecycleOwner :
        LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        private var initialized = false

        override val lifecycle: Lifecycle
            get() = registry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        override val viewModelStore: ViewModelStore
            get() = store

        fun onCreate() {
            if (!initialized) {
                savedStateController.performRestore(null)
                initialized = true
            }
            registry.currentState = Lifecycle.State.CREATED
        }

        fun onAttach() {
            onCreate()
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun onDetach() {
            registry.currentState = Lifecycle.State.DESTROYED
            store.clear()
        }
    }

    private data class PowerGlassState(
        val style: GlassStyle,
        val intensity: Int,
        val isSolid: Boolean,
    )

    @Composable
    private fun rememberPowerGlassState(context: Context): PowerGlassState {
        val resolver = remember(context) { context.contentResolver }
        fun read(): PowerGlassState {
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
            val isSolid =
                Settings.Secure.getIntForUser(
                    resolver,
                    HenshinGlass.MATERIAL,
                    0,
                    UserHandle.USER_CURRENT,
                ) == HenshinGlass.SOLID
            return PowerGlassState(
                style = baseStyle.withCorner(corner),
                intensity = intensity,
                isSolid = isSolid,
            )
        }

        var state by remember(resolver) { mutableStateOf(read()) }
        var refreshTick by remember { mutableIntStateOf(0) }

        DisposableEffect(resolver, refreshTick) {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        state = read()
                    }
                }
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(GlassStyle.KEY),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(GLASS_INTENSITY_KEY),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(HenshinGlass.CORNER),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(HenshinGlass.MATERIAL),
                false,
                observer,
                UserHandle.USER_CURRENT,
            )
            onDispose {
                resolver.unregisterContentObserver(observer)
            }
        }
        return state
    }

    @Composable
    private fun PowerMenuScreen(
        blurInteractor: WindowRootViewBlurInteractor,
        showEmergency: Boolean,
        showLockdown: Boolean,
        callbacks: Callbacks,
        registerBackHandler: ((() -> Boolean) -> Unit),
    ) {
        val context = LocalContext.current
        val isBlurred by blurInteractor.isBlurCurrentlySupported.collectAsStateWithLifecycle()
        val glassState = rememberPowerGlassState(context)
        val glass =
            rememberHenshinGlass(
                isBlurred = isBlurred && !glassState.isSolid,
                intensity = glassState.intensity,
                isSolid = glassState.isSolid,
                style = glassState.style,
            )
        val solid = solidColors()
        val pillGlass =
            remember(glass.isNight, isBlurred, glassState, solid) {
                HenshinGlass.of(
                    isNight = glass.isNight,
                    isBlurred = isBlurred && !glassState.isSolid,
                    intensity = glassState.intensity,
                    corner = 40.dp,
                    isSolid = glassState.isSolid,
                    style = glassState.style,
                    solid = solid,
                )
            }
        val useBlur = isBlurred && !glassState.isSolid
        val blurRadiusDp =
            (if (glassState.style.isClear) maxOf(glassState.style.blur, HenshinGlass.TEXT_BLUR.value)
            else glassState.style.blur).dp

        var showAdvancedRestart by remember { mutableStateOf(false) }

        DisposableEffect(showAdvancedRestart) {
            registerBackHandler {
                if (showAdvancedRestart) {
                    showAdvancedRestart = false
                    true
                } else {
                    false
                }
            }
            onDispose {}
        }

        val veilColor =
            when {
                glass.isSolid && glass.isNight -> Color.Black.copy(alpha = 0.56f)
                glass.isSolid -> Color.Black.copy(alpha = 0.34f)
                glass.isNight -> Color.Black.copy(alpha = 0.42f)
                else -> Color(0xFF0B1220).copy(alpha = 0.22f)
            }

        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(veilColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        callbacks.onInteraction()
                        callbacks.onDismiss()
                    }
                    .systemBarsPadding()
        ) {
            AnimatedContent(
                targetState = showAdvancedRestart,
                transitionSpec = {
                    (fadeIn(tween(220)) +
                        scaleIn(
                            initialScale = 0.94f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                        )) togetherWith
                        (fadeOut(tween(150)) + scaleOut(targetScale = 0.96f))
                },
                label = "powerMenuState",
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            ) { advanced ->
                if (!advanced) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                    ) {
                        PowerSlideTrack(
                            label = stringResource(R.string.henshin_power_slide_power_off),
                            iconRes = R.drawable.ic_henshin_power_off,
                            knobIconTint = Color(0xFFE53935),
                            knobBackground = Color.White,
                            glass = pillGlass,
                            useBlur = useBlur,
                            blurRadius = blurRadiusDp,
                            onInteraction = callbacks::onInteraction,
                            onTriggered = callbacks::onPowerOff,
                        )
                        PowerSlideTrack(
                            label = stringResource(R.string.henshin_power_slide_restart),
                            iconRes = R.drawable.ic_henshin_power_restart,
                            knobIconTint = Color(0xFF0B1220),
                            knobBackground = Color.White,
                            glass = pillGlass,
                            useBlur = useBlur,
                            blurRadius = blurRadiusDp,
                            onInteraction = callbacks::onInteraction,
                            onTriggered = {
                                callbacks.onInteraction()
                                showAdvancedRestart = true
                            },
                        )
                        if (showEmergency || showLockdown) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (showEmergency) {
                                    RoundActionButton(
                                        iconRes = R.drawable.ic_henshin_power_emergency,
                                        iconTint = Color(0xFFFF5252),
                                        label = stringResource(com.android.internal.R.string.global_action_emergency),
                                        glass = pillGlass,
                                        useBlur = useBlur,
                                        blurRadius = blurRadiusDp,
                                        onClick = {
                                            callbacks.onInteraction()
                                            callbacks.onEmergency()
                                        },
                                    )
                                }
                                if (showLockdown) {
                                    RoundActionButton(
                                        iconRes = R.drawable.ic_global_actions_lockdown,
                                        iconTint = glass.ink,
                                        label = stringResource(com.android.internal.R.string.global_action_lockdown),
                                        glass = pillGlass,
                                        useBlur = useBlur,
                                        blurRadius = blurRadiusDp,
                                        onClick = {
                                            callbacks.onInteraction()
                                            callbacks.onLockdown()
                                        },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    AdvancedRestartCard(
                        glass = glass,
                        useBlur = useBlur,
                        blurRadius = blurRadiusDp,
                        onRestartSystem = callbacks::onRestartSystem,
                        onRestartRecovery = callbacks::onRestartRecovery,
                        onRestartFastboot = callbacks::onRestartFastboot,
                        onRestartFastbootd = callbacks::onRestartFastbootd,
                        onInteraction = callbacks::onInteraction,
                    )
                }
            }

            Box(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 36.dp)
            ) {
                RoundActionButton(
                    iconRes = R.drawable.ic_close,
                    iconTint = glass.ink,
                    label = stringResource(R.string.henshin_power_cancel),
                    glass = pillGlass,
                    useBlur = useBlur,
                    blurRadius = blurRadiusDp,
                    buttonSize = 56.dp,
                    onClick = {
                        callbacks.onInteraction()
                        if (showAdvancedRestart) {
                            showAdvancedRestart = false
                        } else {
                            callbacks.onDismiss()
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun PowerSlideTrack(
        label: String,
        iconRes: Int,
        knobIconTint: Color,
        knobBackground: Color,
        glass: HenshinGlass,
        useBlur: Boolean,
        blurRadius: androidx.compose.ui.unit.Dp,
        onInteraction: () -> Unit,
        onTriggered: () -> Unit,
    ) {
        val blur = rememberBackgroundBlur(isBlurred = useBlur, radius = blurRadius)
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val progress = remember { Animatable(0f) }
        var crossedMid by remember { mutableStateOf(false) }
        val latestTriggered by rememberUpdatedState(onTriggered)
        val latestInteraction by rememberUpdatedState(onInteraction)

        val shimmerTransition = rememberInfiniteTransition(label = "slideShimmer")
        val shimmerProgress by
            shimmerTransition.animateFloat(
                initialValue = -0.3f,
                targetValue = 1.3f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 2200, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                label = "shimmerX",
            )

        val trackHeight = 68.dp
        val knobSize = 56.dp
        val trackPadding = 6.dp

        BoxWithConstraints(
            modifier =
                Modifier.fillMaxWidth()
                    .height(trackHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        latestInteraction()
                    }
                    .clip(CircleShape)
                    .henshinGlass(glass, blur)
                    .padding(trackPadding),
            contentAlignment = Alignment.CenterStart,
        ) {
            val maxDragPx =
                with(density) {
                    (maxWidth - knobSize).toPx().coerceAtLeast(1f)
                }

            val labelAlpha = (1f - progress.value * 1.8f).coerceIn(0f, 1f)
            val baseInk = glass.ink.copy(alpha = if (glass.isNight) 0.62f else 0.56f)
            val peakInk = glass.ink.copy(alpha = 1f)
            val brushWidth = maxDragPx * 0.45f
            val shimmerCenter = shimmerProgress * maxDragPx
            val shimmerBrush =
                Brush.linearGradient(
                    colors = listOf(baseInk, peakInk, baseInk),
                    start = Offset(shimmerCenter - brushWidth, 0f),
                    end = Offset(shimmerCenter + brushWidth, 0f),
                )

            Text(
                text = label,
                style =
                    TextStyle(
                        brush = shimmerBrush,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.2.sp,
                    ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier.align(Alignment.Center)
                        .padding(start = 54.dp, end = 16.dp)
                        .alpha(labelAlpha),
            )

            Box(
                modifier =
                    Modifier.offset { IntOffset((progress.value * maxDragPx).roundToInt(), 0) }
                        .size(knobSize)
                        .clip(CircleShape)
                        .background(knobBackground)
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = if (glass.isNight) 0.4f else 0.8f),
                            shape = CircleShape,
                        )
                        .pointerInput(maxDragPx) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    crossedMid = false
                                    latestInteraction()
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    latestInteraction()
                                    val next = (progress.value + dragAmount / maxDragPx).coerceIn(0f, 1f)
                                    if (!crossedMid && next >= 0.5f) {
                                        crossedMid = true
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                    scope.launch { progress.snapTo(next) }
                                },
                                onDragCancel = {
                                    crossedMid = false
                                    scope.launch {
                                        progress.animateTo(
                                            0f,
                                            spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                },
                                onDragEnd = {
                                    if (progress.value >= TRIGGER_THRESHOLD) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                        scope.launch {
                                            progress.animateTo(1f, tween(90))
                                            latestTriggered()
                                        }
                                    } else {
                                        crossedMid = false
                                        scope.launch {
                                            progress.animateTo(
                                                0f,
                                                spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium,
                                                ),
                                            )
                                        }
                                    }
                                },
                            )
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = knobIconTint,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }

    @Composable
    private fun AdvancedRestartCard(
        glass: HenshinGlass,
        useBlur: Boolean,
        blurRadius: androidx.compose.ui.unit.Dp,
        onRestartSystem: () -> Unit,
        onRestartRecovery: () -> Unit,
        onRestartFastboot: () -> Unit,
        onRestartFastbootd: () -> Unit,
        onInteraction: () -> Unit,
    ) {
        val blur = rememberBackgroundBlur(isBlurred = useBlur, radius = blurRadius)
        val cardShape = RoundedCornerShape(glass.corner)
        Column(
            modifier =
                Modifier.widthIn(max = 316.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        onInteraction()
                    }
                    .clip(cardShape)
                    .henshinGlass(glass, blur)
                    .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.henshin_power_restart_to),
                color = glass.ink.copy(alpha = 0.85f),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
            RestartOptionPill(
                label = stringResource(R.string.henshin_power_restart_system),
                iconRes = R.drawable.ic_henshin_power_restart,
                isPrimary = true,
                glass = glass,
                onClick = {
                    onInteraction()
                    onRestartSystem()
                },
            )
            RestartOptionPill(
                label = stringResource(R.string.henshin_power_restart_recovery),
                iconRes = R.drawable.ic_henshin_power_recovery,
                isPrimary = false,
                glass = glass,
                onClick = {
                    onInteraction()
                    onRestartRecovery()
                },
            )
            RestartOptionPill(
                label = stringResource(R.string.henshin_power_restart_fastboot),
                iconRes = R.drawable.ic_henshin_power_fastboot,
                isPrimary = false,
                glass = glass,
                onClick = {
                    onInteraction()
                    onRestartFastboot()
                },
            )
            RestartOptionPill(
                label = stringResource(R.string.henshin_power_restart_fastbootd),
                iconRes = R.drawable.ic_henshin_power_fastbootd,
                isPrimary = false,
                glass = glass,
                onClick = {
                    onInteraction()
                    onRestartFastbootd()
                },
            )
        }
    }

    @Composable
    private fun RestartOptionPill(
        label: String,
        iconRes: Int,
        isPrimary: Boolean,
        glass: HenshinGlass,
        onClick: () -> Unit,
    ) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by
            animateFloatAsState(
                targetValue = if (pressed) 0.96f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "pillScale",
            )
        val container =
            when {
                isPrimary && glass.isNight -> Color.White
                isPrimary -> Color(0xFF0B1220)
                glass.isSolid && glass.isNight -> Color.White.copy(alpha = 0.08f)
                glass.isSolid -> Color(0xFF0B1220).copy(alpha = 0.06f)
                glass.isNight -> Color.White.copy(alpha = 0.12f)
                else -> Color.White.copy(alpha = 0.60f)
            }
        val content =
            when {
                isPrimary && glass.isNight -> Color(0xFF0B1220)
                isPrimary -> Color.White
                else -> glass.ink
            }
        val strokeColor =
            if (isPrimary) Color.Transparent
            else glass.blockRim

        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(52.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(container)
                    .border(width = 1.dp, color = strokeColor, shape = CircleShape)
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                    .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = content,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                color = content,
                fontSize = 15.sp,
                fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun RoundActionButton(
        iconRes: Int,
        iconTint: Color,
        label: String,
        glass: HenshinGlass,
        useBlur: Boolean,
        blurRadius: androidx.compose.ui.unit.Dp,
        buttonSize: androidx.compose.ui.unit.Dp = 54.dp,
        onClick: () -> Unit,
    ) {
        val blur = rememberBackgroundBlur(isBlurred = useBlur, radius = blurRadius)
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by
            animateFloatAsState(
                targetValue = if (pressed) 0.92f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "roundBtnScale",
            )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier =
                    Modifier.size(buttonSize)
                        .scale(scale)
                        .clip(CircleShape)
                        .henshinGlass(glass, blur)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
