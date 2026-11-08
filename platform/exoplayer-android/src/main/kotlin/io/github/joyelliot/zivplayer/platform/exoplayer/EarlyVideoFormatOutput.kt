// SPDX-License-Identifier: GPL-3.0-or-later
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package io.github.joyelliot.zivplayer.platform.exoplayer

import androidx.media3.common.C
import android.content.Context
import androidx.media3.common.Format
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/** Matroska registers every track before publishing formats. Never guess which video is selected. */
internal class EarlyVideoFormatOutput(output: ExtractorOutput, private val onFormat: (Format) -> Unit) :
    ForwardingExtractorOutput(output) {
    private val videoIds = mutableSetOf<Int>()
    override fun track(id: Int, type: Int): TrackOutput {
        if (type == C.TRACK_TYPE_VIDEO) videoIds += id
        return object : ForwardingTrackOutput(super.track(id, type)) {
            override fun format(format: Format) {
                super.format(format)
                if (type == C.TRACK_TYPE_VIDEO && videoIds.size == 1 && format.width > 0 && format.height > 0) onFormat(format)
            }
        }
    }
}

/** A container video track alone must not force landscape for an audio-only decoder fallback. */
internal fun canPublishEarlyVideoGeometry(context: Context, format: Format, selector: MediaCodecSelector): Boolean {
    val mime = format.sampleMimeType ?: return false
    if (format.drmInitData != null || format.width <= 0 || format.height <= 0) return false
    return runCatching { selector.getDecoderInfos(mime, false, false).any { it.isFormatSupported(context, format) } }
        .getOrDefault(false)
}
