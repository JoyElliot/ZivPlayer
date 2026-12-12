// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem.liquid

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DampedDragAnimationTest {

    private class ManualFrameClock : MonotonicFrameClock {
        private var currentTimeNanos = 0L
        private val waiters = mutableListOf<Pair<CompletableDeferred<Any?>, (Long) -> Any?>>()

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            val deferred = CompletableDeferred<Any?>()
            waiters += deferred to onFrame
            @Suppress("UNCHECKED_CAST")
            return deferred.await() as R
        }

        fun advanceFrame(stepNanos: Long = 8_333_333L) {
            currentTimeNanos += stepNanos
            val snapshot = waiters.toList()
            waiters.clear()
            snapshot.forEach { (deferred, callback) ->
                deferred.complete(callback(currentTimeNanos))
            }
        }
    }

    @Test
    fun continuousHighFrequencyDragUpdatesSmoothlyFollowFinger() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val clock = ManualFrameClock()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + clock)
        try {
            val drag = DampedDragAnimation(
                animationScope = scope,
                initialValue = 0f,
                valueRange = 0f..3f,
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 78f / 56f,
            )

            drag.press()
            // Simulate 240Hz pointer updates (two touch samples per 120Hz frame) sweeping from tab 0 to tab 2.5.
            val steps = 30
            for (i in 1..steps) {
                val target = (i / steps.toFloat()) * 2.5f
                drag.updateValue(target - 0.04f)
                drag.updateValue(target)
                assertEquals(target, drag.targetValue, 0.0001f)
                testScheduler.runCurrent()
                clock.advanceFrame(8_333_333L)
                testScheduler.runCurrent()
            }

            assertTrue(
                "Glass pill must follow continuous finger drag instead of stalling (actual=${drag.value})",
                drag.value > 1.8f,
            )

            // Settling after finger release converges smoothly to tab 3 and clears press state.
            drag.settleToValue(3f)
            assertEquals(3f, drag.targetValue, 0.0001f)
            repeat(60) {
                testScheduler.runCurrent()
                clock.advanceFrame(8_333_333L)
                testScheduler.runCurrent()
            }

            assertEquals(3f, drag.value, 0.01f)
            assertEquals(0f, drag.pressProgress, 0.02f)
            assertEquals(1f, drag.scaleX, 0.02f)
            assertEquals(1f, drag.scaleY, 0.02f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun updateValueClampsTargetSynchronouslyToValueRange() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val clock = ManualFrameClock()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + clock)
        try {
            val drag = DampedDragAnimation(
                animationScope = scope,
                initialValue = 1f,
                valueRange = 0f..3f,
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.3f,
            )

            drag.updateValue(-5f)
            assertEquals(0f, drag.targetValue, 0f)
            drag.updateValue(9f)
            assertEquals(3f, drag.targetValue, 0f)
        } finally {
            scope.cancel()
        }
    }
}
