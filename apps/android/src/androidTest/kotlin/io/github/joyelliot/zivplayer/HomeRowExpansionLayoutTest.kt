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
import kotlin.math.abs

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
                                        Box(Modifier.size(12.dp).background(if (index == 1) Color.Red else Color.Blue)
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

    @Test fun actualRowGrowsAndMovesItsContentsAndBothNeighbours() {
        showList()
        val before = compose.runOnIdle { (0..2).map(::row) }
        val markerBefore = compose.runOnIdle { bounds(markers.getValue(1)).center }
        compose.onNodeWithText("File 1").performClick()
        for (p in listOf(0.20f, 0.45f)) {
            compose.runOnIdle { progress = p }
            val marker = compose.runOnIdle {
                val current = row(1)
                val up = before[1].top * p
                val down = (root.size.height - before[1].bottom) * p
                assertEquals(before[1].top - up, current.top, 2f)
                assertEquals(before[1].bottom + down, current.bottom, 2f)
                assertEquals(before[0].bottom - up, row(0).bottom, 2f)
                assertEquals(before[2].top + down, row(2).top, 2f)
                val moved = bounds(markers.getValue(1)).center
                assertEquals(current.center.y - before[1].center.y, moved.y - markerBefore.y, 2f)
                moved
            }
            val pixels = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
            val actual = pixels[marker.x.toInt(), marker.y.toInt()]
            assertEquals(1f - p, actual.red, 0.04f)
            assertTrue(actual.green < 0.04f)
            if (abs(marker.y - markerBefore.y) > compose.runOnIdle { markers.getValue(1).size.height }) {
                val old = pixels[markerBefore.x.toInt(), markerBefore.y.toInt()]
                assertTrue("No second copy of the artwork at the starting position", old.red - old.green < 0.1f)
            }
        }
        compose.runOnIdle { progress = 1f }
        compose.runOnIdle {
            val full = row(1)
            assertEquals(0f, full.left, 1f)
            assertEquals(0f, full.top, 1f)
            assertEquals(root.size.width.toFloat(), full.right, 1f)
            assertEquals(root.size.height.toFloat(), full.bottom, 1f)
        }
        val full = compose.onNodeWithTag("screen").captureToImage().toPixelMap()
        assertTrue(full[full.width / 2, full.height / 2].red < 0.01f)
    }

    @Test fun cancellingAPartiallyVisibleRowRestoresTheOriginalScrollAndBounds() {
        showList(firstIndex = 5, offset = 32)
        val before = compose.runOnIdle { row(5) }
        compose.onNodeWithText("File 5").performClick()
        compose.runOnIdle { progress = 0.4f }
        compose.runOnIdle { assertTrue(row(5).height > before.height) }
        compose.runOnIdle { progress = 0f; origin = null }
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
                BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { root = it }) {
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
        compose.onNodeWithText("Clip_1.mp4").performClick()
        for (p in listOf(0.25f, 0.55f, 0.85f)) {
            compose.runOnIdle { progress = p }
            compose.waitForIdle()
            compose.runOnIdle {
                val above = bounds(checkNotNull(rowAnchors.getValue("Clip_0.mp4").coordinates))
                val expanding = bounds(checkNotNull(rowAnchors.getValue("Clip_1.mp4").coordinates))
                val below = bounds(checkNotNull(rowAnchors.getValue("Clip_2.mp4").coordinates))
                assertTrue(
                    "Row above must stay above expanding row at p=$p (above.bottom=${above.bottom}, expanding.top=${expanding.top})",
                    above.bottom <= expanding.top + 2f,
                )
                assertTrue(
                    "Following row must move in lockstep below expanding row at p=$p (below.top=${below.top}, expanding.bottom=${expanding.bottom})",
                    below.top >= expanding.bottom - 2f,
                )
            }
        }
        compose.runOnIdle { progress = 1f }
        compose.waitForIdle()
        compose.runOnIdle {
            val full = bounds(checkNotNull(rowAnchors.getValue("Clip_1.mp4").coordinates))
            assertEquals(0f, full.top, 2f)
            assertEquals(root.size.height.toFloat(), full.bottom, 2f)
            val belowCoord = rowAnchors["Clip_2.mp4"]?.coordinates
            if (belowCoord?.isAttached == true) {
                val below = bounds(belowCoord)
                assertTrue(
                    "Following row must be pushed completely below screen at p=1 (below.top=${below.top}, height=${root.size.height})",
                    below.top >= root.size.height - 2f,
                )
            }
        }
    }
}
