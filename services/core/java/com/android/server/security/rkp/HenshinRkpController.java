/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.security.rkp;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.provider.Settings;
import android.security.trickystore.CertProcessorService;
import android.security.trickystore.TrickyStoreService;
import android.util.Slog;

/**
 * Standalone coordinator for Duck RKP provisioning and the Keystore2
 * certificate post-processor fallback on HenshinOS.
 */
public final class HenshinRkpController {
    private static final String TAG = "HenshinRkpController";
    private static final String MASTER_KEY = "spoof_trickystore_enabled";
    private static final String SOURCE_KEY = "spoof_trickystore_keybox_source";
    private static final String DEFAULT_PROP = "ro.custom.spoof.trickystore";

    private static final Object sLock = new Object();
    private static volatile HenshinRkpController sInstance;

    private final Context mContext;
    private final ContentResolver mResolver;
    private final HandlerThread mThread;
    private final Handler mHandler;
    private final DuckRkpManager mDuckRkp;

    private HenshinRkpController(Context context) {
        mContext = context;
        mResolver = context.getContentResolver();
        mThread = new HandlerThread("HenshinRkp");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mDuckRkp = new DuckRkpManager(mContext, mHandler, this::onDuckRkpChanged);
        registerObservers();
        CertProcessorService.register();
        mHandler.post(() -> {
            mDuckRkp.onSettingsChanged(false);
            TrickyStoreService.getInstance().initialize();
        });
        Slog.i(TAG, "HenshinRkpController initialized");
    }

    public static void init(Context context) {
        synchronized (sLock) {
            if (sInstance == null) {
                sInstance = new HenshinRkpController(context);
            }
        }
    }

    public static HenshinRkpController getInstance() {
        return sInstance;
    }

    private void registerObservers() {
        final Uri masterUri = Settings.System.getUriFor(MASTER_KEY);
        final Uri duckUri = Settings.Secure.getUriFor(Settings.Secure.SPOOF_DUCK_RKP_ENABLED);
        final Uri keyboxUri = Settings.Secure.getUriFor(Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX);
        final Uri targetUri = Settings.Secure.getUriFor(Settings.Secure.SPOOF_TRICKYSTORE_TARGET);
        final Uri patchUri = Settings.Secure.getUriFor(Settings.Secure.SPOOF_TRICKYSTORE_PATCH);
        ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (masterUri.equals(uri)) {
                    mDuckRkp.onSettingsChanged(true);
                    TrickyStoreService.getInstance().refreshKeyBox();
                } else if (duckUri.equals(uri) || keyboxUri.equals(uri)) {
                    mDuckRkp.onSettingsChanged(false);
                    TrickyStoreService.getInstance().refreshKeyBox();
                } else if (targetUri.equals(uri)) {
                    TrickyStoreService.getInstance().refreshTargets();
                } else if (patchUri.equals(uri)) {
                    TrickyStoreService.getInstance().refreshPatchLevel();
                }
            }
        };
        mResolver.registerContentObserver(masterUri, false, observer, UserHandle.USER_SYSTEM);
        mResolver.registerContentObserver(duckUri, false, observer, UserHandle.USER_SYSTEM);
        mResolver.registerContentObserver(keyboxUri, false, observer, UserHandle.USER_SYSTEM);
        mResolver.registerContentObserver(targetUri, false, observer, UserHandle.USER_SYSTEM);
        mResolver.registerContentObserver(patchUri, false, observer, UserHandle.USER_SYSTEM);
    }

    private void onDuckRkpChanged() {
        mHandler.post(() -> TrickyStoreService.getInstance().refreshKeyBox());
    }

    private boolean isMasterEnabled() {
        final int def = SystemProperties.getBoolean(DEFAULT_PROP, true) ? 1 : 0;
        return Settings.System.getIntForUser(mResolver, MASTER_KEY, def,
                UserHandle.USER_SYSTEM) != 0;
    }

    private boolean isDuckRkpEnabled() {
        return Settings.Secure.getIntForUser(mResolver,
                Settings.Secure.SPOOF_DUCK_RKP_ENABLED, 0, UserHandle.USER_SYSTEM) != 0;
    }

    private boolean hasUserImportedKeybox() {
        String keybox = Settings.Secure.getStringForUser(mResolver,
                Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX, UserHandle.USER_SYSTEM);
        String source = Settings.Secure.getStringForUser(mResolver,
                SOURCE_KEY, UserHandle.USER_SYSTEM);
        return keybox != null && !keybox.isEmpty() && "user".equals(source);
    }

    public Bundle getState() {
        return mDuckRkp.getState();
    }

    public void setEnabled(boolean enabled) {
        mDuckRkp.setEnabled(enabled);
    }

    public void provision() {
        mDuckRkp.provision();
    }

    public void setImportedKeybox(String keybox) {
        mDuckRkp.setImportedKeybox(keybox);
    }

    public String getKeybox() {
        if (!isMasterEnabled()) return null;
        if (!hasUserImportedKeybox() && isDuckRkpEnabled()) {
            return mDuckRkp.getKeybox();
        }
        String stored = Settings.Secure.getStringForUser(mResolver,
                Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX, UserHandle.USER_SYSTEM);
        return (stored == null || stored.isEmpty()) ? null : stored;
    }

    public String getTargets() {
        String targets = Settings.Secure.getStringForUser(mResolver,
                Settings.Secure.SPOOF_TRICKYSTORE_TARGET, UserHandle.USER_SYSTEM);
        return targets != null ? targets : TrickyStoreService.DEFAULT_TARGET_LIST;
    }

    public String getPatch() {
        return Settings.Secure.getStringForUser(mResolver,
                Settings.Secure.SPOOF_TRICKYSTORE_PATCH, UserHandle.USER_SYSTEM);
    }
}
