// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*

@Composable
fun PlayerQueuePanel(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
    contentInsets: WindowInsets = WindowInsets.safeDrawing,
) {
    PlayerSidePanel(
        stringResource(R.string.player_queue_count, state.queue.size),
        stringResource(R.string.player_close_queue),
        onDismiss,
        insets = contentInsets,
    ) {
        if (state.queue.isEmpty()) ZivPlaybackText(stringResource(R.string.player_queue_empty), Modifier.padding(12.dp), secondary = true)
        val selected = state.queue.indexOfFirst { it.selected }.coerceAtLeast(0)
        val scroll = rememberLazyListState(selected)
        LaunchedEffect(selected) { if (state.queue.isNotEmpty()) scroll.animateScrollToItem(selected) }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp), state = scroll, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.queue, key = { it.index }) { item ->
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .zivPressScale(interaction, pressedScale = 0.98f, enabled = state.canSelectQueueItem)
                        .semantics { this.selected = item.selected }
                        .clip(ZivShapes.Small)
                        .background(if (item.selected) Color(0x2852B9FF) else Color.White.copy(alpha = 0.04f))
                        .then(
                            if (item.selected) Modifier.border(1.dp, Color(0x6652B9FF), ZivShapes.Small)
                            else Modifier,
                        )
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = state.canSelectQueueItem,
                            role = Role.RadioButton,
                        ) { onSelect(item.index); onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZivPlaybackText("${item.index + 1}", Modifier.width(28.dp), secondary = true, compact = true)
                    ZivPlaybackText(item.title, Modifier.weight(1f), secondary = !item.selected, maxLines = 3)
                    if (item.selected) ZivPlaybackGlyph(ZivPlaybackIcon.PLAY, Modifier.padding(start = 8.dp).size(18.dp))
                }
            }
        }
    }
}
