/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Restrained flagship palette aligned with HenshinOS and iOS/One UI system colors. */
internal object MagicPalette {
    val Emerald = Color(0xFF30D158)
    val EmeraldBright = Color(0xFF30D158)
    val Cyan = Color(0xFF32ADE6)
    val CyanBright = Color(0xFF32ADE6)
    val Amber = Color(0xFFFF9F0A)
    val AmberBright = Color(0xFFFF9F0A)
    val Red = Color(0xFFFF453A)
    val Purple = Color(0xFFBF5AF2)
    val Blue = Color(0xFF0A84FF)

    val IslandBlack = Color(0xFF000000)
    val DarkGlass = Color(0xEB1C1C1E)
    val LightGlass = Color(0xF2F5F5F7)
    val HairlineDark = Color.White.copy(alpha = 0.09f)
    val HairlineLight = Color.Black.copy(alpha = 0.07f)

    val DarkInk = Color(0xFF1C1C1E)
    val LightInk = Color(0xFFFFFFFF)
    val DarkMuted = Color(0xFF6E6E73)
    val LightMuted = Color(0xFFAEAEB2)

    /** The color of [item]: the one of its artwork or app, or else the one of its kind. */
    fun colorFor(item: MagicBarItem, onDark: Boolean = true): Color =
        item.tintArgb?.let { Color(MagicBarColors.readable(it, onDark)) } ?: colorFor(item.accent)

    fun colorFor(accent: MagicBarAccent): Color =
        when (accent) {
            MagicBarAccent.Emerald -> Emerald
            MagicBarAccent.Cyan -> Cyan
            MagicBarAccent.Amber -> Amber
            MagicBarAccent.Red -> Red
            MagicBarAccent.Purple -> Purple
            MagicBarAccent.Blue -> Blue
        }
}

/** The time that [item] counts, or its text if it does not count. */
@Composable
internal fun rememberChronometerText(item: MagicBarItem): String {
    if (!item.isChronometer || item.chronometerBaseMs <= 0L) return item.compactText
    val sign = if (item.isCountDown) -1 else 1
    fun elapsed() = (SystemClock.elapsedRealtime() - item.chronometerBaseMs) * sign
    var shown by
        remember(item.chronometerBaseMs, item.isCountDown) { mutableLongStateOf(elapsed()) }
    LaunchedEffect(item.chronometerBaseMs, item.isCountDown) {
        while (true) {
            shown = elapsed()
            // Each change comes with the second itself, and nothing is drawn between two of them.
            val into = Math.floorMod(shown, 1000L)
            delay(if (item.isCountDown) into + 1 else 1000L - into)
        }
    }
    return MagicBarFormat.formatClock(shown)
}

/**
 * A clock for animations that never end, in milliseconds. It only ticks [fps] times a second and
 * waits for a frame, so that a small detail does not hold the panel at its highest refresh rate or
 * run while the screen is off. Read it while drawing, or everything around it is composed again.
 */
@Composable
internal fun rememberSlowClock(active: Boolean, fps: Int): State<Long> {
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(active, fps) {
        if (!active) return@LaunchedEffect
        val start = withFrameMillis { it } - clock.longValue
        while (true) {
            delay(1000L / fps - FRAME_MILLIS)
            withFrameMillis { clock.longValue = it - start }
        }
    }
    return clock
}

/** About what the wait for a frame adds. */
private const val FRAME_MILLIS = 10L

/** The bars of an equalizer. They sink to dots while nothing plays. */
@Composable
internal fun MagicWaveform(
    active: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 4,
    barWidth: Dp = 2.dp,
    maxHeight: Dp = 13.dp,
) {
    val clock = rememberSlowClock(active, fps = 24)
    val level by
        animateFloatAsState(if (active) 1f else 0f, tween(320), label = "waveLevel")
    val gap = barWidth * .9f
    Canvas(
        modifier
            .preferredFrameRate(FrameRateCategory.Normal)
            .height(maxHeight)
            .width(barWidth * barCount + gap * (barCount - 1))
    ) {
        val bar = barWidth.toPx()
        val step = bar + gap.toPx()
        val seconds = clock.value / 1000f
        for (i in 0 until barCount) {
            // Two waves of different lengths, so that the bars do not seem to repeat.
            val wave =
                .5f +
                    .30f * sin(seconds * (5.1f + i * .9f) + i * 1.7f) +
                    .20f * sin(seconds * (8.3f - i * .7f) + i * 2.9f)
            val rest = bar / size.height
            val height = size.height * (rest + (wave.coerceIn(.18f, 1f) - rest) * level)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * step, (size.height - height) / 2f),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2f),
            )
        }
    }
}

