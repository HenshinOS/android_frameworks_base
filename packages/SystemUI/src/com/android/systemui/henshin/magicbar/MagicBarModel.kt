/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import java.util.Locale
import kotlin.math.abs

/** Display mode for HenshinOS Magic Bar (independent of status bar style). */
enum class MagicBarMode(val value: Int) {
    /** Completely disabled; AOSP charging banner and status chips behave normally. */
    Off(0),
    /** Floating capsule morphing around the top display cutout (default). */
    DynamicIsland(1),
    /** One UI 7-style Live Notifications: status bar chip, shade top card, lockscreen pill. */
    NowBar(2);

    val usesDynamicIsland: Boolean
        get() = this == DynamicIsland

    val usesNowBar: Boolean
        get() = this == NowBar

    val isEnabled: Boolean
        get() = this != Off

    companion object {
        val Default = DynamicIsland

        /** Unknown or legacy removed modes (such as old Both=3) fall back to DynamicIsland. */
        fun from(value: Int): MagicBarMode =
            entries.firstOrNull { it.value == value } ?: Default
    }
}

/** Supported live activity categories with priority ordering and defaults. */
enum class MagicBarCategory(
    val key: String,
    val priority: Int,
    val defaultEnabled: Boolean,
    val isTransientDefault: Boolean = false,
) {
    Call("call", priority = 10, defaultEnabled = true),
    Charging("charging", priority = 15, defaultEnabled = true, isTransientDefault = true),
    ScreenRecord("screen_record", priority = 20, defaultEnabled = true),
    Cast("cast", priority = 25, defaultEnabled = true),
    LiveUpdate("live_update", priority = 30, defaultEnabled = true),
    Timer("timer", priority = 40, defaultEnabled = true),
    Media("media", priority = 50, defaultEnabled = true),
    Bluetooth("bluetooth", priority = 55, defaultEnabled = true, isTransientDefault = true),
    Ringer("ringer", priority = 58, defaultEnabled = true, isTransientDefault = true),
    Hotspot("hotspot", priority = 60, defaultEnabled = true),
    Flashlight("flashlight", priority = 65, defaultEnabled = true),
    Dnd("dnd", priority = 70, defaultEnabled = true),
    BatterySaver("battery_saver", priority = 75, defaultEnabled = true),
    Vpn("vpn", priority = 80, defaultEnabled = false),
    DataSaver("data_saver", priority = 85, defaultEnabled = false),
    Alarm("alarm", priority = 90, defaultEnabled = false),
    Privacy("privacy", priority = 95, defaultEnabled = true),
    Rotation("rotation", priority = 98, defaultEnabled = false, isTransientDefault = true),
    BatteryTemp("battery_temp", priority = 99, defaultEnabled = true);

    val settingKey: String
        get() = "henshin_mb_cat_$key"

    companion object {
        fun fromKey(key: String): MagicBarCategory? = entries.firstOrNull { it.key == key }
    }
}

/** Semantic action buttons surfaced inside expanded Magic Bar cards. */
enum class MagicBarActionKind {
    OpenApp,
    TurnOffHotspot,
    TurnOffFlashlight,
    FlashlightDim,
    FlashlightBrighten,
    TurnOffDnd,
    TurnOffBatterySaver,
    TurnOffDataSaver,
    StopScreenRecord,
    StopCast,
    OpenVpnSettings,
    OpenAlarmApp,
    OpenBluetoothSettings,
    MediaPrev,
    MediaPlayPause,
    MediaNext,
    EndCall,
    /** An action of the notification itself. [MagicBarAction.slot] tells which one. */
    Notification,
}

data class MagicBarAction(
    val kind: MagicBarActionKind,
    val label: String,
    val isDestructive: Boolean = false,
    val isPrimary: Boolean = false,
    val slot: Int = 0,
)

/**
 * The progress of a live notification in the parts that its app gave it, such as the legs of a
 * trip. The [segments] add up to 1, the [points] are places from 0 to 1.
 */
