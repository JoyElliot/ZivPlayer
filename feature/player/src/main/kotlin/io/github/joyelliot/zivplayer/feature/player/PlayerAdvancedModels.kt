// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class VideoAspectOverride { ORIGINAL, RATIO_16_9, RATIO_4_3, RATIO_21_9 }

@Immutable
data class VideoTransformState(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationQuarterTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val aspectOverride: VideoAspectOverride = VideoAspectOverride.ORIGINAL,
) {
    val isDefault: Boolean
        get() = zoom == 1f && panX == 0f && panY == 0f &&
            rotationQuarterTurns == 0 && !flipHorizontal && !flipVertical &&
            aspectOverride == VideoAspectOverride.ORIGINAL

    val rotationDegrees: Float
        get() = ((rotationQuarterTurns % 4 + 4) % 4) * 90f

    fun effectiveAspectRatio(naturalAspect: Float): Float {
        val safeNatural = naturalAspect.takeIf { it.isFinite() && it > 0.05f } ?: (16f / 9f)
        val base = when (aspectOverride) {
            VideoAspectOverride.ORIGINAL -> safeNatural
            VideoAspectOverride.RATIO_16_9 -> 16f / 9f
            VideoAspectOverride.RATIO_4_3 -> 4f / 3f
            VideoAspectOverride.RATIO_21_9 -> 21f / 9f
        }
        return if (((rotationQuarterTurns % 2) + 2) % 2 == 1) (1f / base) else base
    }

    fun applyPinch(zoomMultiplier: Float, panDeltaXFraction: Float, panDeltaYFraction: Float): VideoTransformState {
        if (!zoomMultiplier.isFinite()) return this
        val nextZoom = (zoom * zoomMultiplier).coerceIn(1f, 4f)
        val snappedZoom = if (nextZoom < 1.03f) 1f else nextZoom
        val safeDx = if (panDeltaXFraction.isFinite()) panDeltaXFraction else 0f
        val safeDy = if (panDeltaYFraction.isFinite()) panDeltaYFraction else 0f
        return copy(
            zoom = snappedZoom,
            panX = clampVideoPan(panX + safeDx, snappedZoom),
            panY = clampVideoPan(panY + safeDy, snappedZoom),
        )
    }

    fun rotateClockwise(): VideoTransformState = copy(rotationQuarterTurns = (rotationQuarterTurns + 1) % 4)

    fun toggleFlipHorizontal(): VideoTransformState = copy(flipHorizontal = !flipHorizontal)

    fun toggleFlipVertical(): VideoTransformState = copy(flipVertical = !flipVertical)
}

internal fun clampVideoPan(pan: Float, zoom: Float): Float {
    val maxPan = ((zoom - 1f) / 2f).coerceAtLeast(0f)
    return if (!pan.isFinite()) 0f else pan.coerceIn(-maxPan, maxPan)
}

enum class SleepTimerPreset(val minutes: Int?) {
    OFF(null),
    MIN_15(15),
    MIN_30(30),
    MIN_45(45),
    MIN_60(60),
    END_OF_TRACK(null),
}

@Immutable
data class SleepTimerState(
    val preset: SleepTimerPreset = SleepTimerPreset.OFF,
    val remainingSeconds: Int = 0,
) {
    val active: Boolean
        get() = preset == SleepTimerPreset.END_OF_TRACK || (preset != SleepTimerPreset.OFF && remainingSeconds > 0)
}

fun formatSleepTimerRemaining(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val mins = clamped / 60
    val secs = clamped % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@Immutable
data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
) {
    val isActive: Boolean get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs
    val hasPointA: Boolean get() = pointAMs != null

    fun markNextPoint(positionMs: Long): AbLoopState {
        val safePos = positionMs.coerceAtLeast(0L)
        return when {
            pointAMs == null -> AbLoopState(pointAMs = safePos, pointBMs = null)
            pointBMs == null -> {
                if (safePos >= pointAMs + 500L) copy(pointBMs = safePos)
                else AbLoopState(pointAMs = safePos, pointBMs = null)
            }
            else -> AbLoopState()
        }
    }

    fun shouldLoopBack(positionMs: Long): Boolean {
        val a = pointAMs ?: return false
        val b = pointBMs ?: return false
        return b > a && positionMs >= b
    }
}

const val DEFAULT_INTRO_SKIP_MS: Long = 90_000L

internal fun shouldShowIntroSkip(hasVideo: Boolean, positionMs: Long, durationMs: Long?): Boolean {
    if (!hasVideo) return false
    val total = durationMs ?: return false
    return total >= 300_000L && positionMs in 0L..240_000L && positionMs + DEFAULT_INTRO_SKIP_MS < total
}
