/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.policy.ConfigurationController
import javax.inject.Inject

/** Makes the wallpaper darker in dark mode, if the user wants that in Settings. */
@SysUISingleton
class WallpaperDimStartable
@Inject
constructor(
    @Application private val context: Context,
    @Background private val background: Handler,
    private val configuration: ConfigurationController,
) : CoreStartable, ConfigurationController.ConfigurationListener {
    private var amount = -1f

    override fun start() {
        configuration.addCallback(this)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(SETTING),
            false,
            object : ContentObserver(background) {
                override fun onChange(selfChange: Boolean) = update()
            },
            UserHandle.USER_ALL,
        )
        background.post(::update)
    }

    override fun onUiModeChanged() {
        background.post(::update)
    }

    private fun update() {
        val isWanted =
            Settings.Secure.getIntForUser(
                context.contentResolver,
                SETTING,
                0,
                UserHandle.USER_CURRENT,
            ) != 0
        val next = if (isWanted && context.resources.configuration.isNightModeActive) DIM else 0f
        if (next == amount) return
        amount = next
        context.getSystemService(WallpaperManager::class.java)?.setWallpaperDimAmount(next)
    }

    private companion object {
        const val SETTING = "henshin_wallpaper_dim"
        const val DIM = .35f
    }
}