data class MagicBarTrack(
    val segments: List<Segment>,
    val points: List<Point> = emptyList(),
) {
    data class Segment(val share: Float, val colorArgb: Int? = null)

    data class Point(val position: Float, val colorArgb: Int? = null)

    companion object {
        /** Null unless there is more than one part, as a plain bar says the same then. */
        fun of(
            lengths: List<Pair<Int, Int?>>,
            points: List<Pair<Int, Int?>>,
        ): MagicBarTrack? {
            val total = lengths.sumOf { it.first.coerceAtLeast(0) }
            if (total <= 0 || (lengths.size < 2 && points.isEmpty())) return null
            return MagicBarTrack(
                lengths.filter { it.first > 0 }.map { (length, color) ->
                    Segment(length.toFloat() / total, color)
                },
                points.map { (position, color) ->
                    Point((position.toFloat() / total).coerceIn(0f, 1f), color)
                },
            )
        }
    }
}

/** Accent theme applied to compact dots, rings, waveforms, and active buttons. */
enum class MagicBarAccent {
    Emerald,
    Cyan,
    Amber,
    Red,
    Purple,
    Blue,
}

/** Pure-Kotlin representation of a single live event inside Magic Bar. */
data class MagicBarItem(
    val id: String,
    val category: MagicBarCategory,
    val title: String,
    val subtitle: String = "",
    val compactText: String = "",
    val badgeText: String = "",
    val accent: MagicBarAccent = MagicBarAccent.Cyan,
    val progress: Float? = null,
    val isChronometer: Boolean = false,
    val chronometerBaseMs: Long = 0L,
    val isCountDown: Boolean = false,
    val isPlaying: Boolean = false,
    val level: Int? = null,
    val count: Int? = null,
    val packageName: String? = null,
    val isTransient: Boolean = false,
    val expiresAtMs: Long = 0L,
    val primaryAction: MagicBarAction? = null,
    val secondaryAction: MagicBarAction? = null,
    val tertiaryAction: MagicBarAction? = null,
    val mediaKey: String? = null,
    val castDeviceId: String? = null,
    val privacyFlags: Int = 0,
    val updatedAtMs: Long = 0L,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val decimalPercentText: String = "",
    val wattageText: String = "",
    val tempText: String = "",
    val flashLevel: Int = 0,
    val flashMaxLevel: Int = 0,
    /** A color from the artwork or the app, used in place of [accent]. */
    val tintArgb: Int? = null,
    val track: MagicBarTrack? = null,
    /** The name of the app that this comes from. */
    val appName: String = "",
    /** Whether the lock screen may only tell which app this comes from. */
    val isSensitive: Boolean = false,
    /** Whether the details were taken out because of [isSensitive]. */
    val isRedacted: Boolean = false,
    /** The notification that this shows, if it is one. */
    val notificationKey: String? = null,
) {
    val actions: List<MagicBarAction>
        get() = listOfNotNull(primaryAction, secondaryAction, tertiaryAction)

    /** What the lock screen shows of this while its content is private. */
    fun redacted(): MagicBarItem =
        if (!isSensitive) this
        else
            copy(
                title = appName.ifEmpty { title },
                subtitle = "",
                compactText = "",
                badgeText = "",
                primaryAction = null,
                secondaryAction = null,
                tertiaryAction = null,
                isRedacted = true,
            )

    fun isExpired(nowMs: Long): Boolean = isTransient && expiresAtMs > 0L && nowMs >= expiresAtMs

    /**
     * Stable key for compact pill AnimatedContent so live numeric ticks (media positionMs,
     * charging wattage/decimal percent, battery temp, torch level) update smoothly in-place
     * without tearing down and crossfade-flickering the compact island.
     */
    fun compactVisualKey(): String =
        when (category) {
            MagicBarCategory.Media -> "$id|$category|$isPlaying|$title"
            MagicBarCategory.Charging -> "$id|$category"
            MagicBarCategory.BatteryTemp -> "$id|$category"
            MagicBarCategory.Flashlight -> "$id|$category"
            // The text of a live update changes with every step of it.
            MagicBarCategory.LiveUpdate -> "$id|$category|$isChronometer"
            else ->
                "$id|$category|$isPlaying|$isChronometer|$chronometerBaseMs|$isCountDown|$privacyFlags|$badgeText|$compactText"
        }
}

