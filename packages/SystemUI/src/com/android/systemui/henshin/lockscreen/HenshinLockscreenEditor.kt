/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.lockscreen

import android.content.Context
import android.content.Intent
import com.android.systemui.henshin.glass.HenshinCards

/** The app in which the user makes lock screens. */
object HenshinLockscreenEditor {
    private const val PACKAGE = "com.henshin.lockscreen.editor"
    private const val ACTION = "com.henshin.lockscreen.action.EDIT"

    /** Null without the app or with the look of Android, which has the wallpaper picker for this. */
    fun intent(context: Context): Intent? =
        Intent(ACTION)
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .takeIf { HenshinCards.isOn }
            ?.takeIf { it.resolveActivity(context.packageManager) != null }

    fun isThere(context: Context) = intent(context) != null
}
