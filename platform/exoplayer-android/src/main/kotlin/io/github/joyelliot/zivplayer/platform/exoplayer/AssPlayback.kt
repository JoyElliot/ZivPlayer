// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.exoplayer

import android.net.Uri
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.Consumer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import java.util.WeakHashMap

/** Serializes AssHandler videoTime / callback mutations across ExoPlayer's playback thread and main thread. */
internal object AssClockSync {
    private val locks = WeakHashMap<AssHandler, Any>()
    private fun lockFor(handler: AssHandler): Any = synchronized(locks) { locks.getOrPut(handler) { Any() } }

    fun setVideoTime(handler: AssHandler, timeUs: Long) {
        synchronized(lockFor(handler)) { handler.videoTime = timeUs }
    }

    fun getVideoTime(handler: AssHandler): Long =
        synchronized(lockFor(handler)) { handler.videoTime }

    fun setVideoTimeCallback(handler: AssHandler, callback: ((Long) -> Unit)?) {
        synchronized(lockFor(handler)) { handler.videoTimeCallback = callback }
    }

    fun redraw(handler: AssHandler, timeUs: Long) {
        val callback = synchronized(lockFor(handler)) {
            val changed = handler.videoTime != timeUs
            handler.videoTime = timeUs
            if (changed) null else handler.videoTimeCallback
        }
        callback?.invoke(timeUs)
    }
}

/** Keep the audio/video factory, including PCM delay and codec workarounds. */
internal class AssPlaybackRenderers(private val delegate: RenderersFactory, private val handler: AssHandler,
    private val delayUs: Long) : RenderersFactory by delegate {
    override fun createRenderers(eventHandler: Handler, videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener, textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput): Array<Renderer> =
        delegate.createRenderers(eventHandler, videoRendererEventListener, audioRendererEventListener,
            textRendererOutput, metadataRendererOutput) + object : NoSampleRenderer() {
            private var streamOffsetUs = 0L
            override fun getName() = "ZivAssClock"
            override fun onRendererOffsetChanged(offsetUs: Long) { streamOffsetUs = offsetUs }
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                // libass consumes original timestamps, independently of the ordinary Cue stream.
                AssClockSync.setVideoTime(handler, positionUs - streamOffsetUs - delayUs)
            }
        }
}

/** Preserve Media3 factory configuration and URI-based extractor ordering. */
internal class AssPlaybackExtractors(private val handler: AssHandler,
    private val onVideoFormat: (Format) -> Unit = {},
    private val delegate: DefaultExtractorsFactory = DefaultExtractorsFactory()) : ExtractorsFactory by delegate {
    private var parser: SubtitleParser.Factory = AssSubtitleParserFactory(handler)
    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        parser = subtitleParserFactory
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }
    override fun createExtractors(): Array<Extractor> = wrap(delegate.createExtractors())
    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(delegate.createExtractors(uri, responseHeaders))
    private fun wrap(extractors: Array<Extractor>): Array<Extractor> = extractors.map {
        if (it is MatroskaExtractor) object : ForwardingExtractor(AssMatroskaExtractor(parser, handler)) {
            override fun init(output: ExtractorOutput) = super.init(EarlyVideoFormatOutput(output, onVideoFormat))
        } else it
    }.toTypedArray()
}

internal class AssPlaybackParsers(private val handler: AssHandler,
    private val externalIds: Set<String>,
    private val isActive: () -> Boolean = { true },
    private val delegate: SubtitleParser.Factory = AssSubtitleParserFactory(handler),
) : SubtitleParser.Factory by delegate {
    override fun create(format: Format): SubtitleParser = synchronized(handler) {
        // Progressive loader cancellation is asynchronous; a retired source cannot lazily
        // create a new native library after the owning player has released it.
        if (!isActive()) return@synchronized object : SubtitleParser {
            override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>) = Unit
        }
        if (format.sampleMimeType != MimeTypes.TEXT_SSA || format.id !in externalIds) {
            val inner = delegate.create(format)
            val isSsa = format.sampleMimeType == MimeTypes.TEXT_SSA || format.codecs == MimeTypes.TEXT_SSA
            if (!isSsa) return@synchronized inner
            return@synchronized object : SubtitleParser {
                override fun getCueReplacementBehavior() = inner.cueReplacementBehavior
                override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions,
                    output: Consumer<CuesWithTiming>) {
                    synchronized(handler) {
                        if (!isActive()) return
                        inner.parse(data, offset, length, outputOptions, output)
                    }
                }
                override fun reset() {
                    synchronized(handler) {
                        if (isActive()) inner.reset()
                    }
                }
            }
        }
        val track = handler.createTrack(format)
        object : SubtitleParser {
            override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>) {
                val endMs = synchronized(handler) {
                    if (!isActive()) return
                    track.clearEvent()
                    track.readBuffer(data, offset, length)
                    track.getEvents()?.maxOfOrNull { it.start + it.duration }?.coerceAtLeast(0) ?: 0
                }
                // Overlay parsing emits no visible cues. Supply a real duration to the lazy
                // sidecar source so a seek inside its final event does not become premature EOS.
                output.accept(CuesWithTiming(emptyList(), 0, endMs * 1000))
                output.accept(CuesWithTiming(emptyList(), endMs * 1000, 0))
            }
        }
    }
}

/** Only the private libass view sees normalized IDs; public selections keep their stable IDs. */
internal fun assTracks(tracks: Tracks, nestedTextMerge: Boolean): Tracks {
    if (!nestedTextMerge) return tracks
    return Tracks(tracks.groups.map { group ->
        if (group.type != C.TRACK_TYPE_TEXT) group else group.copyWithMediaTrackGroup(
            TrackGroup(group.mediaTrackGroup.id, *Array(group.length) { index ->
                val format = group.getTrackFormat(index)
                format.buildUpon().setId(format.id?.substringAfter(':')).build()
            }))
    })
}

/** The upstream handler retains its old track while a newly selected lazy ASS is absent. */
internal class AssTrackSelection(private val handler: AssHandler) {
    private var selectedId: String? = null
    fun update(tracks: Tracks) = synchronized(handler) {
        val selected = tracks.groups.firstNotNullOfOrNull { group ->
            (0 until group.length).firstOrNull { index -> group.isTrackSelected(index) &&
                group.getTrackFormat(index).let { it.sampleMimeType == MimeTypes.TEXT_SSA || it.codecs == MimeTypes.TEXT_SSA }
            }?.let(group::getTrackFormat)
        }?.id
        if (selected != selectedId && handler.track != null) handler.onTracksChanged(Tracks.EMPTY)
        selectedId = selected
        handler.onTracksChanged(tracks)
        handler.track != null
    }
}