/** User settings read from Settings.Secure for Magic Bar. */
data class MagicBarSettings(
    val mode: MagicBarMode = MagicBarMode.Default,
    val nowBarStatusBar: Boolean = true,
    val nowBarShade: Boolean = true,
    val nowBarLockscreen: Boolean = true,
    val nowBarBatteryTempAlwaysOn: Boolean = false,
    val hideInLandscape: Boolean = true,
    val islandAlwaysOn: Boolean = false,
    val islandLengthDp: Int = DEFAULT_ISLAND_LENGTH_DP,
    val chargingPersistent: Boolean = false,
    val categoryOverrides: Map<MagicBarCategory, Boolean> = emptyMap(),
    val disabledPackages: Set<String> = emptySet(),
) {
    fun isCategoryEnabled(category: MagicBarCategory): Boolean =
        categoryOverrides[category] ?: category.defaultEnabled

    fun isPackageAllowed(packageName: String?): Boolean =
        packageName == null || packageName !in disabledPackages

    fun shouldSuppressAospBatteryEvent(): Boolean =
        mode.isEnabled && isCategoryEnabled(MagicBarCategory.Charging)

    companion object {
        const val KEY_MODE = "henshin_magic_bar_mode"
        const val KEY_NB_STATUSBAR = "henshin_magic_bar_nb_statusbar"
        const val KEY_NB_SHADE = "henshin_magic_bar_nb_shade"
        const val KEY_NB_LOCKSCREEN = "henshin_magic_bar_nb_lockscreen"
        const val KEY_NB_BATTERY_TEMP_ALWAYS_ON = "henshin_magic_bar_nb_temp_always_on"
        const val KEY_HIDE_LANDSCAPE = "henshin_magic_bar_hide_landscape"
        const val KEY_ISLAND_ALWAYS_ON = "henshin_magic_bar_island_always_on"
        const val KEY_ISLAND_LENGTH_DP = "henshin_magic_bar_island_length_dp"
        const val KEY_CHARGING_PERSISTENT = "henshin_magic_bar_charging_persistent"
        const val KEY_DISABLED_PACKAGES = "henshin_magic_bar_disabled_pkgs"

        const val MIN_ISLAND_LENGTH_DP = 19
        const val MAX_ISLAND_LENGTH_DP = 75
        const val DEFAULT_ISLAND_LENGTH_DP = 53

        val Default = MagicBarSettings()
    }
}

/** Whether the island names what has just started, before it goes down to its icon. */
val MagicBarCategory.isNamedOnArrival: Boolean
    get() =
        when (this) {
            // These already show a time or a measure, which says more.
            MagicBarCategory.Call,
            MagicBarCategory.Charging,
            MagicBarCategory.ScreenRecord,
            MagicBarCategory.Timer,
            MagicBarCategory.Privacy,
            MagicBarCategory.BatteryTemp -> false
            else -> true
        }

