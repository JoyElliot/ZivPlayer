// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.playback

import android.content.Context
import android.view.View
import io.github.joyelliot.zivplayer.platform.exoplayer.createAssSubtitleOverlay

/** Exposes the playback engine's ASS subtitle overlay without leaking engine internals to the app module. */
fun createPlaybackAssOverlay(context: Context): View = createAssSubtitleOverlay(context)
