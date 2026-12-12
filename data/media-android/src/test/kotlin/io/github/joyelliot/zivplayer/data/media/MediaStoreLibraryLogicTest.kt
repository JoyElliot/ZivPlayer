// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaStoreLibraryLogicTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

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

    @Test
    fun hiddenPathRuleMatchesAnyDotPrefixedFileOrDirectory() {
        assertTrue(hasHiddenPathSegment(".secret.mp4"))
        assertTrue(hasHiddenPathSegment(".hidden/video.mkv"))
        assertTrue(hasHiddenPathSegment("Movies/.thumbnails/clip.mp4"))
        assertFalse(hasHiddenPathSegment("Movies/Anime/ep01.mkv"))
        assertFalse(hasHiddenPathSegment("Download/video.v1.2.mp4"))
    }

    @Test
    fun localStorageScanFindsNomediaVideosSkipsDotHiddenWhenEnabledAndReusesCachedMetadata() {
        val root = tempFolder.newFolder("storage")
        fun writeNonEmpty(rel: String, content: String = "video-bytes"): File {
            val file = File(root, rel)
            file.parentFile?.mkdirs()
            file.writeText(content)
            return file
        }

        // Already in MediaStore -> should be skipped by filesystem scan
        writeNonEmpty("DCIM/Camera/indexed.mp4")
        // Folder containing .nomedia -> MediaStore misses it, filesystem scan MUST find it!
        writeNonEmpty("Download/Anime/.nomedia", "")
        val anime = writeNonEmpty("Download/Anime/ep01.mkv")
        // Dot-prefixed folder & file -> skipped when skipHiddenFiles = true, included when false
        writeNonEmpty(".secret/hidden_dir.mp4")
        writeNonEmpty("Movies/.hidden_file.mp4")
        // Restricted Android system folders -> always skipped
        writeNonEmpty("Android/data/pkg/cache.mp4")
        writeNonEmpty("Android/obb/pkg/cutscene.mp4")
        writeNonEmpty("LOST.DIR/recovered.mp4")
        // Non-media file -> ignored
        writeNonEmpty("Download/Anime/ep01.ass", "[Script Info]")

        val animeUri = anime.toURI().toString()
        val cached = mapOf(
            animeUri to LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri(animeUri),
                title = "ep01.mkv",
                mimeType = "video/x-matroska",
                relativePath = "Download/Anime/ep01.mkv",
                sizeBytes = anime.length(),
                modifiedEpochMs = anime.lastModified(),
                durationMs = 1_440_000L,
                videoWidth = 1920,
                videoHeight = 1080,
            ),
        )

        val existingStorePaths = setOf(normalizedMediaPathKey("DCIM/Camera/indexed.mp4"))
        val skipHiddenResult = scanLocalStorageMedia(
            root = root,
            skipHiddenFiles = true,
            existingMediaStorePaths = existingStorePaths,
            cachedByUri = cached,
            uriBuilder = { it.toURI().toString() },
            mimeResolver = { name -> guessMediaMimeType(name) { null } },
        )

        assertEquals(listOf("Download/Anime/ep01.mkv"), skipHiddenResult.map { it.relativePath })
        assertEquals(1_440_000L, skipHiddenResult.single().durationMs)
        assertEquals(1920, skipHiddenResult.single().videoWidth)
        assertEquals(1080, skipHiddenResult.single().videoHeight)

        val includeHiddenResult = scanLocalStorageMedia(
            root = root,
            skipHiddenFiles = false,
            existingMediaStorePaths = existingStorePaths,
            cachedByUri = cached,
            uriBuilder = { it.toURI().toString() },
            mimeResolver = { name -> guessMediaMimeType(name) { null } },
        )
        assertEquals(
            setOf("Download/Anime/ep01.mkv", ".secret/hidden_dir.mp4", "Movies/.hidden_file.mp4"),
            includeHiddenResult.map { it.relativePath }.toSet(),
        )
    }

    @Test
    fun localMediaScanCacheRoundTripsUnicodeAndMetadataAndRejectsCorruptFiles() {
        val cacheFile = File(tempFolder.root, "scan_cache.tsv")
        val cache = LocalMediaScanCache(cacheFile)
        val items = listOf(
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("file:///storage/emulated/0/番剧/第01集\t[1080p].mkv"),
                title = "第01集\t[1080p].mkv",
                mimeType = "video/x-matroska",
                relativePath = "番剧/第01集\t[1080p].mkv",
                sizeBytes = 512_000_000L,
                modifiedEpochMs = 1_700_000_000_000L,
                durationMs = 1_420_000L,
                videoWidth = 1920,
                videoHeight = 1080,
            ),
        )
        cache.write(items)
        assertEquals(items, cache.read())

        cacheFile.writeText("BROKEN_HEADER\nfoo\tbar")
        assertTrue(cache.read().isEmpty())
    }

    @Test
    fun mergeMediaStoreAndFilesystemRespectsSkipHiddenAndPrefersMediaStore() {
        val store = listOf(
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("content://media/external/video/media/10"),
                title = "clip.mp4",
                mimeType = "video/mp4",
                relativePath = "DCIM/Camera/clip.mp4",
                sizeBytes = 100L,
                modifiedEpochMs = 2_000L,
                durationMs = 5_000L,
            ),
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("content://media/external/video/media/11"),
                title = ".dot_store.mp4",
                mimeType = "video/mp4",
                relativePath = "Movies/.dot_store.mp4",
                sizeBytes = 100L,
                modifiedEpochMs = 3_000L,
            ),
        )
        val fs = listOf(
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("file:///storage/emulated/0/DCIM/Camera/clip.mp4"),
                title = "clip.mp4",
                mimeType = "video/mp4",
                relativePath = "DCIM/Camera/clip.mp4",
                sizeBytes = 100L,
                modifiedEpochMs = 2_000L,
            ),
            LibraryMedia(
                folderId = MEDIASTORE_FOLDER_ID,
                sourceUri = DurableMediaUri("file:///storage/emulated/0/Download/Anime/ep01.mkv"),
                title = "ep01.mkv",
                mimeType = "video/x-matroska",
                relativePath = "Download/Anime/ep01.mkv",
                sizeBytes = 200L,
                modifiedEpochMs = 4_000L,
            ),
        )

        val skipMerged = mergeMediaStoreAndFilesystem(store, fs, skipHiddenFiles = true)
        assertEquals(listOf("ep01.mkv", "clip.mp4"), skipMerged.map { it.title })
        assertEquals(
            "content://media/external/video/media/10",
            skipMerged.first { it.title == "clip.mp4" }.sourceUri.value,
        )

        val allMerged = mergeMediaStoreAndFilesystem(store, fs, skipHiddenFiles = false)
        assertEquals(listOf("ep01.mkv", ".dot_store.mp4", "clip.mp4"), allMerged.map { it.title })
    }
}
