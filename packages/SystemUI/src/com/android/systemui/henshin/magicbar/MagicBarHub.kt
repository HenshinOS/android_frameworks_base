/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.app.PendingIntent
import android.graphics.Bitmap
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Visual bitmaps & intents kept separate from pure-Kotlin [MagicBarItem] for testability. */
data class MagicBarAsset(
    val artwork: Bitmap? = null,
    val contentIntent: PendingIntent? = null,
    /** The icon of the app that a live notification comes from. */
    val appIcon: Bitmap? = null,
)

/** Action handler installed by [MagicBarStartable] so Compose cards trigger real controls. */
interface MagicBarActionHandler {
    fun perform(item: MagicBarItem, action: MagicBarAction)
    fun openItem(item: MagicBarItem)
    fun seekMedia(mediaKey: String, positionMs: Long) {}
}

/**
 * Process-wide state hub shared across Dynamic Island, StatusBar left pill, Notification Shade,
 * Lockscreen Now Bar, and SystemEventCoordinator (to suppress AOSP's BatteryEvent chip).
 */
object MagicBarHub {
    private val lock = Any()
    private val persistentItems = LinkedHashMap<String, MagicBarItem>()
    private val transientItems = LinkedHashMap<String, MagicBarItem>()
    private val assetMap = ConcurrentHashMap<String, MagicBarAsset>()

    private var currentSettings = MagicBarSettings.Default
    /** The item that was chosen, or null for the one that matters most. */
    private var selectedId: String? = null
    private var selectedBefore: String? = null
    /** The item that the open card shows. The card closes with it. */
    private var expandedId: String? = null
    private var arrivedId: String? = null
    private var arrivedAtMs = 0L
    private var hidesDetails = false
    private var expanded = false
    private var landscape = false
    private var fullscreen = false
    private var foregroundPackage = ""
    private var absorbPulseToken = 0L
    private var shadeExpanded = false
    private var assetsDirty = false

    private val _uiState = MutableStateFlow(MagicBarUiState())
    val uiState: StateFlow<MagicBarUiState> = _uiState.asStateFlow()

    /** Whether the screen is off, or dark with only the time and a few icons on it. */
    internal val isDozing = MutableStateFlow(false)

    private val _assets = MutableStateFlow<Map<String, MagicBarAsset>>(emptyMap())
    val assets: StateFlow<Map<String, MagicBarAsset>> = _assets.asStateFlow()

    private val _islandWidth = MutableStateFlow(0)

    /** The width of the island in pixels while it is not expanded, or 0 if there is none. */
    val islandWidth: StateFlow<Int> = _islandWidth.asStateFlow()

    fun updateIslandWidth(widthPx: Int) {
        _islandWidth.value = widthPx
    }

    @Volatile
    var actionHandler: MagicBarActionHandler? = null

    /** Called by SystemEventCoordinator to avoid showing AOSP's green battery chip alongside us. */
    @JvmStatic
    fun shouldSuppressAospBatteryEvent(): Boolean =
        currentSettings.shouldSuppressAospBatteryEvent()

