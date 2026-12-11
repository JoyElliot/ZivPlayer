// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.playback

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object PlaybackRequestMetadata {
    const val TOKEN_EXTRA = "io.github.joyelliot.zivplayer.extra.PLAYBACK_REQUEST_TOKEN"
    const val SEQUENCE_EXTRA = "io.github.joyelliot.zivplayer.extra.PLAYBACK_REQUEST_SEQUENCE"
    const val QUEUE_ITEM_EXTRA = "io.github.joyelliot.zivplayer.extra.QUEUE_ITEM_ID"
}

/** Same-app autoplay acknowledgement, independent of SimpleBasePlayer's state barrier. */
object PlaybackStartContract {
    const val ACTION = "io.github.joyelliot.zivplayer.START_REQUEST"
    const val MEDIA_ID = "media_id"
    const val TOKEN = "request_token"
    const val SEQUENCE = "request_sequence"
}

/** Same-app command; document grants remain platform-owned and are never persisted by core. */
object SubtitleRequestContract {
    const val ACTION_ADD = "io.github.joyelliot.zivplayer.ADD_SUBTITLE"
    const val URI = "subtitle_uri"
    const val TITLE = "subtitle_title"
    const val MEDIA_ID = "target_media_id"
    const val REQUEST_SEQUENCE = "target_request_sequence"
    const val ERROR_MESSAGE = "error_message"
}

object VideoSurfaceRequestContract {
    const val ACTION_RESIZE = "io.github.joyelliot.zivplayer.RESIZE_VIDEO_SURFACE"
    const val TOKEN = "surface_token"
    const val WIDTH = "surface_width"
    const val HEIGHT = "surface_height"
}

/** UI and service share one process. Old Surface callbacks cannot resize or clear a newer target. */
data class RenderedVideoFrame(val surfaceToken: Long, val mediaId: String, val requestSequence: Long, val queueIndex: Int)

object VideoSurfaceRequests {
    private val sequence = AtomicLong(0L)
    private val active = AtomicLong(0L)
    private val rendered = MutableStateFlow(0L)
    val renderedToken = rendered.asStateFlow()
    private val frame = MutableStateFlow<RenderedVideoFrame?>(null)
    val renderedFrame = frame.asStateFlow()

    fun claim(): Long = sequence.incrementAndGet().also { active.set(it); rendered.value = 0L; frame.value = null }
    fun current(): Long = active.get()
    fun isCurrent(token: Long): Boolean = token > 0L && token == active.get()
    fun release(token: Long): Boolean = (token > 0L && active.compareAndSet(token, 0L)).also { if (it) frame.value = null }
    fun markRendered(token: Long) { if (isCurrent(token)) rendered.value = token }
    fun markRendered(value: RenderedVideoFrame) {
        if (isCurrent(value.surfaceToken)) {
            rendered.value = value.surfaceToken
            frame.value = value
        }
    }
}

/** Process-scoped ordering shared by the app UI and its in-process playback service. */
object PlaybackRequestSequencer {
    private val latest = AtomicLong(0L)

    fun next(): Long = latest.incrementAndGet()

    fun current(): Long = latest.get()

    fun invalidate(): Long = next()
}
