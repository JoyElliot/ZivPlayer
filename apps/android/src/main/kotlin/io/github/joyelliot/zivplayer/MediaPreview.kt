// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.designsystem.ZivLibraryTile
import io.github.joyelliot.zivplayer.designsystem.ZivPlaybackIcon
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem

internal fun LibraryMedia.previewRequest() = MediaPreviewRequest(
    sourceUri.value, MediaFileClassifier.isAudio(title, mimeType), modifiedEpochMs, sizeBytes,
)

internal fun RecentMediaUiItem.previewRequest(): MediaPreviewRequest? = sourceUri?.let {
    MediaPreviewRequest(it, MediaFileClassifier.isAudio(title, mimeType))
}

@Composable
internal fun rememberMediaPreview(request: MediaPreviewRequest?): Bitmap? {
    val context = LocalContext.current.applicationContext
    return key(request) {
        val bitmap by produceState(request?.let(MediaPreviewLoader::peek)) {
            if (request != null) value = MediaPreviewLoader.load(context, request)
        }
        bitmap
    }
}

@Composable
internal fun MediaPreview(request: MediaPreviewRequest?, modifier: Modifier = Modifier) {
    val bitmap = rememberMediaPreview(request)
    PreviewImage(bitmap, request?.audio == true,
        modifier.size(if (request?.audio == true) 60.dp else 96.dp, 60.dp))
}

@Composable
internal fun PreviewImage(bitmap: Bitmap?, audio: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).testTag(if (audio) "audio_cover" else "video_preview"))
    } else {
        ZivLibraryTile(if (audio) ZivPlaybackIcon.AUDIO else ZivPlaybackIcon.PLAY,
            modifier.testTag("media_preview_placeholder"), cornerRadius = 12.dp)
    }
}
