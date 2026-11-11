// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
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
    private lateinit var host: ComponentActivity
    private lateinit var homeRowBounds: Rect

    private fun open(audio: Boolean = false) {
        source = if (audio) "content://io.github.joyelliot.zivplayer.test.fixtures/covered-audio.mp3" else "fixture:cover"
        compose.setContent {
            host = LocalActivity.current as ComponentActivity
            SideEffect { host.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            ZivPlayerApp(playerState = state, fullscreen = landscape, cancelledPlayback = cancelled,
                onVideoPresentationReady = { videoReady = it },
                recentMedia = listOf(RecentMediaUiItem("cover", "Cover fixture", sourceUri = source,
                    mimeType = if (audio) "audio/mpeg" else "video/mp4")),
                onOpenRecent = { sequence = PlaybackRequestSequencer.next() },
                rotationBasis = PlayerRotationBasis(0, false), onFullscreenChange = { landscape = it })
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

    private fun loaded(audio: Boolean = false) = PlayerUiState(
        mediaId = "cover", sourceUri = source, playbackIdentity = "cover:$sequence",
        playbackRequestSequence = sequence, queueIndex = 0, title = "Cover fixture",
        playbackStatus = PlayerPlaybackStatus.PAUSED, hasVideo = !audio,
        orientationAspectRatio = if (audio) null else 16f / 9,
        tracks = listOf(PlayerTrackUiItem("audio", PlayerTrackKind.AUDIO, "Audio", true)),
    )

    @Test fun videoPreviewFadesToBlackBeforeMetadataWithoutRotating() {
        open()
        finishOpening()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.runOnIdle { assertFalse(landscape); assertFalse(videoReady) }
        compose.runOnIdle { state = loaded() }
        compose.waitForIdle()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.onNodeWithTag("video_waiting_artwork").assertDoesNotExist()
        compose.runOnIdle { assertFalse("Late widescreen dimensions must not rotate a home opening", landscape) }
        var token = 0L
        compose.runOnIdle {
            token = VideoSurfaceRequests.claim()
            VideoSurfaceRequests.markRendered(RenderedVideoFrame(token, "cover", sequence - 1, 0))
        }
        compose.runOnIdle { assertFalse(videoReady) }
        compose.runOnIdle { VideoSurfaceRequests.markRendered(RenderedVideoFrame(token, "cover", sequence, 0)) }
        compose.waitForIdle()
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.runOnIdle { assertTrue(videoReady); assertFalse(landscape); VideoSurfaceRequests.release(token) }
    }

    @Test fun backBeforeMetadataReturnsToTheHomeRow() {
        open()
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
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
        compose.waitForIdle()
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
