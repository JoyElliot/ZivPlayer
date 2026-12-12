// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.joyelliot.zivplayer.designsystem.*
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun FullscreenPlayerScreen(
    state: PlayerUiState,
    videoContent: @Composable () -> Unit,
    onExit: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onRepeatModeChange: (PlayerRepeatMode) -> Unit,
    onSelectTrack: (PlayerTrackKind, String?) -> Unit,
    onOpenSubtitle: () -> Unit,
    onBeginTemporarySpeed: () -> Long?,
    onTemporarySpeedChange: (Long, Float) -> Unit,
    onEndTemporarySpeed: (Long) -> Unit,
    videoOptions: List<PlayerQuickOption> = emptyList(),
    onVideoOptionSelected: (String) -> Unit = {},
    interactionEnabled: Boolean = true,
    canPrevious: Boolean = false,
    canNext: Boolean = false,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onQueue: () -> Unit = {},
    queueVisible: Boolean = false,
    brightness: Float? = null,
    onBrightnessChange: (Float) -> Unit = {},
    onRotate: (() -> Unit)? = null,
    onPictureInPicture: (() -> Unit)? = null,
    onOpenMedia: (() -> Unit)? = null,
    onStop: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onShuffleModeChange: ((Boolean) -> Unit)? = null,
    audioDelayMs: Int = 0,
    subtitleDelayMs: Int = 0,
    onAudioDelayChange: ((Int) -> Unit)? = null,
    onSubtitleDelayChange: ((Int) -> Unit)? = null,
    statusMessage: String? = null,
    exitDescription: String? = null,
    modifier: Modifier = Modifier,
    onSeekPreviewTo: (Long) -> Unit = {},
    onSeekPreviewFinished: () -> Unit = {},
    drawBackground: Boolean = true,
    contentInsets: WindowInsets = WindowInsets.safeDrawing,
    seekStepSeconds: Int = 5,
    audioContent: (@Composable () -> Unit)? = null,
) {
    var controlsVisible by remember(state.playbackIdentity) { mutableStateOf(true) }
    var menuPage by remember(state.playbackIdentity) { mutableStateOf<PlayerQuickPage?>(null) }
    var locked by remember(state.playbackIdentity) { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(true) }
    var gestureActive by remember { mutableStateOf(false) }
    var seekPreview by remember(state.playbackIdentity) { mutableStateOf<Long?>(null) }
    var speedPreview by remember(state.playbackIdentity) { mutableStateOf<Float?>(null) }
    var sliderPosition by remember(state.playbackIdentity) { mutableStateOf<Float?>(null) }
    var interactionRevision by remember { mutableIntStateOf(0) }
    var levelPreview by remember(state.playbackIdentity) { mutableStateOf<Pair<Boolean, Float>?>(null) }
    var doubleTapDelta by remember(state.playbackIdentity) { mutableStateOf<Long?>(null) }
    var doubleTapRevision by remember(state.playbackIdentity) { mutableIntStateOf(0) }
    var showBuffering by remember { mutableStateOf(false) }
    val finishPreview by rememberUpdatedState(onSeekPreviewFinished)
    DisposableEffect(state.playbackIdentity) { onDispose { finishPreview() } }
    LaunchedEffect(state.playbackStatus, gestureActive, sliderPosition != null) {
        showBuffering = false
        if (state.playbackStatus in listOf(PlayerPlaybackStatus.LOADING, PlayerPlaybackStatus.BUFFERING) &&
            !gestureActive && sliderPosition == null) {
            delay(350)
            showBuffering = true
        }
    }
    fun reveal() { controlsVisible = true; interactionRevision++ }
    fun openMenu(page: PlayerQuickPage) { reveal(); menuPage = page }
    LaunchedEffect(interactionEnabled) {
        if (interactionEnabled) reveal() else { menuPage = null; locked = false }
    }

    val hasError = state.playbackStatus == PlayerPlaybackStatus.ERROR || state.errorMessage != null
    LaunchedEffect(state.playWhenReady, state.playbackStatus, hasError) {
        if (!state.playWhenReady || hasError || state.playbackStatus == PlayerPlaybackStatus.ENDED) controlsVisible = true
        if (hasError) locked = false
    }
    LaunchedEffect(controlsVisible, state.playbackIdentity, state.playWhenReady, state.playbackStatus,
        hasError, gestureActive, sliderPosition, menuPage, queueVisible, interactionRevision, interactionEnabled) {
        if (controlsVisible && state.playWhenReady && !gestureActive && sliderPosition == null && menuPage == null &&
            !queueVisible && interactionEnabled && !hasError) {
            delay(3_500)
            controlsVisible = false
        }
    }
    LaunchedEffect(locked, unlockVisible, interactionRevision) {
        if (locked && unlockVisible) { delay(3_000); unlockVisible = false }
    }
    LaunchedEffect(state.playbackIdentity, doubleTapRevision) { delay(800); doubleTapDelta = null }
    ZivTheme(appearance = ZivAppearance.DARK, applySystemBars = drawBackground) {
        BoxWithConstraints(modifier.fillMaxSize().then(if (drawBackground) Modifier.background(Color.Black) else Modifier)) {
            val safeInsets = contentInsets.only(WindowInsetsSides.Horizontal).asPaddingValues()
            val direction = LocalLayoutDirection.current
            val controlsWidth = maxWidth - safeInsets.calculateLeftPadding(direction) - safeInsets.calculateRightPadding(direction) - 40.dp
            val compact = controlsWidth < 480.dp
            videoContent()
            val audioReady = state.hasMedia && state.isAudioOnly && state.playbackStatus in
                listOf(PlayerPlaybackStatus.PLAYING, PlayerPlaybackStatus.PAUSED, PlayerPlaybackStatus.ENDED)
            if (audioReady && audioContent != null) audioContent()
            if (audioReady && audioContent == null) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top))
                        .padding(top = if (compact) 110.dp else 56.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Box(
                        Modifier
                            .size(if (compact) 128.dp else 96.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF23324A), Color(0xFF141B27)),
                                ),
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(28.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        ZivPlaybackGlyph(ZivPlaybackIcon.AUDIO, Modifier.size(if (compact) 52.dp else 42.dp))
                    }
                    ZivPlaybackText(state.title.orEmpty(), title = true, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            PlayerVideoGestures(state, interactionEnabled && !locked && menuPage == null && !queueVisible,
                onToggleControls = { controlsVisible = !controlsVisible; interactionRevision++ }, onPlayPause = onPlayPause,
                onSeekTo = onSeekTo, onBeginTemporarySpeed = onBeginTemporarySpeed,
                onTemporarySpeedChange = onTemporarySpeedChange, onEndTemporarySpeed = onEndTemporarySpeed,
                onSeekPreview = { seekPreview = it; if (it != null) onSeekPreviewTo(it) else onSeekPreviewFinished() },
                onSpeedPreview = { speedPreview = it },
                onGestureActive = { gestureActive = it; if (!it) interactionRevision++ },
                brightness = brightness, onBrightnessChange = onBrightnessChange, onVolumeChange = onVolumeChange,
                onLevelPreview = { left, value -> levelPreview = value?.let { left to it } },
                onDoubleTapSeek = { doubleTapDelta = it; doubleTapRevision++; interactionRevision++ },
                seekStepSeconds = seekStepSeconds,
                modifier = Modifier.matchParentSize())
            AnimatedVisibility(controlsVisible && !locked && !gestureActive && menuPage == null && !queueVisible,
                Modifier.matchParentSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
              Box(Modifier.fillMaxSize()) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ZivPlaybackIconButton(ZivPlaybackIcon.BACK, exitDescription ?: stringResource(R.string.player_exit_fullscreen), onExit)
                    ZivPlaybackText(state.title ?: stringResource(R.string.player_title),
                        Modifier.weight(1f).padding(start = 8.dp, end = 12.dp), title = true, compact = true, maxLines = 1)
                    if (!compact) {
                        ZivPlaybackIconButton(ZivPlaybackIcon.AUDIO, stringResource(R.string.player_audio_tracks), { openMenu(PlayerQuickPage.AUDIO) })
                        ZivPlaybackIconButton(ZivPlaybackIcon.SUBTITLES, stringResource(R.string.player_subtitles), { openMenu(PlayerQuickPage.SUBTITLE) })
                    }
                    ZivPlaybackIconButton(ZivPlaybackIcon.MORE, stringResource(R.string.player_quick_menu), { openMenu(PlayerQuickPage.MAIN) })
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) {
                    val duration = state.durationMs?.takeIf { it > 0L }
                    val fraction = sliderPosition ?: state.timelineProgress
                    val position = if (sliderPosition != null && duration != null) (fraction * duration).toLong() else state.positionMs
                    val elapsed = formatPlaybackTime(position)
                    val total = duration?.let(::formatPlaybackTime) ?: stringResource(R.string.player_time_unknown)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ZivPlaybackText(elapsed, Modifier.widthIn(min = 42.dp), compact = true, maxLines = 1)
                        key(state.playbackIdentity) {
                            ZivPlaybackSlider(fraction, {
                                sliderPosition = it
                                reveal()
                            }, {
                                val progress = sliderPosition
                                sliderPosition = null
                                if (progress != null && duration != null) onSeekTo((progress * duration).toLong().coerceIn(0L, duration))
                                reveal()
                            }, Modifier.weight(1f).padding(horizontal = 8.dp), state.canSeek && duration != null,
                                bufferedValue = if (duration != null) ((state.bufferedPositionMs ?: state.positionMs).toFloat() / duration).coerceIn(0f, 1f) else 0f,
                                description = stringResource(R.string.player_timeline_description, elapsed, total),
                                onCancel = { sliderPosition = null; onSeekPreviewFinished() },
                                onDragValueChange = {
                                    if (duration != null) onSeekPreviewTo((it * duration).toLong().coerceIn(0L, duration))
                                })
                        }
                        ZivPlaybackText(total, Modifier.widthIn(min = 42.dp), compact = true, maxLines = 1,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                    Box(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().height(56.dp)) {
                            Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                                ZivPlaybackIconButton(ZivPlaybackIcon.UNLOCK, stringResource(R.string.player_lock_controls), {
                                    locked = true; unlockVisible = true; interactionRevision++
                                })
                                val speedText = formatPlaybackSpeed(state.playbackSpeed)
                                val speedDescription = stringResource(R.string.player_speed, speedText)
                                ZivPlaybackTextButton(
                                    speedText,
                                    { openMenu(PlayerQuickPage.SPEED) },
                                    Modifier.semantics { contentDescription = speedDescription },
                                    enabled = state.canSetSpeed,
                                )
                            }
                            Row(Modifier.align(Alignment.CenterEnd)) {
                                if (videoOptions.isNotEmpty()) ZivPlaybackIconButton(ZivPlaybackIcon.FIT, stringResource(R.string.player_video_fit), { openMenu(PlayerQuickPage.VIDEO) })
                                ZivPlaybackIconButton(ZivPlaybackIcon.LIST, stringResource(R.string.player_queue), { reveal(); onQueue() })
                                onRotate?.let { ZivPlaybackIconButton(ZivPlaybackIcon.FULLSCREEN, stringResource(R.string.player_rotate), it) }
                            }
                        }
                    }
                }
                // One transport group changes placement across orientations. Recreating it in
                // two responsive branches discarded its layers, focus and glyph animation state.
                Box(Modifier.align(if (compact) Alignment.Center else Alignment.BottomCenter).fillMaxWidth()
                    .then(if (compact) Modifier else Modifier
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(start = 20.dp, end = 20.dp, bottom = 4.dp))) {
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(if (compact) 36.dp else 24.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ZivPlaybackIconButton(ZivPlaybackIcon.PREVIOUS, stringResource(R.string.player_previous), { reveal(); onPrevious() }, enabled = canPrevious)
                        ZivPlaybackIconButton(if (state.playWhenReady) ZivPlaybackIcon.PAUSE else ZivPlaybackIcon.PLAY,
                            stringResource(if (state.playWhenReady) R.string.player_pause else R.string.player_play),
                            { reveal(); onPlayPause() }, enabled = state.canPlayPause, prominent = true)
                        ZivPlaybackIconButton(ZivPlaybackIcon.NEXT, stringResource(R.string.player_next), { reveal(); onNext() }, enabled = canNext)
                    }
                }
            }
              }
            if (locked) {
                Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { unlockVisible = true; interactionRevision++ } })
                if (unlockVisible) Row(Modifier.align(Alignment.BottomStart)
                    .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start))
                    .padding(start = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ZivPlaybackIconButton(ZivPlaybackIcon.LOCK, stringResource(R.string.player_unlock_controls), { locked = false; reveal() })
                }
            }
            val hint = when {
                levelPreview != null -> stringResource(if (levelPreview!!.first) R.string.player_brightness_description else R.string.player_volume_description,
                    (levelPreview!!.second * 100f).toInt())
                speedPreview != null -> stringResource(R.string.player_hold_speed, formatPlaybackSpeed(checkNotNull(speedPreview)))
                seekPreview != null -> stringResource(R.string.player_seek_preview, formatPlaybackTime(checkNotNull(seekPreview)), state.durationMs?.let(::formatPlaybackTime).orEmpty())
                else -> null
            }
            if (hint != null) Box(Modifier.align(if (speedPreview != null) Alignment.TopCenter else Alignment.Center)
                .padding(top = 28.dp).background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .padding(horizontal = 18.dp, vertical = 10.dp)) { ZivPlaybackText(hint) }
            doubleTapDelta?.let { delta ->
                val seconds = (abs(delta) / 1000L).toInt().coerceAtLeast(1)
                val feedbackText = if (seconds == 5) {
                    stringResource(if (delta < 0) R.string.player_rewind_five else R.string.player_forward_five)
                } else {
                    stringResource(if (delta < 0) R.string.player_rewind_seconds else R.string.player_forward_seconds, seconds)
                }
                Box(Modifier.align(if (delta < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 14.dp)) {
                    ZivPlaybackText(feedbackText)
                }
            }
            if (showBuffering) {
                Box(Modifier.align(Alignment.Center)) { ZivLoadingIndicator() }
            }
            if (hasError) {
                val message = state.errorMessage ?: stringResource(R.string.player_status_error)
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ZivPlaybackText(message, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val retryAction = onRetry ?: if (state.canPlayPause) onPlayPause else null
                        if (retryAction != null) {
                            ZivPlaybackTextButton(stringResource(R.string.player_retry), { reveal(); retryAction() })
                        }
                        if (canNext) {
                            ZivPlaybackTextButton(stringResource(R.string.player_next), { reveal(); onNext() })
                        }
                    }
                }
            }
            if (controlsVisible && !locked) statusMessage?.let {
                ZivPlaybackText(it, Modifier.align(Alignment.TopCenter).windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top)).padding(top = 68.dp, start = 24.dp, end = 24.dp))
            }
            AnimatedVisibility(menuPage != null && interactionEnabled, Modifier.matchParentSize(),
                enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
                val page = menuPage ?: PlayerQuickPage.MAIN
                PlayerQuickMenu(state, { menuPage = null; reveal() }, onPlaybackSpeedChange, onVolumeChange,
                    onRepeatModeChange, onSelectTrack, onOpenSubtitle, videoOptions, onVideoOptionSelected,
                    initialPage = page, onQueue = { menuPage = null; onQueue() },
                    onPictureInPicture = onPictureInPicture, onOpenMedia = onOpenMedia, onStop = onStop,
                    contentInsets = contentInsets, onShuffleModeChange = onShuffleModeChange,
                    audioDelayMs = audioDelayMs, subtitleDelayMs = subtitleDelayMs,
                    onAudioDelayChange = onAudioDelayChange, onSubtitleDelayChange = onSubtitleDelayChange)
            }
        }
    }
}
