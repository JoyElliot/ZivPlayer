// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.designsystem

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ZivPageStackStateTest {
    private fun testClock(): MonotonicFrameClock = object : MonotonicFrameClock {
        private var frameNanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            frameNanos += 16_000_000L
            return onFrame(frameNanos)
        }
    }

    @Test
    fun pushBlocksReentrantPushAndSettlesCoverage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = ZivPageStackState(CoroutineScope(dispatcher + testClock()))

        assertFalse(state.canPop)
        assertNull(state.currentRoute)

        assertTrue(state.push("GENERAL"))
        assertTrue(state.isTransitionRunning)
        assertEquals(0f, state.coverage, 0.0001f)
        assertEquals("GENERAL", state.currentRoute)

        // Cannot push while an animation transition is already running.
        assertFalse(state.push("VIDEO"))

        advanceUntilIdle()
        assertFalse(state.isTransitionRunning)
        assertEquals(1f, state.coverage, 0.0001f)
        assertTrue(state.canPop)

        assertTrue(state.push("VIDEO"))
        advanceUntilIdle()
        assertEquals(listOf("GENERAL", "VIDEO"), state.entries.map { it.route })
    }

    @Test
    fun saveExcludesEntryBeingPoppedAndPopRestoresCoverage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = ZivPageStackState(
            CoroutineScope(dispatcher + testClock()),
            initialEntries = listOf(ZivPageEntry(0, "GENERAL"), ZivPageEntry(1, "SUBTITLES")),
            nextId = 2,
        )

        assertTrue(state.pop())
        // Duplicate pop while already popping must be ignored.
        assertFalse(state.pop())

        // Committed back is excluded from saved state immediately even before exit animation finishes.
        val saved = state.save()
        assertEquals(listOf<Any>(2, 0, "GENERAL"), saved)

        advanceUntilIdle()
        assertEquals(listOf(ZivPageEntry(0, "GENERAL")), state.entries)
        assertEquals(1f, state.coverage, 0.0001f)
        assertFalse(state.isTransitionRunning)
    }

    @Test
    fun predictiveBackHandlesSeekCancelCompleteAndStaleTokens() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = ZivPageStackState(
            CoroutineScope(dispatcher + testClock()),
            initialEntries = listOf(ZivPageEntry(0, "DIAGNOSTICS")),
            nextId = 1,
        )

        val token = state.beginBack()
        assertNotNull(token)
        assertTrue(state.isTransitionRunning)

        state.seekBack(token!!, 0.4f)
        assertEquals(0.6f, state.coverage, 0.0001f)

        // Stale token and non-finite progress must be ignored.
        state.seekBack(token - 1L, 0.9f)
        state.seekBack(token, Float.NaN)
        assertEquals(0.6f, state.coverage, 0.0001f)

        // Cancelling predictive back settles coverage back to 1f without removing the entry.
        state.cancelBack(token)
        advanceUntilIdle()
        assertEquals(1f, state.coverage, 0.0001f)
        assertEquals("DIAGNOSTICS", state.currentRoute)

        // Completing predictive back removes the entry.
        val secondToken = state.beginBack()!!
        state.seekBack(secondToken, 0.8f)
        state.completeBack(secondToken)
        advanceUntilIdle()
        assertFalse(state.canPop)
        assertNull(state.currentRoute)
    }
}
