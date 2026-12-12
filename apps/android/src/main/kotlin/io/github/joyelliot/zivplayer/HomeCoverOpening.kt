// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.feature.library.LibraryViewModel
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem
import io.github.joyelliot.zivplayer.designsystem.ZivLibraryRowAnchor
import io.github.joyelliot.zivplayer.platform.playback.RenderedVideoFrame

internal data class HomePreviewOrigin(
    val request: MediaPreviewRequest,
    val frame: VideoFrame,
    val bitmap: Bitmap?,
    val row: ZivLibraryRowAnchor? = null,
    val rowHeight: Int = 0,
    val imeBottom: Int = 0,
    val dockTop: Float = Float.POSITIVE_INFINITY,
)

/** Read coordinates only at the click, before navigation or system bars move the list. */
@Stable
internal class HomePreviewOrigins {
    private val sources = mutableMapOf<String, () -> HomePreviewOrigin?>()
    fun register(rowKey: String, snapshot: () -> HomePreviewOrigin?) { sources[rowKey] = snapshot }
    fun remove(rowKey: String, snapshot: () -> HomePreviewOrigin?) { if (sources[rowKey] === snapshot) sources.remove(rowKey) }
    fun snapshot(rowKey: String?): HomePreviewOrigin? = rowKey?.let { sources[it]?.invoke() }
}

internal class HomeLibraryContent(library: LibraryViewModel?, val notice: MediaSelectionNotice?) {
    val folders = library?.folders?.value.orEmpty()
    val media = library?.media?.value.orEmpty()
    val scan = library?.progress?.value
    val message = library?.message?.value
    val loaded = library?.foldersLoaded?.value ?: true
}

internal data class HomeOpeningDock(val state: PlayerUiState, val artwork: Bitmap?, val history: List<RecentMediaUiItem>,
    val library: HomeLibraryContent, val historyUnavailable: Boolean)

internal data class HomeCoverOpening(val origin: HomePreviewOrigin, val afterSequence: Long,
    val requestSequence: Long? = null, val dock: HomeOpeningDock? = null) {
    fun accepts(state: PlayerUiState): Boolean = state.sourceUri == origin.request.sourceUri &&
        state.playbackRequestSequence > afterSequence && (requestSequence == null || state.playbackRequestSequence == requestSequence)
    fun superseded(state: PlayerUiState): Boolean = state.playbackRequestSequence > afterSequence && !accepts(state)
}

internal fun PlayerUiState.videoIdentity() = Triple(mediaId, playbackRequestSequence, queueIndex)

internal fun RenderedVideoFrame.matches(state: PlayerUiState): Boolean = mediaId == state.mediaId &&
    requestSequence == state.playbackRequestSequence && queueIndex == state.queueIndex
