// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.platform.playback.RenderedVideoFrame

internal data class HomePreviewOrigin(val request: MediaPreviewRequest, val frame: VideoFrame, val bitmap: Bitmap?)

/** Read coordinates only at the click, before navigation or system bars move the list. */
internal class HomePreviewOrigins {
    private val sources = mutableMapOf<String, () -> HomePreviewOrigin?>()
    fun register(uri: String, snapshot: () -> HomePreviewOrigin?) { sources[uri] = snapshot }
    fun remove(uri: String, snapshot: () -> HomePreviewOrigin?) { if (sources[uri] === snapshot) sources.remove(uri) }
    fun snapshot(uri: String?): HomePreviewOrigin? = uri?.let { sources[it]?.invoke() }
}

internal data class HomeOpeningDock(val state: PlayerUiState, val artwork: Bitmap?)

internal data class HomeCoverOpening(val origin: HomePreviewOrigin, val afterSequence: Long,
    val requestSequence: Long? = null, val dock: HomeOpeningDock? = null) {
    fun accepts(state: PlayerUiState): Boolean = state.sourceUri == origin.request.sourceUri &&
        state.playbackRequestSequence > afterSequence && (requestSequence == null || state.playbackRequestSequence == requestSequence)
    fun superseded(state: PlayerUiState): Boolean = state.playbackRequestSequence > afterSequence && !accepts(state)
}

internal fun PlayerUiState.videoIdentity() = Triple(mediaId, playbackRequestSequence, queueIndex)

internal fun RenderedVideoFrame.matches(state: PlayerUiState): Boolean = mediaId == state.mediaId &&
    requestSequence == state.playbackRequestSequence && queueIndex == state.queueIndex