    fun updateSettings(settings: MagicBarSettings) {
        synchronized(lock) {
            currentSettings = settings
            if (!settings.mode.isEnabled) {
                expanded = false
                selectedId = null
            }
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun updateEnvironment(isLandscape: Boolean, isFullscreen: Boolean) {
        synchronized(lock) {
            if (landscape == isLandscape && fullscreen == isFullscreen) return
            landscape = isLandscape
            fullscreen = isFullscreen
            if (isLandscape && isFullscreen && currentSettings.hideInLandscape) {
                expanded = false
            }
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun updateShadeExpanded(value: Boolean) {
        synchronized(lock) {
            if (shadeExpanded == value) return
            shadeExpanded = value
            // The panel has a card of its own.
            if (value) expanded = false
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    /** Keeps the content of private notifications off the lock screen. */
    fun updateLockscreen(isShowing: Boolean, hidesDetails: Boolean) {
        synchronized(lock) {
            if (isShowing) {
                expanded = false
                // The next look at the phone starts with what matters most.
                selectedId = null
            }
            this.hidesDetails = isShowing && hidesDetails
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    /**
     * Tracks the current foreground app package so app-owned activities (e.g. Spotify, Clock)
     * stay hidden while inside that app and animate into Magic Bar the moment the user exits to Home.
     */
    fun updateForegroundPackage(pkg: String) {
        synchronized(lock) {
            if (pkg == foregroundPackage) return
            val prevPkg = foregroundPackage
            foregroundPackage = pkg
            val now = SystemClock.elapsedRealtime()
            val resolved =
                MagicBarQueue.resolve(
                    persistentItems.values,
                    transientItems.values,
                    currentSettings,
                    now,
                    foregroundPackage,
                )
            if (prevPkg.isNotEmpty()) {
                val absorbed = resolved.firstOrNull { it.packageName == prevPkg }
                if (absorbed != null && !expanded) {
                    selectedId = absorbed.id
                    absorbPulseToken = now
                    arrivedId = absorbed.id
                    arrivedAtMs = now
                }
            }
            publishLocked(nowMs = now)
        }
    }

    fun upsertPersistent(item: MagicBarItem, asset: MagicBarAsset? = null) {
        synchronized(lock) {
            val previous = persistentItems[item.id]
            if (previous == item && asset == null) return
            persistentItems[item.id] = item
            if (previous == null) {
                arrivedId = item.id
                arrivedAtMs = SystemClock.elapsedRealtime()
                // Something that matters more than the chosen item takes its place.
                val selected = selectedId?.let { persistentItems[it] }
                if (selected != null && item.category.priority < selected.category.priority) {
                    selectedId = null
                }
            }
            if (asset != null) {
                assetMap[item.id] = asset
                assetsDirty = true
            }
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun removePersistent(id: String) {
        synchronized(lock) {
            val removed = persistentItems.remove(id)
            if (removed != null) {
                if (selectedId == id && !transientItems.containsKey(id)) selectedId = null
                if (!transientItems.containsKey(id) && assetMap.remove(id) != null) {
                    assetsDirty = true
                }
                publishLocked(nowMs = SystemClock.elapsedRealtime())
            }
        }
    }

    fun pushTransient(item: MagicBarItem, durationMs: Long, asset: MagicBarAsset? = null) {
        val now = SystemClock.elapsedRealtime()
        val withExpiry =
            item.copy(
                isTransient = true,
                expiresAtMs = now + durationMs.coerceAtLeast(800L),
                updatedAtMs = now,
            )
        synchronized(lock) {
            transientItems[item.id] = withExpiry
            if (asset != null) {
                assetMap[item.id] = asset
                assetsDirty = true
            }
            // An open card stays with what it shows.
            if (!expanded) {
                if (selectedId != item.id) selectedBefore = selectedId
                selectedId = item.id
                arrivedId = item.id
                arrivedAtMs = now
            }
            publishLocked(nowMs = now)
        }
    }

    /** Updates live telemetry on an active transient item without extending its expiry. */
    fun updateTransientInPlace(item: MagicBarItem) {
        synchronized(lock) {
            val existing = transientItems[item.id] ?: return
            val updated =
                item.copy(
                    isTransient = true,
                    expiresAtMs = existing.expiresAtMs,
                    updatedAtMs = existing.updatedAtMs,
                )
            if (updated == existing) return
            transientItems[item.id] = updated
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun pruneExpired(nowMs: Long = SystemClock.elapsedRealtime()): Long? {
        synchronized(lock) {
            keepExpandedTransientLocked(nowMs)
            val expiredKeys = transientItems.values.filter { it.isExpired(nowMs) }.map { it.id }
            if (expiredKeys.isNotEmpty()) {
                for (k in expiredKeys) {
                    transientItems.remove(k)
                    if (!persistentItems.containsKey(k) && assetMap.remove(k) != null) {
                        assetsDirty = true
                    }
                    if (selectedId == k) {
                        selectedId = selectedBefore
                        selectedBefore = null
                    }
                }
                publishLocked(nowMs = nowMs)
            }
            return transientItems.values.minOfOrNull { it.expiresAtMs }
        }
    }

    fun setExpanded(value: Boolean) {
        synchronized(lock) {
            if (expanded == value) return
            expanded = value && _uiState.value.visibleItems.isNotEmpty()
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun toggleExpanded() {
        synchronized(lock) {
            val next = !expanded
            expanded = next && _uiState.value.visibleItems.isNotEmpty()
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun cycleNext(delta: Int = 1) {
        synchronized(lock) {
            val state = _uiState.value
            val items = state.visibleItems
            if (items.size <= 1) return
            selectLocked(items[Math.floorMod(state.activeIndex + delta, items.size)].id)
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    fun selectIndex(index: Int) {
        synchronized(lock) {
            val items = _uiState.value.visibleItems
            if (items.isEmpty()) return
            selectLocked(items[index.coerceIn(0, items.lastIndex)].id)
            publishLocked(nowMs = SystemClock.elapsedRealtime())
        }
    }

    private fun selectLocked(id: String) {
        selectedId = id
        if (expanded) expandedId = id
    }

    /** What is open in a card does not go away while it is read. */
    private fun keepExpandedTransientLocked(nowMs: Long) {
        val id = expandedId?.takeIf { expanded } ?: return
        val item = transientItems[id] ?: return
        if (item.expiresAtMs < nowMs + OPEN_TRANSIENT_MS) {
            transientItems[id] = item.copy(expiresAtMs = nowMs + OPEN_TRANSIENT_MS)
        }
    }

    fun seekMedia(item: MagicBarItem, positionMs: Long) {
        val key = item.mediaKey ?: return
        actionHandler?.seekMedia(key, positionMs)
        upsertPersistent(
            item.copy(
                positionMs = positionMs,
                progress =
                    if (item.durationMs > 0L) positionMs.toFloat() / item.durationMs else null,
            )
        )
    }

    fun performAction(item: MagicBarItem, action: MagicBarAction) {
        actionHandler?.perform(item, action)
    }

    fun openItem(item: MagicBarItem) {
        actionHandler?.openItem(item)
    }

    fun dismissCurrentTransient() {
        synchronized(lock) {
            val primary = _uiState.value.primaryItem ?: return
            if (primary.isTransient && transientItems.remove(primary.id) != null) {
                if (!persistentItems.containsKey(primary.id)) {
                    assetMap.remove(primary.id)
                }
                expanded = false
                publishLocked(nowMs = SystemClock.elapsedRealtime())
            } else {
                expanded = false
                publishLocked(nowMs = SystemClock.elapsedRealtime())
            }
        }
    }

    private fun publishLocked(nowMs: Long) {
        keepExpandedTransientLocked(nowMs)
        val resolved =
            MagicBarQueue.resolve(
                    persistentItems.values,
                    transientItems.values,
                    currentSettings,
                    nowMs,
                    foregroundPackage,
                )
                .map { if (hidesDetails) it.redacted() else it }
        var activeIndex = resolved.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        if (!expanded) {
            expandedId = null
        } else if (expandedId == null) {
            expandedId = resolved.getOrNull(activeIndex)?.id
        }
        if (expanded) {
            val shown = resolved.indexOfFirst { it.id == expandedId }
            if (shown < 0) {
                expanded = false
                expandedId = null
            } else {
                activeIndex = shown
            }
        }
        // Only emit a fresh asset map when artwork/intents actually changed, preventing
        // unnecessary Image recomposition & flicker on 1s media position ticks.
        if (assetsDirty) {
            _assets.value = HashMap(assetMap)
            assetsDirty = false
        }
        _uiState.value =
            MagicBarUiState(
                settings = currentSettings,
                items = resolved,
                activeIndex = activeIndex,
                isExpanded = expanded,
                isLandscape = landscape,
                isFullscreen = fullscreen,
                foregroundPackage = foregroundPackage,
                absorbPulseToken = absorbPulseToken,
                isShadeExpanded = shadeExpanded,
                arrivedId = arrivedId,
                arrivedAtMs = arrivedAtMs,
            )
    }

    private const val OPEN_TRANSIENT_MS = 1500L
}
