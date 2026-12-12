// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStoreLibraryLogicTest {
    @Test
    fun buildsNormalizedRelativePathsFromModernAndLegacyColumns() {
        assertEquals("Movies/Anime/ep01.mkv", buildMediaStoreRelativePath("Movies/Anime/", "ep01.mkv"))
        assertEquals("Download/clip.mp4", buildMediaStoreRelativePath("/Download/", "clip.mp4"))
        assertEquals("clip.mp4", buildMediaStoreRelativePath("", "clip.mp4"))
        assertEquals(
            "Movies/Anime/ep01.mkv",
            buildMediaStoreRelativePath("/storage/emulated/0/Movies/Anime/ep01.mkv", "ep01.mkv", isAbsoluteDataPath = true),
        )
    }

    @Test
    fun mergeLibraryMediaDeduplicatesInFavorOfSafIndexedEntries() {
        val saf = listOf(
            LibraryMedia(
                folderId = "saf-1",
                sourceUri = DurableMediaUri("content://saf/ep01.mkv"),
                title = "Ep01.mkv",
                mimeType = "video/x-matroska",
                relativePath = "Ep01.mkv",
                sizeBytes = 10_000L,
                modifiedEpochMs = 1_000L,
            ),
        )
        val system = listOf(
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("content://media/external/video/media/1"),
                title = "ep01.mkv",
                mimeType = "video/x-matroska",
                relativePath = "Movies/ep01.mkv",
                sizeBytes = 10_000L,
                modifiedEpochMs = 1_000L,
            ),
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("content://media/external/video/media/2"),
                title = "ep02.mkv",
                mimeType = "video/x-matroska",
                relativePath = "Movies/ep02.mkv",
                sizeBytes = 20_000L,
                modifiedEpochMs = 2_000L,
            ),
        )

        val merged = mergeLibraryMedia(saf, system)

        assertEquals(listOf("saf-1", MEDIASTORE_FOLDER_ID), merged.map { it.folderId })
        assertEquals(listOf("Ep01.mkv", "ep02.mkv"), merged.map { it.title })
    }
}
