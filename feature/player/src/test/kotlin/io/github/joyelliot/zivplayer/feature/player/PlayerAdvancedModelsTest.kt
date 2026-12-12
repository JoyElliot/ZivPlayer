// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerAdvancedModelsTest {
    @Test
    fun videoTransformClampsZoomPanAndSwapsAspectOnQuarterTurns() {
        val initial = VideoTransformState()
        assertTrue(initial.isDefault)
        assertEquals(16f / 9f, initial.effectiveAspectRatio(16f / 9f), 0.001f)

        val zoomed = initial.applyPinch(zoomMultiplier = 2.5f, panDeltaXFraction = 2f, panDeltaYFraction = -2f)
        assertEquals(2.5f, zoomed.zoom, 0.001f)
        assertEquals(0.75f, zoomed.panX, 0.001f)
        assertEquals(-0.75f, zoomed.panY, 0.001f)
        assertFalse(zoomed.isDefault)

        val resetToOne = zoomed.applyPinch(zoomMultiplier = 0.2f, panDeltaXFraction = 0.5f, panDeltaYFraction = 0.5f)
        assertEquals(1f, resetToOne.zoom, 0.001f)
        assertEquals(0f, resetToOne.panX, 0.001f)
        assertEquals(0f, resetToOne.panY, 0.001f)

        val rotated = initial.copy(aspectOverride = VideoAspectOverride.RATIO_21_9).rotateClockwise()
        assertEquals(90f, rotated.rotationDegrees, 0.001f)
        assertEquals(9f / 21f, rotated.effectiveAspectRatio(16f / 9f), 0.001f)
    }

    @Test
    fun abLoopMarksAThenBThenClearsAndDetectsLoopBoundary() {
        val step1 = AbLoopState().markNextPoint(10_000L)
        assertEquals(10_000L, step1.pointAMs)
        assertNull(step1.pointBMs)
        assertFalse(step1.isActive)

        // Marking too close or before A moves A instead of creating an invalid B.
        val movedA = step1.markNextPoint(8_000L)
        assertEquals(8_000L, movedA.pointAMs)
        assertNull(movedA.pointBMs)

        val active = movedA.markNextPoint(25_000L)
        assertTrue(active.isActive)
        assertFalse(active.shouldLoopBack(24_900L))
        assertTrue(active.shouldLoopBack(25_000L))

        val cleared = active.markNextPoint(26_000L)
        assertFalse(cleared.hasPointA)
        assertFalse(cleared.isActive)
    }

    @Test
    fun sleepTimerAndIntroSkipBoundariesBehaveCleanly() {
        assertEquals("15:00", formatSleepTimerRemaining(900))
        assertEquals("0:05", formatSleepTimerRemaining(5))
        assertEquals("0:00", formatSleepTimerRemaining(-10))

        assertTrue(shouldShowIntroSkip(hasVideo = true, positionMs = 15_000L, durationMs = 1_400_000L))
        assertFalse(shouldShowIntroSkip(hasVideo = false, positionMs = 15_000L, durationMs = 1_400_000L))
        assertFalse(shouldShowIntroSkip(hasVideo = true, positionMs = 15_000L, durationMs = 180_000L))
        assertFalse(shouldShowIntroSkip(hasVideo = true, positionMs = 300_000L, durationMs = 1_400_000L))
    }
}
