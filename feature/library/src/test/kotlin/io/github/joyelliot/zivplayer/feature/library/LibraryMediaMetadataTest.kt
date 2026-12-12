// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryMediaMetadataTest {
    @Test
    fun formatMediaDurationFormatsMinutesAndHours() {
        assertNull(formatMediaDuration(null))
        assertNull(formatMediaDuration(0L))
        assertNull(formatMediaDuration(-500L))
        assertEquals("0:05", formatMediaDuration(5_000L))
        assertEquals("12:34", formatMediaDuration((12 * 60 + 34) * 1000L))
        assertEquals("1:02:09", formatMediaDuration((3600 + 120 + 9) * 1000L))
    }

    @Test
    fun formatResolutionBadgeHandlesLandscapePortraitAndUnknownDimensions() {
        assertNull(formatResolutionBadge(null, 1080))
        assertNull(formatResolutionBadge(1920, 0))
        assertEquals("4K", formatResolutionBadge(3840, 2160))
        assertEquals("4K", formatResolutionBadge(2160, 3840))
        assertEquals("2K", formatResolutionBadge(2560, 1440))
        assertEquals("1080p", formatResolutionBadge(1920, 1080))
        assertEquals("1080p", formatResolutionBadge(1080, 1920))
        assertEquals("1080p", formatResolutionBadge(1920, 800)) // Scope cinema aspect
        assertEquals("720p", formatResolutionBadge(1280, 720))
        assertEquals("480p", formatResolutionBadge(854, 480))
        assertEquals("360p", formatResolutionBadge(640, 360))
        assertNull(formatResolutionBadge(64, 64))
    }

    @Test
    fun systemMediaDeletableMatchesOnlyMediaStoreContentUris() {
        val mediaStoreVideo = LibraryMedia(
            folderId = MEDIASTORE_FOLDER_ID,
            sourceUri = DurableMediaUri("content://media/external/video/media/42"),
            title = "Clip.mp4",
            mimeType = "video/mp4",
            relativePath = "Movies/Clip.mp4",
            sizeBytes = 1024L,
            modifiedEpochMs = 1L,
        )
        val safVideo = mediaStoreVideo.copy(
            folderId = "saf-root",
            sourceUri = DurableMediaUri("content://com.android.externalstorage.documents/tree/primary/document/clip"),
        )

        assertTrue(isSystemMediaDeletable(mediaStoreVideo))
        assertFalse(isSystemMediaDeletable(safVideo))
    }

    @Test
    fun watchProgressFractionClampsSafely() {
        val half = LibraryWatchProgress("1", "content://1", "A", "video/mp4", 50_000L, 100_000L, false)
        val unknown = half.copy(durationMs = null)
        val overflow = half.copy(positionMs = 150_000L)

        assertEquals(0.5f, half.fraction!!, 0.001f)
        assertNull(unknown.fraction)
        assertEquals(1f, overflow.fraction!!, 0.001f)
    }
}
