// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryQueueWindowTest {
    private fun mediaList(count: Int): List<LibraryMedia> = (0 until count).map { i ->
        LibraryMedia(
            folderId = "folder-1",
            sourceUri = DurableMediaUri("content://test/item/$i"),
            title = "item-$i.mp4",
            mimeType = "video/mp4",
            relativePath = "item-$i.mp4",
            sizeBytes = 1024L,
            modifiedEpochMs = 1_000L,
        )
    }

    @Test
    fun preservesSmallListsVerbatim() {
        val items = mediaList(10)
        val (window, index) = buildLibraryQueueWindow(items, 4, maxSize = 500)
        assertEquals(10, window.size)
        assertEquals(4, index)
        assertEquals(items[4], window[index])
    }

    @Test
    fun slicesLargeListsAroundClickedIndexWithinLimit() {
        val items = mediaList(800)

        val (startWin, startIdx) = buildLibraryQueueWindow(items, 0, maxSize = 500)
        assertEquals(500, startWin.size)
        assertEquals(0, startIdx)
        assertEquals(items[0], startWin[startIdx])

        val (midWin, midIdx) = buildLibraryQueueWindow(items, 420, maxSize = 500)
        assertEquals(500, midWin.size)
        assertEquals(250, midIdx)
        assertEquals(items[420], midWin[midIdx])

        val (endWin, endIdx) = buildLibraryQueueWindow(items, 799, maxSize = 500)
        assertEquals(500, endWin.size)
        assertEquals(499, endIdx)
        assertEquals(items[799], endWin[endIdx])
    }
}
