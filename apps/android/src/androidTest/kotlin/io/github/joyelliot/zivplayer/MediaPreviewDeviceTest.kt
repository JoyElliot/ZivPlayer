// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule

class MediaPreviewDeviceTest {
    @get:Rule val foreground = DeviceForegroundRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun request(file: String, audio: Boolean) = MediaPreviewRequest(
        "content://io.github.joyelliot.zivplayer.test.fixtures/$file", audio, modifiedEpochMs = System.nanoTime(),
    )

    @Test fun decodesVideoFrameAndReusesCachedBitmap() = runBlocking {
        val request = request("baseline-av.mp4", false)
        val bitmap = requireNotNull(MediaPreviewLoader.load(context, request))
        assertTrue(bitmap.width <= 512 && bitmap.height <= 512)
        assertEquals(16f / 9f, bitmap.width.toFloat() / bitmap.height, 0.02f)
        assertTrue((0 until bitmap.width step 16).map { bitmap.getPixel(it, bitmap.height / 2) }.distinct().size > 5)
        assertSame(bitmap, MediaPreviewLoader.load(context, request))
    }

    @Test fun decodesEmbeddedAlbumCoverAtBoundedSize() = runBlocking {
        val bitmap = requireNotNull(MediaPreviewLoader.load(context, request("covered-audio.mp3", true)))
        assertTrue(bitmap.width <= 512 && bitmap.height <= 512)
        assertEquals(bitmap.width, bitmap.height)
        val pixel = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        assertTrue(Color.blue(pixel) > Color.red(pixel) + 80)
    }

    @Test fun missingCoverAndUnreadableSourceRemainPlaceholders() = runBlocking {
        assertNull(MediaPreviewLoader.load(context, request("baseline-av.mp4", true)))
        assertNull(MediaPreviewLoader.load(context, request("missing.mp3", true)))
        assertNull(MediaPreviewLoader.load(context, MediaPreviewRequest("https://example.invalid/movie.mp4", false)))
    }
}