/** A dot that breathes, for what is being recorded. */
@Composable
internal fun PulsingDot(color: Color, size: Dp = 7.dp) {
    val clock = rememberSlowClock(active = true, fps = 20)
    Canvas(Modifier.preferredFrameRate(FrameRateCategory.Normal).size(size)) {
        val wave = .5f + .5f * cos(clock.value / 1800f * 2f * PI.toFloat())
        drawCircle(color.copy(alpha = .42f + .58f * wave), radius = this.size.minDimension / 2f)
    }
}

/** The icon of the app or artwork of [item], or a glyph for its kind, [size] wide. */
@Composable
internal fun MagicItemIcon(
    item: MagicBarItem,
    asset: MagicBarAsset?,
    size: Dp,
    glyphColor: Color,
    cornerPercent: Int = 28,
    glyphSize: Dp = size,
) {
    val picture =
        when {
            item.isRedacted -> asset?.appIcon
            else -> asset?.artwork ?: asset?.appIcon
        }
    if (picture == null) {
        MagicCategoryIcon(item.category, glyphColor, glyphSize, privacyFlags = item.privacyFlags)
        return
    }
    val image = remember(picture) { picture.asImageBitmap() }
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.Medium,
        modifier = Modifier.size(size).clip(RoundedCornerShape(cornerPercent)),
    )
}

/** Maps every Magic Bar category to a crisp native static SystemUI/Material vector drawable. */
internal fun categoryIconRes(category: MagicBarCategory, privacyFlags: Int = 0): Int =
    when (category) {
        MagicBarCategory.Call -> R.drawable.ic_call
        MagicBarCategory.Charging -> R.drawable.ic_accessory_popup_bolt
        MagicBarCategory.ScreenRecord -> R.drawable.vd_screenrecord
        MagicBarCategory.Cast -> R.drawable.ic_cast_connected
        MagicBarCategory.LiveUpdate -> R.drawable.ic_notifications_active
        MagicBarCategory.Timer -> R.drawable.ic_sr_clock
        MagicBarCategory.Alarm -> R.drawable.ic_alarm
        MagicBarCategory.Media -> R.drawable.ic_music_note
        MagicBarCategory.Bluetooth -> R.drawable.vd_bluetooth
        MagicBarCategory.Ringer -> R.drawable.ic_volume_ringer
        MagicBarCategory.Hotspot -> R.drawable.vd_hotspot
        MagicBarCategory.Flashlight -> R.drawable.vd_flashlight_on
        MagicBarCategory.Dnd -> R.drawable.vd_dnd
        MagicBarCategory.BatterySaver -> R.drawable.vd_battery_saver
        MagicBarCategory.Vpn -> R.drawable.ic_qs_vpn
        MagicBarCategory.DataSaver -> R.drawable.vd_data_saver
        MagicBarCategory.Rotation -> R.drawable.vd_autorotate
        MagicBarCategory.BatteryTemp -> R.drawable.ic_device_thermostat_24
        MagicBarCategory.Privacy ->
            when {
                (privacyFlags and MagicBarQueue.PRIVACY_CAMERA) != 0 -> R.drawable.ic_privacy_camera
                (privacyFlags and MagicBarQueue.PRIVACY_MIC) != 0 -> R.drawable.ic_privacy_mic
                else -> R.drawable.ic_privacy_location
            }
    }

/** Native SystemUI/Material vector glyph tinted consistently at any size. */
@Composable
internal fun MagicCategoryIcon(
    category: MagicBarCategory,
    color: Color,
    size: Dp = 16.dp,
    privacyFlags: Int = 0,
) {
    val effectiveColor =
        if (category == MagicBarCategory.Privacy) {
            when {
                (privacyFlags and MagicBarQueue.PRIVACY_CAMERA) != 0 -> MagicPalette.Emerald
                (privacyFlags and MagicBarQueue.PRIVACY_MIC) != 0 -> MagicPalette.Amber
                else -> MagicPalette.Blue
            }
        } else {
            color
        }
    Image(
        painter = painterResource(categoryIconRes(category, privacyFlags)),
        contentDescription = null,
        colorFilter = ColorFilter.tint(effectiveColor),
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(size),
    )
}
