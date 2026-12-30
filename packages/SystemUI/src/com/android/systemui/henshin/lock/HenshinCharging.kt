/*
 * SPDX-FileCopyrightText: HenshinOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.henshin.lock

import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.ImageSpan
import com.android.settingslib.fuelgauge.BatteryStatus
import com.android.systemui.henshin.glass.HenshinCards
import com.android.systemui.res.R
import java.text.NumberFormat
import kotlin.math.roundToInt

/** What the lock screen says while the phone is charged. */
object HenshinCharging {
    @JvmStatic
    fun text(
        context: Context,
        level: Int,
        isFull: Boolean,
        speed: Int,
        /** How long it takes until the battery is full in milliseconds, or 0 if nobody knows. */
        remaining: Long,
    ): String {
        if (isFull) return context.getString(R.string.henshin_lock_charged)
        val name =
            when (speed) {
                BatteryStatus.CHARGING_FAST -> R.string.henshin_lock_charging_fast
                BatteryStatus.CHARGING_SLOWLY -> R.string.henshin_lock_charging_slowly
                else -> R.string.henshin_lock_charging
            }
        val state = context.getString(name, NumberFormat.getPercentInstance().format(level / 100f))
        if (remaining <= 0) return state
        val time = Formatter.formatShortElapsedTimeRoundingUpToMinutes(context, remaining)
        return context.getString(R.string.henshin_lock_charging_time, state, time)
    }

    @JvmStatic
    fun withBolt(context: Context, text: String, color: ColorStateList): CharSequence {
        if (!HenshinCards.isOn) return text
        val bolt = context.getDrawable(R.drawable.ic_henshin_bolt)?.mutate() ?: return text
        val size = (14 * context.resources.displayMetrics.scaledDensity).roundToInt()
        bolt.setBounds(0, 0, size, size)
        bolt.setTintList(color)
        return SpannableStringBuilder(" ")
            .apply {
                setSpan(
                    ImageSpan(bolt, ImageSpan.ALIGN_CENTER),
                    0,
                    1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            .append(" ")
            .append(text)
    }
}
