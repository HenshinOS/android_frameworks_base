/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.wm;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.WindowManagerPolicyConstants.PointerEventListener;
import com.android.internal.util.ScreenshotHelper;

/**
 * Multi-device three-finger downward swipe screenshot listener.
 *
 * Controlled live by Settings.System "henshin_three_finger_screenshot" and
 * "henshin_three_finger_screenshot_landscape". Works independently of SystemUI transient gesture
 * flags.
 */
final class HenshinThreeFingerScreenshotListener implements PointerEventListener {

    private static final String SETTING_ENABLED = "henshin_three_finger_screenshot";
    private static final String SETTING_ALLOW_LANDSCAPE =
            "henshin_three_finger_screenshot_landscape";

    private static final float MIN_SWIPE_DP = 135f;
    private static final long MAX_SWIPE_MS = 850L;
    private static final long COOLDOWN_MS = 1200L;

    private final Context mContext;
    private final Handler mHandler;
    private final DisplayContent mDisplayContent;
    private final ScreenshotHelper mScreenshotHelper;
    private final float mMinSwipePx;

    private volatile boolean mEnabled;
    private volatile boolean mAllowLandscape = true;

    private final SparseArray<Float> mStartX = new SparseArray<>(3);
    private final SparseArray<Float> mStartY = new SparseArray<>(3);
    private long mGestureStartMs;
    private boolean mGestureActive;
    private boolean mFired;
    private long mLastShotMs;

    HenshinThreeFingerScreenshotListener(
            Context context, Handler handler, DisplayContent displayContent) {
        mContext = context;
        mHandler = handler;
        mDisplayContent = displayContent;
        mScreenshotHelper = new ScreenshotHelper(context);
        mMinSwipePx = MIN_SWIPE_DP * context.getResources().getDisplayMetrics().density;

        final ContentResolver cr = context.getContentResolver();
        final ContentObserver observer =
                new ContentObserver(handler) {
                    @Override
                    public void onChange(boolean selfChange, Uri uri) {
                        updateSettings();
                    }
                };
        cr.registerContentObserver(
                Settings.System.getUriFor(SETTING_ENABLED), false, observer, UserHandle.USER_ALL);
        cr.registerContentObserver(
                Settings.System.getUriFor(SETTING_ALLOW_LANDSCAPE),
                false,
                observer,
                UserHandle.USER_ALL);
        updateSettings();
    }

    private void updateSettings() {
        final ContentResolver cr = mContext.getContentResolver();
        mEnabled =
                Settings.System.getIntForUser(cr, SETTING_ENABLED, 0, UserHandle.USER_CURRENT) == 1;
        mAllowLandscape =
                Settings.System.getIntForUser(
                                cr, SETTING_ALLOW_LANDSCAPE, 1, UserHandle.USER_CURRENT)
                        == 1;
    }

    @Override
    public void onPointerEvent(MotionEvent event) {
        if (!mEnabled || !mDisplayContent.isDefaultDisplay) {
            return;
        }
        if (!mAllowLandscape
                && mContext.getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE) {
            return;
        }

        final int action = event.getActionMasked();
        final int count = event.getPointerCount();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                reset();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (count == 3 && !mFired) {
                    mStartX.clear();
                    mStartY.clear();
                    for (int i = 0; i < 3; i++) {
                        final int id = event.getPointerId(i);
                        mStartX.put(id, event.getX(i));
                        mStartY.put(id, event.getY(i));
                    }
                    mGestureStartMs = SystemClock.uptimeMillis();
                    mGestureActive = true;
                } else if (count > 3) {
                    reset();
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (!mGestureActive || mFired || count != 3) {
                    return;
                }
                final long now = SystemClock.uptimeMillis();
                if (now - mGestureStartMs > MAX_SWIPE_MS) {
                    reset();
                    return;
                }
                if (now - mLastShotMs < COOLDOWN_MS) {
                    return;
                }
                float totalDy = 0f;
                for (int i = 0; i < 3; i++) {
                    final int id = event.getPointerId(i);
                    final Float sx = mStartX.get(id);
                    final Float sy = mStartY.get(id);
                    if (sx == null || sy == null) {
                        reset();
                        return;
                    }
                    final float dy = event.getY(i) - sy;
                    final float dx = Math.abs(event.getX(i) - sx);
                    if (dy < 0 || dx > Math.max(dy * 0.85f, mMinSwipePx * 0.45f)) {
                        return;
                    }
                    totalDy += dy;
                }
                if (totalDy / 3f >= mMinSwipePx) {
                    mFired = true;
                    mLastShotMs = now;
                    mGestureActive = false;
                    mHandler.post(
                            () ->
                                    mScreenshotHelper.takeScreenshot(
                                            WindowManager.TAKE_SCREENSHOT_FULLSCREEN,
                                            WindowManager.ScreenshotSource.SCREENSHOT_KEY_OTHER,
                                            mHandler,
                                            null));
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                reset();
                break;
            default:
                break;
        }
    }

    private void reset() {
        mGestureActive = false;
        mFired = false;
        mStartX.clear();
        mStartY.clear();
    }
}
