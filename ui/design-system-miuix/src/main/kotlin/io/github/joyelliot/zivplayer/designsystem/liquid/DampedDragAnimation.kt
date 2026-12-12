// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Modified for ZivPlayer in 2026: adapted from FangFeishu commit 8676095d.
// See THIRD_PARTY_NOTICES.md and licenses/Apache-2.0.txt.

package io.github.joyelliot.zivplayer.designsystem.liquid

// Adapted from Kyant0/AndroidLiquidGlass — https://github.com/Kyant0/AndroidLiquidGlass (Apache 2.0).

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
) {

    private val valueSpring = FloatSpringSpec(
        dampingRatio = 1f,
        stiffness = 1000f,
        visibilityThreshold = visibilityThreshold,
    )
    private val velocityAnimationSpec = spring(0.5f, 300f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring(1f, 1000f, 0.001f)
    private val scaleXAnimationSpec = spring(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec = spring(0.7f, 250f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()

    private var pressJob: Job? = null
    private var releaseJob: Job? = null
    private var dragTrackJob: Job? = null
    private var velocityDecayJob: Job? = null
    private var trackingLoopActive = false
    private var trackingTarget: Float = initialValue.coerceIn(valueRange)
    private var liveVelocity by mutableFloatStateOf(0f)

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = trackingTarget
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = if (velocityAnimation.isRunning) velocityAnimation.value else liveVelocity

    fun press() {
        releaseJob?.cancel()
        pressJob?.cancel()
        pressJob = animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        releaseJob?.cancel()
        releaseJob = animationScope.launch {
            withFrameMillis { }
            val threshold = ((valueRange.endInclusive - valueRange.start) * 0.025f).coerceAtLeast(visibilityThreshold)
            while (abs(valueAnimation.value - trackingTarget) >= threshold) {
                withFrameNanos { }
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
        }
    }

    /**
     * Continuously tracks pointer movement with a single frame-driven critically damped spring.
     * Updating [trackingTarget] in-place avoids cancelling and restarting `Animatable.animateTo`
     * on every high-rate touch event, which would otherwise reset frame timing and stall motion.
     */
    fun updateValue(value: Float) {
        trackingTarget = value.coerceIn(valueRange)
        if (trackingLoopActive) return
        trackingLoopActive = true
        velocityDecayJob?.cancel()
        dragTrackJob = animationScope.launch {
            try {
                mutatorMutex.mutate {
                    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
                    var currentValue = valueAnimation.value
                    var currentVelocity = velocity * span
                    var lastFrameNanos = -1L
                    while (true) {
                        val frameNanos = withFrameNanos { it }
                        val target = trackingTarget
                        val dtNanos = if (lastFrameNanos < 0L) {
                            INITIAL_DRAG_STEP_NANOS
                        } else {
                            (frameNanos - lastFrameNanos).coerceIn(MIN_FRAME_STEP_NANOS, MAX_FRAME_STEP_NANOS)
                        }
                        lastFrameNanos = frameNanos
                        val nextValue = valueSpring.getValueFromNanos(dtNanos, currentValue, target, currentVelocity)
                        val nextVelocity = valueSpring.getVelocityFromNanos(dtNanos, currentValue, target, currentVelocity)
                        currentValue = nextValue.coerceIn(valueRange)
                        currentVelocity = nextVelocity
                        valueAnimation.snapTo(currentValue)
                        liveVelocity = currentVelocity / span
                        val settled = abs(currentValue - target) <= visibilityThreshold &&
                            abs(currentVelocity) <= visibilityThreshold * 10f
                        if (settled && trackingTarget == target) {
                            if (currentValue != target) {
                                valueAnimation.snapTo(target)
                            }
                            break
                        }
                    }
                    val tailVelocity = liveVelocity
                    liveVelocity = 0f
                    if (abs(tailVelocity) > 0.01f) {
                        velocityDecayJob = animationScope.launch {
                            velocityAnimation.snapTo(tailVelocity)
                            velocityAnimation.animateTo(0f, velocityAnimationSpec)
                        }
                    }
                }
            } finally {
                trackingLoopActive = false
            }
        }
    }

    /**
     * Smoothly settles the already-pressed glass pill onto the target tab after a drag or long press,
     * preserving continuous spring velocity without re-triggering a full tap tween.
     */
    fun settleToValue(value: Float) {
        updateValue(value)
        release()
    }

    /**
     * 仅切换选中进度并带缩放动画（单击 Tab）；不经过拖动手势。
     * 时长随 |Δvalue| 略增，避免底栏玻璃跨多 Tab 时与页面滚动一样显得过快。
     */
    fun animateToValue(value: Float) {
        val targetValue = value.coerceIn(valueRange)
        trackingTarget = targetValue
        dragTrackJob?.cancel()
        trackingLoopActive = false
        velocityDecayJob?.cancel()
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                val distance = abs(targetValue - valueAnimation.value).coerceAtLeast(0.25f)
                // 保留参考项目的距离档位：1 格 300 · 2 格 400 · 3+ 格 500。
                val durationMs = when {
                    distance < 1.5f -> 300
                    distance < 2.5f -> 400
                    else -> 500
                }
                launch {
                    valueAnimation.animateTo(
                        targetValue,
                        tween(durationMs, easing = FastOutSlowInEasing),
                    )
                }
                if (velocity != 0f) {
                    val startVelocity = velocity
                    liveVelocity = 0f
                    launch {
                        velocityAnimation.snapTo(startVelocity)
                        velocityAnimation.animateTo(0f, velocityAnimationSpec)
                    }
                }
                release()
            }
        }
    }

    private companion object {
        const val INITIAL_DRAG_STEP_NANOS = 8_333_333L
        const val MIN_FRAME_STEP_NANOS = 1_000_000L
        const val MAX_FRAME_STEP_NANOS = 50_000_000L
    }
}
