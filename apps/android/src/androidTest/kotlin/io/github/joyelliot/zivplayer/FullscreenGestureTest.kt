// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.feature.player.FullscreenPlayerScreen
import io.github.joyelliot.zivplayer.feature.player.PlayerConnectionStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.R as PlayerR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Injects actual Compose pointer streams; callback assertions distinguish seeking from holding. */
class FullscreenGestureTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val state = mutableStateOf(PlayerUiState(connectionStatus = PlayerConnectionStatus.CONNECTED,
        playbackStatus = PlayerPlaybackStatus.PLAYING, mediaId = "gesture-media", playbackIdentity = "occurrence-1",
        title = "Gesture video", positionMs = 100_000L, durationMs = 400_000L, playWhenReady = true,
        canPlayPause = true, canSeek = true, canSetSpeed = true, hasVideo = true,
        canSetVolume = true, volume = 0.5f))
    private var playPause = 0
    private val seeks = mutableListOf<Long>()
    private val rates = mutableListOf<Float>()
    private val committedSpeeds = mutableListOf<Float>()
    private val ended = mutableListOf<Long>()
    private var token = 0L
    private val brightness = mutableListOf<Float>()
    private val volumes = mutableListOf<Float>()

    @Test fun singleTapTogglesControlsAndDoubleTapOnlyTogglesPlayback() {
        showPlayer()
        video().performTouchInput { click(Offset(width * 0.5f, height * 0.35f)) }
        // Allow double-tap recognition plus the controls' 120 ms exit fade.
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Gesture video").assertDoesNotExist()
        video().performTouchInput { doubleClick(Offset(width * 0.5f, height * 0.35f)) }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Gesture video").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, playPause); assertTrue(seeks.isEmpty()); assertTrue(rates.isEmpty()) }
    }

    @Test fun sideDoubleTapsSeekFiveSecondsWithoutTogglingPlaybackOrControls() {
        showPlayer()
        video().performTouchInput { doubleClick(Offset(width * 0.15f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_rewind_five)).assertIsDisplayed()
        compose.onNodeWithText("5s", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(95_000L), seeks); assertEquals(0, playPause) }
        // A rapid third tap on the same side accumulates immediately without waiting for another double-tap.
        compose.mainClock.advanceTimeBy(180)
        video().performTouchInput { click(Offset(width * 0.15f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_rewind_seconds, 10)).assertIsDisplayed()
        compose.onNodeWithText("10s", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(95_000L, 90_000L), seeks); assertEquals(0, playPause) }
        compose.mainClock.advanceTimeBy(900)
        compose.onNodeWithTag("double_tap_seek_overlay").assertDoesNotExist()
        video().performTouchInput { doubleClick(Offset(width * 0.85f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_forward_five)).assertIsDisplayed()
        compose.onNodeWithText("5s", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(95_000L, 90_000L, 105_000L), seeks); assertEquals(0, playPause) }
        compose.onNodeWithText("Gesture video").assertIsDisplayed()
    }

    @Test fun verticalSwipesAdjustOnlyTheirOwnSideAndDoNotSeekOrHold() {
        showPlayer()
        video().performTouchInput { swipe(Offset(width * 0.15f, height * 0.7f), Offset(width * 0.15f, height * 0.3f), 300) }
        compose.runOnIdle { assertEquals(1f, brightness.last(), 0.01f); assertTrue(volumes.isEmpty()) }
        video().performTouchInput { swipe(Offset(width * 0.85f, height * 0.3f), Offset(width * 0.85f, height * 0.7f), 300) }
        compose.runOnIdle {
            assertEquals(0f, volumes.last(), 0.01f)
            assertEquals(0, playPause); assertTrue(seeks.isEmpty()); assertTrue(rates.isEmpty())
        }
    }

    @Test fun capabilityUpdateBetweenTapsKeepsTheDoubleTapAndMediaChangeClearsFeedback() {
        state.value = state.value.copy(canSeek = false, canSetSpeed = false)
        showPlayer()
        video().performTouchInput { click(Offset(width * 0.15f, height * 0.35f)) }
        compose.runOnIdle { state.value = state.value.copy(canSeek = true, canSetSpeed = true) }
        compose.mainClock.advanceTimeBy(80)
        video().performTouchInput { click(Offset(width * 0.15f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(listOf(95_000L), seeks); assertEquals(0, playPause) }
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_rewind_five)).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(playbackIdentity = "replacement") }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("double_tap_seek_overlay").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Gesture video").assertIsDisplayed()
    }

    @Test fun canceledOrMultitouchSwipesNeverCommitASeek() {
        showPlayer()
        video().performTouchInput {
            down(Offset(width * 0.2f, height * 0.35f))
            moveTo(Offset(width * 0.7f, height * 0.35f))
            cancel()
        }
        video().performTouchInput {
            down(0, Offset(width * 0.2f, height * 0.35f))
            moveTo(0, Offset(width * 0.7f, height * 0.35f))
            down(1, Offset(width * 0.8f, height * 0.4f))
            up(1); up(0)
        }
        compose.runOnIdle { assertTrue(seeks.isEmpty()); assertEquals(0, playPause) }
    }

    @Test fun horizontalSwipeCommitsOneBoundedSeek() {
        showPlayer()
        video().performTouchInput { swipe(Offset(width * 0.2f, height * 0.45f), Offset(width * 0.7f, height * 0.45f), 300) }
        compose.runOnIdle {
            assertEquals(1, seeks.size)
            assertTrue(seeks.single() in 155_000L..165_000L)
            assertEquals(0, playPause)
            assertTrue(rates.isEmpty())
        }
    }

    @Test fun holdSlidesIntoSlowMotionAndReleaseOrIdentityChangeEndsLease() {
        showPlayer()
        video().performTouchInput { down(Offset(width * 0.7f, height * 0.45f)) }
        compose.mainClock.advanceTimeBy(650)
        compose.runOnIdle { assertEquals(2f, rates.last(), 0f) }
        video().performTouchInput { moveTo(Offset(width * 0.05f, height * 0.45f)) }
        compose.runOnIdle { assertEquals(0.25f, rates.last(), 0f) }
        video().performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(1L), ended); assertTrue(seeks.isEmpty()) }
        video().performTouchInput { down(Offset(width * 0.5f, height * 0.35f)) }
        compose.mainClock.advanceTimeBy(650)
        compose.runOnIdle { state.value = state.value.copy(playbackIdentity = "occurrence-2") }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(listOf(1L, 2L), ended) }
        video().performTouchInput { up() }
        compose.runOnIdle { assertEquals(0, playPause) }
    }

    @Test fun holdSwipeUpLocksSpeedAutoHidesAfterThreeSecondsAndRestoresWithControls() {
        showPlayer()
        // Controls start visible; entering long-press hides them and releasing keeps fullscreen immersive.
        compose.onNodeWithText("Gesture video").assertIsDisplayed()
        video().performTouchInput { down(Offset(width * 0.5f, height * 0.65f)) }
        compose.mainClock.advanceTimeBy(650)
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed()
        video().performTouchInput { moveTo(Offset(width * 0.5f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle {
            assertEquals(listOf(2f), committedSpeeds)
            assertTrue(ended.isEmpty())
        }
        // Controls stay hidden after release while locked speed pill remains visible for 3s.
        compose.onNodeWithText("Gesture video").assertDoesNotExist()
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed()

        // After 3s, the locked speed pill auto-hides for unobstructed playback.
        compose.mainClock.advanceTimeBy(3_100)
        compose.onNodeWithTag("player_speed_overlay").assertDoesNotExist()

        // Tapping the screen to show controls restores the locked speed pill as well.
        video().performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }
        compose.mainClock.advanceTimeBy(450)
        compose.onNodeWithText("Gesture video").assertIsDisplayed()
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed()

        // Tapping the restored top speed pill unlocks immediately back to 1x.
        compose.onNodeWithTag("player_speed_overlay").performClick()
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle { assertEquals(listOf(2f, 1f), committedSpeeds) }
        compose.onNodeWithTag("player_speed_overlay").assertDoesNotExist()

        // Sliding horizontally across 1x while locked keeps lock active into slow-motion (0.5x),
        // without needing a second upward swipe; releasing directly at 1x restores instead of locking.
        video().performTouchInput { down(Offset(width * 0.6f, height * 0.65f)) }
        compose.mainClock.advanceTimeBy(650)
        video().performTouchInput { moveTo(Offset(width * 0.6f, height * 0.30f)) }
        compose.mainClock.advanceTimeByFrame()
        // Cross 1x (width * 0.35f) and continue to 0.5x (width * 0.225f) while holding.
        video().performTouchInput { moveTo(Offset(width * 0.35f, height * 0.30f)) }
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { moveTo(Offset(width * 0.225f, height * 0.30f)) }
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle {
            assertEquals(listOf(2f, 1f, 0.5f), committedSpeeds)
            assertTrue(ended.isEmpty())
        }
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(250)

        // Holding, locking at 2x, sliding to 1x and releasing restores instead of locking at 1x.
        video().performTouchInput { down(Offset(width * 0.6f, height * 0.65f)) }
        compose.mainClock.advanceTimeBy(650)
        video().performTouchInput { moveTo(Offset(width * 0.6f, height * 0.30f)) }
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { moveTo(Offset(width * 0.35f, height * 0.30f)) }
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle {
            assertEquals(listOf(2f, 1f, 0.5f, 1f), committedSpeeds)
            assertEquals(1, ended.size)
        }
        compose.onNodeWithText("Gesture video").assertDoesNotExist()
        compose.onNodeWithTag("player_speed_overlay").assertDoesNotExist()
    }

    @Test fun quickMenuControlsConsumeTouchesAndDismiss() {
        showPlayer()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_quick_menu)).performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_close_menu)).assertIsDisplayed().performTouchInput { click() }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_close_menu)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, playPause); assertTrue(seeks.isEmpty()); assertTrue(rates.isEmpty()) }
    }

    @Test fun timelineCommitsOnceAndCancelKeepsPosition() {
        showPlayer()
        val timeline = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        timeline.performTouchInput { swipe(Offset(width * 0.3f, height / 2f), Offset(width * 0.8f, height / 2f), 300) }
        compose.runOnIdle { assertEquals(1, seeks.size); assertTrue(seeks.single() in 300_000L..340_000L) }
        timeline.performTouchInput { down(center); moveTo(Offset(width * 0.1f, height / 2f)); cancel() }
        compose.runOnIdle { assertEquals(1, seeks.size); assertEquals(0, playPause); assertTrue(rates.isEmpty()) }
        timeline.performTouchInput { down(center); moveTo(Offset(width * 0.6f, height / 2f)) }
        compose.runOnIdle { state.value = state.value.copy(playbackIdentity = "replacement", durationMs = 100_000L) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performTouchInput { up() }
        compose.runOnIdle { assertEquals(1, seeks.size) }
    }

    @Test fun lockedVideoIgnoresPlaybackGesturesUntilUnlocked() {
        showPlayer()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_lock_controls)).performClick()
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { doubleClick(center) }
        video().performTouchInput { doubleClick(Offset(width * 0.15f, height * 0.35f)) }
        video().performTouchInput { swipe(Offset(width * 0.85f, height * 0.3f), Offset(width * 0.85f, height * 0.7f), 300) }
        compose.mainClock.advanceTimeBy(400)
        compose.runOnIdle { assertEquals(0, playPause); assertTrue(seeks.isEmpty()); assertTrue(rates.isEmpty()); assertTrue(volumes.isEmpty()); assertTrue(brightness.isEmpty()) }
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_unlock_controls)).performClick()
        compose.mainClock.advanceTimeByFrame()
        video().performTouchInput { doubleClick(Offset(width * 0.5f, height * 0.35f)) }
        compose.mainClock.advanceTimeBy(400)
        compose.runOnIdle { assertEquals(1, playPause) }
    }

    private fun showPlayer() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            FullscreenPlayerScreen(state.value, videoContent = { Box {} }, onExit = {}, onPlayPause = { playPause++ },
                onSeekTo = { seeks += it }, onPlaybackSpeedChange = { committedSpeeds += it; state.value = state.value.copy(playbackSpeed = it) }, onVolumeChange = { volumes += it }, onRepeatModeChange = {},
                onSelectTrack = { _, _ -> }, onOpenSubtitle = {}, onBeginTemporarySpeed = { ++token },
                onTemporarySpeedChange = { _, rate -> rates += rate }, onEndTemporarySpeed = { ended += it },
                brightness = 0.5f, onBrightnessChange = { brightness += it })
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun video() = compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_video_area))
}
