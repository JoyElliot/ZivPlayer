// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.exoplayer

import android.content.Context
import io.github.joyelliot.zivplayer.core.model.PlaybackOptions

/** 只按已知格式选择解析器，不把未知字幕伪装成 SRT。 */
internal fun subtitleMimeType(locator: String, title: String?): String {
    val extension = locator.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
    val fallback = title?.substringAfterLast('.', "")?.lowercase()
    fun mime(value: String?) = when (value) {
        "srt" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "vtt" -> "text/vtt"
        "ttml", "xml" -> "application/ttml+xml"
        else -> null
    }
    return mime(extension) ?: mime(fallback) ?: error("Unsupported subtitle format. Use SRT, ASS, SSA, VTT, or TTML.")
}

internal fun unsupportedSettings(options: PlaybackOptions, context: Context? = null): String? {
    val unsupported = buildList {
        if (options.shaders.ids.isNotEmpty()) {
            add(context?.getString(R.string.exo_unsupported_shader) ?: "video shaders")
        }
    }
    if (unsupported.isEmpty()) return null
    val joined = unsupported.joinToString(", ")
    return context?.getString(R.string.exo_unsupported_settings, joined)
        ?: "Not applied by the current player: $joined. Original settings are kept."
}
