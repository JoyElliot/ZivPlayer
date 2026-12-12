// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*

data class PlayerQuickOption(val id: String, val label: String, val selected: Boolean)
enum class PlayerQuickPage { MAIN, SPEED, AUDIO, SUBTITLE, VIDEO }

@Composable
fun PlayerQuickMenu(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onRepeatModeChange: (PlayerRepeatMode) -> Unit,
    onSelectTrack: (PlayerTrackKind, String?) -> Unit,
    onOpenSubtitle: () -> Unit,
    videoOptions: List<PlayerQuickOption> = emptyList(),
    onVideoOptionSelected: (String) -> Unit = {},
    initialPage: PlayerQuickPage = PlayerQuickPage.MAIN,
    onQueue: (() -> Unit)? = null,
    onPictureInPicture: (() -> Unit)? = null,
    onOpenMedia: (() -> Unit)? = null,
    onStop: (() -> Unit)? = null,
    contentInsets: WindowInsets = WindowInsets.safeDrawing,
    onShuffleModeChange: ((Boolean) -> Unit)? = null,
    audioDelayMs: Int = 0,
    subtitleDelayMs: Int = 0,
    onAudioDelayChange: ((Int) -> Unit)? = null,
    onSubtitleDelayChange: ((Int) -> Unit)? = null,
) {
    var page by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    val title = stringResource(when (page) {
        PlayerQuickPage.MAIN -> R.string.player_quick_menu
        PlayerQuickPage.SPEED -> R.string.player_speed_title
        PlayerQuickPage.AUDIO -> R.string.player_audio_tracks
        PlayerQuickPage.SUBTITLE -> R.string.player_subtitles
        PlayerQuickPage.VIDEO -> R.string.player_video_fit
    })
    PlayerSidePanel(title, stringResource(R.string.player_close_menu), onDismiss,
        onBack = if (page != PlayerQuickPage.MAIN) ({ page = PlayerQuickPage.MAIN }) else null, insets = contentInsets) {
        Crossfade(page, Modifier.weight(1f), animationSpec = tween(160), label = "quick menu page") { displayedPage ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (displayedPage) {
                    PlayerQuickPage.MAIN -> {
                        val activeFit = videoOptions.firstOrNull { it.selected }?.label
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QuickTile(
                                icon = ZivPlaybackIcon.SPEED,
                                label = stringResource(R.string.player_speed_title),
                                subtitle = formatPlaybackSpeed(state.playbackSpeed),
                                modifier = Modifier.weight(1f),
                                enabled = state.canSetSpeed,
                            ) { page = PlayerQuickPage.SPEED }
                            QuickTile(
                                icon = ZivPlaybackIcon.AUDIO,
                                label = stringResource(R.string.player_audio_tracks),
                                modifier = Modifier.weight(1f),
                            ) { page = PlayerQuickPage.AUDIO }
                            QuickTile(
                                icon = ZivPlaybackIcon.SUBTITLES,
                                label = stringResource(R.string.player_subtitles),
                                modifier = Modifier.weight(1f),
                            ) { page = PlayerQuickPage.SUBTITLE }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            QuickTile(
                                icon = ZivPlaybackIcon.FIT,
                                label = stringResource(R.string.player_video_fit),
                                subtitle = activeFit,
                                modifier = Modifier.weight(1f),
                                enabled = videoOptions.isNotEmpty(),
                            ) { page = PlayerQuickPage.VIDEO }
                            QuickTile(
                                icon = ZivPlaybackIcon.REPEAT,
                                label = stringResource(when (state.repeatMode) {
                                    PlayerRepeatMode.OFF -> R.string.player_repeat_off
                                    PlayerRepeatMode.ONE -> R.string.player_repeat_one
                                    PlayerRepeatMode.ALL -> R.string.player_repeat_all
                                }),
                                modifier = Modifier.weight(1f),
                                enabled = state.canSetRepeat,
                            ) {
                                onRepeatModeChange(PlayerRepeatMode.entries[(state.repeatMode.ordinal + 1) % PlayerRepeatMode.entries.size])
                            }
                            QuickTile(
                                icon = ZivPlaybackIcon.LIST,
                                label = stringResource(R.string.player_queue),
                                subtitle = "${state.queue.size}",
                                modifier = Modifier.weight(1f),
                                enabled = onQueue != null,
                            ) { onQueue?.invoke() }
                        }
                        if (onShuffleModeChange != null) {
                            ActionRow(
                                icon = ZivPlaybackIcon.SHUFFLE,
                                label = stringResource(if (state.shuffleEnabled) R.string.player_shuffle_on else R.string.player_shuffle_off),
                                enabled = state.canSetShuffle,
                            ) { onShuffleModeChange(!state.shuffleEnabled) }
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                ZivPlaybackGlyph(ZivPlaybackIcon.VOLUME, Modifier.size(20.dp))
                                ZivPlaybackText(stringResource(R.string.player_volume), Modifier.padding(start = 10.dp).weight(1f))
                                ZivPlaybackText("${(state.volume * 100).toInt()}%", secondary = true, compact = true)
                            }
                            var volume by remember(state.volume) { mutableFloatStateOf(state.volume.coerceIn(0f, 1f)) }
                            ZivPlaybackSlider(
                                volume,
                                { volume = it; onVolumeChange(it) },
                                { onVolumeChange(volume) },
                                Modifier.fillMaxWidth(),
                                state.canSetVolume,
                                description = stringResource(R.string.player_volume),
                                onCancel = { volume = state.volume },
                            )
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f)),
                        ) {
                            onPictureInPicture?.let { action ->
                                ActionRow(
                                    icon = ZivPlaybackIcon.PIP,
                                    label = stringResource(R.string.player_pip),
                                    enabled = state.canRenderVideo && state.hasVideo,
                                ) { onDismiss(); action() }
                            }
                            onOpenMedia?.let { action ->
                                ActionRow(
                                    icon = ZivPlaybackIcon.FOLDER,
                                    label = stringResource(R.string.player_open_media),
                                    enabled = true,
                                ) { onDismiss(); action() }
                            }
                            onStop?.let { action ->
                                ActionRow(
                                    icon = ZivPlaybackIcon.CLOSE,
                                    label = stringResource(R.string.player_stop),
                                    enabled = state.canStop,
                                ) { onDismiss(); action() }
                            }
                        }

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.03f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            ZivPlaybackText(
                                stringResource(R.string.player_gesture_help),
                                secondary = true,
                                compact = true,
                                maxLines = 6,
                            )
                        }
                    }
                    PlayerQuickPage.SPEED -> {
                        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f).chunked(3).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { speed ->
                                    Box(Modifier.weight(1f).height(52.dp).semantics { selected = state.playbackSpeed == speed }
                                        .background(if (state.playbackSpeed == speed) Color(0x3352B9FF) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
                                        .clickable(enabled = state.canSetSpeed, role = Role.RadioButton) { onPlaybackSpeedChange(speed) },
                                        contentAlignment = Alignment.Center) { ZivPlaybackText(formatPlaybackSpeed(speed), secondary = !state.canSetSpeed) }
                                }
                            }
                        }
                        ZivPlaybackText(stringResource(R.string.player_speed_temporary_hint), Modifier.padding(top = 12.dp), secondary = true, compact = true, maxLines = 3)
                    }
                    PlayerQuickPage.AUDIO, PlayerQuickPage.SUBTITLE -> {
                        val kind = if (displayedPage == PlayerQuickPage.AUDIO) PlayerTrackKind.AUDIO else PlayerTrackKind.SUBTITLE
                        val tracks = state.tracks.filter { it.kind == kind }
                        if (tracks.isEmpty()) ZivPlaybackText(stringResource(R.string.player_no_tracks), Modifier.padding(12.dp), secondary = true)
                        if (kind == PlayerTrackKind.SUBTITLE) ChoiceRow(stringResource(R.string.player_subtitles_off), tracks.none { it.selected }, state.canSelectTracks) { onSelectTrack(kind, null) }
                        tracks.forEach { track -> ChoiceRow(track.label, track.selected, state.canSelectTracks) { onSelectTrack(kind, track.id) } }
                        if (kind == PlayerTrackKind.AUDIO && onAudioDelayChange != null) {
                            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
                            QuickDelayAdjuster(
                                title = stringResource(R.string.player_audio_delay),
                                valueMs = audioDelayMs,
                                range = -10_000..10_000,
                                fineStep = 50,
                                coarseStep = 500,
                                onChange = onAudioDelayChange,
                            )
                        }
                        if (kind == PlayerTrackKind.SUBTITLE) {
                            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
                            ActionRow(ZivPlaybackIcon.FOLDER, stringResource(R.string.player_open_subtitle), state.canAddSubtitle) { onDismiss(); onOpenSubtitle() }
                            state.subtitleMessage?.let { ZivPlaybackText(it, Modifier.padding(12.dp), secondary = true) }
                            if (onSubtitleDelayChange != null) {
                                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
                                QuickDelayAdjuster(
                                    title = stringResource(R.string.player_subtitle_delay),
                                    valueMs = subtitleDelayMs,
                                    range = -60_000..60_000,
                                    fineStep = 100,
                                    coarseStep = 1_000,
                                    onChange = onSubtitleDelayChange,
                                )
                            }
                        }
                    }
                    PlayerQuickPage.VIDEO -> videoOptions.forEach { option -> ChoiceRow(option.label, option.selected) { onVideoOptionSelected(option.id) } }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(
    icon: ZivPlaybackIcon,
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            ZivPlaybackGlyph(icon, Modifier.size(22.dp), enabled)
        }
        ZivPlaybackText(label, Modifier.padding(horizontal = 2.dp), secondary = !enabled, compact = true, maxLines = 1, textAlign = TextAlign.Center)
        if (subtitle != null) {
            ZivPlaybackText(subtitle, secondary = true, compact = true, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ActionRow(
    icon: ZivPlaybackIcon,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ZivPlaybackGlyph(icon, Modifier.size(20.dp), enabled = enabled)
        ZivPlaybackText(label, Modifier.weight(1f), secondary = !enabled, maxLines = 2)
    }
}

@Composable
private fun ChoiceRow(label: String, checked: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics { selected = checked }
        .background(if (checked) Color(0x2252B9FF) else Color.Transparent, RoundedCornerShape(10.dp))
        .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ZivPlaybackText(label, Modifier.weight(1f), secondary = !enabled, maxLines = 3)
        if (checked) ZivPlaybackGlyph(ZivPlaybackIcon.CHECK, Modifier.padding(start = 12.dp).size(20.dp))
    }
}

@Composable
private fun QuickDelayAdjuster(
    title: String,
    valueMs: Int,
    range: IntRange,
    fineStep: Int,
    coarseStep: Int,
    onChange: (Int) -> Unit,
) {
    val valueText = if (valueMs > 0) "+$valueMs ms" else "$valueMs ms"
    val coarseLabel = if (coarseStep >= 1000) "${coarseStep / 1000}s" else "$coarseStep"
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ZivPlaybackText(title, Modifier.weight(1f))
            ZivPlaybackText(valueText, secondary = true, compact = true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "−$coarseLabel" to (valueMs - coarseStep).coerceIn(range),
                "−$fineStep" to (valueMs - fineStep).coerceIn(range),
                stringResource(R.string.player_delay_reset) to 0,
                "+$fineStep" to (valueMs + fineStep).coerceIn(range),
                "+$coarseLabel" to (valueMs + coarseStep).coerceIn(range),
            ).forEach { (label, target) ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(role = Role.Button) { onChange(target) },
                    contentAlignment = Alignment.Center,
                ) {
                    ZivPlaybackText(label, compact = true, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
