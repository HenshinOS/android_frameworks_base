/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.projection.StopReason
import android.media.session.MediaController
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.os.UserHandle
import android.provider.AlarmClock
import android.provider.Settings
import android.service.notification.ZenModeConfig
import android.text.format.DateFormat
import android.view.Display
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.flashlight.domain.interactor.FlashlightInteractor
import com.android.systemui.flashlight.shared.model.FlashlightModel
import com.android.systemui.media.controls.data.repository.MediaDataRepository
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.privacy.PrivacyItemController
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.shared.system.TaskStackChangeListener
import com.android.systemui.shared.system.TaskStackChangeListeners
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractor
import com.android.systemui.statusbar.chips.mediaprojection.domain.model.ProjectionChipModel
import com.android.systemui.statusbar.chips.screenrecord.domain.interactor.ScreenRecordChipInteractor
import com.android.systemui.statusbar.chips.screenrecord.domain.model.ScreenRecordChipModel
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.shared.CallType
import com.android.systemui.statusbar.phone.ongoingcall.domain.interactor.OngoingCallInteractor
import com.android.systemui.statusbar.phone.ongoingcall.shared.model.OngoingCallModel
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.statusbar.policy.CastController
import com.android.systemui.statusbar.policy.DataSaverController
import com.android.systemui.statusbar.policy.FlashlightController
import com.android.systemui.statusbar.policy.HotspotController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.policy.NextAlarmController
import com.android.systemui.statusbar.policy.RotationLockController
import com.android.systemui.statusbar.policy.ZenModeController
import com.android.systemui.statusbar.policy.vpn.domain.interactor.VpnInteractor
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Central SysUISingleton aggregator wiring existing Android 17 / HenshinOS controllers &
 * interactors into [MagicBarHub] and owning the [DynamicIslandOverlay] window.
 */
