// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryFolderStatus
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.designsystem.*
import io.github.joyelliot.zivplayer.feature.library.LibraryMediaKind
import io.github.joyelliot.zivplayer.feature.library.LibraryScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeRowExpansionLayoutTest {
    @get:Rule(order = 0) val foreground = DeviceForegroundRule()
    @get:Rule(order = 1) val compose = createComposeRule()
    private val anchors = mutableMapOf<Int, ZivLibraryRowAnchor>()
    private val markers = mutableMapOf<Int, LayoutCoordinates>()
    private lateinit var root: LayoutCoordinates
    private lateinit var list: LazyListState
    private var origin by mutableStateOf<HomePreviewOrigin?>(null)
    private var progress by mutableFloatStateOf(0f)

    private fun showList(firstIndex: Int = 0, offset: Int = 0) {
        compose.setContent {
            ZivTheme {
                BoxWithConstraints(Modifier.fillMaxSize().testTag("screen").onGloballyPositioned { root = it }) {
                    val window = IntSize(constraints.maxWidth, constraints.maxHeight)
                    list = rememberLazyListState(firstIndex, offset)
                    HomeRowExpansionLayout(origin, window, { progress }, 0f, Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize().background(Color.White)) {
                            Spacer(Modifier.fillMaxWidth().height(36.dp).testTag("header"))
                            LazyColumn(Modifier.weight(1f), state = list) {
                                items(18, key = { it }) { index ->
                                    ZivLibraryRow("File $index", "Video", ZivPlaybackIcon.PLAY, onClick = {
                                        val row = anchors.getValue(index)
                                        val coordinates = checkNotNull(row.coordinates)
                                        val visible = root.localBoundingBoxOf(coordinates, clipBounds = true)
                                        origin = HomePreviewOrigin(MediaPreviewRequest("test:$index", false),
                                            VideoFrame(visible.center.x, visible.center.y, visible.width, visible.height),
                                            null, row, coordinates.size.height)
                                    }, leading = {
                                        val anchor = checkNotNull(LocalZivLibraryRowAnchor.current)
                                        SideEffect { anchors[index] = anchor }
                                        Box(Modifier.size(16.dp).background(if (index == 1) Color.Red else Color.Blue)
                                            .onGloballyPositioned { markers[index] = it })
                                    })
                                }
                            }
                            Spacer(Modifier.fillMaxWidth().height(28.dp).testTag("footer"))
                        }
                    }
                }
            }
        }
    }

    private fun bounds(coord: LayoutCoordinates) = root.localBoundingBoxOf(coord, clipBounds = false)
    private fun row(index: Int) = bounds(checkNotNull(anchors.getValue(index).coordinates))

    @Test fun gpuSplitPushesNeighboursAndKeepsClickedRowAnchoredWithoutRelayout() {
        showList()
        val before = compose.runOnIdle { (0..2).map(::row) }
        val aboveMarkerBefore = compose.runOnIdle { bounds(markers.getValue(0)).center }
        val markerBefore = compose.runOnIdle { bounds(markers.getValue(1)).center }
        val belowMarkerBefore = compose.runOnIdle { bounds(markers.getValue(2)).center }
        compose.onNodeWithText("File 1").performClick()

        compose.runOnIdle { progress = 0.20f }
        compose.runOnIdle {
            // Underlying layout must stay untouched (zero per-frame SubcomposeLayout relayout).
            assertEquals(before[0], row(0))
            assertEquals(before[1], row(1))
            assertEquals(before[2], row(2))
            assertEquals(markerBefore, bounds(markers.getValue(1)).center)
        }
        val midPixels = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
        val anchored = midPixels[markerBefore.x.toInt(), markerBefore.y.toInt()]
        val expectedRed = 1f - homeRowExpansionDarken(0.20f)
        assertEquals("Clicked row marker stays anchored in place while darkening", expectedRed, anchored.red, 0.06f)
        assertTrue(anchored.green < 0.05f)

        val up = before[1].top * 0.20f
        val down = (root.size.height - before[1].bottom) * 0.20f
        val pushedAboveY = (aboveMarkerBefore.y - up).toInt()
        if (pushedAboveY in 0 until midPixels.height) {
            val pushedAbove = midPixels[aboveMarkerBefore.x.toInt(), pushedAboveY]
            assertTrue("Row above must shift upward in lockstep (color=$pushedAbove)", pushedAbove.blue > pushedAbove.red + 0.3f)
        }
        val pushedBelowY = (belowMarkerBefore.y + down).toInt()
        if (pushedBelowY in 0 until midPixels.height) {
            val pushedBelow = midPixels[belowMarkerBefore.x.toInt(), pushedBelowY]
            assertTrue("Row below must shift downward in lockstep (color=$pushedBelow)", pushedBelow.blue > pushedBelow.red + 0.3f)
        }

        compose.runOnIdle { progress = 0.45f }
        val darkPixels = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
        val darkened = darkPixels[markerBefore.x.toInt(), markerBefore.y.toInt()]
        assertTrue("Row content must finish fading to pure black by p=0.45 (color=$darkened)",
            darkened.red < 0.02f && darkened.green < 0.02f && darkened.blue < 0.02f)

        compose.runOnIdle { progress = 1f }
        val full = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
        val center = full[full.width / 2, full.height / 2]
        assertTrue("Screen center must be pure black at p=1 (color=$center)",
            center.red < 0.01f && center.green < 0.01f && center.blue < 0.01f)
    }

    @Test fun cancellingAPartiallyVisibleRowRestoresTheOriginalScrollAndBounds() {
        showList(firstIndex = 5, offset = 32)
        val before = compose.runOnIdle { row(5) }
        compose.onNodeWithText("File 5").performClick()
        compose.runOnIdle { progress = 0.4f }
        compose.onNodeWithTag("home_cover_opening").assertExists()
        compose.runOnIdle {
            assertEquals(5, list.firstVisibleItemIndex)
            assertEquals(32, list.firstVisibleItemScrollOffset)
        }
        compose.runOnIdle { progress = 0f; origin = null }
        compose.onNodeWithTag("home_cover_opening").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(before, row(5))
            assertEquals(5, list.firstVisibleItemIndex)
            assertEquals(32, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun expandingTheActivePagePreservesTheOtherTabsEndOfListPosition() {
        compose.setContent {
            ZivTheme {
                BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { root = it }) {
                    val window = IntSize(constraints.maxWidth, constraints.maxHeight)
                    HomeRowExpansionLayout(origin, window, { progress }, 0f, Modifier.fillMaxSize()) {
                        HomePager(rememberHomePagerState()) { page ->
                            when (page) {
                                0 -> Column {
                                    ZivLibraryRow("Selected file", "Video", ZivPlaybackIcon.PLAY, onClick = {
                                        val anchor = anchors.getValue(0)
                                        val rect = bounds(checkNotNull(anchor.coordinates))
                                        origin = HomePreviewOrigin(MediaPreviewRequest("test:0", false),
                                            VideoFrame(rect.center.x, rect.center.y, rect.width, rect.height),
                                            null, anchor, checkNotNull(anchor.coordinates).size.height)
                                    }, leading = {
                                        val anchor = checkNotNull(LocalZivLibraryRowAnchor.current)
                                        SideEffect { anchors[0] = anchor }
                                        Spacer(Modifier.size(48.dp))
                                    })
                                }
                                1 -> {
                                    list = rememberLazyListState(initialFirstVisibleItemIndex = 49)
                                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                                        items(50) { Spacer(Modifier.fillMaxWidth().height(48.dp)) }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
        val resting = compose.runOnIdle { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
        compose.onNodeWithText("Selected file").performClick()
        for (p in listOf(0.5f, 1f, 0f)) {
            compose.runOnIdle { progress = p }
            compose.runOnIdle { assertEquals(resting, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset) }
        }
    }

    @Test fun expandingLibraryScreenVideoRowPushesFollowingRowsInLockstepWithoutOverlap() {
        val folder = LibraryFolder("root", DurableMediaUri("content://test/tree/root"), "Storage", LibraryFolderStatus.READY, null, 6)
        val videos = (0..5).map { idx ->
            LibraryMedia("root", DurableMediaUri("content://test/Camera/Clip_$idx.mp4"), "Clip_$idx.mp4",
                "video/mp4", "Camera/Clip_$idx.mp4", 10_485_760L, 1_700_000_000_000L + idx * 1_000L, durationMs = 30_000L)
        }
        val rowAnchors = mutableMapOf<String, ZivLibraryRowAnchor>()
        compose.setContent {
            ZivTheme {
                BoxWithConstraints(Modifier.fillMaxSize().testTag("screen").onGloballyPositioned { root = it }) {
                    val window = IntSize(constraints.maxWidth, constraints.maxHeight)
                    HomeRowExpansionLayout(origin, window, { progress }, 0f, Modifier.fillMaxSize()) {
                        LibraryScreen(
                            folders = listOf(folder),
                            media = videos,
                            scanningFolderId = null,
                            scannedCount = 0,
                            message = null,
                            onAddFolder = {},
                            onScan = {},
                            onCancelScan = {},
                            onRemoveFolder = {},
                            onOpen = {},
                            onFavorite = {},
                            onHidden = {},
                            onOpenQueue = { items, clickedIndex ->
                                val item = items[clickedIndex]
                                val anchor = rowAnchors.getValue(item.title)
                                val coord = checkNotNull(anchor.coordinates)
                                val visible = root.localBoundingBoxOf(coord, clipBounds = true)
                                origin = HomePreviewOrigin(
                                    MediaPreviewRequest(item.sourceUri.value, false),
                                    VideoFrame(visible.center.x, visible.center.y, visible.width, visible.height),
                                    null,
                                    anchor,
                                    coord.size.height,
                                )
                            },
                            mediaKind = LibraryMediaKind.VIDEO,
                            mediaThumbnail = { item, mod ->
                                val anchor = checkNotNull(LocalZivLibraryRowAnchor.current)
                                SideEffect { rowAnchors[item.title] = anchor }
                                Box(mod.background(Color.DarkGray))
                            },
                        )
                    }
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Camera").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Camera").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Clip_3.mp4").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val clickedBounds = compose.runOnIdle { bounds(checkNotNull(rowAnchors.getValue("Clip_1.mp4").coordinates)) }
        compose.onNodeWithText("Clip_1.mp4").performClick()
        val startFrame = VideoFrame(clickedBounds.center.x, clickedBounds.center.y, clickedBounds.width, clickedBounds.height)

        for (p in listOf(0.50f, 0.85f)) {
            compose.runOnIdle { progress = p }
            compose.waitForIdle()
            val pixels = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
            val card = homeRowFrame(pixels.width.toFloat(), pixels.height.toFloat(), startFrame, p)
            val cardTop = (card.centerY - card.height * 0.5f).toInt()
            val cardBottom = (card.centerY + card.height * 0.5f).toInt()
            val sampleX = pixels.width / 2
            val nearBottomY = (cardBottom - 24).coerceIn(cardTop + 1, pixels.height - 1)
            val nearBottomColor = pixels[sampleX, nearBottomY]
            assertTrue(
                "Expanding card interior near bottom must stay pure black with no overlapping rows at p=$p (color=$nearBottomColor)",
                nearBottomColor.red < 0.02f && nearBottomColor.green < 0.02f && nearBottomColor.blue < 0.02f,
            )
        }
        compose.runOnIdle { progress = 1f }
        compose.waitForIdle()
        val full = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
        val bottomSample = full[full.width / 2, (full.height * 0.85f).toInt()]
        assertTrue(
            "Full expanded frame must remain pure black at p=1 (color=$bottomSample)",
            bottomSample.red < 0.02f && bottomSample.green < 0.02f && bottomSample.blue < 0.02f,
        )
    }
}
