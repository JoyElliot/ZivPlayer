// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.designsystem.*
import java.util.Locale

data class LibraryWatchProgress(
    val mediaId: String,
    val sourceUri: String,
    val title: String,
    val mimeType: String?,
    val positionMs: Long,
    val durationMs: Long?,
    val completed: Boolean,
) {
    val fraction: Float?
        get() = durationMs?.takeIf { it > 0L }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }
}

fun formatMediaDuration(durationMs: Long?): String? {
    val ms = durationMs?.takeIf { it > 0L } ?: return null
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatResolutionBadge(width: Int?, height: Int?): String? {
    val w = width?.takeIf { it > 0 } ?: return null
    val h = height?.takeIf { it > 0 } ?: return null
    val shortSide = minOf(w, h)
    val longSide = maxOf(w, h)
    return when {
        shortSide >= 2160 || longSide >= 3840 -> "4K"
        shortSide >= 1440 || longSide >= 2560 -> "2K"
        shortSide >= 1080 || longSide >= 1920 -> "1080p"
        shortSide >= 720 || longSide >= 1280 -> "720p"
        shortSide >= 480 -> "480p"
        shortSide >= 144 -> "${shortSide}p"
        else -> null
    }
}

internal fun formatLibrarySize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "${bytes / 1_073_741_824}.${bytes % 1_073_741_824 * 10 / 1_073_741_824} GB"
    bytes >= 1_048_576 -> "${bytes / 1_048_576}.${bytes % 1_048_576 * 10 / 1_048_576} MB"
    else -> "${bytes / 1024} KB"
}

fun isSystemMediaDeletable(item: LibraryMedia): Boolean =
    item.folderId == MEDIASTORE_FOLDER_ID && item.sourceUri.value.startsWith("content://media/")

@Composable
internal fun LibraryVideoThumbnail(
    durationText: String?,
    watchProgress: Float?,
    completed: Boolean,
    modifier: Modifier = Modifier,
    resolutionBadge: String? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    thumbnail: (@Composable (Modifier) -> Unit)? = null,
) {
    ZivVideoThumbnailFrame(
        durationText = durationText,
        watchProgress = watchProgress,
        completed = completed,
        modifier = modifier,
        resolutionBadge = resolutionBadge,
        selectionMode = selectionMode,
        selected = selected,
        thumbnail = thumbnail,
    )
}

@Composable
internal fun SelectionCheckBadge(selected: Boolean, modifier: Modifier = Modifier) {
    ZivSelectionCheckBadge(selected, modifier)
}

@Composable
internal fun ContinueWatchingSection(
    items: List<LibraryWatchProgress>,
    onOpenRecent: (String) -> Unit,
    preview: (@Composable (LibraryWatchProgress, Modifier) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        ZivSectionTitle(
            text = stringResource(R.string.library_continue_watching),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.mediaId }) { item ->
                val positionText = formatMediaDuration(item.positionMs) ?: "0:00"
                val durationText = formatMediaDuration(item.durationMs)
                ZivContinueWatchingCard(
                    title = item.title,
                    subtitle = stringResource(R.string.library_resume_at, positionText),
                    durationText = durationText,
                    watchProgress = item.fraction,
                    completed = item.completed,
                    onClick = { onOpenRecent(item.mediaId) },
                    thumbnail = preview?.let { render -> { mod -> render(item, mod) } },
                )
            }
        }
    }
}

@Composable
internal fun LibraryVideoGridCard(
    item: LibraryMedia,
    detail: String,
    durationText: String?,
    resolutionBadge: String?,
    watchProgress: Float?,
    completed: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: (@Composable (Modifier) -> Unit)? = null,
) {
    ZivVideoGridCard(
        title = item.title,
        detail = detail,
        durationText = durationText,
        resolutionBadge = resolutionBadge,
        watchProgress = watchProgress,
        completed = completed,
        selectionMode = selectionMode,
        selected = selected,
        enabled = enabled,
        onClick = onClick,
        onLongClick = onLongClick,
        moreDescription = stringResource(R.string.library_file_actions, item.title),
        onMore = onMore,
        modifier = modifier,
        thumbnail = thumbnail,
    )
}

@Composable
internal fun LibrarySelectionActionBar(
    selectedCount: Int,
    allFavorites: Boolean,
    allHidden: Boolean,
    canShare: Boolean,
    canDelete: Boolean,
    onPlaySelected: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleHidden: () -> Unit,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val enabled = selectedCount > 0
    ZivSelectionActionDock(modifier) {
        ZivSelectionDockButton(
            icon = ZivPlaybackIcon.PLAY,
            label = stringResource(R.string.library_play_selected),
            enabled = enabled,
            onClick = onPlaySelected,
        )
        ZivSelectionDockButton(
            icon = ZivPlaybackIcon.FAVORITE,
            label = stringResource(if (allFavorites) R.string.library_unfavorite else R.string.library_favorite),
            enabled = enabled,
            onClick = onToggleFavorite,
        )
        ZivSelectionDockButton(
            icon = ZivPlaybackIcon.HIDE,
            label = stringResource(if (allHidden) R.string.library_unhide else R.string.library_hide),
            enabled = enabled,
            onClick = onToggleHidden,
        )
        if (onShare != null) {
            ZivSelectionDockButton(
                icon = ZivPlaybackIcon.SHARE,
                label = stringResource(R.string.library_share),
                enabled = enabled && canShare,
                onClick = onShare,
            )
        }
        if (onDelete != null) {
            ZivSelectionDockButton(
                icon = ZivPlaybackIcon.DELETE,
                label = stringResource(R.string.library_delete_selected),
                enabled = enabled && canDelete,
                destructive = true,
                onClick = onDelete,
            )
        }
    }
}
