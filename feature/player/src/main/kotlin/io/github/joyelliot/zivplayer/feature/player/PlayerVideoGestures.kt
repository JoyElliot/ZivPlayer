// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class GestureStart { TAP, SEEK, LEVEL, HOLD, PINCH, CANCEL }

internal data class SpeedHoldPreview(
    val rate: Float,
    val locked: Boolean,
)

/** The video owns one recognizer. Controls are siblings above this layer and win hit testing. */
@Composable
internal fun PlayerVideoGestures(
    state: PlayerUiState,
    enabled: Boolean,
    onToggleControls: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onBeginTemporarySpeed: () -> Long?,
    onTemporarySpeedChange: (Long, Float) -> Unit,
    onEndTemporarySpeed: (Long) -> Unit,
    onSeekPreview: (Long?) -> Unit,
    onSpeedPreview: (SpeedHoldPreview?) -> Unit,
    onGestureActive: (Boolean) -> Unit,
    lockedSpeedRate: Float? = null,
    onCommitLockedSpeed: (Float, Float) -> Unit = { _, _ -> },
    onUnlockLockedSpeed: () -> Unit = {},
    brightness: Float? = null,
    onBrightnessChange: (Float) -> Unit = {},
    onVolumeChange: (Float) -> Unit = {},
    onLevelPreview: (Boolean, Float?) -> Unit = { _, _ -> },
    onDoubleTapSeek: (Long) -> Unit = {},
    seekStepSeconds: Int = 5,
    onPinchZoom: ((Float, Float, Float) -> Unit)? = null,
    onPinchActive: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(state)
    val currentSeekStep by rememberUpdatedState(seekStepSeconds)
    val toggle by rememberUpdatedState(onToggleControls)
    val playPause by rememberUpdatedState(onPlayPause)
    val seek by rememberUpdatedState(onSeekTo)
    val beginSpeed by rememberUpdatedState(onBeginTemporarySpeed)
    val updateSpeed by rememberUpdatedState(onTemporarySpeedChange)
    val endSpeed by rememberUpdatedState(onEndTemporarySpeed)
    val previewSeek by rememberUpdatedState(onSeekPreview)
    val previewSpeed by rememberUpdatedState(onSpeedPreview)
    val gestureActive by rememberUpdatedState(onGestureActive)
    val currentLockedSpeed by rememberUpdatedState(lockedSpeedRate)
    val commitLockedSpeed by rememberUpdatedState(onCommitLockedSpeed)
    val unlockLockedSpeed by rememberUpdatedState(onUnlockLockedSpeed)
    val currentBrightness by rememberUpdatedState(brightness)
    val setBrightness by rememberUpdatedState(onBrightnessChange)
    val setVolume by rememberUpdatedState(onVolumeChange)
    val previewLevel by rememberUpdatedState(onLevelPreview)
    val doubleTapFeedback by rememberUpdatedState(onDoubleTapSeek)
    val pinchZoom by rememberUpdatedState(onPinchZoom)
    val pinchActive by rememberUpdatedState(onPinchActive)
    val scope = rememberCoroutineScope()
    val configuration = LocalViewConfiguration.current
    val view = LocalView.current
    val lockThresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val description = stringResource(R.string.player_video_area)
    var singleTapJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(enabled, state.playbackIdentity, state.mediaId) { onDispose { singleTapJob?.cancel() } }
    Box(modifier.semantics {
        contentDescription = description
        if (enabled) onClick { toggle(); true }
    }.pointerInput(enabled, state.playbackIdentity, state.mediaId) {
        if (!enabled) return@pointerInput
        var lastTapTime = Long.MIN_VALUE
        var lastTapPosition = Offset.Zero
        var lastSideSeekTime = Long.MIN_VALUE
        var lastSideSeekDirection = 0
        var lastSideSeekTargetMs = 0L
        awaitEachGesture {
            var speedToken: Long? = null
            try {
                val down = awaitFirstDown(requireUnconsumed = true)
                val origin = down.position
                val originalPosition = current.positionMs
                val duration = current.durationMs?.takeIf { it > 0L }
                val brightnessGesture = origin.x < size.width / 2f
                val originalLevel = if (brightnessGesture) currentBrightness else current.volume
                var latest: PointerInputChange = down
                val start = withTimeoutOrNull(configuration.longPressTimeoutMillis) {
                    var result: GestureStart? = null
                    while (result == null) {
                        val event = awaitPointerEvent()
                        val pressedChanges = event.changes.filter { it.pressed }
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (pressedChanges.size >= 2 && pinchZoom != null && current.hasVideo) {
                            result = GestureStart.PINCH
                        } else if (change == null || change.isConsumed || pressedChanges.size > 1) {
                            result = GestureStart.CANCEL
                        } else {
                            latest = change
                            val distance = change.position - origin
                            result = when {
                                !change.pressed -> GestureStart.TAP
                                abs(distance.x) > configuration.touchSlop && abs(distance.x) > abs(distance.y) -> GestureStart.SEEK
                                abs(distance.y) > configuration.touchSlop -> GestureStart.LEVEL
                                else -> null
                            }
                        }
                    }
                    result
                } ?: GestureStart.HOLD
                when (start) {
                    GestureStart.TAP -> {
                        latest.consume()
                        val interval = latest.uptimeMillis - lastTapTime
                        val sideDelta = doubleTapSeekDelta(origin.x / size.width.coerceAtLeast(1), currentSeekStep)
                        val sideDirection = when {
                            sideDelta < 0L -> -1
                            sideDelta > 0L -> 1
                            else -> 0
                        }
                        val rapidContinuation = lastSideSeekTime != Long.MIN_VALUE &&
                            (latest.uptimeMillis - lastSideSeekTime) <= 650L &&
                            sideDirection != 0 &&
                            sideDirection == lastSideSeekDirection
                        if (rapidContinuation && current.canSeek && duration != null) {
                            singleTapJob?.cancel()
                            lastTapTime = Long.MIN_VALUE
                            lastSideSeekTime = latest.uptimeMillis
                            val target = doubleTapSeekPosition(lastSideSeekTargetMs, duration, sideDelta)
                            lastSideSeekTargetMs = target
                            seek(target)
                            doubleTapFeedback(sideDelta)
                        } else if (lastTapTime != Long.MIN_VALUE && interval in configuration.doubleTapMinTimeMillis..configuration.doubleTapTimeoutMillis &&
                            (latest.position - lastTapPosition).getDistance() < configuration.touchSlop * 6f) {
                            singleTapJob?.cancel()
                            lastTapTime = Long.MIN_VALUE
                            if (sideDelta == 0L) {
                                lastSideSeekTime = Long.MIN_VALUE
                                lastSideSeekDirection = 0
                                if (current.canPlayPause) playPause()
                            } else if (current.canSeek && duration != null) {
                                lastSideSeekTime = latest.uptimeMillis
                                lastSideSeekDirection = sideDirection
                                val target = doubleTapSeekPosition(current.positionMs, duration, sideDelta)
                                lastSideSeekTargetMs = target
                                seek(target)
                                doubleTapFeedback(sideDelta)
                            }
                        } else {
                            lastSideSeekTime = Long.MIN_VALUE
                            lastSideSeekDirection = 0
                            lastTapTime = latest.uptimeMillis
                            lastTapPosition = latest.position
                            singleTapJob?.cancel()
                            singleTapJob = scope.launch { delay(configuration.doubleTapTimeoutMillis); toggle() }
                        }
                    }
                    GestureStart.PINCH -> {
                        singleTapJob?.cancel()
                        lastTapTime = Long.MIN_VALUE
                        val handler = pinchZoom ?: return@awaitEachGesture
                        gestureActive(true)
                        pinchActive(true)
                        var prevSpan: Float? = null
                        var prevCenter: Offset? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.filter { it.pressed }
                            if (activePointers.size < 2) break
                            val p0 = activePointers[0]
                            val p1 = activePointers[1]
                            if (p0.isConsumed || p1.isConsumed) break
                            val span = (p0.position - p1.position).getDistance()
                            val center = (p0.position + p1.position) * 0.5f
                            val lastSpan = prevSpan
                            val lastCenter = prevCenter
                            if (lastSpan != null && lastSpan > 12f && lastCenter != null && span > 12f) {
                                val zoomFactor = (span / lastSpan).coerceIn(0.85f, 1.18f)
                                val dx = (center.x - lastCenter.x) / size.width.coerceAtLeast(1)
                                val dy = (center.y - lastCenter.y) / size.height.coerceAtLeast(1)
                                handler(zoomFactor, dx, dy)
                            }
                            p0.consume()
                            p1.consume()
                            prevSpan = span
                            prevCenter = center
                        }
                    }
                    GestureStart.SEEK, GestureStart.LEVEL, GestureStart.HOLD -> {
                        singleTapJob?.cancel()
                        lastTapTime = Long.MIN_VALUE
                        if (start == GestureStart.SEEK && (!current.canSeek || duration == null)) return@awaitEachGesture
                        if (start == GestureStart.LEVEL && (originalLevel == null || (!brightnessGesture && !current.canSetVolume))) return@awaitEachGesture
                        val startedFromLockedSpeed = start == GestureStart.HOLD && currentLockedSpeed != null
                        val originalPlaybackSpeed = current.playbackSpeed
                        var holdState: HoldSpeedGestureState? = null
                        if (start == GestureStart.HOLD) {
                            if (!current.playWhenReady || !current.canSetSpeed) return@awaitEachGesture
                            speedToken = beginSpeed() ?: return@awaitEachGesture
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            holdState = HoldSpeedGestureState(
                                startSpeed = currentLockedSpeed ?: 2f,
                                initialLocked = startedFromLockedSpeed,
                                originY = latest.position.y,
                                lockDeltaPx = lockThresholdPx,
                            )
                        }
                        gestureActive(true)
                        var target = originalPosition
                        var previousRate: Float? = null
                        var previousLocked: Boolean? = null
                        var previousLevel: Float? = null
                        var change = latest
                        while (true) {
                            if (change.isConsumed) break
                            if (start == GestureStart.SEEK && !current.canSeek ||
                                start == GestureStart.HOLD && (!current.canSetSpeed || !current.playWhenReady) ||
                                start == GestureStart.LEVEL && !brightnessGesture && !current.canSetVolume) break
                            change.consume()
                            val fraction = (change.position.x - origin.x) / size.width.coerceAtLeast(1)
                            if (start == GestureStart.SEEK) {
                                target = gestureSeekPosition(originalPosition, checkNotNull(duration), fraction)
                                previewSeek(target)
                            } else if (start == GestureStart.LEVEL) {
                                val level = gestureLevel(checkNotNull(originalLevel), (change.position.y - origin.y) / size.height.coerceAtLeast(1))
                                if (level != previousLevel) {
                                    if (brightnessGesture) setBrightness(level) else setVolume(level)
                                    previewLevel(brightnessGesture, level)
                                    previousLevel = level
                                }
                            } else {
                                val activeHold = checkNotNull(holdState)
                                val rate = activeHold.speedForHorizontalFraction(fraction)
                                val lockable = canLockPlaybackSpeed(rate)
                                val lockToggled = activeHold.updateVertical(
                                    currentY = change.position.y,
                                    canLock = lockable,
                                )
                                if (lockToggled) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                val rateChanged = rate != previousRate
                                if (rateChanged) {
                                    updateSpeed(checkNotNull(speedToken), rate)
                                    previousRate = rate
                                }
                                val displayLocked = activeHold.isLocked && lockable
                                if (rateChanged || displayLocked != previousLocked || lockToggled) {
                                    previewSpeed(SpeedHoldPreview(rate, displayLocked))
                                    previousLocked = displayLocked
                                }
                            }
                            if (!change.pressed) {
                                if (start == GestureStart.SEEK && current.canSeek) {
                                    seek(target)
                                } else if (start == GestureStart.HOLD) {
                                    val activeHold = checkNotNull(holdState)
                                    val finalRate = previousRate ?: activeHold.baseSpeed
                                    if (activeHold.isLocked && canLockPlaybackSpeed(finalRate)) {
                                        speedToken = null
                                        commitLockedSpeed(finalRate, originalPlaybackSpeed)
                                    } else if (startedFromLockedSpeed) {
                                        speedToken = null
                                        unlockLockedSpeed()
                                    }
                                }
                                break
                            }
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) break
                            change = event.changes.firstOrNull { it.id == down.id } ?: break
                        }
                    }
                    GestureStart.CANCEL -> { singleTapJob?.cancel(); lastTapTime = Long.MIN_VALUE }
                }
            } finally {
                speedToken?.let(endSpeed)
                previewSeek(null)
                previewSpeed(null)
                previewLevel(false, null)
                pinchActive(false)
                gestureActive(false)
            }
        }
    })
}
