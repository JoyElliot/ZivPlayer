// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.designsystem.ZivPlaybackSlider
import io.github.joyelliot.zivplayer.feature.player.FullscreenPlayerScreen
import io.github.joyelliot.zivplayer.feature.player.PlayerConnectionStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerQueuePanel
import io.github.joyelliot.zivplayer.feature.player.PlayerQueueUiItem
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickMenu
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickOption
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickPage
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackUiItem
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.VideoTransformState
import io.github.joyelliot.zivplayer.feature.player.R as PlayerR
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Black-box layout, geometry, and R5 invariant acceptance tests for the redesigned
 * fullscreen player, quick menu, and side panel.
 */
class FullscreenPlayerLayoutTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun landscapeTopAndBottomBarsStayWithinCompactScrimHeightBudgets() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                FullscreenPlayerScreen(
                    state = sampleVideoState(durationMs = 120_000L),
                    videoContent = { Box {} },
                    onExit = {},
                    onPlayPause = {},
                    onSeekTo = {},
                    onPlaybackSpeedChange = {},
                    onVolumeChange = {},
                    onRepeatModeChange = {},
                    onSelectTrack = { _, _ -> },
                    onOpenSubtitle = {},
                    onBeginTemporarySpeed = { null },
                    onTemporarySpeedChange = { _, _ -> },
                    onEndTemporarySpeed = {},
                    videoOptions = listOf(PlayerQuickOption("fit", "Fit", selected = true)),
                    canPrevious = true,
                    canNext = true,
                    onRotate = {},
                    onScreenshot = {},
                    contentInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.requiredSize(800.dp, 400.dp),
                )
            }
        }
        compose.waitForIdle()

        val topBounds = compose.onNodeWithTag("player_top_bar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val bottomBounds = compose.onNodeWithTag("player_bottom_bar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("Expected player_top_bar height <= 54.dp, got ${topBounds.height}", topBounds.height <= 54f)
        assertTrue("Expected player_bottom_bar height <= 96.dp, got ${bottomBounds.height}", bottomBounds.height <= 96f)
        assertTrue(
            "Expected combined top + bottom bar height <= 150.dp, got ${topBounds.height + bottomBounds.height}",
            topBounds.height + bottomBounds.height <= 150f,
        )
    }

    @Test
    fun quickMenuMainRowsMaintainUniformTileHeightsAndWidthsWithAndWithoutScreenshot() {
        val state = mutableStateOf(sampleVideoState(durationMs = 600_000L))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(800.dp, 640.dp).testTag("player_test_container")) {
                    PlayerQuickMenu(
                        state = state.value,
                        onDismiss = {},
                        onPlaybackSpeedChange = {},
                        onVolumeChange = {},
                        onRepeatModeChange = {},
                        onSelectTrack = { _, _ -> },
                        onOpenSubtitle = {},
                        videoOptions = listOf(PlayerQuickOption("fit", "Fit", selected = true)),
                        onQueue = {},
                        contentInsets = WindowInsets(0, 0, 0, 0),
                        onSleepTimerSelect = {},
                        onAbLoopAction = {},
                        onScreenshot = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val row1 = listOf(
            "player_quick_tile_speed",
            "player_quick_tile_audio",
            "player_quick_tile_subtitles",
        ).map { tag -> compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val row2 = listOf(
            "player_quick_tile_fit",
            "player_quick_tile_repeat",
            "player_quick_tile_queue",
        ).map { tag -> compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val row3 = listOf(
            "player_quick_tile_timer",
            "player_quick_tile_ab_loop",
            "player_quick_tile_screenshot",
        ).map { tag -> compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot }

        assertUniformRowBounds("main row 1", row1)
        assertUniformRowBounds("main row 2", row2)
        assertUniformRowBounds("main row 3", row3)

        val expectedWidth = row1.first().width
        assertTrue(
            "Expected row 2 width ${row2.first().width} to match row 1 width $expectedWidth",
            abs(row2.first().width - expectedWidth) <= 1f,
        )
        assertTrue(
            "Expected row 3 width ${row3.first().width} to match row 1 width $expectedWidth",
            abs(row3.first().width - expectedWidth) <= 1f,
        )

        // Audio-only playback omits the Screenshot tile; Timer and A-B Loop must retain exact 1/3 column width.
        compose.runOnIdle {
            state.value = state.value.copy(
                hasVideo = false,
                canRenderVideo = false,
                tracks = listOf(PlayerTrackUiItem("audio-1", PlayerTrackKind.AUDIO, "AAC Stereo", selected = true)),
            )
        }
        compose.waitForIdle()

        compose.onNodeWithTag("player_quick_tile_screenshot").assertDoesNotExist()
        val audioRow3 = listOf(
            "player_quick_tile_timer",
            "player_quick_tile_ab_loop",
        ).map { tag -> compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        assertUniformRowBounds("audio-only row 3", audioRow3)
        assertTrue(
            "Expected audio-only tile width ${audioRow3.first().width} to stay $expectedWidth",
            abs(audioRow3.first().width - expectedWidth) <= 1f,
        )
    }

    @Test
    fun quickMenuVideoTransformTilesMaintainUniformRowHeightAndWidth() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(800.dp, 640.dp)) {
                    PlayerQuickMenu(
                        state = sampleVideoState(),
                        onDismiss = {},
                        onPlaybackSpeedChange = {},
                        onVolumeChange = {},
                        onRepeatModeChange = {},
                        onSelectTrack = { _, _ -> },
                        onOpenSubtitle = {},
                        videoOptions = listOf(PlayerQuickOption("fit", "Fit", selected = true)),
                        initialPage = PlayerQuickPage.VIDEO,
                        contentInsets = WindowInsets(0, 0, 0, 0),
                        onVideoTransformChange = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val transformTiles = listOf(
            context.getString(PlayerR.string.player_rotate_video),
            context.getString(PlayerR.string.player_flip_horizontal),
            context.getString(PlayerR.string.player_flip_vertical),
        ).map { label ->
            compose.onNode(hasClickAction() and hasAnyDescendant(hasText(label)), useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        }

        assertUniformRowBounds("video transform row", transformTiles)
    }

    @Test
    fun sidePanelSurfaceSitsFlushWithTopBottomAndEndBoundsAcrossInsets() {
        val insets = mutableStateOf(WindowInsets(0, 0, 0, 0))
        val showQueue = mutableStateOf(false)
        val queueItems = (0 until 12).map { idx ->
            PlayerQueueUiItem(index = idx, title = "Episode ${idx + 1}", selected = idx == 0)
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(800.dp, 400.dp).testTag("player_test_container")) {
                    if (showQueue.value) {
                        PlayerQueuePanel(
                            state = sampleVideoState().copy(queue = queueItems, queueIndex = 0, canSelectQueueItem = true),
                            onDismiss = {},
                            onSelect = {},
                            contentInsets = insets.value,
                        )
                    } else {
                        PlayerQuickMenu(
                            state = sampleVideoState(),
                            onDismiss = {},
                            onPlaybackSpeedChange = {},
                            onVolumeChange = {},
                            onRepeatModeChange = {},
                            onSelectTrack = { _, _ -> },
                            onOpenSubtitle = {},
                            contentInsets = insets.value,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        assertSidePanelFlush()

        compose.runOnIdle { insets.value = WindowInsets(left = 0, top = 20, right = 12, bottom = 24) }
        compose.waitForIdle()
        assertSidePanelFlush()

        // Verify PlayerQueuePanel also sits flush and applies bottom inset padding inside its scroll container.
        compose.runOnIdle { showQueue.value = true }
        compose.waitForIdle()
        assertSidePanelFlush()

        val container = compose.onNodeWithTag("player_test_container").fetchSemanticsNode().boundsInRoot
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            .performScrollToIndex(11)
        compose.waitForIdle()
        val lastItem = compose.onNode(hasClickAction() and hasAnyDescendant(hasText("Episode 12")), useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(
            "Expected scrolled last item bottom ${lastItem.bottom} to respect bottom inset inside ${container.bottom}",
            lastItem.bottom <= container.bottom - 20f,
        )
    }

    @Test
    fun compactBoundaryTransportAndSideActionsStayVisibleWithoutOverlap() {
        val width = mutableStateOf(480.dp)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(width.value, 400.dp).testTag("player_test_container")) {
                    FullscreenPlayerScreen(
                        state = sampleVideoState(durationMs = 120_000L),
                        videoContent = { Box {} },
                        onExit = {},
                        onPlayPause = {},
                        onSeekTo = {},
                        onPlaybackSpeedChange = {},
                        onVolumeChange = {},
                        onRepeatModeChange = {},
                        onSelectTrack = { _, _ -> },
                        onOpenSubtitle = {},
                        onBeginTemporarySpeed = { null },
                        onTemporarySpeedChange = { _, _ -> },
                        onEndTemporarySpeed = {},
                        videoOptions = listOf(PlayerQuickOption("fit", "Fit", selected = true)),
                        canPrevious = true,
                        canNext = true,
                        onRotate = {},
                        contentInsets = WindowInsets(0, 0, 0, 0),
                    )
                }
            }
        }

        val orderedDescriptions = listOf(
            context.getString(PlayerR.string.player_lock_controls),
            context.getString(PlayerR.string.player_speed, "1×"),
            context.getString(PlayerR.string.player_previous),
            context.getString(PlayerR.string.player_play),
            context.getString(PlayerR.string.player_next),
            context.getString(PlayerR.string.player_video_fit),
            context.getString(PlayerR.string.player_queue),
            context.getString(PlayerR.string.player_rotate),
        )

        for (testWidth in listOf(480.dp, 500.dp, 520.dp, 600.dp)) {
            compose.runOnIdle { width.value = testWidth }
            compose.waitForIdle()
            val container = compose.onNodeWithTag("player_test_container").fetchSemanticsNode().boundsInRoot
            val bounds = orderedDescriptions.map { desc ->
                compose.onNodeWithContentDescription(desc)
                    .assertIsDisplayed()
                    .assertIsEnabled()
                    .fetchSemanticsNode()
                    .boundsInRoot
            }
            bounds.forEachIndexed { idx, rect ->
                assertTrue(
                    "Button ${orderedDescriptions[idx]} clipped vertically at $testWidth: $rect vs $container",
                    rect.top >= container.top - 0.5f && rect.bottom <= container.bottom + 0.5f,
                )
                assertTrue(
                    "Button ${orderedDescriptions[idx]} clipped horizontally at $testWidth: $rect vs $container",
                    rect.left >= container.left - 0.5f && rect.right <= container.right + 0.5f,
                )
            }
            for (i in bounds.indices) {
                for (j in i + 1 until bounds.size) {
                    assertTrue(
                        "2D overlap at $testWidth between ${orderedDescriptions[i]} (${bounds[i]}) and ${orderedDescriptions[j]} (${bounds[j]})",
                        !bounds[i].overlaps(bounds[j]),
                    )
                }
            }
            if (testWidth >= 520.dp) {
                for (i in 0 until bounds.lastIndex) {
                    val left = bounds[i]
                    val right = bounds[i + 1]
                    assertTrue(
                        "Horizontal overlap at $testWidth between ${orderedDescriptions[i]} ($left) and ${orderedDescriptions[i + 1]} ($right)",
                        left.right <= right.left + 0.5f,
                    )
                }
            }
        }
    }

    @Test
    fun quickPillsStripScrollsCleanlyInNarrowPortraitAndRightAlignsSkipIntroWhenWide() {
        val size = mutableStateOf(360.dp to 700.dp)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                FullscreenPlayerScreen(
                    state = sampleVideoState(positionMs = 15_000L, durationMs = 1_200_000L),
                    videoContent = { Box {} },
                    onExit = {},
                    onPlayPause = {},
                    onSeekTo = {},
                    onPlaybackSpeedChange = {},
                    onVolumeChange = {},
                    onRepeatModeChange = {},
                    onSelectTrack = { _, _ -> },
                    onOpenSubtitle = {},
                    onBeginTemporarySpeed = { null },
                    onTemporarySpeedChange = { _, _ -> },
                    onEndTemporarySpeed = {},
                    videoTransform = VideoTransformState(zoom = 1.5f),
                    onVideoTransformChange = {},
                    contentInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.requiredSize(size.value.first, size.value.second),
                )
            }
        }
        compose.waitForIdle()

        // Activate A-B loop point A and 15-min sleep timer through the quick menu.
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_quick_menu)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("player_quick_tile_ab_loop").performScrollTo().performClick()
        compose.onNodeWithTag("player_quick_tile_timer").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(PlayerR.string.player_sleep_minutes, 15)).performClick()
        compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_close_menu)).performClick()
        compose.waitForIdle()

        val abText = context.getString(PlayerR.string.player_ab_waiting_b, "0:15")
        val zoomText = "${context.getString(PlayerR.string.player_zoom_indicator, "1.5×")} · ${context.getString(PlayerR.string.player_transform_reset)}"
        val skipIntroText = context.getString(PlayerR.string.player_skip_intro)

        val abBoundsNarrow = compose.onNodeWithText(abText).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText(zoomText).performScrollTo().assertIsDisplayed()
        val skipBoundsNarrow = compose.onNodeWithText(skipIntroText).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("Expected uncrushed Skip intro height >= 24.dp, got ${skipBoundsNarrow.height}", skipBoundsNarrow.height >= 24f)
        assertTrue(
            "Expected Skip intro chip height ${skipBoundsNarrow.height} to match A-B chip height ${abBoundsNarrow.height}",
            abs(skipBoundsNarrow.height - abBoundsNarrow.height) <= 2f,
        )

        // Wide landscape: all pills fit and Skip intro aligns to the right edge of the bottom bar.
        compose.runOnIdle { size.value = 840.dp to 400.dp }
        compose.waitForIdle()

        val bottomBar = compose.onNodeWithTag("player_bottom_bar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val zoomBoundsWide = compose.onNodeWithText(zoomText).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val skipBoundsWide = compose.onNodeWithText(skipIntroText).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected Skip intro ($skipBoundsWide) to sit to the right of Zoom pill ($zoomBoundsWide)",
            skipBoundsWide.left > zoomBoundsWide.right,
        )
        assertTrue(
            "Expected Skip intro right edge ${skipBoundsWide.right} near bottomBar right ${bottomBar.right}",
            bottomBar.right - skipBoundsWide.right <= 24f,
        )
    }

    @Test
    fun sliderDragDoesNotEmitThumbnailPreviewPopup() {
        val sliderVal = mutableStateOf(0.25f)
        val dragPreviews = mutableListOf<Float>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(320.dp, 64.dp).testTag("slider_host")) {
                    ZivPlaybackSlider(
                        value = sliderVal.value,
                        onValueChange = { sliderVal.value = it },
                        onValueChangeFinished = {},
                        description = "Regression timeline",
                        onDragValueChange = { dragPreviews += it },
                        modifier = Modifier.requiredSize(320.dp, 36.dp),
                    )
                }
            }
        }
        val standaloneSlider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        standaloneSlider.performTouchInput {
            down(Offset(width * 0.2f, height / 2f))
            moveTo(Offset(width * 0.7f, height / 2f))
        }
        compose.waitForIdle()
        assertEquals(1, compose.onNodeWithTag("slider_host").fetchSemanticsNode().children.size)
        compose.runOnIdle { assertTrue(dragPreviews.isNotEmpty()) }
        standaloneSlider.performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test
    fun regressionPreservesNoSliderThumbnailPopupAndSpeedLockAndTopHudContracts() {
        val state = mutableStateOf(
            sampleVideoState(positionMs = 100_000L, durationMs = 400_000L).copy(
                playbackStatus = PlayerPlaybackStatus.PLAYING,
                playWhenReady = true,
            ),
        )
        val seeks = mutableListOf<Long>()
        val committedSpeeds = mutableListOf<Float>()
        val tempRates = mutableListOf<Float>()
        val brightnessEvents = mutableListOf<Float>()
        var token = 0L

        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                FullscreenPlayerScreen(
                    state = state.value,
                    videoContent = { Box {} },
                    onExit = {},
                    onPlayPause = {},
                    onSeekTo = { seeks += it },
                    onPlaybackSpeedChange = {
                        committedSpeeds += it
                        state.value = state.value.copy(playbackSpeed = it)
                    },
                    onVolumeChange = {},
                    onRepeatModeChange = {},
                    onSelectTrack = { _, _ -> },
                    onOpenSubtitle = {},
                    onBeginTemporarySpeed = { ++token },
                    onTemporarySpeedChange = { _, rate -> tempRates += rate },
                    onEndTemporarySpeed = {},
                    brightness = 0.5f,
                    onBrightnessChange = { brightnessEvents += it },
                    contentInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.requiredSize(800.dp, 400.dp),
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()

        // R5: Timeline slider drag in FullscreenPlayerScreen commits seek without spawning a center seek/thumbnail preview.
        val timeline = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        timeline.performTouchInput {
            down(Offset(width * 0.25f, height / 2f))
            moveTo(Offset(width * 0.65f, height / 2f))
        }
        compose.mainClock.advanceTimeByFrame()
        timeline.performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(1, seeks.size) }

        // R5: Top brightness HUD appears within the top HUD padding band on left-side vertical swipe.
        val videoArea = compose.onNodeWithContentDescription(context.getString(PlayerR.string.player_video_area))
        videoArea.performTouchInput { down(Offset(width * 0.15f, height * 0.55f)) }
        compose.mainClock.advanceTimeByFrame()
        videoArea.performTouchInput { moveTo(Offset(width * 0.15f, height * 0.20f), 200) }
        compose.mainClock.advanceTimeBy(250)
        val brightnessPrefix = context.getString(PlayerR.string.player_brightness_description, 0).substringBefore("0")
        val hudNode = compose.onNode(
            SemanticsMatcher("brightness hud") { node ->
                val list = node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }
                list?.any { it.startsWith(brightnessPrefix) } == true
            },
        ).assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Expected top brightness HUD near PlayerTopHudTopPadding (<= 36.dp), got ${hudNode.boundsInRoot.top}",
            hudNode.boundsInRoot.top <= 36f,
        )
        videoArea.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle { assertTrue(brightnessEvents.isNotEmpty()) }

        // R5: Long-press speed overlay + swipe-up lock + tap unlock.
        videoArea.performTouchInput { down(Offset(width * 0.5f, height * 0.65f)) }
        compose.mainClock.advanceTimeBy(650)
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed()
        compose.onNodeWithTag("player_speed_hold_hint").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2f, tempRates.last(), 0f) }

        videoArea.performTouchInput { moveTo(Offset(width * 0.5f, height * 0.35f)) }
        compose.mainClock.advanceTimeByFrame()
        videoArea.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(250)

        compose.runOnIdle { assertEquals(listOf(2f), committedSpeeds) }
        compose.onNodeWithTag("player_speed_locked_icon", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("player_speed_overlay").assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle { assertEquals(listOf(2f, 1f), committedSpeeds) }
        compose.onNodeWithTag("player_speed_overlay").assertDoesNotExist()
    }

    private fun assertSidePanelFlush() {
        val container = compose.onNodeWithTag("player_test_container").fetchSemanticsNode().boundsInRoot
        val panel = compose.onNodeWithTag("player_side_panel_surface").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected side panel top ${panel.top} flush with container top ${container.top}",
            abs(panel.top - container.top) <= 1f,
        )
        assertTrue(
            "Expected side panel bottom ${panel.bottom} flush with container bottom ${container.bottom}",
            abs(panel.bottom - container.bottom) <= 1f,
        )
        assertTrue(
            "Expected side panel right ${panel.right} flush with container right ${container.right}",
            abs(panel.right - container.right) <= 1f,
        )
    }

    private fun assertUniformRowBounds(label: String, rects: List<androidx.compose.ui.geometry.Rect>) {
        assertTrue("Expected non-empty row for $label", rects.isNotEmpty())
        val first = rects.first()
        rects.drop(1).forEachIndexed { idx, rect ->
            assertTrue(
                "$label tile ${idx + 1} height ${rect.height} differs from tile 0 height ${first.height}",
                abs(rect.height - first.height) <= 1f,
            )
            assertTrue(
                "$label tile ${idx + 1} width ${rect.width} differs from tile 0 width ${first.width}",
                abs(rect.width - first.width) <= 1f,
            )
            assertTrue(
                "$label tile ${idx + 1} top ${rect.top} differs from tile 0 top ${first.top}",
                abs(rect.top - first.top) <= 1f,
            )
        }
    }

    private fun sampleVideoState(
        positionMs: Long = 15_000L,
        durationMs: Long? = 400_000L,
    ) = PlayerUiState(
        connectionStatus = PlayerConnectionStatus.CONNECTED,
        playbackStatus = PlayerPlaybackStatus.PAUSED,
        mediaId = "layout-media",
        playbackIdentity = "layout-occurrence-1",
        title = "Layout test video",
        positionMs = positionMs,
        durationMs = durationMs,
        playWhenReady = false,
        canPlayPause = true,
        canSeek = true,
        canSetSpeed = true,
        canSetRepeat = true,
        canSetVolume = true,
        volume = 0.5f,
        hasVideo = true,
        canRenderVideo = true,
    )
}
