// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal data class VideoFrame(val centerX: Float, val centerY: Float, val width: Float, val height: Float,
    val rotation: Float = 0f) {
    val boundingWidth: Float get() = abs(width * cos(radians)) + abs(height * sin(radians))
    val boundingHeight: Float get() = abs(width * sin(radians)) + abs(height * cos(radians))
    private val radians get() = Math.toRadians(rotation.toDouble()).toFloat()
}

/** Geometry is independent of playback resources: animation never requests a new Surface. */
internal fun presentationFrame(windowWidth: Float, windowHeight: Float, aspect: Float, mini: VideoFrame,
    expansion: Float, rotation: Float, fill: Boolean = false, stretch: Boolean = false,
    miniRotation: Float = 0f, exactStart: Boolean = false, expandedScale: Float = 1f): VideoFrame {
    val ratio = aspect.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    val progress = expansion.coerceIn(0f, 1f)
    val turn = rotationAxisSwap(rotation)
    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    val width = lerp(windowWidth, windowHeight, turn).coerceAtLeast(1f)
    val height = lerp(windowHeight, windowWidth, turn).coerceAtLeast(1f)
    fun fittedHeight(w: Float, h: Float) = if (fill) max(w / ratio, h) else min(w / ratio, h)
    // Fit the two endpoints first. Fitting an interpolated viewport makes the limiting axis
    // change mid-turn: a landscape video briefly grows before shrinking toward portrait.
    val scale = lerp(fittedHeight(windowWidth.coerceAtLeast(1f), windowHeight.coerceAtLeast(1f)),
        fittedHeight(windowHeight.coerceAtLeast(1f), windowWidth.coerceAtLeast(1f)), turn)
    val miniSwapsAxes = (abs(miniRotation).toInt() / 90) % 2 != 0
    val miniHeight = if (miniSwapsAxes) min(mini.height / ratio, mini.width) else min(mini.width / ratio, mini.height)
    return VideoFrame(lerp(mini.centerX, windowWidth / 2f, progress),
        lerp(mini.centerY, windowHeight / 2f, progress),
        lerp(if (exactStart) mini.width else miniHeight * ratio, (if (stretch) width else scale * ratio) * expandedScale, progress),
        lerp(if (exactStart) mini.height else miniHeight, (if (stretch) height else scale) * expandedScale, progress),
        lerp(miniRotation, rotation, progress))
}

internal fun rotationAxisSwap(rotation: Float): Float =
    1f - abs(((rotation % 180f + 180f) % 180f) / 90f - 1f)

/** Expand the row's top and bottom to the window edges and close its side gutters. */
internal fun homeRowFrame(width: Float, height: Float, origin: VideoFrame, progress: Float): VideoFrame {
    val t = progress.coerceIn(0f, 1f)
    fun lerp(from: Float, to: Float) = from + (to - from) * t
    return VideoFrame(lerp(origin.centerX, width / 2), lerp(origin.centerY, height / 2),
        lerp(origin.width, width), lerp(origin.height, height))
}

internal fun settleExpanded(progress: Float, upwardVelocity: Float): Boolean = when {
    upwardVelocity > 700f -> true
    upwardVelocity < -700f -> false
    else -> progress >= 0.4f
}