/** Pure output snapshot consumed by both Dynamic Island and Now Bar renderers. */
data class MagicBarUiState(
    val settings: MagicBarSettings = MagicBarSettings.Default,
    val items: List<MagicBarItem> = emptyList(),
    val activeIndex: Int = 0,
    val isExpanded: Boolean = false,
    val isLandscape: Boolean = false,
    val isFullscreen: Boolean = false,
    val foregroundPackage: String = "",
    val absorbPulseToken: Long = 0L,
    val isShadeExpanded: Boolean = false,
    /** The item that has just started, at [arrivedAtMs]. */
    val arrivedId: String? = null,
    val arrivedAtMs: Long = 0L,
) {
    val visibleItems: List<MagicBarItem>
        get() =
            if (!settings.mode.isEnabled || (settings.hideInLandscape && isLandscape && isFullscreen)) {
                emptyList()
            } else {
                items
            }

    val primaryItem: MagicBarItem?
        get() {
            val list = visibleItems
            if (list.isEmpty()) return null
            val idx = activeIndex.coerceIn(0, list.lastIndex)
            return list[idx]
        }

    val secondaryItem: MagicBarItem?
        get() {
            val list = visibleItems
            if (list.size < 2) return null
            val pIdx = activeIndex.coerceIn(0, list.lastIndex)
            val sIdx = if (pIdx == 0) 1 else 0
            return list.getOrNull(sIdx)
        }

    /** Whether a position of the media is on the screen that has to go on. */
    val needsLivePosition: Boolean
        get() =
            (isExpanded || isShadeExpanded) &&
                items.any { it.category == MagicBarCategory.Media && it.isPlaying }

    val showIdleIsland: Boolean
        get() =
            settings.mode.usesDynamicIsland &&
                settings.islandAlwaysOn &&
                !(settings.hideInLandscape && isLandscape && isFullscreen) &&
                visibleItems.isEmpty()

    /** The notifications that are in the status bar already, and need no icon there. */
    val notificationsInStatusBar: Set<String>
        get() =
            when {
                showDynamicIsland -> setOfNotNull(primaryItem, secondaryItem)
                showNowBarStatusChip -> setOfNotNull(primaryItem)
                else -> emptySet()
            }
                .mapNotNull { it.notificationKey }
                .toSet()

    val showDynamicIsland: Boolean
        get() =
            settings.mode.usesDynamicIsland &&
                !(settings.hideInLandscape && isLandscape && isFullscreen) &&
                (visibleItems.isNotEmpty() || settings.islandAlwaysOn)

    val showNowBarStatusChip: Boolean
        get() =
            settings.mode.usesNowBar &&
                settings.nowBarStatusBar &&
                !(settings.hideInLandscape && isLandscape && isFullscreen) &&
                primaryItem != null

    val showNowBarShade: Boolean
        get() = settings.mode.usesNowBar && settings.nowBarShade && items.isNotEmpty()

    val showNowBarLockscreen: Boolean
        get() = settings.mode.usesNowBar && settings.nowBarLockscreen && !isShadeExpanded && items.isNotEmpty()

    val shouldHideHenshinPlayer: Boolean
        get() =
            settings.mode.usesNowBar &&
                settings.nowBarShade &&
                items.any { it.category == MagicBarCategory.Media }

    val shouldHideStatusBarOngoingChips: Boolean
        get() =
            (settings.mode.usesDynamicIsland || (settings.mode.usesNowBar && settings.nowBarStatusBar)) &&
                visibleItems.any {
                    it.category == MagicBarCategory.Call ||
                        it.category == MagicBarCategory.ScreenRecord ||
                        it.category == MagicBarCategory.Cast ||
                        it.category == MagicBarCategory.LiveUpdate ||
                        it.category == MagicBarCategory.Timer
                }
}

/** Pure formatting & battery telemetry helpers (comma decimals as requested, e.g. 99,10%). */
object MagicBarFormat {
    fun formatDecimalPercent(percent: Double): String =
        String.format(Locale.US, "%.2f", percent.coerceIn(0.0, 100.0)).replace('.', ',') + "%"

    fun formatWatts(watts: Double): String =
        String.format(Locale.US, "%.1f W", watts.coerceAtLeast(0.0)).replace('.', ',')

    fun formatTempC(tempTenthsC: Int): String =
        String.format(Locale.US, "%.1f°C", tempTenthsC / 10.0).replace('.', ',')

    /**
     * The power at the battery. The current is in microamperes and may be a few thousand only, as
     * there is hardly any once the battery is full. [Int.MIN_VALUE] means that it is not known.
     */
    fun computeWatts(currentUa: Int, voltageMv: Int): Double =
        if (currentUa == Int.MIN_VALUE) 0.0
        else (abs(currentUa) / 1_000_000.0) * (voltageMv / 1000.0)

