/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagicBarModelTest {
    @Test
    fun defaultModeIsDynamicIslandAndLegacyBothFallsBack() {
        val settings = MagicBarSettings.Default
        assertEquals(MagicBarMode.DynamicIsland, settings.mode)
        assertEquals(MagicBarMode.DynamicIsland, MagicBarMode.from(3))
        assertTrue(settings.shouldSuppressAospBatteryEvent())
        assertFalse(settings.copy(mode = MagicBarMode.Off).shouldSuppressAospBatteryEvent())
        assertFalse(
            settings
                .copy(categoryOverrides = mapOf(MagicBarCategory.Charging to false))
                .shouldSuppressAospBatteryEvent()
        )
    }

    @Test
    fun priorityQueueOrdersCallAboveMediaAboveHotspot() {
        val media = MagicBarItem("media", MagicBarCategory.Media, "Track", updatedAtMs = 500)
        val hotspot = MagicBarItem("hotspot", MagicBarCategory.Hotspot, "Hotspot", updatedAtMs = 900)
        val call = MagicBarItem("call", MagicBarCategory.Call, "Alex", updatedAtMs = 100)
        val resolved = MagicBarQueue.resolve(listOf(media, hotspot, call), emptyList(), MagicBarSettings.Default, 1000)
        assertEquals(listOf("call", "media", "hotspot"), resolved.map { it.id })
    }

    @Test
    fun categoryDefaultsRespectOptInAndOverrides() {
        val vpn = MagicBarItem("vpn", MagicBarCategory.Vpn, "VPN")
        val hotspot = MagicBarItem("hotspot", MagicBarCategory.Hotspot, "Hotspot")
        val listDefault = MagicBarQueue.resolve(listOf(vpn, hotspot), emptyList(), MagicBarSettings.Default, 1000)
        assertEquals(listOf("hotspot"), listDefault.map { it.id })

        val enabledVpn = MagicBarSettings.Default.copy(categoryOverrides = mapOf(MagicBarCategory.Vpn to true))
        val listOptIn = MagicBarQueue.resolve(listOf(vpn, hotspot), emptyList(), enabledVpn, 1000)
        assertEquals(listOf("hotspot", "vpn"), listOptIn.map { it.id })
    }

    @Test
    fun transientItemsExpireAndPackageMuteFilters() {
        val chg =
            MagicBarItem(
                id = "charging",
                category = MagicBarCategory.Charging,
                title = "Charging",
                isTransient = true,
                expiresAtMs = 4000,
            )
        val mutedMedia =
            MagicBarItem("m1", MagicBarCategory.Media, "Song", packageName = "com.example.muted")
        val settings = MagicBarSettings.Default.copy(disabledPackages = setOf("com.example.muted"))

        val before = MagicBarQueue.resolve(listOf(mutedMedia), listOf(chg), settings, nowMs = 3000)
        assertEquals(listOf("charging"), before.map { it.id })

        val after = MagicBarQueue.resolve(listOf(mutedMedia), listOf(chg), settings, nowMs = 4001)
        assertTrue(after.isEmpty())
    }

    @Test
    fun dualSplitUsesPrimaryAndNextItem() {
        val call = MagicBarItem("call", MagicBarCategory.Call, "Alex")
        val media = MagicBarItem("media", MagicBarCategory.Media, "Song")
        val ui = MagicBarUiState(items = listOf(call, media), activeIndex = 0)
        assertEquals("call", ui.primaryItem?.id)
        assertEquals("media", ui.secondaryItem?.id)

        val single = MagicBarUiState(items = listOf(call))
        assertNull(single.secondaryItem)
    }

    @Test
    fun cutoutGeometryCentersOnTopPunchHoleAndFallsBackInLandscape() {
        val portrait =
            IslandCutoutGeometry.compute(
                screenWidthPx = 1080,
                cutoutLeft = 500,
                cutoutTop = 20,
                cutoutRight = 580,
                cutoutBottom = 94,
                density = 2.75f,
                isLandscape = false,
            )
        assertTrue(portrait.hasCutout)
        assertEquals(540, portrait.centerX)
        assertEquals(20, portrait.topY)

        val landscape =
            IslandCutoutGeometry.compute(
                screenWidthPx = 2400,
                cutoutLeft = 20,
                cutoutTop = 500,
                cutoutRight = 94,
                cutoutBottom = 580,
                density = 2.75f,
                isLandscape = true,
            )
        assertFalse(landscape.hasCutout)
        assertEquals(1200, landscape.centerX)
    }

    @Test
    fun foregroundAppItemHidesWhileInsideAppAndReturnsOnHome() {
        val spotify =
            MagicBarItem("sys_media", MagicBarCategory.Media, "Track", packageName = "com.spotify.music")
        val hotspot = MagicBarItem("sys_hotspot", MagicBarCategory.Hotspot, "Hotspot")

        val insideSpotify =
            MagicBarQueue.resolve(
                listOf(spotify, hotspot),
                emptyList(),
                MagicBarSettings.Default,
                nowMs = 1000,
                foregroundPackage = "com.spotify.music",
            )
        assertEquals(listOf("sys_hotspot"), insideSpotify.map { it.id })

        val onHome =
            MagicBarQueue.resolve(
                listOf(spotify, hotspot),
                emptyList(),
                MagicBarSettings.Default,
                nowMs = 1000,
                foregroundPackage = "com.android.launcher3",
            )
        assertEquals(listOf("sys_media", "sys_hotspot"), onHome.map { it.id })
    }

    @Test
    fun commaDecimalFormattingAndBatteryTempFallbackWork() {
        assertEquals("99,10%", MagicBarFormat.formatDecimalPercent(99.1))
        assertEquals("100,00%", MagicBarFormat.formatDecimalPercent(100.0))
        assertEquals("18,5 W", MagicBarFormat.formatWatts(18.5))
        assertEquals("33,2°C", MagicBarFormat.formatTempC(332))

        val accurate =
            MagicBarFormat.computeDecimalPercent(
                level = 99,
                scale = 100,
                chargeCounterUah = 3_552_735,
                maxCapacityUah = 3_585_000,
                isFull = false,
            )
        assertEquals("99,10%", MagicBarFormat.formatDecimalPercent(accurate))

        // Drifted counter (e.g. simulated dumpsys level) safely falls back to integer level.
        val fallback =
            MagicBarFormat.computeDecimalPercent(
                level = 78,
                scale = 100,
                chargeCounterUah = 3_585_000,
                maxCapacityUah = 3_585_000,
                isFull = false,
            )
        assertEquals("78,00%", MagicBarFormat.formatDecimalPercent(fallback))
        assertEquals(MagicBarAccent.Cyan, MagicBarFormat.batteryTempAccent(332))
        assertEquals(MagicBarAccent.Amber, MagicBarFormat.batteryTempAccent(370))
        assertEquals(MagicBarAccent.Red, MagicBarFormat.batteryTempAccent(415))
    }

    @Test
    fun islandAlwaysOnAndNowBarBatteryTempOnlyApplyToTheirOwnMode() {
        val temp = MagicBarItem("sys_battery_temp", MagicBarCategory.BatteryTemp, "Battery Temp")
        val hotspot = MagicBarItem("sys_hotspot", MagicBarCategory.Hotspot, "Hotspot")

        val islandIdle =
            MagicBarUiState(
                settings = MagicBarSettings(mode = MagicBarMode.DynamicIsland, islandAlwaysOn = true),
                items = emptyList(),
            )
        assertTrue(islandIdle.showIdleIsland)
        assertTrue(islandIdle.showDynamicIsland)
        assertNull(islandIdle.primaryItem)

        val islandNoTemp =
            MagicBarQueue.resolve(
                listOf(temp),
                emptyList(),
                MagicBarSettings(mode = MagicBarMode.DynamicIsland, nowBarBatteryTempAlwaysOn = true),
                nowMs = 1000,
            )
        assertTrue(islandNoTemp.isEmpty())

        val nowBarTempOnly =
            MagicBarQueue.resolve(
                listOf(temp),
                emptyList(),
                MagicBarSettings(mode = MagicBarMode.NowBar, nowBarBatteryTempAlwaysOn = true),
                nowMs = 1000,
            )
        assertEquals(listOf("sys_battery_temp"), nowBarTempOnly.map { it.id })

        val nowBarWithHotspot =
            MagicBarQueue.resolve(
                listOf(temp, hotspot),
                emptyList(),
                MagicBarSettings(mode = MagicBarMode.NowBar, nowBarBatteryTempAlwaysOn = true),
                nowMs = 1000,
            )
        assertEquals(listOf("sys_hotspot", "sys_battery_temp"), nowBarWithHotspot.map { it.id })
    }

    @Test
    fun compactVisualKeyIgnoresTickUpdatesToPreventMusicAndChargingFlicker() {
        val media1 =
            MagicBarItem(
                id = "sys_media",
                category = MagicBarCategory.Media,
                title = "Song A",
                isPlaying = true,
                positionMs = 1000L,
                durationMs = 180_000L,
                progress = 0.01f,
            )
        val media2 = media1.copy(positionMs = 2000L, progress = 0.02f)
        assertEquals(media1.compactVisualKey(), media2.compactVisualKey())

        val chg1 =
            MagicBarItem(
                id = "sys_charging",
                category = MagicBarCategory.Charging,
                title = "Charging",
                decimalPercentText = "99,10%",
                wattageText = "18,5 W",
            )
        val chg2 = chg1.copy(decimalPercentText = "99,12%", wattageText = "19,2 W")
        assertEquals(chg1.compactVisualKey(), chg2.compactVisualKey())
    }

    @Test
    fun computeWatts_readsMicroamperesHoweverFewTheyAre() {
        assertEquals(0.03, MagicBarFormat.computeWatts(7_000, 4_340), 0.001)
        assertEquals(43.4, MagicBarFormat.computeWatts(-10_000_000, 4_340), 0.001)
        assertEquals(0.0, MagicBarFormat.computeWatts(Int.MIN_VALUE, 4_340), 0.0)
    }

    @Test
    fun privateItemOnlyNamesItsAppOnTheLockScreen() {
        val action = MagicBarAction(MagicBarActionKind.Notification, "Call the driver")
        val item =
            MagicBarItem(
                "live_1",
                MagicBarCategory.LiveUpdate,
                "Your food is on its way",
                subtitle = "Jl. Merdeka 1",
                badgeText = "12 min",
                appName = "Food",
                primaryAction = action,
                isSensitive = true,
            )
        val shown = item.redacted()
        assertEquals("Food", shown.title)
        assertEquals("", shown.subtitle + shown.badgeText + shown.compactText)
        assertTrue(shown.actions.isEmpty())
        assertTrue(shown.isRedacted)

        val public = item.copy(isSensitive = false)
        assertEquals(public, public.redacted())
    }

    @Test
    fun trackKeepsThePartsAndTheirShares() {
        val track = MagicBarTrack.of(listOf(25 to 1, 75 to null), listOf(50 to 2))!!
        assertEquals(listOf(.25f, .75f), track.segments.map { it.share })
        assertEquals(.5f, track.points.single().position)
        assertNull(MagicBarTrack.of(listOf(100 to null), emptyList()))
        assertNull(MagicBarTrack.of(listOf(0 to null, 0 to null), emptyList()))
    }

    @Test
    fun islandNeverReachesTheCamera() {
        val cutout = 26f
        for (leading in listOf(16f, 40f, 90f)) {
            for (trailing in listOf(8f, 84f)) {
                val width = IslandCutoutGeometry.compactWidth(leading, trailing, cutout, 19f, 368f)
                val side = (width - cutout) / 2 - IslandCutoutGeometry.EDGE
                assertTrue(side >= maxOf(leading, trailing))
            }
        }
        assertEquals(200f, IslandCutoutGeometry.compactWidth(90f, 84f, cutout, 75f, 200f))
    }

    @Test
    fun colorOfAPictureIsItsStrongestOne() {
        val gray = 0xFF808080.toInt()
        val red = 0xFFE02020.toInt()
        val blue = 0xFF2030E0.toInt()
        assertNull(MagicBarColors.pick(IntArray(100) { gray }))
        assertEquals(red, MagicBarColors.pick(IntArray(100) { if (it < 30) red else gray }))
        val mixed = IntArray(100) { if (it < 20) red else if (it < 60) blue else gray }
        assertEquals(blue, MagicBarColors.pick(mixed))

        val navy = 0xFF101060.toInt()
        val onDark = MagicBarColors.readable(navy, onDark = true)
        assertTrue((onDark and 0xFF) > (navy and 0xFF))
        val yellow = 0xFFFFE040.toInt()
        val onLight = MagicBarColors.readable(yellow, onDark = false)
        assertTrue((onLight shr 16 and 0xFF) < 0xFF)
    }

    @Test
    fun notificationHasNoSecondIconInTheStatusBar() {
        val items =
            listOf("a", "b", "c").map {
                MagicBarItem("live_$it", MagicBarCategory.LiveUpdate, it, notificationKey = it)
            }
        val state = MagicBarUiState(items = items)
        assertEquals(setOf("a", "b"), state.notificationsInStatusBar)
        val nowBar = state.copy(settings = MagicBarSettings(mode = MagicBarMode.NowBar))
        assertEquals(setOf("a"), nowBar.notificationsInStatusBar)
        val nothing = MagicBarItem("media", MagicBarCategory.Media, "Song")
        assertTrue(state.copy(items = listOf(nothing)).notificationsInStatusBar.isEmpty())
    }

    @Test
    fun hidesInLandscapeOnlyWithoutStatusBar() {
        val media = MagicBarItem("media", MagicBarCategory.Media, "Song")
        val state = MagicBarUiState(items = listOf(media), isLandscape = true)
        assertTrue(state.showDynamicIsland)
        assertFalse(state.copy(isFullscreen = true).showDynamicIsland)
    }
}
