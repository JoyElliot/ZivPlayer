// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*

private enum class QueueTab { QUEUE, HISTORY }

/** Segmented view over the active playlist and durable playback history. */
@Composable
fun PlaybackQueueScreen(
    state: PlayerUiState,
    history: List<RecentMediaUiItem>,
    onSelect: (Int) -> Unit,
    onOpenHistory: (String) -> Unit,
    onForgetHistory: (String) -> Unit,
    message: String? = null,
    bottomPadding: Dp = 0.dp,
    active: Boolean = true,
    historyPreview: (@Composable (RecentMediaUiItem) -> Unit)? = null,
    onClearHistory: (() -> Unit)? = null,
) {
    var actionItem by remember { mutableStateOf<RecentMediaUiItem?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(QueueTab.QUEUE) }
    var previousQueueNonEmpty by rememberSaveable { mutableStateOf(state.queue.isNotEmpty()) }
    LaunchedEffect(state.queue.isNotEmpty()) {
        val nonEmpty = state.queue.isNotEmpty()
        if (nonEmpty && !previousQueueNonEmpty) {
            selectedTab = QueueTab.QUEUE
        }
        previousQueueNonEmpty = nonEmpty
    }
    LaunchedEffect(active) { if (!active) { actionItem = null; confirmClearHistory = false } }

    ZivLibrarySurface(Modifier.fillMaxSize().windowInsetsPadding(ZivInsets.safeDrawing)) {
        ZivPageHeader(stringResource(R.string.player_queue_title)) {
            if (selectedTab == QueueTab.HISTORY && history.isNotEmpty() && onClearHistory != null) {
                ZivLibraryIconButton(ZivPlaybackIcon.DELETE, stringResource(R.string.player_history_clear), { confirmClearHistory = true })
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ZivLibraryChip(
                label = stringResource(R.string.player_queue_count, state.queue.size),
                selected = selectedTab == QueueTab.QUEUE,
                onClick = { selectedTab = QueueTab.QUEUE },
            )
            ZivLibraryChip(
                label = if (history.isEmpty()) stringResource(R.string.player_history_title)
                else "${stringResource(R.string.player_history_title)} · ${history.size}",
                selected = selectedTab == QueueTab.HISTORY,
                onClick = { selectedTab = QueueTab.HISTORY },
            )
        }
        message?.let { ZivStatusText(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }

        LazyColumn(
            Modifier.fillMaxSize().testTag("playback_queue_list"),
            contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding + 16.dp),
        ) {
            if (selectedTab == QueueTab.QUEUE) {
                if (state.queue.isEmpty()) {
                    item("empty_queue") {
                        ZivEmptyState(
                            icon = ZivPlaybackIcon.LIST,
                            message = stringResource(R.string.player_queue_empty),
                        )
                    }
                    if (history.isNotEmpty()) {
                        item("history_heading") {
                            QueueSectionHeading(stringResource(R.string.player_history_title))
                        }
                        recentMediaItems(history.take(6), onOpenHistory, historyPreview) { actionItem = it }
                        if (history.size > 6) {
                            item("view_all_history") {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    ZivSecondaryButton(
                                        text = stringResource(R.string.player_history_view_all, history.size),
                                        onClick = { selectedTab = QueueTab.HISTORY },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(state.queue, key = { "queue_${it.index}" }) { item ->
                        ZivLibraryRow(
                            title = item.title,
                            detail = if (item.selected) stringResource(R.string.player_queue_current) else "#${item.index + 1}",
                            icon = if (item.selected) ZivPlaybackIcon.PLAY else ZivPlaybackIcon.LIST,
                            onClick = { onSelect(item.index) },
                            modifier = Modifier.testTag("queue_${item.index}").semantics { selected = item.selected },
                            enabled = state.canSelectQueueItem,
                            selected = item.selected,
                        )
                    }
                }
            } else {
                recentMediaItems(history, onOpenHistory, historyPreview) { actionItem = it }
            }
        }
    }
    RecentMediaActions(actionItem.takeIf { active }, { actionItem = null }, onForgetHistory)
    if (confirmClearHistory && active && onClearHistory != null) {
        ZivConfirmDialog(
            title = stringResource(R.string.player_history_clear),
            message = stringResource(R.string.player_history_clear_confirm),
            confirmText = stringResource(R.string.player_history_clear),
            cancelText = stringResource(R.string.player_cancel),
            destructive = true,
            onConfirm = {
                confirmClearHistory = false
                onClearHistory()
            },
            onDismiss = { confirmClearHistory = false },
        )
    }
}

@Composable
private fun QueueSectionHeading(title: String) {
    ZivLibraryText(
        title,
        Modifier
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 6.dp)
            .semantics { heading() },
        secondary = true,
    )
}
