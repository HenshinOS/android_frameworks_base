/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.henshin.magicbar

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.util.Log
import android.util.LruCache
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.promoted.shared.model.PromotedNotificationContentModel
import com.android.systemui.statusbar.notification.promoted.shared.model.PromotedNotificationContentModel.Style
import com.android.systemui.statusbar.notification.shared.ActiveNotificationModel
import com.android.systemui.statusbar.policy.KeyguardStateController
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Makes items of the Magic Bar out of notifications, with the pictures, colors and buttons that
 * their apps gave them.
 */
internal class LiveNotifications(
    private val context: Context,
    private val activityStarter: ActivityStarter,
    private val keyguard: KeyguardStateController,
) {
    class Live(val item: MagicBarItem, val asset: MagicBarAsset, val intent: PendingIntent?)

    class Call(val name: String?, val actions: List<MagicBarAction>, val asset: MagicBarAsset)

    private class Button(val intent: PendingIntent, val needsUnlock: Boolean)

    private val buttons = ConcurrentHashMap<String, List<Button>>()
    private val appIcons = LruCache<String, Bitmap>(16)

    fun live(model: ActiveNotificationModel, entry: NotificationEntry): Live? {
        val content = model.promotedContent?.privateVersion ?: return null
        if (content.style == Style.Ineligible) return null
        val id = "live_${model.key}"
        val time = content.time as? PromotedNotificationContentModel.When.Chronometer
        val isTimer = time?.isCountDown == true
        val old = content.oldProgress?.takeIf { it.max > 0 && !it.isIndeterminate }
        val new = content.newProgress?.takeIf { it.progressMax > 0 }
        val notification = entry.sbn.notification
        val appIcon = appIcon(model.packageName, entry.sbn.user)
        val item =
            MagicBarItem(
                id = id,
                category = if (isTimer) MagicBarCategory.Timer else MagicBarCategory.LiveUpdate,
                title = content.title?.toString()?.takeIf { it.isNotBlank() } ?: model.appName,
                subtitle = content.text?.toString()?.takeIf { it.isNotBlank() } ?: model.appName,
                badgeText = content.shortCriticalText ?: notification.shortCriticalText.orEmpty(),
                progress =
                    new?.let { it.progress.toFloat() / it.progressMax }
                        ?: old?.let { it.progress.toFloat() / it.max },
                track =
                    new?.let { progress ->
                        MagicBarTrack.of(
                            progress.segments.map { it.length to it.color.orNone() },
                            progress.points.map { it.position to it.color.orNone() },
                        )
                    },
                isChronometer = time != null,
                chronometerBaseMs = time?.elapsedRealtimeMillis ?: 0L,
                isCountDown = isTimer,
                accent = if (isTimer) MagicBarAccent.Amber else MagicBarAccent.Cyan,
                tintArgb = notification.color.orNone() ?: appIcon?.let { color(it) },
                packageName = model.packageName,
                appName = model.appName,
                isSensitive = isSensitive(entry),
                notificationKey = model.key,
                // The order is the one they came in, and an update does not change it.
                updatedAtMs = -model.whenTime,
            )
        val shown = actions(id, entry)
        return Live(
            item.copy(
                primaryAction = shown.getOrNull(0),
                secondaryAction = shown.getOrNull(1),
                tertiaryAction = shown.getOrNull(2),
            ),
            MagicBarAsset(
                artwork = notification.getLargeIcon()?.let { bitmap(it, PICTURE_DP) },
                contentIntent = model.contentIntent,
                appIcon = appIcon,
            ),
            model.contentIntent,
        )
    }

    /** Who is called, with the buttons of the call and one that ends it. */
    fun call(entry: NotificationEntry, appName: String): Call {
        val notification = entry.sbn.notification
        val extras = notification.extras
        val person = extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        val name =
            person?.name?.toString()?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf {
                    it.isNotBlank() && it != appName
                }
        val hangUp =
            extras.getParcelable(Notification.EXTRA_HANG_UP_INTENT, PendingIntent::class.java)
        val own = actions(ID_CALL, entry, max = if (hangUp != null) 2 else 3, except = hangUp)
        val end =
            hangUp?.let {
                val slot = own.size
                buttons.merge(ID_CALL, listOf(Button(it, needsUnlock = false))) { a, b -> a + b }
                MagicBarAction(
                    MagicBarActionKind.EndCall,
                    context.getString(R.string.henshin_mb_end_call),
                    isDestructive = true,
                    slot = slot,
                )
            }
        val picture = (person?.icon ?: notification.getLargeIcon())?.let { bitmap(it, PICTURE_DP) }
        return Call(name, own + listOfNotNull(end), MagicBarAsset(artwork = picture))
    }

    /** The first [max] buttons of the notification that do not need the keyboard. */
    fun actions(
        id: String,
        entry: NotificationEntry,
        max: Int = 3,
        except: PendingIntent? = null,
    ): List<MagicBarAction> {
        val shown =
            entry.sbn.notification.actions
                .orEmpty()
                .filter {
                    it.actionIntent != null &&
                        it.actionIntent != except &&
                        it.remoteInputs.isNullOrEmpty() &&
                        !it.title.isNullOrBlank()
                }
                .take(max)
        buttons[id] = shown.map { Button(it.actionIntent, it.isAuthenticationRequired) }
        return shown.mapIndexed { i, action ->
            MagicBarAction(MagicBarActionKind.Notification, action.title.toString(), slot = i)
        }
    }

    fun forget(id: String) {
        buttons.remove(id)
    }

    fun perform(id: String, slot: Int) {
        val button = buttons[id]?.getOrNull(slot) ?: return
        when {
            button.intent.isActivity -> {
                MagicBarHub.setExpanded(false)
                activityStarter.postStartActivityDismissingKeyguard(button.intent)
            }
            button.needsUnlock && keyguard.isShowing ->
                activityStarter.dismissKeyguardThenExecute(
                    {
                        send(button.intent)
                        false
                    },
                    null,
                    /* afterKeyguardGone= */ false,
                )
            else -> send(button.intent)
        }
    }

    private fun send(intent: PendingIntent) {
        val options =
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
        try {
            intent.send(options.toBundle())
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "The button of a notification is no longer valid", e)
        }
    }

    /** Whether the lock screen has to hide the content of [entry] if it hides any. */
    fun isSensitive(entry: NotificationEntry): Boolean {
        val channel = entry.ranking.lockscreenVisibilityOverride
        val visibility =
            if (channel != NO_OVERRIDE) channel
            else entry.sbn.notification.visibility
        return visibility != Notification.VISIBILITY_PUBLIC
    }

    fun appName(packageName: String, userId: Int): String =
        try {
            val manager = context.packageManager
            manager.getApplicationInfoAsUser(packageName, 0, userId).loadLabel(manager).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }

    private fun appIcon(packageName: String, user: UserHandle): Bitmap? {
        val owner = if (user.identifier < 0) UserHandle.SYSTEM else user
        val key = "${owner.identifier}:$packageName"
        appIcons[key]?.let {
            return it
        }
        val icon =
            try {
                context.createContextAsUser(owner, 0).packageManager.getApplicationIcon(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            }
        return draw(icon, PICTURE_DP, isFilled = true).also { appIcons.put(key, it) }
    }

    /** [icon] as a picture that is no larger than it is shown, or null if it cannot be loaded. */
    fun bitmap(icon: Icon, sizeDp: Int): Bitmap? =
        try {
            icon.loadDrawable(context)?.let { draw(it, sizeDp, isFilled = false) }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The picture of a notification cannot be loaded", e)
            null
        }

    private fun draw(drawable: Drawable, sizeDp: Int, isFilled: Boolean): Bitmap {
        val size = (sizeDp * context.resources.displayMetrics.density).roundToInt()
        val width = drawable.intrinsicWidth
        val height = drawable.intrinsicHeight
        if (drawable is BitmapDrawable && maxOf(width, height) <= size) {
            drawable.bitmap
                ?.takeIf { it.config != Bitmap.Config.HARDWARE }
                ?.let {
                    return it
                }
        }
        // The shorter side fills the square, as the view cuts the longer one.
        val shorter = minOf(width, height)
        val scale = if (shorter > 0 && !isFilled) size.toFloat() / shorter else 0f
        val w = if (scale > 0f) (width * scale).roundToInt().coerceAtMost(size * 2) else size
        val h = if (scale > 0f) (height * scale).roundToInt().coerceAtMost(size * 2) else size
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (isFilled && drawable is AdaptiveIconDrawable) {
            // Without the mask of the launcher, as each place here has corners of its own.
            val canvas = Canvas(result)
            val outside = (size * ADAPTIVE_INSET).roundToInt()
            for (layer in listOfNotNull(drawable.background, drawable.foreground)) {
                layer.setBounds(-outside, -outside, size + outside, size + outside)
                layer.draw(canvas)
            }
            return result
        }
        drawable.setBounds(0, 0, w, h)
        drawable.draw(Canvas(result))
        return result
    }

    /** The color that stands for [bitmap], or null if it is close to gray. */
    fun color(bitmap: Bitmap): Int? {
        val small = Bitmap.createScaledBitmap(bitmap, SAMPLES, SAMPLES, true)
        val pixels = IntArray(SAMPLES * SAMPLES)
        small.getPixels(pixels, 0, SAMPLES, 0, 0, SAMPLES, SAMPLES)
        return MagicBarColors.pick(pixels)
    }

    private fun Int.orNone(): Int? =
        takeIf { it != Notification.COLOR_DEFAULT && Color.alpha(it) != 0 }

    private companion object {
        const val TAG = "HenshinLive"
        const val ID_CALL = "sys_call"
        const val PICTURE_DP = 60
        const val SAMPLES = 24
        /** What an adaptive icon has around the part that is seen, for each of its sides. */
        val ADAPTIVE_INSET =
            AdaptiveIconDrawable.getExtraInsetFraction()
        /** NotificationListenerService.Ranking.VISIBILITY_NO_OVERRIDE. */
        const val NO_OVERRIDE = -1000
    }
}
