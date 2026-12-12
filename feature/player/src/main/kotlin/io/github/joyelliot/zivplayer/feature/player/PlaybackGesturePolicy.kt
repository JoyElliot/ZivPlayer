// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The outer thirds seek; the middle third retains play/pause. */
internal fun doubleTapSeekDelta(horizontalFraction: Float, stepSeconds: Int = 5): Long {
    val stepMs = stepSeconds.coerceIn(5, 60) * 1_000L
    return when {
        horizontalFraction < 1f / 3f -> -stepMs
        horizontalFraction > 2f / 3f -> stepMs
        else -> 0L
    }
}

internal fun doubleTapSeekPosition(positionMs: Long, durationMs: Long, deltaMs: Long): Long =
    (positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L)).toDouble() + deltaMs)
        .coerceIn(0.0, durationMs.coerceAtLeast(0L).toDouble()).roundToLong()

/** An upward drag over two thirds of the screen covers the full brightness/volume range. */
internal fun gestureLevel(start: Float, verticalFraction: Float): Float =
    if (!verticalFraction.isFinite()) start.coerceIn(0f, 1f)
    else (start - verticalFraction * 1.5f).coerceIn(0f, 1f)

/** A full-width swipe seeks at most two minutes, with a fixed origin for the whole gesture. */
internal fun gestureSeekPosition(startMs: Long, durationMs: Long, distanceFraction: Float): Long {
    if (durationMs <= 0L || !distanceFraction.isFinite()) return startMs.coerceAtLeast(0L)
    val start = startMs.coerceIn(0L, durationMs)
    val window = minOf(durationMs, 120_000L)
    return (start.toDouble() + distanceFraction.toDouble() * window)
        .coerceIn(0.0, durationMs.toDouble()).roundToLong()
}

/** Long press starts at [startSpeed] (default 2x); horizontal movement selects 0.25x through 4x in 0.25x steps. */
internal fun gesturePlaybackSpeed(distanceFraction: Float, startSpeed: Float = 2f): Float {
    val base = if (startSpeed.isFinite()) startSpeed.coerceIn(0.25f, 4f) else 2f
    if (!distanceFraction.isFinite()) return base
    val speed = base + distanceFraction.coerceIn(-1f, 1f) * 4f
    return (speed * 4f).roundToInt().div(4f).coerceIn(0.25f, 4f)
}

/** 1x normal speed cannot be locked; releasing restores playback instead. */
internal fun canLockPlaybackSpeed(speed: Float): Boolean =
    speed.isFinite() && abs(speed - 1f) >= 0.01f

/**
 * Tracks vertical swipe-up-to-lock and swipe-down-to-unlock hysteresis during a hold-speed gesture.
 * Relative anchoring lets the user lock by sliding upward [lockDeltaPx] from their lowest touch point,
 * and unlock by sliding downward [lockDeltaPx] from their highest locked point.
 */
internal class HoldSpeedGestureState(
    startSpeed: Float = 2f,
    initialLocked: Boolean = false,
    originY: Float = 0f,
    private val lockDeltaPx: Float,
) {
    val baseSpeed: Float = if (startSpeed.isFinite()) startSpeed.coerceIn(0.25f, 4f) else 2f
    var isLocked: Boolean = initialLocked && canLockPlaybackSpeed(baseSpeed)
        private set
    private var anchorY: Float = originY

    /**
     * Updates vertical swipe lock/unlock state for the current speed.
     * When [canLock] is false (e.g. 1x), a new lock cannot be initiated, while an existing lock
     * stays active across horizontal drags (e.g. 2x -> 1x -> 0.75x); releasing at 1x restores.
     * Returns true when [isLocked] flipped so the caller can trigger a subtle haptic tick.
     */
    fun updateVertical(currentY: Float, canLock: Boolean = true): Boolean {
        if (!currentY.isFinite() || lockDeltaPx <= 0f) return false
        return if (!isLocked) {
            if (!canLock) {
                anchorY = currentY
                return false
            }
            if (currentY > anchorY) anchorY = currentY
            if (anchorY - currentY >= lockDeltaPx) {
                isLocked = true
                anchorY = currentY
                true
            } else {
                false
            }
        } else {
            if (currentY < anchorY) anchorY = currentY
            if (currentY - anchorY >= lockDeltaPx) {
                isLocked = false
                anchorY = currentY
                true
            } else {
                false
            }
        }
    }

    fun speedForHorizontalFraction(distanceFraction: Float): Float =
        gesturePlaybackSpeed(distanceFraction, startSpeed = baseSpeed)
}