    fun computeDecimalPercent(
        level: Int,
        scale: Int,
        chargeCounterUah: Int,
        maxCapacityUah: Int,
        isFull: Boolean,
    ): Double {
        val safeScale = if (scale > 0) scale else 100
        val base = (level.toDouble() / safeScale.toDouble()) * 100.0
        if (isFull || level >= safeScale) return 100.0
        if (chargeCounterUah > 0 && maxCapacityUah > 0) {
            val raw = (chargeCounterUah.toDouble() / maxCapacityUah.toDouble()) * 100.0
            if (abs(raw - base) <= 2.5) {
                return raw.coerceIn(0.0, 99.99)
            }
        }
        return base.coerceIn(0.0, 100.0)
    }

    fun formatClock(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return if (hours > 0) "%d:%02d:%02d".format(Locale.US, hours, minutes, seconds)
        else "%d:%02d".format(Locale.US, minutes, seconds)
    }

    fun batteryTempAccent(tempTenthsC: Int): MagicBarAccent =
        when {
            tempTenthsC >= 400 -> MagicBarAccent.Red
            tempTenthsC >= 355 -> MagicBarAccent.Amber
            else -> MagicBarAccent.Cyan
        }
}

/** Pure priority queue & filtering logic for Magic Bar events. */
object MagicBarQueue {
    const val PRIVACY_CAMERA = 1
    const val PRIVACY_MIC = 2
    const val PRIVACY_LOCATION = 4

    fun resolve(
        persistent: Collection<MagicBarItem>,
        transients: Collection<MagicBarItem>,
        settings: MagicBarSettings,
        nowMs: Long,
        foregroundPackage: String = "",
    ): List<MagicBarItem> {
        if (!settings.mode.isEnabled) return emptyList()
        val combined = LinkedHashMap<String, MagicBarItem>()
        for (item in persistent) {
            if (
                item.category == MagicBarCategory.BatteryTemp &&
                    !(settings.mode == MagicBarMode.NowBar && settings.nowBarBatteryTempAlwaysOn)
            ) {
                continue
            }
            val inForeground =
                foregroundPackage.isNotEmpty() &&
                    !item.packageName.isNullOrEmpty() &&
                    item.packageName == foregroundPackage
            if (
                !inForeground &&
                    (item.category == MagicBarCategory.BatteryTemp ||
                        settings.isCategoryEnabled(item.category)) &&
                    settings.isPackageAllowed(item.packageName)
            ) {
                combined[item.id] = item
            }
        }
        for (item in transients) {
            val inForeground =
                foregroundPackage.isNotEmpty() &&
                    !item.packageName.isNullOrEmpty() &&
                    item.packageName == foregroundPackage
            if (
                !inForeground &&
                    !item.isExpired(nowMs) &&
                    settings.isCategoryEnabled(item.category) &&
                    settings.isPackageAllowed(item.packageName)
            ) {
                combined[item.id] = item
            }
        }
        return combined.values.sortedWith(
            compareBy<MagicBarItem> { it.category.priority }
                .thenByDescending { it.isTransient }
                .thenByDescending { it.updatedAtMs }
        )
    }
}

/** Finds the color that stands for a picture. Free of Android, so that it can be tested. */
object MagicBarColors {
    private const val BINS = 12
    private const val MIN_SATURATION = .22f
    private const val MIN_VALUE = .18f

