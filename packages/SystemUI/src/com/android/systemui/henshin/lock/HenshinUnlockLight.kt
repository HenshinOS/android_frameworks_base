/*
 * SPDX-FileCopyrightText: HenshinOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.henshin.lock

import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/**
 * The light that goes over the screen from the sensor that knew the user: a horizon, like the
 * planet of the setup and of the volume.
 */
@Composable
fun HenshinUnlockLight(
    isShown: Boolean,
    origin: Offset,
    color: Color,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val finish by rememberUpdatedState(onFinished)
    val time = remember { Animatable(0f) }
    LaunchedEffect(isShown) {
        if (!isShown) return@LaunchedEffect
        time.snapTo(0f)
        time.animateTo(1f, tween(DURATION, easing = LinearEasing))
        finish()
    }
    if (!isShown) return
    val shader = remember { RuntimeShader(HENSHIN_LIGHT) }
    val paint = remember { Paint() }
    Canvas(modifier) {
        val farthest =
            maxOf(
                origin.getDistance(),
                (origin - Offset(size.width, 0f)).getDistance(),
                (origin - Offset(0f, size.height)).getDistance(),
                (origin - Offset(size.width, size.height)).getDistance(),
            )
        val now = time.value
        // Fast at the sensor and slower on the way, while it gets darker.
        val way = 1f - (1f - now) * (1f - now)
        shader.setFloatUniform("origin", origin.x, origin.y)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("front", farthest * 1.05f * way)
        shader.setFloatUniform("strength", minOf(now / .08f, 1f) * (1f - now * now))
        shader.setFloatUniform("tint", color.red, color.green, color.blue)
        paint.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }
}

private const val DURATION = 760

/** Also for [HenshinWakeLight]. */
internal const val HENSHIN_LIGHT =
    """
uniform float2 origin;
uniform float dp;
uniform float front;
uniform float strength;
uniform float3 tint;

half4 main(float2 p) {
    // The distance from the horizon in dp, positive where the light has not been yet.
    float d = (length(p - origin) - front) / dp;
    float rim = exp(-d * d / 3.5);
    float glow = d > 0.0 ? exp(-d / 16.0) * 0.42 : exp(d / 110.0) * 0.34;
    float a = clamp(rim * 0.85 + glow, 0.0, 1.0) * strength;
    float3 color = mix(tint, float3(1.0), clamp(rim + 0.25, 0.0, 1.0));
    // Interleaved gradient noise, against bands.
    a += (fract(52.9829 * fract(dot(p, float2(0.06711, 0.00584)))) - 0.5) / 255.0 * a;
    return half4(color * a, a);
}
"""
