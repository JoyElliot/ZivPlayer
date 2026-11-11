// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.platform.playback.RenderedVideoFrame
import org.junit.Assert.*
import org.junit.Test

class HomeCoverOpeningTest {
    private val origin = HomePreviewOrigin(MediaPreviewRequest("content://movie", false), VideoFrame(50f, 150f, 96f, 60f), null)

    @Test fun reconnectOfTheOldMediaDoesNotAcceptTheNewOpening() {
        val opening = HomeCoverOpening(origin, 8L)
        val state = PlayerUiState(sourceUri = "content://movie", playbackRequestSequence = 8L, playbackIdentity = "reconnected")
        assertFalse(opening.accepts(state))
        assertFalse(opening.accepts(state.copy(sourceUri = "content://other", playbackRequestSequence = 9L)))
        assertTrue(opening.accepts(state.copy(playbackRequestSequence = 9L)))
    }

    @Test fun sameSurfaceOldFrameOrDifferentQueueEntryCannotRevealTheVideo() {
        val state = PlayerUiState(mediaId = "movie", playbackRequestSequence = 8L, queueIndex = 2)
        val frame = RenderedVideoFrame(1, "movie", 8, 2)
        assertTrue(frame.matches(state))
        assertFalse(frame.copy(requestSequence = 7).matches(state))
        assertFalse(frame.copy(queueIndex = 1).matches(state))
        assertFalse(frame.copy(mediaId = "other").matches(state))
    }

    @Test fun disposalOfAnOldRowDoesNotRemoveTheNewVisibleOrigin() {
        val origins = HomePreviewOrigins()
        val first = { origin }
        val moved = { origin.copy(frame = origin.frame.copy(centerY = 200f)) }
        origins.register(origin.request.sourceUri, first)
        origins.register(origin.request.sourceUri, moved)
        origins.remove(origin.request.sourceUri, first)
        assertEquals(200f, origins.snapshot(origin.request.sourceUri)?.frame?.centerY)
        origins.remove(origin.request.sourceUri, moved)
        assertNull(origins.snapshot(origin.request.sourceUri))
    }
}
