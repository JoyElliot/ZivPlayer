// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.designsystem.LocalZivHomeDockAnchor
import io.github.joyelliot.zivplayer.designsystem.LocalZivLibraryRowAnchor
import io.github.joyelliot.zivplayer.designsystem.LocalZivPreviewDecodePaused
import io.github.joyelliot.zivplayer.designsystem.ZivInsets
import io.github.joyelliot.zivplayer.designsystem.ZivSmoothRoundedShape
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem

internal val LibraryMedia.previewRowKey get() = "${folderId}:${sourceUri.value}"

internal fun LibraryMedia.previewRequest() = MediaPreviewRequest(
    sourceUri.value, MediaFileClassifier.isAudio(title, mimeType), modifiedEpochMs, sizeBytes,
)

internal fun RecentMediaUiItem.previewRequest(): MediaPreviewRequest? = sourceUri?.let {
    MediaPreviewRequest(it, MediaFileClassifier.isAudio(title, mimeType))
}

@Composable
internal fun rememberMediaPreview(request: MediaPreviewRequest?, active: Boolean = true): Bitmap? {
    val context = LocalContext.current.applicationContext
    val decodePaused = LocalZivPreviewDecodePaused.current
    val effectiveActive = active && !decodePaused
    var bitmap by remember(request) { mutableStateOf(request?.let(MediaPreviewLoader::peek)) }
    LaunchedEffect(request, effectiveActive) {
        if (request == null || !effectiveActive) return@LaunchedEffect
        val versioned = (request.modifiedEpochMs ?: 0L) > 0L
        if (bitmap != null && versioned) return@LaunchedEffect
        val loaded = MediaPreviewLoader.load(context, request)
        if (loaded != null) bitmap = loaded
    }
    return bitmap
}

@Composable
internal fun MediaPreview(
    request: MediaPreviewRequest?,
    rowKey: String,
    modifier: Modifier = Modifier,
    origins: HomePreviewOrigins? = null,
    active: Boolean = true,
    fill: Boolean = false,
) {
    val bitmap = rememberMediaPreview(request, active)
    val root by rememberUpdatedState(LocalPlayerCanvasCoordinates.current)
    val row by rememberUpdatedState(LocalZivLibraryRowAnchor.current)
    val dockAnchor = LocalZivHomeDockAnchor.current
    val keyboard by rememberUpdatedState(ZivInsets.ime)
    val density by rememberUpdatedState(LocalDensity.current)
    val currentBitmap by rememberUpdatedState(bitmap)
    val slot = remember { PreviewCoordinates() }
    DisposableEffect(request, rowKey, origins) {
        val snapshot: () -> HomePreviewOrigin? = {
            val child = if (request?.audio == true) slot.coordinates else row?.coordinates
            val parent = root
            if (request != null && parent?.isAttached == true && child?.isAttached == true) {
                val bounds = parent.localBoundingBoxOf(child, clipBounds = !request.audio)
                if (bounds.width > 0 && bounds.height > 0 && bounds.right > 0 && bounds.bottom > 0 &&
                    bounds.left < parent.size.width && bounds.top < parent.size.height) {
                    val dockTop = dockAnchor?.coordinates?.takeIf { it.isAttached }?.let { dock ->
                        parent.localBoundingBoxOf(dock, clipBounds = true).top
                    } ?: Float.POSITIVE_INFINITY
                    HomePreviewOrigin(request, VideoFrame(bounds.center.x, bounds.center.y, bounds.width, bounds.height), currentBitmap,
                        row.takeUnless { request.audio }, child.size.height, keyboard.getBottom(density), dockTop)
                } else null
            } else null
        }
        if (request != null) origins?.register(rowKey, snapshot)
        onDispose { if (request != null) origins?.remove(rowKey, snapshot) }
    }
    val sizedModifier = if (fill) modifier else modifier.size(44.dp)
    PreviewImage(
        bitmap,
        request?.audio == true,
        sizedModifier.onGloballyPositioned { slot.coordinates = it },
        clip = !fill,
    )
}

private class PreviewCoordinates { var coordinates: LayoutCoordinates? = null }

private val PreviewThumbnailShape = ZivSmoothRoundedShape(13.dp)

@Composable
internal fun PreviewImage(
    bitmap: Bitmap?,
    audio: Boolean,
    modifier: Modifier = Modifier,
    clip: Boolean = true,
) {
    val clipped = if (clip) modifier.clip(PreviewThumbnailShape) else modifier
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    val initiallyPresent = remember { imageBitmap != null }
    if (initiallyPresent && imageBitmap != null) {
        Box(clipped) {
            Image(
                imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .testTag(if (audio) "audio_cover" else "video_preview"),
            )
        }
        return
    }
    val imageAlpha by animateFloatAsState(
        targetValue = if (imageBitmap != null) 1f else 0f,
        animationSpec = tween(160),
        label = "preview_crossfade",
    )
    Box(clipped) {
        if (imageBitmap == null || imageAlpha < 0.99f) {
            Canvas(Modifier.matchParentSize().testTag("media_preview_placeholder")) {
                drawArtworkPlaceholder(audio, size)
            }
        }
        if (imageBitmap != null) {
            Image(
                imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = imageAlpha }
                    .testTag(if (audio) "audio_cover" else "video_preview"),
            )
        }
    }
}
