// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    audioBoostPercent: Int = 0,
    onAudioBoostChange: ((Int) -> Unit)? = null,
    videoTransform: VideoTransformState = VideoTransformState(),
    onVideoTransformChange: ((VideoTransformState) -> Unit)? = null,
    onScreenshot: (() -> Unit)? = null,
) {
    var controlsVisible by remember(state.playbackIdentity) { mutableStateOf(true) }
    var menuPage by remember(state.playbackIdentity) { mutableStateOf<PlayerQuickPage?>(null) }
    var lastMenuPage by remember(state.playbackIdentity) { mutableStateOf(PlayerQuickPage.MAIN) }
    var locked by remember(state.playbackIdentity) { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(true) }
    var gestureActive by remember { mutableStateOf(false) }
    var seekPreview by remember(state.playbackIdentity) { mutableStateOf<Long?>(null) }
    var speedPreview by remember(state.playbackIdentity) { mutableStateOf<SpeedHoldPreview?>(null) }
    var lockedSpeedRate by remember(state.playbackIdentity) { mutableStateOf<Float?>(null) }
    var lockedSpeedRestore by remember(state.playbackIdentity) { mutableStateOf<Float?>(null) }
    var lockedSpeedPillVisible by remember(state.playbackIdentity) { mutableStateOf(false) }
    var lockedSpeedPillRevision by remember(state.playbackIdentity) { mutableIntStateOf(0) }
    var sliderPosition by remember(state.playbackIdentity) { mutableStateOf<Float?>(null) }
    var interactionRevision by remember { mutableIntStateOf(0) }
    var levelPreview by remember(state.playbackIdentity) { mutableStateOf<Pair<Boolean, Float>?>(null) }
    var doubleTapFeedback by remember(state.playbackIdentity) { mutableStateOf<DoubleTapSeekFeedback?>(null) }
    var doubleTapRevision by remember(state.playbackIdentity) { mutableIntStateOf(0) }
    var showBuffering by remember { mutableStateOf(false) }
    var pinchActive by remember { mutableStateOf(false) }
    var sleepTimer by remember { mutableStateOf(SleepTimerState()) }
    var abLoop by remember(state.playbackIdentity) { mutableStateOf(AbLoopState()) }
    var lastAbLoopSeekAtMs by remember(state.playbackIdentity) { mutableLongStateOf(0L) }
    val currentPlayPause by rememberUpdatedState(onPlayPause)
    val currentPlayWhenReady by rememberUpdatedState(state.playWhenReady)
    val finishPreview by rememberUpdatedState(onSeekPreviewFinished)
    DisposableEffect(state.playbackIdentity) { onDispose { finishPreview() } }
    LaunchedEffect(sleepTimer.preset) {
        val minutes = sleepTimer.preset.minutes
        if (minutes != null) {
            var remaining = minutes * 60
            sleepTimer = SleepTimerState(sleepTimer.preset, remaining)
            while (remaining > 0) {
                delay(1_000)
                remaining--
                sleepTimer = sleepTimer.copy(remainingSeconds = remaining)
            }
            if (currentPlayWhenReady) currentPlayPause()
            sleepTimer = SleepTimerState()
        } else if (sleepTimer.preset == SleepTimerPreset.OFF) {
            sleepTimer = SleepTimerState()
        }
    }
    LaunchedEffect(state.playbackStatus, sleepTimer.preset) {
        if (sleepTimer.preset == SleepTimerPreset.END_OF_TRACK && state.playbackStatus == PlayerPlaybackStatus.ENDED) {
            if (currentPlayWhenReady) currentPlayPause()
            sleepTimer = SleepTimerState()
        }
    }
    LaunchedEffect(state.positionMs, state.playWhenReady, abLoop) {
        if (state.playWhenReady && abLoop.shouldLoopBack(state.positionMs)) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastAbLoopSeekAtMs >= 450L) {
                lastAbLoopSeekAtMs = now
                abLoop.pointAMs?.let(onSeekTo)
            }
        }
    }
    LaunchedEffect(state.playbackStatus, gestureActive, sliderPosition != null) {
        showBuffering = false
        if (state.playbackStatus in listOf(PlayerPlaybackStatus.LOADING, PlayerPlaybackStatus.BUFFERING) &&
            !gestureActive && sliderPosition == null) {
            delay(350)
            showBuffering = true
        }
    }
    fun reveal() { controlsVisible = true; interactionRevision++ }
    fun openMenu(page: PlayerQuickPage) { reveal(); lastMenuPage = page; menuPage = page }
    LaunchedEffect(interactionEnabled) {
        if (interactionEnabled) reveal() else { menuPage = null; locked = false }
    }

    val hasError = state.playbackStatus == PlayerPlaybackStatus.ERROR || state.errorMessage != null
    val controlsShowing = controlsVisible && !locked && !gestureActive && menuPage == null && !queueVisible
    LaunchedEffect(state.playWhenReady, state.playbackStatus, hasError) {
        if (!state.playWhenReady || hasError || state.playbackStatus == PlayerPlaybackStatus.ENDED) controlsVisible = true
        if (hasError) {
            locked = false
            lockedSpeedRate = null
            lockedSpeedRestore = null
            lockedSpeedPillVisible = false
        }
    }
    LaunchedEffect(controlsShowing) {
        if (controlsShowing) lockedSpeedPillVisible = false
    }
    LaunchedEffect(
        lockedSpeedRate,
        lockedSpeedPillVisible,
        lockedSpeedPillRevision,
        controlsShowing,
        speedPreview != null,
        menuPage != null,
        queueVisible,
    ) {
        if (lockedSpeedRate != null && lockedSpeedPillVisible && !controlsShowing &&
            speedPreview == null && menuPage == null && !queueVisible) {
            delay(3_000)
            lockedSpeedPillVisible = false
        }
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
    // 600 ms hold (covering staggered 3-arrow push-rebound) + 140 ms exit fade completes cleanly within 850 ms.
    LaunchedEffect(state.playbackIdentity, doubleTapRevision) {
        if (doubleTapFeedback != null) {
            delay(600)
            doubleTapFeedback = null
        }
    }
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
                            .clip(ZivShapes.Sheet)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF23324A), Color(0xFF141B27)),
                                ),
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.12f), ZivShapes.Sheet),
                        contentAlignment = Alignment.Center,
                    ) {
                        ZivPlaybackGlyph(ZivPlaybackIcon.AUDIO, Modifier.size(if (compact) 52.dp else 42.dp))
                    }
                    ZivPlaybackText(state.title.orEmpty(), title = true, textAlign = TextAlign.Center)
                }
            }
            PlayerVideoGestures(state, interactionEnabled && !locked && menuPage == null && !queueVisible,
                onToggleControls = { controlsVisible = !controlsVisible; interactionRevision++ }, onPlayPause = onPlayPause,
                onSeekTo = onSeekTo, onBeginTemporarySpeed = onBeginTemporarySpeed,
                onTemporarySpeedChange = onTemporarySpeedChange, onEndTemporarySpeed = onEndTemporarySpeed,
                onSeekPreview = { seekPreview = it; if (it != null) onSeekPreviewTo(it) else onSeekPreviewFinished() },
                onSpeedPreview = {
                    if (it != null) controlsVisible = false
                    speedPreview = it
                },
                onGestureActive = { gestureActive = it; if (!it) interactionRevision++ },
                lockedSpeedRate = lockedSpeedRate,
                onCommitLockedSpeed = { rate, preHoldSpeed ->
                    if (lockedSpeedRestore == null) {
                        lockedSpeedRestore = preHoldSpeed
                    }
                    lockedSpeedRate = rate
                    lockedSpeedPillVisible = true
                    lockedSpeedPillRevision++
                    onPlaybackSpeedChange(rate)
                },
                onUnlockLockedSpeed = {
                    val restore = lockedSpeedRestore ?: 1f
                    lockedSpeedRate = null
                    lockedSpeedRestore = null
                    lockedSpeedPillVisible = false
                    onPlaybackSpeedChange(restore)
                },
                brightness = brightness, onBrightnessChange = onBrightnessChange, onVolumeChange = onVolumeChange,
                onLevelPreview = { left, value -> levelPreview = value?.let { left to it } },
                onDoubleTapSeek = { delta ->
                    val forward = delta > 0L
                    val stepSeconds = (abs(delta) / 1000L).toInt().coerceAtLeast(1)
                    val previous = doubleTapFeedback
                    val accumulated = if (previous != null && previous.isForward == forward) {
                        previous.totalSeconds + stepSeconds
                    } else {
                        stepSeconds
                    }
                    doubleTapRevision++
                    doubleTapFeedback = DoubleTapSeekFeedback(forward, accumulated, doubleTapRevision)
                    interactionRevision++
                },
                seekStepSeconds = seekStepSeconds,
                onPinchZoom = onVideoTransformChange?.let { update ->
                    { factor, dx, dy -> update(videoTransform.applyPinch(factor, dx, dy)) }
                },
                onPinchActive = { pinchActive = it },
                modifier = Modifier.matchParentSize())
            AnimatedVisibility(
                controlsShowing,
                Modifier.matchParentSize(),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140)),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .testTag("player_top_bar")
                            .animateEnterExit(
                                enter = slideInVertically(spring(dampingRatio = 0.90f, stiffness = 460f)) { -it / 3 },
                                exit = slideOutVertically(tween(130)) { -it / 3 },
                            )
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.54f),
                                    0.65f to Color.Black.copy(alpha = 0.20f),
                                    1f to Color.Transparent,
                                ),
                            )
                            .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ZivPlaybackIconButton(
                            ZivPlaybackIcon.BACK,
                            exitDescription ?: stringResource(R.string.player_exit_fullscreen),
                            onExit,
                            buttonSize = 42.dp,
                            glyphSize = 22.dp,
                        )
                        ZivPlaybackText(state.title ?: stringResource(R.string.player_title),
                            Modifier.weight(1f).padding(start = 8.dp, end = 12.dp), title = true, compact = true, maxLines = 1)
                        if (!compact) {
                            if (state.hasVideo && onScreenshot != null) {
                                ZivPlaybackIconButton(
                                    ZivPlaybackIcon.CAMERA,
                                    stringResource(R.string.player_screenshot),
                                    { reveal(); onScreenshot() },
                                    enabled = state.canRenderVideo,
                                    buttonSize = 42.dp,
                                    glyphSize = 22.dp,
                                )
                            }
                            ZivPlaybackIconButton(
                                ZivPlaybackIcon.AUDIO,
                                stringResource(R.string.player_audio_tracks),
                                { openMenu(PlayerQuickPage.AUDIO) },
                                buttonSize = 42.dp,
                                glyphSize = 22.dp,
                            )
                            ZivPlaybackIconButton(
                                ZivPlaybackIcon.SUBTITLES,
                                stringResource(R.string.player_subtitles),
                                { openMenu(PlayerQuickPage.SUBTITLE) },
                                buttonSize = 42.dp,
                                glyphSize = 22.dp,
                            )
                        }
                        ZivPlaybackIconButton(
                            ZivPlaybackIcon.MORE,
                            stringResource(R.string.player_quick_menu),
                            { openMenu(PlayerQuickPage.MAIN) },
                            buttonSize = 42.dp,
                            glyphSize = 22.dp,
                        )
                    }
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .testTag("player_bottom_bar")
                            .animateEnterExit(
                                enter = slideInVertically(spring(dampingRatio = 0.90f, stiffness = 460f)) { it / 3 },
                                exit = slideOutVertically(tween(130)) { it / 3 },
                            )
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.35f to Color.Black.copy(alpha = 0.24f),
                                    1f to Color.Black.copy(alpha = 0.64f),
                                ),
                            )
                            .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        val duration = state.durationMs?.takeIf { it > 0L }
                        val fraction = sliderPosition ?: state.timelineProgress
                        val position = if (sliderPosition != null && duration != null) (fraction * duration).toLong() else state.positionMs
                        val elapsed = formatPlaybackTime(position)
                        val total = duration?.let(::formatPlaybackTime) ?: stringResource(R.string.player_time_unknown)
                        val canSkipIntro = shouldShowIntroSkip(state.hasVideo, state.positionMs, duration) && state.canSeek
                        val showTransformReset = !videoTransform.isDefault && onVideoTransformChange != null
                        val showQuickPills = (sliderPosition == null && (abLoop.hasPointA || showTransformReset || sleepTimer.active || canSkipIntro))
                        if (showQuickPills) {
                            BoxWithConstraints(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp),
                            ) {
                                Row(
                                    Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .widthIn(min = maxWidth),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (abLoop.hasPointA) {
                                        val abText = if (abLoop.isActive) {
                                            stringResource(R.string.player_ab_active, formatPlaybackTime(abLoop.pointAMs!!), formatPlaybackTime(abLoop.pointBMs!!))
                                        } else {
                                            stringResource(R.string.player_ab_waiting_b, formatPlaybackTime(abLoop.pointAMs!!))
                                        }
                                        PlayerCompactQuickChip(abText, {
                                            reveal()
                                            abLoop = abLoop.markNextPoint(state.positionMs)
                                        })
                                    }
                                    if (sleepTimer.active) {
                                        val timerText = if (sleepTimer.preset == SleepTimerPreset.END_OF_TRACK) {
                                            stringResource(R.string.player_sleep_end_of_track)
                                        } else {
                                            formatSleepTimerRemaining(sleepTimer.remainingSeconds)
                                        }
                                        PlayerCompactQuickChip(timerText, { openMenu(PlayerQuickPage.TIMER) })
                                    }
                                    if (!videoTransform.isDefault && onVideoTransformChange != null) {
                                        PlayerCompactQuickChip(
                                            "${stringResource(R.string.player_zoom_indicator, formatPlaybackSpeed(videoTransform.zoom))} · ${stringResource(R.string.player_transform_reset)}",
                                            { reveal(); onVideoTransformChange(VideoTransformState()) },
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (canSkipIntro) {
                                        PlayerCompactQuickChip(stringResource(R.string.player_skip_intro), {
                                            reveal()
                                            val target = (state.positionMs + DEFAULT_INTRO_SKIP_MS).coerceAtMost(duration ?: Long.MAX_VALUE)
                                            onSeekTo(target)
                                        })
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ZivPlaybackText(elapsed, Modifier.widthIn(min = 40.dp), compact = true, maxLines = 1)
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
                                    },
                                    barHeight = 36.dp)
                            }
                            ZivPlaybackText(total, Modifier.widthIn(min = 40.dp), compact = true, maxLines = 1,
                                textAlign = TextAlign.End)
                        }
                        Box(Modifier.fillMaxWidth().height(46.dp)) {
                            Row(
                                Modifier.align(Alignment.CenterStart),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ZivPlaybackIconButton(
                                    ZivPlaybackIcon.UNLOCK,
                                    stringResource(R.string.player_lock_controls),
                                    { locked = true; unlockVisible = true; interactionRevision++ },
                                    buttonSize = 42.dp,
                                    glyphSize = 22.dp,
                                )
                                val speedText = formatPlaybackSpeed(state.playbackSpeed)
                                val speedDescription = stringResource(R.string.player_speed, speedText)
                                PlayerCompactSpeedChip(
                                    text = speedText,
                                    description = speedDescription,
                                    active = state.playbackSpeed != 1f,
                                    enabled = state.canSetSpeed,
                                    onClick = { openMenu(PlayerQuickPage.SPEED) },
                                )
                            }
                            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                                if (videoOptions.isNotEmpty()) {
                                    ZivPlaybackIconButton(
                                        ZivPlaybackIcon.FIT,
                                        stringResource(R.string.player_video_fit),
                                        { openMenu(PlayerQuickPage.VIDEO) },
                                        buttonSize = 42.dp,
                                        glyphSize = 22.dp,
                                    )
                                }
                                ZivPlaybackIconButton(
                                    ZivPlaybackIcon.LIST,
                                    stringResource(R.string.player_queue),
                                    { reveal(); onQueue() },
                                    buttonSize = 42.dp,
                                    glyphSize = 22.dp,
                                )
                                onRotate?.let {
                                    ZivPlaybackIconButton(
                                        ZivPlaybackIcon.FULLSCREEN,
                                        stringResource(R.string.player_rotate),
                                        it,
                                        buttonSize = 42.dp,
                                        glyphSize = 22.dp,
                                    )
                                }
                            }
                        }
                    }
                    // One transport group changes placement across orientations. Recreating it in
                    // two responsive branches discarded its layers, focus and glyph animation state.
                    Box(
                        Modifier
                            .align(if (compact) Alignment.Center else Alignment.BottomCenter)
                            .fillMaxWidth()
                            .animateEnterExit(
                                enter = scaleIn(spring(dampingRatio = 0.86f, stiffness = 500f), initialScale = 0.92f),
                                exit = scaleOut(tween(130), targetScale = 0.94f),
                            )
                            .then(
                                if (compact) Modifier else Modifier
                                    .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                                    .padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
                                    .height(46.dp),
                            ),
                    ) {
                        val transportButtonSize = if (compact) 48.dp else 42.dp
                        val transportGlyphSize = if (compact) 24.dp else 22.dp
                        val playPauseButtonSize = if (compact) 56.dp else 46.dp
                        val playPauseGlyphSize = if (compact) 30.dp else 26.dp
                        val transportSpacing = when {
                            compact -> 32.dp
                            controlsWidth < 600.dp -> 16.dp
                            else -> 22.dp
                        }
                        Row(
                            Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(transportSpacing),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ZivPlaybackIconButton(
                                ZivPlaybackIcon.PREVIOUS,
                                stringResource(R.string.player_previous),
                                { reveal(); onPrevious() },
                                enabled = canPrevious,
                                buttonSize = transportButtonSize,
                                glyphSize = transportGlyphSize,
                            )
                            ZivPlaybackIconButton(
                                if (state.playWhenReady) ZivPlaybackIcon.PAUSE else ZivPlaybackIcon.PLAY,
                                stringResource(if (state.playWhenReady) R.string.player_pause else R.string.player_play),
                                { reveal(); onPlayPause() },
                                enabled = state.canPlayPause,
                                prominent = true,
                                buttonSize = playPauseButtonSize,
                                glyphSize = playPauseGlyphSize,
                            )
                            ZivPlaybackIconButton(
                                ZivPlaybackIcon.NEXT,
                                stringResource(R.string.player_next),
                                { reveal(); onNext() },
                                enabled = canNext,
                                buttonSize = transportButtonSize,
                                glyphSize = transportGlyphSize,
                            )
                        }
                    }
                }
            }
            if (locked) {
                Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { unlockVisible = true; interactionRevision++ } })
                AnimatedVisibility(
                    unlockVisible,
                    Modifier
                        .align(Alignment.BottomStart)
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start))
                        .padding(start = 16.dp, bottom = 12.dp),
                    enter = fadeIn(tween(160)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.88f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.90f),
                ) {
                    Box(
                        Modifier
                            .clip(ZivShapes.Capsule)
                            .background(Color(0x94161B24))
                            .border(0.75.dp, Color.White.copy(alpha = 0.20f), ZivShapes.Capsule),
                    ) {
                        ZivPlaybackIconButton(
                            ZivPlaybackIcon.LOCK,
                            stringResource(R.string.player_unlock_controls),
                            { locked = false; reveal() },
                            buttonSize = 44.dp,
                            glyphSize = 22.dp,
                        )
                    }
                }
            }
            // Key transient gesture feedback to playbackIdentity so media switches clear it immediately.
            key(state.playbackIdentity) {
                var lastLevel by remember { mutableStateOf<Pair<Boolean, Float>?>(null) }
                if (levelPreview != null) lastLevel = levelPreview
                AnimatedVisibility(
                    visible = levelPreview != null,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top))
                        .padding(top = PlayerTopHudTopPadding),
                    enter = fadeIn(tween(120)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.90f),
                    exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.94f),
                ) {
                    lastLevel?.let { (isBrightness, rawLevel) ->
                        val clamped = rawLevel.coerceIn(0f, 1f)
                        val percent = (clamped * 100f).toInt()
                        val animatedFill by animateFloatAsState(
                            targetValue = clamped,
                            animationSpec = ZivMotion.QuickSpring,
                            label = "hud_level_bar",
                        )
                        val hudDescription = stringResource(
                            if (isBrightness) R.string.player_brightness_description else R.string.player_volume_description,
                            percent,
                        )
                        val levelAccentColor = if (isBrightness) Color(0xFFFFDF7A) else Color(0xFF7AD2FF)
                        Row(
                            Modifier
                                .semantics { contentDescription = hudDescription }
                                .clip(ZivShapes.Capsule)
                                .background(Color(0x94161B24))
                                .border(0.75.dp, Color.White.copy(alpha = 0.20f), ZivShapes.Capsule)
                                .padding(horizontal = 15.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ZivPlaybackGlyph(
                                if (isBrightness) ZivPlaybackIcon.BRIGHTNESS else ZivPlaybackIcon.VOLUME,
                                Modifier.size(18.dp),
                                color = levelAccentColor,
                            )
                            Box(
                                Modifier
                                    .width(108.dp)
                                    .height(5.5.dp)
                                    .clip(ZivShapes.Capsule)
                                    .background(Color.White.copy(alpha = 0.30f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(animatedFill)
                                        .clip(ZivShapes.Capsule)
                                        .background(levelAccentColor),
                                )
                            }
                            BasicText(
                                text = "$percent%",
                                modifier = Modifier.widthIn(min = 34.dp),
                                maxLines = 1,
                                style = TextStyle(
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                    textAlign = TextAlign.End,
                                    shadow = Shadow(
                                        color = Color.Black.copy(alpha = 0.45f),
                                        offset = Offset(0f, 1f),
                                        blurRadius = 4f,
                                    ),
                                ),
                            )
                        }
                    }
                }

                val activeHint = when {
                    levelPreview != null -> null
                    pinchActive -> stringResource(R.string.player_zoom_indicator, formatPlaybackSpeed(videoTransform.zoom))
                    seekPreview != null -> stringResource(
                        R.string.player_seek_preview,
                        formatPlaybackTime(checkNotNull(seekPreview)),
                        state.durationMs?.let(::formatPlaybackTime).orEmpty(),
                    )
                    else -> null
                }
                var lastHint by remember { mutableStateOf<String?>(null) }
                if (activeHint != null) lastHint = activeHint
                AnimatedVisibility(
                    visible = activeHint != null,
                    modifier = Modifier.align(Alignment.Center),
                    enter = fadeIn(tween(120)) + scaleIn(ZivMotion.QuickSpring, initialScale = 0.90f),
                    exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.94f),
                ) {
                    lastHint?.let { text ->
                        Row(
                            Modifier
                                .clip(ZivShapes.Capsule)
                                .background(Color(0xCC161B24))
                                .border(0.75.dp, Color.White.copy(alpha = 0.18f), ZivShapes.Capsule)
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ZivPlaybackText(text, maxLines = 1)
                        }
                    }
                }

                val speedDisplay = when {
                    speedPreview != null -> SpeedIndicatorDisplay(
                        rate = checkNotNull(speedPreview).rate,
                        locked = checkNotNull(speedPreview).locked,
                        holding = true,
                    )
                    levelPreview == null && lockedSpeedRate != null &&
                        (lockedSpeedPillVisible || controlsShowing) && menuPage == null && !queueVisible ->
                        SpeedIndicatorDisplay(
                            rate = checkNotNull(lockedSpeedRate),
                            locked = true,
                            holding = false,
                        )
                    else -> null
                }
                PlayerSpeedOverlay(
                    display = speedDisplay,
                    isPlaying = state.playWhenReady,
                    avoidTopBar = controlsShowing,
                    interactive = interactionEnabled && !locked && menuPage == null && !queueVisible,
                    contentInsets = contentInsets,
                    onUnlock = {
                        val restore = lockedSpeedRestore ?: 1f
                        lockedSpeedRate = null
                        lockedSpeedRestore = null
                        lockedSpeedPillVisible = false
                        onPlaybackSpeedChange(restore)
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                DoubleTapSeekOverlay(
                    feedback = doubleTapFeedback,
                    modifier = Modifier.matchParentSize(),
                )
            }
            AnimatedVisibility(
                visible = showBuffering,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
                exit = fadeOut(tween(120)),
            ) {
                Box(
                    Modifier
                        .clip(ZivShapes.Capsule)
                        .background(Color(0xB8121620))
                        .padding(14.dp),
                ) {
                    ZivLoadingIndicator()
                }
            }
            if (hasError) {
                val message = state.errorMessage ?: stringResource(R.string.player_status_error)
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                        .clip(ZivShapes.Card)
                        .background(Color(0xE6141922))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), ZivShapes.Card)
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ZivPlaybackText(message, textAlign = TextAlign.Center)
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
            AnimatedVisibility(
                visible = controlsVisible && !locked && menuPage == null && !queueVisible &&
                    !gestureActive && levelPreview == null && speedPreview == null && statusMessage != null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top))
                    .padding(top = if (lockedSpeedRate != null) 98.dp else 56.dp, start = 24.dp, end = 24.dp),
                enter = fadeIn(tween(160)) + slideInVertically(spring(dampingRatio = 0.86f, stiffness = 560f)) { -it / 3 },
                exit = fadeOut(tween(120)),
            ) {
                statusMessage?.let {
                    Box(
                        Modifier
                            .clip(ZivShapes.Capsule)
                            .background(Color(0xCC121620))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), ZivShapes.Capsule)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        ZivPlaybackText(it, compact = true, maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
            AnimatedVisibility(
                menuPage != null && interactionEnabled,
                Modifier.matchParentSize(),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140)),
            ) {
                CompositionLocalProvider(LocalPlayerPanelVisibilityScope provides this) {
                    PlayerQuickMenu(
                        state,
                        { menuPage = null; reveal() },
                        { rate ->
                            lockedSpeedRate = null
                            lockedSpeedRestore = null
                            lockedSpeedPillVisible = false
                            onPlaybackSpeedChange(rate)
                        },
                        onVolumeChange,
                        onRepeatModeChange,
                        onSelectTrack,
                        onOpenSubtitle,
                        videoOptions,
                        onVideoOptionSelected,
                        initialPage = menuPage ?: lastMenuPage,
                        onQueue = { menuPage = null; onQueue() },
                        onPictureInPicture = onPictureInPicture,
                        onOpenMedia = onOpenMedia,
                        onStop = onStop,
                        contentInsets = contentInsets,
                        onShuffleModeChange = onShuffleModeChange,
                        audioDelayMs = audioDelayMs,
                        subtitleDelayMs = subtitleDelayMs,
                        onAudioDelayChange = onAudioDelayChange,
                        onSubtitleDelayChange = onSubtitleDelayChange,
                        audioBoostPercent = audioBoostPercent,
                        onAudioBoostChange = onAudioBoostChange,
                        videoTransform = videoTransform,
                        onVideoTransformChange = onVideoTransformChange,
                        sleepTimer = sleepTimer,
                        onSleepTimerSelect = { preset ->
                            sleepTimer = when (preset) {
                                SleepTimerPreset.OFF -> SleepTimerState()
                                SleepTimerPreset.END_OF_TRACK -> SleepTimerState(preset, 0)
                                else -> SleepTimerState(preset, (preset.minutes ?: 0) * 60)
                            }
                        },
                        abLoop = abLoop,
                        onAbLoopAction = { abLoop = abLoop.markNextPoint(state.positionMs) },
                        onSkipIntro = state.durationMs?.takeIf { it > 0L }?.let { total ->
                            {
                                val target = (state.positionMs + DEFAULT_INTRO_SKIP_MS).coerceAtMost(total)
                                onSeekTo(target)
                            }
                        },
                        onScreenshot = onScreenshot,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerCompactSpeedChip(
    text: String,
    description: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(34.dp)
            .widthIn(min = 44.dp)
            .zivPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
            .clip(ZivShapes.Capsule)
            .background(Color.White.copy(alpha = if (enabled) 0.12f else 0.05f))
            .border(
                width = 0.75.dp,
                color = Color.White.copy(alpha = if (active) 0.14f else 0.08f),
                shape = ZivShapes.Capsule,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (enabled) Color.White else Color(0xFFB6B9C2),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}

@Composable
private fun PlayerCompactQuickChip(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(30.dp)
            .zivPressScale(interaction, pressedScale = 0.94f, enabled = enabled)
            .clip(ZivShapes.Capsule)
            .background(Color(0x88161B24))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), ZivShapes.Capsule)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (enabled) Color.White else Color(0xFFB6B9C2),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
