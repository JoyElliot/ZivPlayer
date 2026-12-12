// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.joyelliot.zivplayer.designsystem.*

internal val MenuSurfaceColor = Color.White.copy(alpha = 0.065f)
internal val MenuBorderColor = Color.White.copy(alpha = 0.08f)
internal val MenuActiveSurfaceColor = Color(0x2852B9FF)
internal val MenuActiveBorderColor = Color(0x8052B9FF)
internal val MenuDividerColor = Color.White.copy(alpha = 0.07f)
internal val MenuBorderWidth = 0.75.dp
internal val MenuCardShape = ZivShapes.Medium
internal val MenuPillShape = ZivShapes.Small
internal val MenuHorizontalPadding = 16.dp
internal val CardPaddingHorizontal = 14.dp
internal val CardPaddingVertical = 12.dp
internal val CardSpacing = 10.dp
internal val GridSpacing = 8.dp

data class PlayerQuickOption(val id: String, val label: String, val selected: Boolean)
enum class PlayerQuickPage { MAIN, SPEED, AUDIO, SUBTITLE, VIDEO, TIMER }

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
    audioBoostPercent: Int = 0,
    onAudioBoostChange: ((Int) -> Unit)? = null,
    videoTransform: VideoTransformState = VideoTransformState(),
    onVideoTransformChange: ((VideoTransformState) -> Unit)? = null,
    sleepTimer: SleepTimerState = SleepTimerState(),
    onSleepTimerSelect: ((SleepTimerPreset) -> Unit)? = null,
    abLoop: AbLoopState = AbLoopState(),
    onAbLoopAction: (() -> Unit)? = null,
    onSkipIntro: (() -> Unit)? = null,
    onScreenshot: (() -> Unit)? = null,
) {
    var page by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    val title = stringResource(when (page) {
        PlayerQuickPage.MAIN -> R.string.player_quick_menu
        PlayerQuickPage.SPEED -> R.string.player_speed_title
        PlayerQuickPage.AUDIO -> R.string.player_audio_tracks
        PlayerQuickPage.SUBTITLE -> R.string.player_subtitles
        PlayerQuickPage.VIDEO -> R.string.player_video_fit
        PlayerQuickPage.TIMER -> R.string.player_sleep_timer
    })
    PlayerSidePanel(
        title,
        stringResource(R.string.player_close_menu),
        onDismiss,
        onBack = if (page != PlayerQuickPage.MAIN) ({ page = PlayerQuickPage.MAIN }) else null,
        insets = contentInsets,
    ) { bottomPadding ->
        AnimatedContent(
            targetState = page,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val forward = targetState != PlayerQuickPage.MAIN && initialState == PlayerQuickPage.MAIN
                val enter = fadeIn(tween(180)) + slideInHorizontally(
                    spring(dampingRatio = 0.88f, stiffness = 460f),
                ) { if (forward) it / 5 else -it / 5 }
                val exit = fadeOut(tween(120)) + slideOutHorizontally(
                    tween(120),
                ) { if (forward) -it / 8 else it / 5 }
                (enter togetherWith exit).using(SizeTransform(clip = false))
            },
            label = "quick_menu_page",
        ) { displayedPage ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = MenuHorizontalPadding, end = MenuHorizontalPadding, top = 10.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(CardSpacing),
            ) {
                when (displayedPage) {
                    PlayerQuickPage.MAIN -> {
                        val activeFit = videoOptions.firstOrNull { it.selected }?.label
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                        ) {
                            QuickTile(
                                icon = ZivPlaybackIcon.SPEED,
                                label = stringResource(R.string.player_speed_title),
                                subtitle = formatPlaybackSpeed(state.playbackSpeed),
                                active = state.playbackSpeed != 1f,
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_speed"),
                                enabled = state.canSetSpeed,
                            ) { page = PlayerQuickPage.SPEED }
                            QuickTile(
                                icon = ZivPlaybackIcon.AUDIO,
                                label = stringResource(R.string.player_audio_tracks),
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_audio"),
                            ) { page = PlayerQuickPage.AUDIO }
                            QuickTile(
                                icon = ZivPlaybackIcon.SUBTITLES,
                                label = stringResource(R.string.player_subtitles),
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_subtitles"),
                            ) { page = PlayerQuickPage.SUBTITLE }
                        }
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                        ) {
                            QuickTile(
                                icon = ZivPlaybackIcon.FIT,
                                label = stringResource(R.string.player_video_fit),
                                subtitle = activeFit,
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_fit"),
                                enabled = videoOptions.isNotEmpty() || (state.hasVideo && onVideoTransformChange != null),
                            ) { page = PlayerQuickPage.VIDEO }
                            QuickTile(
                                icon = ZivPlaybackIcon.REPEAT,
                                label = stringResource(when (state.repeatMode) {
                                    PlayerRepeatMode.OFF -> R.string.player_repeat_off
                                    PlayerRepeatMode.ONE -> R.string.player_repeat_one
                                    PlayerRepeatMode.ALL -> R.string.player_repeat_all
                                }),
                                active = state.repeatMode != PlayerRepeatMode.OFF,
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_repeat"),
                                enabled = state.canSetRepeat,
                            ) {
                                onRepeatModeChange(PlayerRepeatMode.entries[(state.repeatMode.ordinal + 1) % PlayerRepeatMode.entries.size])
                            }
                            QuickTile(
                                icon = ZivPlaybackIcon.LIST,
                                label = stringResource(R.string.player_queue),
                                subtitle = "${state.queue.size}",
                                modifier = Modifier.weight(1f).testTag("player_quick_tile_queue"),
                                enabled = onQueue != null,
                            ) { onQueue?.invoke() }
                        }
                        val showTimerTile = onSleepTimerSelect != null
                        val showAbLoopTile = onAbLoopAction != null
                        val showScreenshotTile = onScreenshot != null && state.hasVideo
                        val row3Count = (if (showTimerTile) 1 else 0) +
                            (if (showAbLoopTile) 1 else 0) +
                            (if (showScreenshotTile) 1 else 0)
                        if (row3Count > 0) {
                            Row(
                                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                            ) {
                                if (showTimerTile) {
                                    val timerSubtitle = when {
                                        sleepTimer.preset == SleepTimerPreset.END_OF_TRACK -> stringResource(R.string.player_sleep_end_of_track)
                                        sleepTimer.active -> formatSleepTimerRemaining(sleepTimer.remainingSeconds)
                                        else -> stringResource(R.string.player_sleep_off)
                                    }
                                    QuickTile(
                                        icon = ZivPlaybackIcon.TIMER,
                                        label = stringResource(R.string.player_sleep_timer),
                                        subtitle = timerSubtitle,
                                        active = sleepTimer.active,
                                        modifier = Modifier.weight(1f).testTag("player_quick_tile_timer"),
                                    ) { page = PlayerQuickPage.TIMER }
                                }
                                if (onAbLoopAction != null) {
                                    val abSubtitle = when {
                                        abLoop.isActive -> "${formatPlaybackTime(abLoop.pointAMs!!)}-${formatPlaybackTime(abLoop.pointBMs!!)}"
                                        abLoop.hasPointA -> "A ${formatPlaybackTime(abLoop.pointAMs!!)}"
                                        else -> stringResource(R.string.player_ab_set_a)
                                    }
                                    QuickTile(
                                        icon = ZivPlaybackIcon.LOOP_AB,
                                        label = stringResource(R.string.player_ab_loop),
                                        subtitle = abSubtitle,
                                        active = abLoop.hasPointA,
                                        modifier = Modifier.weight(1f).testTag("player_quick_tile_ab_loop"),
                                        enabled = state.canSeek && (state.durationMs ?: 0L) > 0L,
                                    ) { onAbLoopAction() }
                                }
                                if (onScreenshot != null && state.hasVideo) {
                                    QuickTile(
                                        icon = ZivPlaybackIcon.CAMERA,
                                        label = stringResource(R.string.player_screenshot),
                                        modifier = Modifier.weight(1f).testTag("player_quick_tile_screenshot"),
                                        enabled = state.canRenderVideo,
                                    ) { onDismiss(); onScreenshot() }
                                }
                                repeat(3 - row3Count) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        if (onShuffleModeChange != null) {
                            PlayerMenuCard {
                                ActionRow(
                                    icon = ZivPlaybackIcon.SHUFFLE,
                                    label = stringResource(if (state.shuffleEnabled) R.string.player_shuffle_on else R.string.player_shuffle_off),
                                    enabled = state.canSetShuffle,
                                ) { onShuffleModeChange(!state.shuffleEnabled) }
                            }
                        }

                        PlayerMenuCard {
                            Column(Modifier.padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical)) {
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
                                    barHeight = 36.dp,
                                )
                                if (onAudioBoostChange != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        ZivPlaybackText(stringResource(R.string.player_audio_boost), Modifier.weight(1f), compact = true)
                                        ZivPlaybackText(
                                            if (audioBoostPercent > 0) "+$audioBoostPercent%" else "0%",
                                            secondary = audioBoostPercent == 0,
                                            compact = true,
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(0, 50, 100, 150, 200).forEach { level ->
                                            val selectedBoost = audioBoostPercent == level
                                            val pillInteraction = remember { MutableInteractionSource() }
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .height(36.dp)
                                                    .zivPressScale(pillInteraction, pressedScale = 0.93f)
                                                    .clip(MenuPillShape)
                                                    .background(if (selectedBoost) MenuActiveSurfaceColor else Color.White.copy(alpha = 0.08f))
                                                    .border(
                                                        MenuBorderWidth,
                                                        if (selectedBoost) MenuActiveBorderColor else MenuBorderColor,
                                                        MenuPillShape,
                                                    )
                                                    .clickable(interactionSource = pillInteraction, indication = null, role = Role.RadioButton) {
                                                        onAudioBoostChange(level)
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                ZivPlaybackText(if (level == 0) "0%" else "+$level%", compact = true, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val actionRows = buildList<@Composable () -> Unit> {
                            if (onSkipIntro != null && state.hasVideo && state.canSeek) {
                                add {
                                    ActionRow(
                                        icon = ZivPlaybackIcon.SKIP_INTRO,
                                        label = stringResource(R.string.player_skip_intro),
                                        enabled = (state.durationMs ?: 0L) > 0L,
                                    ) { onDismiss(); onSkipIntro() }
                                }
                            }
                            onPictureInPicture?.let { action ->
                                add {
                                    ActionRow(
                                        icon = ZivPlaybackIcon.PIP,
                                        label = stringResource(R.string.player_pip),
                                        enabled = state.canRenderVideo && state.hasVideo,
                                    ) { onDismiss(); action() }
                                }
                            }
                            onOpenMedia?.let { action ->
                                add {
                                    ActionRow(
                                        icon = ZivPlaybackIcon.FOLDER,
                                        label = stringResource(R.string.player_open_media),
                                        enabled = true,
                                    ) { onDismiss(); action() }
                                }
                            }
                            onStop?.let { action ->
                                add {
                                    ActionRow(
                                        icon = ZivPlaybackIcon.CLOSE,
                                        label = stringResource(R.string.player_stop),
                                        enabled = state.canStop,
                                    ) { onDismiss(); action() }
                                }
                            }
                        }
                        if (actionRows.isNotEmpty()) {
                            PlayerMenuCard {
                                actionRows.forEachIndexed { index, row ->
                                    if (index > 0) PlayerMenuDivider()
                                    row()
                                }
                            }
                        }

                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(MenuCardShape)
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(MenuBorderWidth, MenuBorderColor, MenuCardShape)
                                .padding(horizontal = CardPaddingHorizontal, vertical = 10.dp),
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
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GridSpacing)) {
                                row.forEach { speed ->
                                    val active = state.playbackSpeed == speed
                                    val interaction = remember { MutableInteractionSource() }
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .zivPressScale(interaction, pressedScale = 0.95f, enabled = state.canSetSpeed)
                                            .semantics { selected = active }
                                            .clip(MenuCardShape)
                                            .background(if (active) MenuActiveSurfaceColor else MenuSurfaceColor)
                                            .border(
                                                MenuBorderWidth,
                                                if (active) MenuActiveBorderColor else MenuBorderColor,
                                                MenuCardShape,
                                            )
                                            .clickable(
                                                interactionSource = interaction,
                                                indication = null,
                                                enabled = state.canSetSpeed,
                                                role = Role.RadioButton,
                                            ) { onPlaybackSpeedChange(speed) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ZivPlaybackText(formatPlaybackSpeed(speed), secondary = !state.canSetSpeed)
                                    }
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(MenuCardShape)
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(MenuBorderWidth, MenuBorderColor, MenuCardShape)
                                .padding(horizontal = CardPaddingHorizontal, vertical = 10.dp),
                        ) {
                            ZivPlaybackText(
                                stringResource(R.string.player_speed_temporary_hint),
                                secondary = true,
                                compact = true,
                                maxLines = 3,
                            )
                        }
                    }
                    PlayerQuickPage.AUDIO, PlayerQuickPage.SUBTITLE -> {
                        val kind = if (displayedPage == PlayerQuickPage.AUDIO) PlayerTrackKind.AUDIO else PlayerTrackKind.SUBTITLE
                        val tracks = state.tracks.filter { it.kind == kind }
                        if (tracks.isEmpty()) {
                            PlayerMenuCard {
                                ZivPlaybackText(
                                    stringResource(R.string.player_no_tracks),
                                    Modifier.fillMaxWidth().padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
                                    secondary = true,
                                )
                            }
                        }
                        if (kind == PlayerTrackKind.SUBTITLE) ChoiceRow(stringResource(R.string.player_subtitles_off), tracks.none { it.selected }, state.canSelectTracks) { onSelectTrack(kind, null) }
                        tracks.forEach { track -> ChoiceRow(track.label, track.selected, state.canSelectTracks) { onSelectTrack(kind, track.id) } }
                        if (kind == PlayerTrackKind.AUDIO && onAudioDelayChange != null) {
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
                            PlayerMenuCard {
                                ActionRow(ZivPlaybackIcon.FOLDER, stringResource(R.string.player_open_subtitle), state.canAddSubtitle) { onDismiss(); onOpenSubtitle() }
                            }
                            state.subtitleMessage?.let { message ->
                                PlayerMenuCard {
                                    ZivPlaybackText(
                                        message,
                                        Modifier.fillMaxWidth().padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
                                        secondary = true,
                                    )
                                }
                            }
                            if (onSubtitleDelayChange != null) {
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
                    PlayerQuickPage.VIDEO -> {
                        videoOptions.forEach { option -> ChoiceRow(option.label, option.selected) { onVideoOptionSelected(option.id) } }
                        if (onVideoTransformChange != null) {
                            PlayerMenuCard {
                                Column(
                                    Modifier.padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ZivPlaybackText(stringResource(R.string.player_aspect_ratio))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            VideoAspectOverride.ORIGINAL to stringResource(R.string.player_aspect_original),
                                            VideoAspectOverride.RATIO_16_9 to "16:9",
                                            VideoAspectOverride.RATIO_4_3 to "4:3",
                                            VideoAspectOverride.RATIO_21_9 to "21:9",
                                        ).forEach { (aspect, label) ->
                                            val active = videoTransform.aspectOverride == aspect
                                            val pillInteraction = remember { MutableInteractionSource() }
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .height(36.dp)
                                                    .zivPressScale(pillInteraction, pressedScale = 0.94f)
                                                    .clip(MenuPillShape)
                                                    .background(if (active) MenuActiveSurfaceColor else Color.White.copy(alpha = 0.08f))
                                                    .border(
                                                        MenuBorderWidth,
                                                        if (active) MenuActiveBorderColor else MenuBorderColor,
                                                        MenuPillShape,
                                                    )
                                                    .clickable(interactionSource = pillInteraction, indication = null, role = Role.RadioButton) {
                                                        onVideoTransformChange(videoTransform.copy(aspectOverride = aspect))
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                ZivPlaybackText(label, compact = true, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            PlayerMenuCard {
                                Column(
                                    Modifier.padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        ZivPlaybackText(stringResource(R.string.player_video_transform), Modifier.weight(1f))
                                        ZivPlaybackText(
                                            stringResource(R.string.player_zoom_indicator, formatPlaybackSpeed(videoTransform.zoom)),
                                            secondary = videoTransform.isDefault,
                                            compact = true,
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                        horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                                    ) {
                                        QuickTile(
                                            icon = ZivPlaybackIcon.ROTATE_CW,
                                            label = stringResource(R.string.player_rotate_video),
                                            subtitle = "${videoTransform.rotationDegrees.toInt()}°",
                                            active = videoTransform.rotationQuarterTurns != 0,
                                            modifier = Modifier.weight(1f).testTag("player_quick_tile_rotate"),
                                        ) { onVideoTransformChange(videoTransform.rotateClockwise()) }
                                        QuickTile(
                                            icon = ZivPlaybackIcon.FLIP_H,
                                            label = stringResource(R.string.player_flip_horizontal),
                                            subtitle = if (videoTransform.flipHorizontal) "ON" else null,
                                            active = videoTransform.flipHorizontal,
                                            modifier = Modifier.weight(1f).testTag("player_quick_tile_flip_h"),
                                        ) { onVideoTransformChange(videoTransform.toggleFlipHorizontal()) }
                                        QuickTile(
                                            icon = ZivPlaybackIcon.FLIP_V,
                                            label = stringResource(R.string.player_flip_vertical),
                                            subtitle = if (videoTransform.flipVertical) "ON" else null,
                                            active = videoTransform.flipVertical,
                                            modifier = Modifier.weight(1f).testTag("player_quick_tile_flip_v"),
                                        ) { onVideoTransformChange(videoTransform.toggleFlipVertical()) }
                                    }
                                    if (!videoTransform.isDefault) {
                                        val resetInteraction = remember { MutableInteractionSource() }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(36.dp)
                                                .zivPressScale(resetInteraction, pressedScale = 0.96f)
                                                .clip(MenuPillShape)
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .border(MenuBorderWidth, MenuBorderColor, MenuPillShape)
                                                .clickable(interactionSource = resetInteraction, indication = null, role = Role.Button) {
                                                    onVideoTransformChange(VideoTransformState())
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            ZivPlaybackText(stringResource(R.string.player_transform_reset), compact = true)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    PlayerQuickPage.TIMER -> {
                        if (onSleepTimerSelect != null) {
                            SleepTimerPreset.entries.forEach { preset ->
                                val label = when (preset) {
                                    SleepTimerPreset.OFF -> stringResource(R.string.player_sleep_off)
                                    SleepTimerPreset.END_OF_TRACK -> stringResource(R.string.player_sleep_end_of_track)
                                    else -> stringResource(R.string.player_sleep_minutes, preset.minutes ?: 0)
                                }
                                ChoiceRow(label, sleepTimer.preset == preset) {
                                    onSleepTimerSelect(preset)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerMenuCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MenuCardShape)
            .background(MenuSurfaceColor)
            .border(MenuBorderWidth, MenuBorderColor, MenuCardShape),
        content = content,
    )
}

@Composable
internal fun PlayerMenuDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CardPaddingHorizontal)
            .height(0.6.dp)
            .background(MenuDividerColor),
    )
}

@Composable
private fun QuickTile(
    icon: ZivPlaybackIcon,
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxHeight()
            .heightIn(min = 84.dp)
            .zivPressScale(interaction, pressedScale = 0.95f, enabled = enabled)
            .clip(MenuCardShape)
            .background(if (active) MenuActiveSurfaceColor else MenuSurfaceColor)
            .border(MenuBorderWidth, if (active) MenuActiveBorderColor else MenuBorderColor, MenuCardShape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            ZivPlaybackGlyph(icon, Modifier.size(21.dp), enabled)
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (enabled) Color.White else Color(0xFFB6B9C2),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            ),
        )
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = if (active) Color(0xFF7AD2FF) else Color(0xFF9EA6B4),
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                    textAlign = TextAlign.Center,
                ),
            )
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
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .zivPressScale(interaction, pressedScale = 0.98f, enabled = enabled)
            .heightIn(min = 48.dp)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = CardPaddingHorizontal, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ZivPlaybackGlyph(icon, Modifier.size(20.dp), enabled = enabled)
        ZivPlaybackText(label, Modifier.weight(1f), secondary = !enabled, maxLines = 2)
    }
}

@Composable
private fun ChoiceRow(label: String, checked: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .zivPressScale(interaction, pressedScale = 0.98f, enabled = enabled)
            .semantics { selected = checked }
            .clip(MenuCardShape)
            .background(if (checked) MenuActiveSurfaceColor else MenuSurfaceColor)
            .border(MenuBorderWidth, if (checked) MenuActiveBorderColor else MenuBorderColor, MenuCardShape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
    PlayerMenuCard {
        Column(
            Modifier.padding(horizontal = CardPaddingHorizontal, vertical = CardPaddingVertical),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(36.dp)
                            .zivPressScale(interaction, pressedScale = 0.93f)
                            .clip(MenuPillShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(MenuBorderWidth, MenuBorderColor, MenuPillShape)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onChange(target) },
                        contentAlignment = Alignment.Center,
                    ) {
                        ZivPlaybackText(label, compact = true, maxLines = 1, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