@SysUISingleton
class MagicBarStartable
@Inject
constructor(
    @Application private val context: Context,
    @Application private val scope: CoroutineScope,
    @Main private val mainHandler: Handler,
    private val activityStarter: ActivityStarter,
    private val batteryController: BatteryController,
    private val hotspotController: HotspotController,
    private val flashlightController: FlashlightController,
    private val zenModeController: ZenModeController,
    private val dataSaverController: DataSaverController,
    private val nextAlarmController: NextAlarmController,
    private val bluetoothController: BluetoothController,
    private val castController: CastController,
    private val rotationLockController: RotationLockController,
    private val privacyItemController: PrivacyItemController,
    private val vpnInteractor: VpnInteractor,
    private val ongoingCallInteractor: OngoingCallInteractor,
    private val screenRecordChipInteractor: ScreenRecordChipInteractor,
    private val mediaProjectionChipInteractor: MediaProjectionChipInteractor,
    private val mediaDataRepository: MediaDataRepository,
    private val activeNotificationsInteractor: ActiveNotificationsInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val commonNotifCollection: CommonNotifCollection,
    private val flashlightInteractor: FlashlightInteractor,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val keyguardStateController: KeyguardStateController,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val statusBarStateController: StatusBarStateController,
    private val displays: PerDisplayRepository<SystemUIDisplaySubcomponent>,
) : CoreStartable, MagicBarActionHandler {

    private val overlay = DynamicIslandOverlay(context)
    private val notifications = LiveNotifications(context, activityStarter, keyguardStateController)
    private val pendingIntents = ConcurrentHashMap<String, PendingIntent>()
    private val mediaControllers = ConcurrentHashMap<String, MediaController>()
    private val packageMap = ConcurrentHashMap<String, String>()
    private var liveIds = emptySet<String>()
    private var mediaArt: Pair<Icon?, Pair<Bitmap?, Int?>>? = null
    /** Whether a measure of the battery is shown that has to be read again and again. */
    private val readsBattery = MutableStateFlow(false)
    private var lastPluggedIn = false
    private var lastBtConnected = false
    private var lastRingerMode = -1
    private var lastRotationLocked = false
    private var recordStartElapsedMs = 0L
    private var expiryRunnable: Runnable? = null
    private var lastFlashLevel = 0
    private var lastFlashMaxLevel = 0
    private var chargingPersistentEnabled = false
    private var nowBarTempAlwaysOn = false
    private var currentMode = MagicBarMode.Default

    private val settingsObserver =
        object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                loadSettings()
            }
        }

    private val ringerReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.RINGER_MODE_CHANGED_ACTION) return
                val mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL)
                if (lastRingerMode == -1) {
                    lastRingerMode = mode
                    return
                }
                if (mode != lastRingerMode) {
                    lastRingerMode = mode
                    val (title, accent) =
                        when (mode) {
                            AudioManager.RINGER_MODE_SILENT ->
                                R.string.henshin_mb_silent to MagicBarAccent.Amber
                            AudioManager.RINGER_MODE_VIBRATE ->
                                R.string.henshin_mb_vibrate to MagicBarAccent.Purple
                            else -> R.string.henshin_mb_ring to MagicBarAccent.Cyan
                        }
                    MagicBarHub.pushTransient(
                        MagicBarItem(
                            id = "sys_ringer",
                            category = MagicBarCategory.Ringer,
                            title = text(title),
                            subtitle = text(R.string.henshin_mb_sound_mode),
                            accent = accent,
                        ),
                        durationMs = 2400L,
                    )
                    scheduleExpiryCheck()
                }
            }
        }

    override fun start() {
        MagicBarHub.actionHandler = this
        registerSettingsObserver()
        loadSettings()
        updateEnvironment()

        // Drive DynamicIslandOverlay cleanly on the main thread.
        scope.launch {
            MagicBarHub.uiState.collect { uiState ->
                mainHandler.post { overlay.syncVisibility(uiState) }
            }
        }

        context.registerComponentCallbacks(
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = updateEnvironment()

                @Deprecated("Deprecated in Java") override fun onLowMemory() {}
            }
        )
        displays[Display.DEFAULT_DISPLAY]?.let { display ->
            scope.launch {
                display.statusBarModeRepo.isInFullscreenMode.collect { updateEnvironment() }
            }
        }

        registerPolicyCallbacks()
        collectInteractors()
        watchLockscreen()
        registerRingerBroadcast()
        registerForegroundAppWatcher()

        // The position in a song goes on only while there is a card to show it.
        scope.launch {
            MagicBarHub.uiState
                .map { it.needsLivePosition }
                .distinctUntilChanged()
                .collectLatest { isNeeded ->
                    while (isNeeded) {
                        updateMediaPosition()
                        delay(1000L)
                    }
                }
        }

        scope.launch {
            readsBattery.collectLatest { isNeeded ->
                while (isNeeded) {
                    delay(2000L)
                    if (batteryController.isPluggedIn) updateChargingItem()
                    syncBatteryTempItem()
                }
            }
        }
    }

    private fun updateMediaPosition() {
        val media = MagicBarHub.uiState.value.items.firstOrNull { it.id == ID_MEDIA } ?: return
        if (!media.isPlaying) return
        val (position, duration) = mediaPosition(media.mediaKey ?: return)
        if (duration > 0L && abs(position - media.positionMs) >= 250L) {
            MagicBarHub.upsertPersistent(
                media.copy(
                    positionMs = position,
                    durationMs = duration,
                    progress = position.toFloat() / duration,
                )
            )
        }
    }

    private fun updateChargingItem() {
        val isShown = MagicBarHub.uiState.value.items.any { it.id == "sys_charging" }
        if (!chargingPersistentEnabled && !isShown) return
        val item = buildChargingItem(currentBatteryLevel())
        if (chargingPersistentEnabled) MagicBarHub.upsertPersistent(item)
        else MagicBarHub.updateTransientInPlace(item)
    }

    private fun updateBatteryReading() {
        readsBattery.value =
            currentMode.isEnabled &&
                (batteryController.isPluggedIn ||
                    (currentMode == MagicBarMode.NowBar && nowBarTempAlwaysOn))
    }

    private fun text(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun connectedLabel(n: Int): String =
        if (n <= 0) text(R.string.henshin_mb_on)
        else context.resources.getQuantityString(R.plurals.henshin_mb_devices, n, n)

    private fun mediaPosition(key: String): Pair<Long, Long> {
        val c = mediaControllers[key] ?: return 0L to 0L
        val st = c.playbackState ?: return 0L to 0L
        val dur = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = st.position
        if (st.state == android.media.session.PlaybackState.STATE_PLAYING) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        val maxPos = if (dur > 0L) dur else Long.MAX_VALUE
        return pos.coerceIn(0L, maxPos) to dur.coerceAtLeast(0L)
    }

    private data class BatteryTelemetry(
        val level: Int,
        val scale: Int,
        val isFull: Boolean,
        val decimalPct: Double,
        val decimalPctText: String,
        val watts: Double,
        val wattText: String,
        val tempTenthsC: Int,
        val tempText: String,
        val voltageMv: Int,
    )

    private fun readBatteryTelemetry(fallbackLevel: Int): BatteryTelemetry {
        val bm = context.getSystemService(BatteryManager::class.java)
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, fallbackLevel) ?: fallbackLevel
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL || (scale > 0 && level >= scale)
        val currentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val watts = MagicBarFormat.computeWatts(currentUa, voltageMv)
        val chargeCounter =
            (bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0)
                .takeIf { it > 0 }
                ?: (intent?.getIntExtra(BatteryManager.EXTRA_CHARGE_COUNTER, 0) ?: 0)
        val maxCap = intent?.getIntExtra(BatteryManager.EXTRA_MAXIMUM_CAPACITY, 0) ?: 0
        val decPct = MagicBarFormat.computeDecimalPercent(level, scale, chargeCounter, maxCap, isFull)
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        return BatteryTelemetry(
            level = level.coerceIn(0, 100),
            scale = scale,
            isFull = isFull,
            decimalPct = decPct,
            decimalPctText = MagicBarFormat.formatDecimalPercent(decPct),
            watts = watts,
            wattText = MagicBarFormat.formatWatts(watts),
            tempTenthsC = tempTenths,
            tempText = if (tempTenths > 0) MagicBarFormat.formatTempC(tempTenths) else "",
            voltageMv = voltageMv,
        )
    }

    private fun buildChargingItem(fallbackLevel: Int): MagicBarItem {
        val t = readBatteryTelemetry(fallbackLevel)
        val status =
            when {
                t.isFull -> R.string.henshin_mb_battery_full
                t.watts >= 18.0 -> R.string.henshin_mb_charging_fast
                t.watts >= 1.0 -> R.string.henshin_mb_charging
                else -> R.string.henshin_mb_power_connected
            }
        val subtitle =
            listOf(t.wattText, t.tempText).filter { it.isNotEmpty() }.joinToString(" · ")
        return MagicBarItem(
            id = "sys_charging",
            category = MagicBarCategory.Charging,
            title = text(status),
            subtitle = subtitle,
            badgeText = t.wattText,
            compactText = t.decimalPctText,
            level = t.level,
            progress = (t.decimalPct / 100.0).toFloat().coerceIn(0f, 1f),
            accent = MagicBarAccent.Emerald,
            decimalPercentText = t.decimalPctText,
            wattageText = t.wattText,
            tempText = t.tempText,
        )
    }

    private fun syncChargingState(pluggedIn: Boolean, level: Int, justPluggedIn: Boolean) {
        updateBatteryReading()
        if (!pluggedIn) {
            MagicBarHub.removePersistent("sys_charging")
            return
        }
        val item = buildChargingItem(level)
        if (chargingPersistentEnabled) {
            MagicBarHub.upsertPersistent(item)
        } else {
            MagicBarHub.removePersistent("sys_charging")
            if (justPluggedIn) {
                MagicBarHub.pushTransient(item, durationMs = 4500L)
                scheduleExpiryCheck()
            }
        }
    }

    private fun syncBatteryTempItem() {
        if (currentMode != MagicBarMode.NowBar || !nowBarTempAlwaysOn) {
            MagicBarHub.removePersistent("sys_battery_temp")
            return
        }
        val t = readBatteryTelemetry(currentBatteryLevel())
        if (t.tempTenthsC <= 0) return
        val band =
            text(
                when {
                    t.tempTenthsC >= 400 -> R.string.henshin_mb_temp_hot
                    t.tempTenthsC >= 355 -> R.string.henshin_mb_temp_warm
                    else -> R.string.henshin_mb_temp_normal
                }
            )
        val voltageText =
            if (t.voltageMv > 0) {
                String.format(java.util.Locale.US, "%.2f V", t.voltageMv / 1000.0).replace('.', ',')
            } else {
                ""
            }
        val subtitle = if (voltageText.isNotEmpty()) "$band · $voltageText" else band
        MagicBarHub.upsertPersistent(
            MagicBarItem(
                id = "sys_battery_temp",
                category = MagicBarCategory.BatteryTemp,
                title = text(R.string.henshin_mb_battery_temp),
                subtitle = subtitle,
                badgeText = t.tempText,
                compactText = t.tempText,
                tempText = t.tempText,
                level = t.level,
                accent = MagicBarFormat.batteryTempAccent(t.tempTenthsC),
            )
        )
    }

    private fun updateFlashlightItem(enabled: Boolean, level: Int, maxLevel: Int) {
        if (!enabled) {
            MagicBarHub.removePersistent("sys_flashlight")
            return
        }
        val hasLevels = maxLevel > 1 && level > 0
        val pct = if (hasLevels) (level * 100f / maxLevel).roundToInt().coerceIn(1, 100) else 0
        val off =
            MagicBarAction(
                MagicBarActionKind.TurnOffFlashlight,
                text(R.string.henshin_mb_turn_off),
                isPrimary = true,
            )
        MagicBarHub.upsertPersistent(
            MagicBarItem(
                id = "sys_flashlight",
                category = MagicBarCategory.Flashlight,
                title = text(R.string.henshin_mb_flashlight),
                subtitle = if (hasLevels) "" else text(R.string.henshin_mb_on),
                badgeText = if (hasLevels) "$pct%" else "",
                progress = if (hasLevels) level.toFloat() / maxLevel.toFloat() else null,
                accent = MagicBarAccent.Amber,
                flashLevel = level,
                flashMaxLevel = maxLevel,
                primaryAction =
                    if (hasLevels) MagicBarAction(MagicBarActionKind.FlashlightDim, "−") else off,
                secondaryAction = if (hasLevels) off else null,
                tertiaryAction =
                    if (hasLevels) MagicBarAction(MagicBarActionKind.FlashlightBrighten, "+")
                    else null,
            )
        )
    }

    private fun updateEnvironment() {
        val isLand = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val prevLand = MagicBarHub.uiState.value.isLandscape
        val isFullscreen =
            displays[Display.DEFAULT_DISPLAY]?.statusBarModeRepo?.isInFullscreenMode?.value == true
        MagicBarHub.updateEnvironment(isLandscape = isLand, isFullscreen = isFullscreen)
        if (isLand != prevLand) {
            mainHandler.post { overlay.refreshLayout() }
        }
    }

    private fun registerSettingsObserver() {
        val resolver = context.contentResolver
        val keys = buildList {
            add(MagicBarSettings.KEY_MODE)
            add(MagicBarSettings.KEY_NB_STATUSBAR)
            add(MagicBarSettings.KEY_NB_SHADE)
            add(MagicBarSettings.KEY_NB_LOCKSCREEN)
            add(MagicBarSettings.KEY_NB_BATTERY_TEMP_ALWAYS_ON)
            add(MagicBarSettings.KEY_HIDE_LANDSCAPE)
            add(MagicBarSettings.KEY_ISLAND_ALWAYS_ON)
            add(MagicBarSettings.KEY_ISLAND_LENGTH_DP)
            add(MagicBarSettings.KEY_CHARGING_PERSISTENT)
            add(MagicBarSettings.KEY_DISABLED_PACKAGES)
            MagicBarCategory.entries.forEach { add(it.settingKey) }
        }
        for (key in keys) {
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(key),
                false,
                settingsObserver,
            )
        }
    }

    private fun loadSettings() {
        val r = context.contentResolver
        val mode = MagicBarMode.from(Settings.Secure.getInt(r, MagicBarSettings.KEY_MODE, MagicBarMode.Default.value))
        val nbStatus = Settings.Secure.getInt(r, MagicBarSettings.KEY_NB_STATUSBAR, 1) != 0
        val nbShade = Settings.Secure.getInt(r, MagicBarSettings.KEY_NB_SHADE, 1) != 0
        val nbLock = Settings.Secure.getInt(r, MagicBarSettings.KEY_NB_LOCKSCREEN, 1) != 0
        val nbTempAlwaysOn = Settings.Secure.getInt(r, MagicBarSettings.KEY_NB_BATTERY_TEMP_ALWAYS_ON, 0) != 0
        val hideLand = Settings.Secure.getInt(r, MagicBarSettings.KEY_HIDE_LANDSCAPE, 1) != 0
        val islandAlwaysOn = Settings.Secure.getInt(r, MagicBarSettings.KEY_ISLAND_ALWAYS_ON, 0) != 0
        val islandLengthDp =
            Settings.Secure.getInt(
                    r,
                    MagicBarSettings.KEY_ISLAND_LENGTH_DP,
                    MagicBarSettings.DEFAULT_ISLAND_LENGTH_DP,
                )
                .coerceIn(MagicBarSettings.MIN_ISLAND_LENGTH_DP, MagicBarSettings.MAX_ISLAND_LENGTH_DP)
        val chargingPersistent = Settings.Secure.getInt(r, MagicBarSettings.KEY_CHARGING_PERSISTENT, 0) != 0
        currentMode = mode
        nowBarTempAlwaysOn = nbTempAlwaysOn
        chargingPersistentEnabled = chargingPersistent
        val disabledPkgs =
            Settings.Secure.getString(r, MagicBarSettings.KEY_DISABLED_PACKAGES)
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet() ?: emptySet()
        val overrides = LinkedHashMap<MagicBarCategory, Boolean>()
        for (cat in MagicBarCategory.entries) {
            val raw = Settings.Secure.getInt(r, cat.settingKey, -1)
            if (raw == 0 || raw == 1) overrides[cat] = (raw == 1)
        }
        MagicBarHub.updateSettings(
            MagicBarSettings(
                mode = mode,
                nowBarStatusBar = nbStatus,
                nowBarShade = nbShade,
                nowBarLockscreen = nbLock,
                nowBarBatteryTempAlwaysOn = nbTempAlwaysOn,
                hideInLandscape = hideLand,
                islandAlwaysOn = islandAlwaysOn,
                islandLengthDp = islandLengthDp,
                chargingPersistent = chargingPersistent,
                categoryOverrides = overrides,
                disabledPackages = disabledPkgs,
            )
        )
        syncChargingState(batteryController.isPluggedIn, currentBatteryLevel(), justPluggedIn = false)
        syncBatteryTempItem()
        updateBatteryReading()
    }

    private fun watchLockscreen() {
        fun update() =
            MagicBarHub.updateLockscreen(
                isShowing = keyguardStateController.isShowing,
                hidesDetails =
                    keyguardStateController.isMethodSecure &&
                        !keyguardStateController.canDismissLockScreen() &&
                        !lockscreenUserManager.userAllowsPrivateNotificationsInPublic(
                            ActivityManager.getCurrentUser()
                        ),
            )
        keyguardStateController.addCallback(
            object : KeyguardStateController.Callback {
                override fun onKeyguardShowingChanged() = update()

                override fun onUnlockedChanged() = update()
            }
        )
        update()
        MagicBarHub.isDozing.value = statusBarStateController.isDozing
        statusBarStateController.addCallback(
            object : StatusBarStateController.StateListener {
                override fun onDozingChanged(isDozing: Boolean) {
                    MagicBarHub.isDozing.value = isDozing
                }
            }
        )
    }

    private fun registerRingerBroadcast() {
        val am = context.getSystemService(AudioManager::class.java)
        lastRingerMode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        context.registerReceiver(
            ringerReceiver,
            IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
            Context.RECEIVER_EXPORTED,
        )
    }

    private fun refreshForegroundPackage() {
        try {
            val task = ActivityManagerWrapper.getInstance().runningTask
            val pkg = task?.topActivity?.packageName ?: task?.baseActivity?.packageName ?: ""
            if (pkg.isNotEmpty()) {
                MagicBarHub.updateForegroundPackage(pkg)
            }
        } catch (_: Throwable) {}
    }

    private fun registerForegroundAppWatcher() {
        refreshForegroundPackage()
        TaskStackChangeListeners.getInstance()
            .registerTaskStackListener(
                object : TaskStackChangeListener {
                    override fun onTaskMovedToFront(taskInfo: ActivityManager.RunningTaskInfo) {
                        val pkg =
                            taskInfo.topActivity?.packageName
                                ?: taskInfo.baseActivity?.packageName
                                ?: ""
                        if (pkg.isNotEmpty()) {
                            MagicBarHub.updateForegroundPackage(pkg)
                        }
                    }

                    override fun onTaskStackChanged() {
                        refreshForegroundPackage()
                    }
                }
            )
    }

    private fun registerPolicyCallbacks() {
        // 1. Battery (Charging transient or persistent with live wattage & decimal %, plus Battery Saver)
        lastPluggedIn = batteryController.isPluggedIn
        batteryController.addCallback(
            object : BatteryController.BatteryStateChangeCallback {
                override fun onBatteryLevelChanged(level: Int, pluggedIn: Boolean, charging: Boolean) {
                    val justPlugged = pluggedIn && !lastPluggedIn
                    syncChargingState(pluggedIn, level, justPluggedIn = justPlugged)
                    lastPluggedIn = pluggedIn
                    if (batteryController.isPowerSave) {
                        updateBatterySaverItem(level)
                    }
                    syncBatteryTempItem()
                }

                override fun onPowerSaveChanged(isPowerSave: Boolean) {
                    if (isPowerSave) {
                        updateBatterySaverItem(currentBatteryLevel())
                    } else {
                        MagicBarHub.removePersistent("sys_battery_saver")
                    }
                }
            }
        )
        if (batteryController.isPluggedIn && chargingPersistentEnabled) {
            syncChargingState(pluggedIn = true, level = currentBatteryLevel(), justPluggedIn = false)
        }
        if (batteryController.isPowerSave) updateBatterySaverItem(currentBatteryLevel())
        syncBatteryTempItem()

        // 2. Hotspot
        hotspotController.addCallback(
            object : HotspotController.Callback {
                override fun onHotspotChanged(enabled: Boolean, numDevices: Int) {
                    if (enabled) {
                        val devs = connectedLabel(numDevices)
                        MagicBarHub.upsertPersistent(
                            MagicBarItem(
                                id = "sys_hotspot",
                                category = MagicBarCategory.Hotspot,
                                title = text(R.string.henshin_mb_hotspot),
                                subtitle = devs,
                                badgeText = if (numDevices > 0) "$numDevices" else "",
                                compactText = text(R.string.henshin_mb_on),
                                count = numDevices,
                                accent = MagicBarAccent.Cyan,
                                primaryAction =
                                    MagicBarAction(
                                        MagicBarActionKind.TurnOffHotspot,
                                        text(R.string.henshin_mb_turn_off),
                                        isPrimary = true,
                                    ),
                                secondaryAction =
                                    MagicBarAction(
                                        MagicBarActionKind.OpenApp,
                                        text(R.string.henshin_settings),
                                    ),
                                updatedAtMs = SystemClock.elapsedRealtime(),
                            )
                        )
                    } else {
                        MagicBarHub.removePersistent("sys_hotspot")
                    }
                }
            }
        )

        // 3. Flashlight (with adjustable strength levels via FlashlightInteractor when supported)
        flashlightController.addCallback(
            object : FlashlightController.FlashlightListener {
                override fun onFlashlightChanged(enabled: Boolean) {
                    updateFlashlightItem(enabled, lastFlashLevel, lastFlashMaxLevel)
                }

                override fun onFlashlightError() {
                    MagicBarHub.removePersistent("sys_flashlight")
                }

                override fun onFlashlightAvailabilityChanged(available: Boolean) {
                    if (!available) MagicBarHub.removePersistent("sys_flashlight")
                }
            }
        )
        if (flashlightController.isEnabled) {
            updateFlashlightItem(true, lastFlashLevel, lastFlashMaxLevel)
        }

        // 4. Do Not Disturb (ZenMode)
        zenModeController.addCallback(
            object : ZenModeController.Callback {
                override fun onZenChanged(zen: Int) {
                    updateDnd(zen, zenModeController.config)
                }

                override fun onConfigChanged(config: ZenModeConfig?) {
                    updateDnd(zenModeController.zen, config)
                }
            }
        )
        updateDnd(zenModeController.zen, zenModeController.config)

        // 5. Data Saver
        dataSaverController.addCallback { saving ->
            if (saving) {
                MagicBarHub.upsertPersistent(
                    MagicBarItem(
                        id = "sys_data_saver",
                        category = MagicBarCategory.DataSaver,
                        title = text(R.string.henshin_mb_data_saver),
                        subtitle = text(R.string.henshin_mb_data_saver_text),
                        compactText = text(R.string.henshin_mb_on),
                        accent = MagicBarAccent.Blue,
                        primaryAction =
                            MagicBarAction(MagicBarActionKind.TurnOffDataSaver, text(R.string.henshin_mb_turn_off), isPrimary = true),
                        updatedAtMs = SystemClock.elapsedRealtime(),
                    )
                )
            } else {
                MagicBarHub.removePersistent("sys_data_saver")
            }
        }

        // 6. Next Alarm (opt-in; shown when alarm is within 60 minutes)
        nextAlarmController.addCallback { alarm: AlarmManager.AlarmClockInfo? ->
            if (alarm == null) {
                MagicBarHub.removePersistent("sys_alarm")
                return@addCallback
            }
            val deltaMs = alarm.triggerTime - System.currentTimeMillis()
            if (deltaMs in 1..3_600_000L) {
                val formatted = DateFormat.getTimeFormat(context).format(Date(alarm.triggerTime))
                val minsLeft = (deltaMs / 60_000L).coerceAtLeast(1L)
                MagicBarHub.upsertPersistent(
                    MagicBarItem(
                        id = "sys_alarm",
                        category = MagicBarCategory.Alarm,
                        title = text(R.string.henshin_mb_alarm, formatted),
                        subtitle = text(R.string.henshin_mb_alarm_in, minsLeft.toInt()),
                        badgeText = formatted,
                        compactText = formatted,
                        accent = MagicBarAccent.Amber,
                        primaryAction = MagicBarAction(MagicBarActionKind.OpenAlarmApp, text(R.string.henshin_mb_open_clock), isPrimary = true),
                        updatedAtMs = SystemClock.elapsedRealtime(),
                    )
                )
            } else {
                MagicBarHub.removePersistent("sys_alarm")
            }
        }

        // 7. Bluetooth device connected transient
        lastBtConnected = bluetoothController.isBluetoothConnected
        bluetoothController.addCallback(
            object : BluetoothController.Callback {
                override fun onBluetoothStateChange(enabled: Boolean) {}

                override fun onBluetoothDevicesChanged() {
                    val connected = bluetoothController.isBluetoothConnected
                    if (connected && !lastBtConnected) {
                        val name = bluetoothController.connectedDeviceName?.takeIf { it.isNotBlank() } ?: "Bluetooth"
                        val lvl = bluetoothController.batteryLevel.takeIf { it in 0..100 }
                        MagicBarHub.pushTransient(
                            MagicBarItem(
                                id = "sys_bt",
                                category = MagicBarCategory.Bluetooth,
                                title = name,
                                subtitle = text(R.string.henshin_mb_bluetooth),
                                badgeText = lvl?.let { "$it%" }.orEmpty(),
                                compactText = name.take(10),
                                level = lvl,
                                accent = MagicBarAccent.Blue,
                                primaryAction =
                                    MagicBarAction(MagicBarActionKind.OpenBluetoothSettings, text(R.string.henshin_settings)),
                            ),
                            durationMs = 3200L,
                        )
                        scheduleExpiryCheck()
                    }
                    lastBtConnected = connected
                }
            }
        )

        // 8. Cast devices
        castController.addCallback {
            val active = castController.castDevices.firstOrNull { it.isCasting }
            if (active != null) {
                MagicBarHub.upsertPersistent(
                    MagicBarItem(
                        id = "sys_cast",
                        category = MagicBarCategory.Cast,
                        title = active.name?.takeIf { it.isNotBlank() } ?: text(R.string.henshin_mb_casting),
                        subtitle = active.description ?: text(R.string.henshin_mb_connected),
                        castDeviceId = active.id,
                        accent = MagicBarAccent.Cyan,
                        primaryAction = MagicBarAction(MagicBarActionKind.StopCast, text(R.string.henshin_mb_stop), isDestructive = true),
                        updatedAtMs = SystemClock.elapsedRealtime(),
                    )
                )
            } else {
                MagicBarHub.removePersistent("sys_cast")
            }
        }

        // 9. Rotation lock transient
        lastRotationLocked = rotationLockController.isRotationLocked
        rotationLockController.addCallback { locked, _ ->
            if (locked != lastRotationLocked) {
                lastRotationLocked = locked
                MagicBarHub.pushTransient(
                    MagicBarItem(
                        id = "sys_rotation",
                        category = MagicBarCategory.Rotation,
                        title =
                            text(
                                if (locked) R.string.henshin_mb_rotation_locked
                                else R.string.henshin_mb_rotation_auto
                            ),
                        accent = MagicBarAccent.Cyan,
                    ),
                    durationMs = 2100L,
                )
                scheduleExpiryCheck()
            }
        }

        // 10. Privacy dot indicators (Camera / Mic / Location)
        privacyItemController.addCallback(
            object : PrivacyItemController.Callback {
                override fun onPrivacyItemsChanged(privacyItems: List<PrivacyItem>) {
                    var flags = 0
                    var label = 0
                    for (p in privacyItems) {
                        when (p.privacyType) {
                            PrivacyType.TYPE_CAMERA -> {
                                flags = flags or MagicBarQueue.PRIVACY_CAMERA
                                label = R.string.henshin_mb_camera
                            }
                            PrivacyType.TYPE_MICROPHONE -> {
                                flags = flags or MagicBarQueue.PRIVACY_MIC
                                if (label == 0) label = R.string.henshin_mb_microphone
                            }
                            PrivacyType.TYPE_LOCATION -> {
                                flags = flags or MagicBarQueue.PRIVACY_LOCATION
                                if (label == 0) label = R.string.henshin_mb_location
                            }
                            else -> Unit
                        }
                    }
                    if (flags != 0) {
                        MagicBarHub.upsertPersistent(
                            MagicBarItem(
                                id = "sys_privacy",
                                category = MagicBarCategory.Privacy,
                                title = text(label),
                                subtitle =
                                    text(
                                        R.string.henshin_mb_used_by,
                                        notifications.appName(
                                            privacyItems.first().application.packageName,
                                            UserHandle.getUserId(privacyItems.first().application.uid),
                                        ),
                                    ),
                                privacyFlags = flags,
                                accent =
                                    if ((flags and MagicBarQueue.PRIVACY_CAMERA) != 0) MagicBarAccent.Emerald
                                    else if ((flags and MagicBarQueue.PRIVACY_MIC) != 0) MagicBarAccent.Amber
                                    else MagicBarAccent.Blue,
                                updatedAtMs = SystemClock.elapsedRealtime(),
                            )
                        )
                    } else {
                        MagicBarHub.removePersistent("sys_privacy")
                    }
                }
            }
        )
    }

    private fun updateBatterySaverItem(level: Int) {
        MagicBarHub.upsertPersistent(
            MagicBarItem(
                id = "sys_battery_saver",
                category = MagicBarCategory.BatterySaver,
                title = text(R.string.henshin_mb_battery_saver),
                subtitle = text(R.string.henshin_mb_battery_saver_text),
                badgeText = "$level%",
                compactText = "$level%",
                level = level,
                accent = MagicBarAccent.Amber,
                primaryAction =
                    MagicBarAction(MagicBarActionKind.TurnOffBatterySaver, text(R.string.henshin_mb_turn_off), isPrimary = true),
                updatedAtMs = SystemClock.elapsedRealtime(),
            )
        )
    }

    private fun updateDnd(zen: Int, config: ZenModeConfig?) {
        if (zen != Settings.Global.ZEN_MODE_OFF) {
            val raw = config?.manualRule?.enabler?.takeIf { it.isNotBlank() }
            val subtitle =
                if (raw != null && !raw.contains(".")) raw else text(R.string.henshin_mb_dnd_text)
            MagicBarHub.upsertPersistent(
                MagicBarItem(
                    id = "sys_dnd",
                    category = MagicBarCategory.Dnd,
                    title = text(R.string.henshin_mb_dnd),
                    subtitle = subtitle,
                    compactText = text(R.string.henshin_mb_on),
                    accent = MagicBarAccent.Purple,
                    primaryAction =
                        MagicBarAction(MagicBarActionKind.TurnOffDnd, text(R.string.henshin_mb_turn_off), isPrimary = true),
                    updatedAtMs = SystemClock.elapsedRealtime(),
                )
            )
        } else {
            MagicBarHub.removePersistent("sys_dnd")
        }
    }

    private fun collectInteractors() {
        // Observe torch strength levels on Android 17 devices that support adjustable brightness.
        scope.launch {
            flashlightInteractor.state.collect { model ->
                when (model) {
                    is FlashlightModel.Available.Level -> {
                        lastFlashLevel = model.level
                        lastFlashMaxLevel = model.max
                        updateFlashlightItem(model.enabled, model.level, model.max)
                    }
                    is FlashlightModel.Available.Binary -> {
                        lastFlashLevel = 0
                        lastFlashMaxLevel = 0
                        updateFlashlightItem(model.enabled, 0, 0)
                    }
                    else -> Unit
                }
            }
        }

        // Hide lockscreen Now Bar pill while the notification shade is expanded.
        scope.launch {
            shadeInteractor.isAnyExpanded.collect { expanded ->
                MagicBarHub.updateShadeExpanded(expanded)
            }
        }

        // VPN
        scope.launch {
            vpnInteractor.vpnState.collect { vpn ->
                if (vpn.isEnabled) {
                    MagicBarHub.upsertPersistent(
                        MagicBarItem(
                            id = "sys_vpn",
                            category = MagicBarCategory.Vpn,
                            title = text(R.string.henshin_mb_vpn),
                            subtitle =
                                text(
                                    if (vpn.isValidated) R.string.henshin_mb_connected
                                    else R.string.henshin_mb_connecting
                                ),
                            compactText = text(R.string.henshin_mb_on),
                            accent = MagicBarAccent.Blue,
                            primaryAction = MagicBarAction(MagicBarActionKind.OpenVpnSettings, text(R.string.henshin_settings)),
                            updatedAtMs = SystemClock.elapsedRealtime(),
                        )
                    )
                } else {
                    MagicBarHub.removePersistent("sys_vpn")
                }
            }
        }

        // Ongoing Calls
        scope.launch {
            ongoingCallInteractor.ongoingCallState.collect { state ->
                when (state) {
                    is OngoingCallModel.InCall -> {
                        val elapsedStart =
                            if (state.startTimeMs > 0L) {
                                SystemClock.elapsedRealtime() -
                                    (System.currentTimeMillis() - state.startTimeMs).coerceAtLeast(0L)
                            } else {
                                SystemClock.elapsedRealtime()
                            }
                        val entry = commonNotifCollection.getEntry(state.notificationKey)
                        val call = entry?.let { notifications.call(it, state.appName) }
                        state.intent?.let { pendingIntents["sys_call"] = it }
                        packageMap["sys_call"] = state.packageName
                        MagicBarHub.upsertPersistent(
                            MagicBarItem(
                                id = "sys_call",
                                category = MagicBarCategory.Call,
                                title = call?.name ?: state.appName,
                                subtitle =
                                    if (call?.name == null) text(R.string.henshin_mb_call)
                                    else state.appName,
                                appName = state.appName,
                                isSensitive = entry != null && notifications.isSensitive(entry),
                                notificationKey = state.notificationKey,
                                packageName = state.packageName,
                                isChronometer = state.startTimeMs > 0L,
                                chronometerBaseMs = elapsedStart,
                                accent = MagicBarAccent.Emerald,
                                primaryAction = call?.actions?.getOrNull(0),
                                secondaryAction = call?.actions?.getOrNull(1),
                                tertiaryAction = call?.actions?.getOrNull(2),
                                updatedAtMs = elapsedStart,
                            ),
                            asset = call?.asset,
                        )
                    }
                    OngoingCallModel.NoCall -> {
                        notifications.forget("sys_call")
                        pendingIntents.remove("sys_call")
                        packageMap.remove("sys_call")
                        MagicBarHub.removePersistent("sys_call")
                    }
                }
            }
        }

        // Screen Recording
        scope.launch {
            screenRecordChipInteractor.screenRecordState.collect { rec ->
                when (rec) {
                    is ScreenRecordChipModel.Recording -> {
                        if (recordStartElapsedMs == 0L) recordStartElapsedMs = SystemClock.elapsedRealtime()
                        MagicBarHub.upsertPersistent(
                            MagicBarItem(
                                id = "sys_screen_record",
                                category = MagicBarCategory.ScreenRecord,
                                title = text(R.string.henshin_mb_recording),
                                subtitle =
                                    text(
                                        if (rec.recordedTask != null) R.string.henshin_mb_recording_app
                                        else R.string.henshin_mb_recording_screen
                                    ),
                                isChronometer = true,
                                chronometerBaseMs = recordStartElapsedMs,
                                accent = MagicBarAccent.Red,
                                primaryAction =
                                    MagicBarAction(MagicBarActionKind.StopScreenRecord, text(R.string.henshin_mb_stop), isDestructive = true),
                                updatedAtMs = SystemClock.elapsedRealtime(),
                            )
                        )
                    }
                    is ScreenRecordChipModel.Starting -> {
                        recordStartElapsedMs = 0L
                        MagicBarHub.upsertPersistent(
                            MagicBarItem(
                                id = "sys_screen_record",
                                category = MagicBarCategory.ScreenRecord,
                                title = text(R.string.henshin_mb_recording),
                                subtitle = text(R.string.henshin_mb_recording_soon),
                                accent = MagicBarAccent.Red,
                                updatedAtMs = SystemClock.elapsedRealtime(),
                            )
                        )
                    }
                    ScreenRecordChipModel.DoingNothing -> {
                        recordStartElapsedMs = 0L
                        MagicBarHub.removePersistent("sys_screen_record")
                    }
                }
            }
        }

        // Screen share / projection
        scope.launch {
            mediaProjectionChipInteractor.projection.collect { proj ->
                if (proj is ProjectionChipModel.Projecting) {
                    val isCast = proj.receiver == ProjectionChipModel.Receiver.CastToOtherDevice
                    MagicBarHub.upsertPersistent(
                        MagicBarItem(
                            id = "sys_projection",
                            category = if (isCast) MagicBarCategory.Cast else MagicBarCategory.ScreenRecord,
                            title =
                                text(
                                    if (isCast) R.string.henshin_mb_casting
                                    else R.string.henshin_mb_sharing
                                ),
                            subtitle =
                                notifications.appName(
                                    proj.projectionState.hostPackage,
                                    ActivityManager.getCurrentUser(),
                                ),
                            packageName = proj.projectionState.hostPackage,
                            accent = if (isCast) MagicBarAccent.Cyan else MagicBarAccent.Red,
                            updatedAtMs = SystemClock.elapsedRealtime(),
                        )
                    )
                } else {
                    MagicBarHub.removePersistent("sys_projection")
                }
            }
        }

        // Notifications that their apps keep up to date: deliveries, trips, matches, downloads.
        scope.launch {
            activeNotificationsInteractor.promotedOngoingNotifications.collect { active ->
                val shown =
                    active
                        .filter { it.callType == CallType.None && it.packageName !in CLOCK_PACKAGES }
                        .mapNotNull { model ->
                            commonNotifCollection.getEntry(model.key)?.let {
                                notifications.live(model, it)
                            }
                        }
                        .take(MAX_LIVE)
                val ids = shown.map { it.item.id }.toSet()
                for (id in liveIds - ids) {
                    notifications.forget(id)
                    pendingIntents.remove(id)
                    MagicBarHub.removePersistent(id)
                }
                liveIds = ids
                for (live in shown) {
                    live.intent?.let { pendingIntents[live.item.id] = it }
                    MagicBarHub.upsertPersistent(live.item, live.asset)
                }
            }
        }

        // Media entries
        scope.launch {
            mediaDataRepository.mediaEntries.collect { entries ->
                val activeEntry =
                    entries.entries.firstOrNull { it.value.active && it.value.isPlaying == true }
                        ?: entries.entries.firstOrNull { it.value.active }
                if (activeEntry == null) {
                    mediaControllers.clear()
                    pendingIntents.remove(ID_MEDIA)
                    packageMap.remove(ID_MEDIA)
                    MagicBarHub.removePersistent(ID_MEDIA)
                    return@collect
                }
                val (key, data) = activeEntry
                data.token?.let { tok ->
                    mediaControllers[key] = MediaController(context, tok)
                }
                data.clickIntent?.let { pendingIntents[ID_MEDIA] = it }
                packageMap[ID_MEDIA] = data.packageName
                val playing = data.isPlaying == true
                val (art, tint) = mediaArt(data.artwork)
                val (posMs, durMs) = mediaPosition(key)
                MagicBarHub.upsertPersistent(
                    MagicBarItem(
                        id = ID_MEDIA,
                        category = MagicBarCategory.Media,
                        title = data.song?.toString()?.takeIf { it.isNotBlank() } ?: data.app ?: "Media",
                        subtitle = data.artist?.toString().orEmpty(),
                        packageName = data.packageName,
                        isPlaying = playing,
                        positionMs = posMs,
                        durationMs = durMs,
                        progress = if (durMs > 0L) posMs.toFloat() / durMs else null,
                        mediaKey = key,
                        accent = MagicBarAccent.Cyan,
                        tintArgb = tint,
                        appName = data.app.orEmpty(),
                        primaryAction =
                            MagicBarAction(
                                MagicBarActionKind.MediaPrev,
                                text(R.string.controls_media_button_prev),
                            ),
                        secondaryAction =
                            MagicBarAction(
                                MagicBarActionKind.MediaPlayPause,
                                text(
                                    if (playing) R.string.controls_media_button_pause
                                    else R.string.controls_media_button_play
                                ),
                                isPrimary = true,
                            ),
                        tertiaryAction = MagicBarAction(MagicBarActionKind.MediaNext, text(R.string.controls_media_button_next)),
                        updatedAtMs = SystemClock.elapsedRealtime(),
                    ),
                    asset = MagicBarAsset(artwork = art, contentIntent = data.clickIntent),
                )
            }
        }

        // Clock app: Timer & Stopwatch, parsing Android 17 Notification.MetricStyle extras.
        scope.launch {
            activeNotificationsInteractor.allRepresentativeNotifications.collect { all ->
                val clock =
                    all.values.firstOrNull { n ->
                        n.packageName in CLOCK_PACKAGES &&
                            (n.isOngoingEvent || n.isForegroundService) &&
                            !n.isRowDismissed
                    }
                if (clock == null) {
                    pendingIntents.remove("sys_clock")
                    packageMap.remove("sys_clock")
                    MagicBarHub.removePersistent("sys_clock")
                    return@collect
                }
                val nowWall = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()
                val entry = commonNotifCollection.getEntry(clock.key)
                val extras = entry?.sbn?.notification?.extras
                var pausedMs = -1L
                var targetWallMs = 0L
                var countDown = false
                var metricLabel = ""
                val metrics = extras?.getParcelableArrayList("android.metrics", Bundle::class.java)
                if (metrics != null) {
                    for (metric in metrics) {
                        val valueBundle = metric.getBundle("value") ?: continue
                        if (valueBundle.containsKey("pausedDuration")) {
                            pausedMs = valueBundle.getLong("pausedDuration").coerceAtLeast(0L)
                            countDown = valueBundle.getBoolean("countDown", true)
                            metricLabel = metric.getString("label").orEmpty()
                            break
                        }
                        val zeroElapsed = valueBundle.getLong("zeroElapsedRealtime", 0L)
                        val zeroTime =
                            if (zeroElapsed > 0L) zeroElapsed + nowWall - nowElapsed
                            else valueBundle.getLong("zeroTime", 0L)
                        if (zeroTime > 0L) {
                            targetWallMs = zeroTime
                            countDown = valueBundle.getBoolean("countDown", true)
                            metricLabel = metric.getString("label").orEmpty()
                            break
                        }
                    }
                }
                if (targetWallMs <= 0L && pausedMs < 0L) {
                    if (clock.whenTime <= 0L) {
                        pendingIntents.remove("sys_clock")
                        packageMap.remove("sys_clock")
                        MagicBarHub.removePersistent("sys_clock")
                        return@collect
                    }
                    targetWallMs = clock.whenTime
                    countDown =
                        extras?.getBoolean(
                            Notification.EXTRA_CHRONOMETER_COUNT_DOWN,
                            clock.whenTime > nowWall,
                        ) ?: (clock.whenTime > nowWall)
                }
                val isPaused = pausedMs >= 0L
                val base = if (isPaused) 0L else nowElapsed + (targetWallMs - nowWall)
                val actions = entry?.let { notifications.actions("sys_clock", it) }.orEmpty()
                clock.contentIntent?.let { pendingIntents["sys_clock"] = it }
                packageMap["sys_clock"] = clock.packageName
                MagicBarHub.upsertPersistent(
                    MagicBarItem(
                        id = "sys_clock",
                        category = MagicBarCategory.Timer,
                        title =
                            text(
                                if (countDown) R.string.henshin_mb_timer
                                else R.string.henshin_mb_stopwatch
                            ),
                        subtitle =
                            if (isPaused) text(R.string.henshin_mb_paused)
                            else metricLabel.ifEmpty { clock.appName },
                        compactText = if (isPaused) MagicBarFormat.formatClock(pausedMs) else "",
                        appName = clock.appName,
                        packageName = clock.packageName,
                        isChronometer = !isPaused,
                        chronometerBaseMs = base,
                        isCountDown = countDown,
                        accent = MagicBarAccent.Amber,
                        primaryAction =
                            actions.getOrNull(0)
                                ?: MagicBarAction(
                                    MagicBarActionKind.OpenApp,
                                    text(R.string.henshin_mb_open_clock),
                                ),
                        secondaryAction = actions.getOrNull(1),
                        tertiaryAction = actions.getOrNull(2),
                        updatedAtMs = SystemClock.elapsedRealtime(),
                    )
                )
            }
        }
    }

    /** The cover of a song and the color that stands for it. Both are kept until it changes. */
    private suspend fun mediaArt(icon: Icon?): Pair<Bitmap?, Int?> {
        mediaArt?.let { (last, result) -> if (last === icon) return result }
        val result =
            withContext(bgDispatcher) {
                val cover = icon?.let { notifications.bitmap(it, COVER_DP) }
                cover to cover?.let { notifications.color(it) }
            }
        mediaArt = icon to result
        return result
    }

    private fun currentBatteryLevel(): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (level >= 0 && scale > 0) (level * 100) / scale else 0
    }

    private fun scheduleExpiryCheck() {
        expiryRunnable?.let { mainHandler.removeCallbacks(it) }
        val nextExpiry = MagicBarHub.pruneExpired() ?: return
        val delayMs = (nextExpiry - SystemClock.elapsedRealtime()).coerceAtLeast(100L)
        val r = Runnable { scheduleExpiryCheck() }
        expiryRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    override fun perform(item: MagicBarItem, action: MagicBarAction) {
        when (action.kind) {
            MagicBarActionKind.TurnOffHotspot -> hotspotController.setHotspotEnabled(false)
            MagicBarActionKind.TurnOffFlashlight -> flashlightController.setFlashlight(false)
            MagicBarActionKind.FlashlightDim -> {
                if (item.flashMaxLevel > 1) {
                    flashlightInteractor.setLevel((item.flashLevel - 1).coerceAtLeast(1))
                }
            }
            MagicBarActionKind.FlashlightBrighten -> {
                if (item.flashMaxLevel > 1) {
                    flashlightInteractor.setLevel((item.flashLevel + 1).coerceAtMost(item.flashMaxLevel))
                }
            }
            MagicBarActionKind.TurnOffDnd ->
                zenModeController.setZen(Settings.Global.ZEN_MODE_OFF, null, "HenshinMagicBar")
            MagicBarActionKind.TurnOffBatterySaver -> batteryController.setPowerSaveMode(false)
            MagicBarActionKind.TurnOffDataSaver -> dataSaverController.setDataSaverEnabled(false)
            MagicBarActionKind.StopScreenRecord -> {
                screenRecordChipInteractor.stopRecording()
                MagicBarHub.setExpanded(false)
            }
            MagicBarActionKind.StopCast -> {
                val dev = castController.castDevices.firstOrNull { it.id == item.castDeviceId }
                if (dev != null) castController.stopCasting(dev, StopReason.STOP_PRIVACY_CHIP)
            }
            MagicBarActionKind.OpenVpnSettings -> startSettings(Settings.ACTION_VPN_SETTINGS)
            MagicBarActionKind.OpenAlarmApp -> startSettings(AlarmClock.ACTION_SHOW_ALARMS)
            MagicBarActionKind.OpenBluetoothSettings -> startSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            MagicBarActionKind.MediaPrev ->
                item.mediaKey?.let { mediaControllers[it]?.transportControls?.skipToPrevious() }
            MagicBarActionKind.MediaNext ->
                item.mediaKey?.let { mediaControllers[it]?.transportControls?.skipToNext() }
            MagicBarActionKind.MediaPlayPause ->
                item.mediaKey?.let { key ->
                    val tc = mediaControllers[key]?.transportControls ?: return
                    if (item.isPlaying) tc.pause() else tc.play()
                }
            MagicBarActionKind.EndCall,
            MagicBarActionKind.Notification -> notifications.perform(item.id, action.slot)
            MagicBarActionKind.OpenApp -> openItem(item)
        }
    }

    override fun seekMedia(mediaKey: String, positionMs: Long) {
        mediaControllers[mediaKey]?.transportControls?.seekTo(positionMs)
    }

    override fun openItem(item: MagicBarItem) {
        val pi = pendingIntents[item.id]
        if (pi != null) {
            try {
                activityStarter.postStartActivityDismissingKeyguard(pi)
                return
            } catch (_: Throwable) {}
        }
        val pkg = item.packageName ?: packageMap[item.id]
        if (pkg != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                activityStarter.postStartActivityDismissingKeyguard(launch, 0)
                return
            }
        }
        when (item.category) {
            MagicBarCategory.Hotspot -> startSettings("android.settings.TETHER_SETTINGS")
            MagicBarCategory.Dnd -> startSettings(Settings.ACTION_ZEN_MODE_SETTINGS)
            MagicBarCategory.BatterySaver,
            MagicBarCategory.Charging -> startSettings(Intent.ACTION_POWER_USAGE_SUMMARY)
            MagicBarCategory.DataSaver -> startSettings(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS)
            MagicBarCategory.Vpn -> startSettings(Settings.ACTION_VPN_SETTINGS)
            MagicBarCategory.Bluetooth -> startSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            MagicBarCategory.Alarm -> startSettings(AlarmClock.ACTION_SHOW_ALARMS)
            else -> Unit
        }
    }

    private fun startSettings(action: String) {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activityStarter.postStartActivityDismissingKeyguard(intent, 0)
        MagicBarHub.setExpanded(false)
    }
}

private val CLOCK_PACKAGES =
    setOf(
        // Clock from GApps.
        "com.google.android.deskclock",
        // Clock bundled with LineageOS / AOSP.
        "com.android.deskclock",
    )

private const val ID_MEDIA = "sys_media"
private const val COVER_DP = 60
/** How many live notifications can be there at once, next to what the system shows itself. */
private const val MAX_LIVE = 3
