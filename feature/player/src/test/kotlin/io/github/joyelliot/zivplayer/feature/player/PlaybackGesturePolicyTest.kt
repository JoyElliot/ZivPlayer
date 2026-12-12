// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackGesturePolicyTest {
    @Test fun doubleTapSeeksFiveSecondsInOuterThirdsAndPreservesCenterToggle() {
        assertEquals(-5_000L, doubleTapSeekDelta(0.1f))
        assertEquals(-5_000L, doubleTapSeekDelta(0.32f))
        assertEquals(0L, doubleTapSeekDelta(1f / 3f))
        assertEquals(0L, doubleTapSeekDelta(0.5f))
        assertEquals(0L, doubleTapSeekDelta(2f / 3f))
        assertEquals(5_000L, doubleTapSeekDelta(0.68f))
        assertEquals(5_000L, doubleTapSeekDelta(0.9f))
        assertEquals(-15_000L, doubleTapSeekDelta(0.1f, stepSeconds = 15))
        assertEquals(30_000L, doubleTapSeekDelta(0.9f, stepSeconds = 30))
    }

    @Test fun doubleTapClampsToActualMediaEndpoints() {
        assertEquals(0L, doubleTapSeekPosition(2_000L, 60_000L, -5_000L))
        assertEquals(60_000L, doubleTapSeekPosition(58_000L, 60_000L, 5_000L))
        assertEquals(35_000L, doubleTapSeekPosition(30_000L, 60_000L, 5_000L))
        assertEquals(0L, doubleTapSeekPosition(30_000L, 0L, 5_000L))
    }

    @Test fun verticalGesturesRaiseLevelsUpwardAndClampAtBothEnds() {
        assertEquals(0.8f, gestureLevel(0.5f, -0.2f), 0.001f)
        assertEquals(0.2f, gestureLevel(0.5f, 0.2f), 0.001f)
        assertEquals(1f, gestureLevel(0.5f, -1f), 0f)
        assertEquals(0f, gestureLevel(0.5f, 1f), 0f)
        assertEquals(0.5f, gestureLevel(0.5f, Float.NaN), 0f)
    }

    @Test fun horizontalSeekUsesOriginalPositionAndClampsBothEnds() {
        assertEquals(75_000L, gestureSeekPosition(45_000L, 7_200_000L, 0.25f))
        assertEquals(15_000L, gestureSeekPosition(45_000L, 7_200_000L, -0.25f))
        assertEquals(0L, gestureSeekPosition(1_000L, 10_000L, -0.5f))
        assertEquals(10_000L, gestureSeekPosition(9_000L, 10_000L, 0.5f))
    }

    @Test fun shortMediaUsesItsDurationAndUnknownDurationDoesNotSeek() {
        assertEquals(7_500L, gestureSeekPosition(5_000L, 10_000L, 0.25f))
        assertEquals(5_000L, gestureSeekPosition(5_000L, 0L, 0.5f))
        assertEquals(5_000L, gestureSeekPosition(5_000L, 10_000L, Float.NaN))
    }

    @Test fun heldGestureCanReachSlowMotionAndFastForward() {
        assertEquals(2f, gesturePlaybackSpeed(0f))
        assertEquals(1f, gesturePlaybackSpeed(-0.25f))
        assertEquals(0.25f, gesturePlaybackSpeed(-1f))
        assertEquals(4f, gesturePlaybackSpeed(1f))
        assertEquals(2.25f, gesturePlaybackSpeed(0.06f))
        assertEquals(2f, gesturePlaybackSpeed(Float.NaN))
    }

    @Test fun heldGestureSupportsCustomStartingSpeed() {
        assertEquals(3f, gesturePlaybackSpeed(0f, startSpeed = 3f))
        assertEquals(2f, gesturePlaybackSpeed(-0.25f, startSpeed = 3f))
        assertEquals(4f, gesturePlaybackSpeed(0.5f, startSpeed = 3f))
        assertEquals(0.25f, gesturePlaybackSpeed(-1f, startSpeed = 1.5f))
        assertEquals(2f, gesturePlaybackSpeed(0f, startSpeed = Float.NaN))
    }

    @Test fun holdSpeedStateLocksOnUpwardSwipeAndUnlocksOnDownwardSwipe() {
        val state = HoldSpeedGestureState(
            startSpeed = 2f,
            initialLocked = false,
            originY = 500f,
            lockDeltaPx = 100f,
        )
        assertFalse(state.isLocked)
        // Small jitter below threshold must not toggle lock.
        assertFalse(state.updateVertical(440f))
        assertFalse(state.isLocked)
        // Crossing upward threshold locks and reports transition.
        assertTrue(state.updateVertical(400f))
        assertTrue(state.isLocked)
        // Continuing upward updates peak without re-triggering.
        assertFalse(state.updateVertical(320f))
        assertTrue(state.isLocked)
        // Small downward drift from peak (320 -> 390) stays locked.
        assertFalse(state.updateVertical(390f))
        assertTrue(state.isLocked)
        // Reaching lockDeltaPx below peak (320 -> 420) unlocks cleanly.
        assertTrue(state.updateVertical(420f))
        assertFalse(state.isLocked)
        // Sliding downward further tracks new low anchor; sliding upward from it locks again.
        assertFalse(state.updateVertical(480f))
        assertFalse(state.isLocked)
        assertTrue(state.updateVertical(380f))
        assertTrue(state.isLocked)
    }

    @Test fun holdSpeedStateStartedFromLockedSpeedUnlocksDownwardAndAdjustsFromLockedBase() {
        val state = HoldSpeedGestureState(
            startSpeed = 3f,
            initialLocked = true,
            originY = 400f,
            lockDeltaPx = 80f,
        )
        assertTrue(state.isLocked)
        assertEquals(3f, state.speedForHorizontalFraction(0f))
        assertEquals(2f, state.speedForHorizontalFraction(-0.25f))
        assertFalse(state.updateVertical(Float.NaN))
        assertTrue(state.isLocked)
        assertFalse(state.updateVertical(460f))
        assertTrue(state.isLocked)
        assertTrue(state.updateVertical(480f))
        assertFalse(state.isLocked)
    }

    @Test fun normalOneXSpeedCannotInitiateLockButPreservesExistingLockWhileSlidingAcross() {
        assertFalse(canLockPlaybackSpeed(1f))
        assertFalse(canLockPlaybackSpeed(Float.NaN))
        assertTrue(canLockPlaybackSpeed(0.75f))
        assertTrue(canLockPlaybackSpeed(1.25f))
        assertTrue(canLockPlaybackSpeed(2f))

        val initialAtOneX = HoldSpeedGestureState(
            startSpeed = 1f,
            initialLocked = true,
            originY = 500f,
            lockDeltaPx = 100f,
        )
        assertFalse(initialAtOneX.isLocked)

        val state = HoldSpeedGestureState(
            startSpeed = 2f,
            initialLocked = false,
            originY = 500f,
            lockDeltaPx = 100f,
        )
        // Swiping up while at 1x must not lock, and moves the anchor with the finger.
        assertFalse(state.updateVertical(350f, canLock = false))
        assertFalse(state.isLocked)
        // Leaving 1x without another upward swipe must remain unlocked.
        assertFalse(state.updateVertical(350f, canLock = true))
        assertFalse(state.isLocked)
        // A fresh upward swipe at non-1x locks normally.
        assertTrue(state.updateVertical(250f, canLock = true))
        assertTrue(state.isLocked)
        // Sliding horizontally across 1x keeps the lock active so sliding on to 0.75x stays locked.
        assertFalse(state.updateVertical(250f, canLock = false))
        assertTrue(state.isLocked)
        // Swiping down deliberately still unlocks cleanly even while passing 1x.
        assertTrue(state.updateVertical(350f, canLock = false))
        assertFalse(state.isLocked)
    }
}
