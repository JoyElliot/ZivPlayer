// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import android.content.res.Configuration
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.joyelliot.zivplayer.feature.player.*
import io.github.joyelliot.zivplayer.platform.playback.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeCoverOpeningInteractionTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val compose = createComposeRule()
    private var state by mutableStateOf(PlayerUiState())
    private var sequence = 0L
    private var cancelled by mutableStateOf<Long?>(null)
    private var videoReady = false
    private var source = "fixture:cover"
    private var landscape by mutableStateOf(false)
    private var entryLandscape = false
    private var rotationUnavailable by mutableStateOf(false)
    private var cancelledOpening: Long? = null
    private lateinit var host: ComponentActivity
    private lateinit var homeRowBounds: Rect

    private fun open(audio: Boolean = false) {
        source = if (audio) "content://io.github.joyelliot.zivplayer.test.fixtures/covered-audio.mp3" else "fixture:cover"
        compose.setContent {
            host = LocalActivity.current as ComponentActivity
            entryLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            SideEffect { host.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            ZivPlayerApp(playerState = state, fullscreen = landscape, cancelledPlayback = cancelled,
                rotationUnavailable = rotationUnavailable, onCancelPendingPlayback = { cancelledOpening = it },
                onVideoPresentationReady = { videoReady = it },
                recentMedia = listOf(RecentMediaUiItem("cover", "Cover fixture", sourceUri = source,
                    mimeType = if (audio) "audio/mpeg" else "video/mp4")),
                onOpenRecent = { sequence = PlaybackRequestSequencer.next() },
                rotationBasis = PlayerRotationBasis(host.display?.rotation ?: 0, entryLandscape), onFullscreenChange = { landscape = it })
        }
        compose.onNodeWithTag("app_queue").performClick()
        if (audio) compose.waitUntil(10_000) { compose.onAllNodesWithTag("audio_cover", true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        homeRowBounds = compose.onNodeWithTag("history_cover").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("history_cover").performClick()
        compose.mainClock.advanceTimeBy(16)
        compose.onNodeWithTag("home_cover_opening").assertExists()
    }

    private fun finishOpening() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun loaded(audio: Boolean = false, aspect: Float = if (entryLandscape) 16f / 9 else 9f / 16) = PlayerUiState(
        mediaId = "cover", sourceUri = source, playbackIdentity = "cover:$sequence",
        playbackRequestSequence = sequence, queueIndex = 0, title = "Cover fixture",
        playbackStatus = PlayerPlaybackStatus.PAUSED, hasVideo = !audio,
        orientationAspectRatio = if (audio) null else aspect,
        tracks = listOf(PlayerTrackUiItem("audio", PlayerTrackKind.AUDIO, "Audio", true)),
    )

    @Test fun oppositeOrientationStaysBehindTheRowUntilTheWindowHandoff() {
        open()
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertExists()
        compose.runOnIdle { assertFalse(landscape); assertFalse(videoReady) }
        compose.runOnIdle { state = loaded(aspect = if (entryLandscape) 9f / 16 else 16f / 9) }
        compose.waitForIdle()
        compose.onNodeWithTag("home_cover_opening").assertExists()
        compose.onNodeWithTag("video_waiting_artwork").assertDoesNotExist()
        compose.runOnIdle { assertTrue(landscape) }
        var token = 0L
        compose.runOnIdle {
            token = VideoSurfaceRequests.claim()
            VideoSurfaceRequests.markRendered(RenderedVideoFrame(token, "cover", sequence - 1, 0))
        }
        compose.runOnIdle { assertFalse(videoReady) }
        compose.runOnIdle { VideoSurfaceRequests.markRendered(RenderedVideoFrame(token, "cover", sequence, 0)) }
        compose.runOnIdle { assertFalse("Even a matching frame waits for the handoff", videoReady) }
        // The test host keeps its entry orientation. Exercise the in-app fallback.
        compose.runOnIdle { rotationUnavailable = true }
        compose.waitForIdle()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.runOnIdle { assertTrue(videoReady); assertTrue(landscape); VideoSurfaceRequests.release(token) }
    }

    @Test fun sameOrientationFrameWaitsForTheRowToFillTheWindow() {
        open()
        var token = 0L
        compose.runOnIdle {
            state = loaded()
            token = VideoSurfaceRequests.claim()
            VideoSurfaceRequests.markRendered(RenderedVideoFrame(token, "cover", sequence, 0))
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag("home_cover_opening").assertExists()
        compose.runOnIdle { assertFalse(videoReady); assertFalse(landscape) }
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.runOnIdle { assertTrue(videoReady); assertFalse(landscape); VideoSurfaceRequests.release(token) }
    }

    @Test fun backBeforeMetadataReturnsToTheHomeRow() {
        open()
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(sequence, cancelledOpening) }
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.onNodeWithTag("history_cover").assertIsDisplayed()
        compose.onNodeWithTag("app_audio").performClick()
        compose.onNodeWithTag("app_audio").assertIsSelected()
    }

    @Test fun cancellingAnOpeningCannotClickThroughTheOpaqueFrame() {
        open()
        compose.mainClock.advanceTimeBy(96)
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("home_cover_opening").assertExists()
        val originalRequest = sequence
        compose.onRoot().performTouchInput { click(homeRowBounds.center) }
        compose.runOnIdle { assertEquals(originalRequest, sequence) }
        finishOpening()
        compose.onNodeWithTag("history_cover").assertIsDisplayed()
    }

    @Test fun returningWhileWaitingDoesNotRevealUnrenderedVideo() {
        open()
        compose.runOnIdle { state = loaded() }
        finishOpening()
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(videoReady) }
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.onNodeWithTag("video_waiting_artwork").assertExists()
    }

    @Test fun explicitCancellationReleasesAWaitingCover() {
        open()
        compose.runOnIdle { cancelled = sequence }
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.onNodeWithTag("history_cover").assertIsDisplayed()
    }

    @Test fun musicCoverBecomesFullscreenArtworkWithoutWaitingForVideo() {
        open(audio = true)
        compose.runOnIdle { state = loaded(audio = true) }
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.onNodeWithTag("player_audio_artwork").assertIsDisplayed()
        val artwork = compose.onNodeWithTag("player_audio_artwork").captureToImage()
        val pixels = artwork.toPixelMap()
        val color = pixels[(artwork.width * 0.3f).toInt(), artwork.height / 2]
        assertTrue("The embedded blue cover must reach the fullscreen artwork", color.blue > color.red + 0.1f)
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { compose.onNodeWithTag("mini_player", true).isDisplayed() }
        compose.onNodeWithTag("player_audio_artwork").assertDoesNotExist()
        compose.onNodeWithTag("mini_player", true).assertIsDisplayed()
    }

    @Test fun nextMediaCannotBeHiddenByAnUnrenderedPreviousCover() {
        open()
        compose.runOnIdle { state = loaded() }
        finishOpening()
        compose.runOnIdle { state = loaded().copy(mediaId = "next", sourceUri = "fixture:next", playbackIdentity = "next", queueIndex = 1) }
        compose.waitForIdle()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
    }
}