    /**
     * The most common strong color of [pixels], or null for a picture that is close to gray.
     * Strong pixels count for more, so that a small bright subject wins over a dull ground.
     */
    fun pick(pixels: IntArray): Int? {
        val weight = FloatArray(BINS)
        val red = FloatArray(BINS)
        val green = FloatArray(BINS)
        val blue = FloatArray(BINS)
        for (pixel in pixels) {
            if (pixel ushr 24 < 128) continue
            val r = (pixel shr 16 and 0xFF) / 255f
            val g = (pixel shr 8 and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val delta = max - minOf(r, g, b)
            val saturation = if (max > 0f) delta / max else 0f
            if (saturation < MIN_SATURATION || max < MIN_VALUE) continue
            val sector =
                when (max) {
                    r -> ((g - b) / delta + 6f) % 6f
                    g -> (b - r) / delta + 2f
                    else -> (r - g) / delta + 4f
                }
            val bin = (sector / 6f * BINS).toInt().coerceIn(0, BINS - 1)
            val w = saturation * max
            weight[bin] += w
            red[bin] += r * w
            green[bin] += g * w
            blue[bin] += b * w
        }
        val best = weight.indices.maxBy { weight[it] }
        if (weight[best] < pixels.size * .02f) return null
        fun channel(sum: Float) = (sum / weight[best] * 255f + .5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or
            (channel(red[best]) shl 16) or
            (channel(green[best]) shl 8) or
            channel(blue[best])
    }

    /** [argb] made light enough to be read on black, or dark enough on white. */
    fun readable(argb: Int, onDark: Boolean): Int {
        var r = (argb shr 16 and 0xFF) / 255f
        var g = (argb shr 8 and 0xFF) / 255f
        var b = (argb and 0xFF) / 255f
        repeat(12) {
            val luminance = .2126f * r * r + .7152f * g * g + .0722f * b * b
            if (onDark && luminance < .32f) {
                r += (1f - r) * .12f
                g += (1f - g) * .12f
                b += (1f - b) * .12f
            } else if (!onDark && luminance > .2f) {
                r *= .88f
                g *= .88f
                b *= .88f
            }
        }
        fun channel(value: Float) = (value * 255f + .5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}

/** Device-agnostic geometry calculated from DisplayCutout.boundingRectTop. */
data class IslandCutoutGeometry(
    val centerX: Int,
    val topY: Int,
    val cutoutWidthPx: Int,
    val cutoutHeightPx: Int,
    val hasCutout: Boolean,
) {
    companion object {
        /**
         * The width of the island around a camera of [cutout] in its middle, all in dp. What is
         * on one side of the camera must not reach it, so the longer side counts twice.
         */
        fun compactWidth(
            leading: Float,
            trailing: Float,
            cutout: Float,
            extra: Float,
            max: Float,
        ): Float {
            val natural = leading + trailing + cutout + CENTER_GAP + 2 * EDGE + extra
            val clear = 2 * (maxOf(leading, trailing) + EDGE + CAMERA_GAP) + cutout
            return maxOf(natural, clear).coerceAtMost(max)
        }

        /** The space from the round ends of the island to what is in it. */
        const val EDGE = 10f
        private const val CENTER_GAP = 10f
        private const val CAMERA_GAP = 5f

        fun compute(
            screenWidthPx: Int,
            cutoutLeft: Int,
            cutoutTop: Int,
            cutoutRight: Int,
            cutoutBottom: Int,
            density: Float,
            isLandscape: Boolean,
        ): IslandCutoutGeometry {
            val safeDensity = density.coerceAtLeast(1f)
            val width = (cutoutRight - cutoutLeft).coerceAtLeast(0)
            val height = (cutoutBottom - cutoutTop).coerceAtLeast(0)
            // Ignore side cutouts in landscape or degenerate empty bounds.
            val usableTopCutout =
                !isLandscape &&
                    width > 0 &&
                    height > 0 &&
                    cutoutTop <= (16f * safeDensity).toInt() &&
                    cutoutLeft > (screenWidthPx * 0.25f).toInt() &&
                    cutoutRight < (screenWidthPx * 0.75f).toInt()
            return if (usableTopCutout) {
                IslandCutoutGeometry(
                    centerX = (cutoutLeft + cutoutRight) / 2,
                    topY = cutoutTop.coerceAtLeast((4f * safeDensity).toInt()),
                    cutoutWidthPx = width,
                    cutoutHeightPx = height,
                    hasCutout = true,
                )
            } else {
                IslandCutoutGeometry(
                    centerX = screenWidthPx / 2,
                    topY = (6f * safeDensity).toInt(),
                    cutoutWidthPx = 0,
                    cutoutHeightPx = (24f * safeDensity).toInt(),
                    hasCutout = false,
                )
            }
        }
    }
}
