/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.display.color;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.ContentResolver;
import android.provider.Settings.Secure;
import android.util.MathUtils;

import java.io.PrintWriter;
import java.util.List;

/**
 * The colors of the screen as the user tuned them on top of the color mode: how warm the white is,
 * how strong the colors are and how much of each primary is left. All of it is one color matrix,
 * so it works on every device that can transform the colors of its screen.
 */
final class HenshinColorTuning {
    /** From -100, the warmest, to 100, the coolest. */
    static final String KEY_TEMPERATURE = "henshin_color_temperature";
    /** In percent, from 0 for shades of gray to 150. */
    static final String KEY_SATURATION = "henshin_color_saturation";
    /** In percent, from 50 so that the screen always stays readable. */
    static final String KEY_RED = "henshin_color_red";
    static final String KEY_GREEN = "henshin_color_green";
    static final String KEY_BLUE = "henshin_color_blue";

    static final List<String> KEYS =
            List.of(KEY_TEMPERATURE, KEY_SATURATION, KEY_RED, KEY_GREEN, KEY_BLUE);

    // What is left of red, green and blue at both ends of the temperature.
    private static final float[] WARMEST = {1f, .86f, .62f};
    private static final float[] COOLEST = {.74f, .89f, 1f};

    private static final float[] LUMINANCE = {.2126f, .7152f, .0722f};
    private static final float GAMMA = 2.2f;

    private final int mTemperature;
    private final int mSaturation;
    private final int[] mPrimaries;

    HenshinColorTuning(int temperature, int saturation, int red, int green, int blue) {
        mTemperature = MathUtils.constrain(temperature, -100, 100);
        mSaturation = MathUtils.constrain(saturation, 0, 150);
        mPrimaries = new int[] {
                MathUtils.constrain(red, 50, 100),
                MathUtils.constrain(green, 50, 100),
                MathUtils.constrain(blue, 50, 100)
        };
    }

    static HenshinColorTuning read(ContentResolver resolver, @UserIdInt int userId) {
        return new HenshinColorTuning(
                Secure.getIntForUser(resolver, KEY_TEMPERATURE, 0, userId),
                Secure.getIntForUser(resolver, KEY_SATURATION, 100, userId),
                Secure.getIntForUser(resolver, KEY_RED, 100, userId),
                Secure.getIntForUser(resolver, KEY_GREEN, 100, userId),
                Secure.getIntForUser(resolver, KEY_BLUE, 100, userId));
    }

    boolean isNeutral() {
        return mTemperature == 0 && mSaturation == 100
                && mPrimaries[0] == 100 && mPrimaries[1] == 100 && mPrimaries[2] == 100;
    }

    /**
     * Returns the 4x4 matrix in column-major order, or null when there is nothing to change.
     *
     * @param isLinear whether the display applies the matrix to linear light
     */
    @Nullable
    float[] toMatrix(boolean isLinear) {
        if (isNeutral()) {
            return null;
        }
        final float[] end = mTemperature < 0 ? WARMEST : COOLEST;
        final float amount = Math.abs(mTemperature) / 100f;
        final float saturation = mSaturation / 100f;
        final float[] matrix = new float[16];
        for (int out = 0; out < 3; out++) {
            float gain = MathUtils.lerp(1f, end[out], amount) * mPrimaries[out] / 100f;
            if (isLinear) {
                // The same step for the eye as without linear light.
                gain = (float) Math.pow(gain, GAMMA);
            }
            for (int in = 0; in < 3; in++) {
                final float mixed = LUMINANCE[in] * (1f - saturation)
                        + (in == out ? saturation : 0f);
                matrix[in * 4 + out] = gain * mixed;
            }
        }
        matrix[15] = 1f;
        return matrix;
    }

    void dump(PrintWriter pw) {
        pw.println("    Temperature: " + mTemperature);
        pw.println("    Saturation: " + mSaturation);
        pw.println("    Primaries: " + mPrimaries[0] + " " + mPrimaries[1] + " " + mPrimaries[2]);
    }
}
