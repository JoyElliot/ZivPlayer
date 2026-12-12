// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.core.model.VideoFit
import io.github.joyelliot.zivplayer.designsystem.ZivNavigationStyle
import io.github.joyelliot.zivplayer.designsystem.ZivPageStackState
import io.github.joyelliot.zivplayer.feature.player.FullscreenPlayerScreen
import io.github.joyelliot.zivplayer.feature.player.LocalPlayerPanelVisibilityScope
import io.github.joyelliot.zivplayer.feature.player.PlayerQueuePanel
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickOption
import io.github.joyelliot.zivplayer.feature.player.PlayerRepeatMode
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.VideoTransformState
import io.github.joyelliot.zivplayer.feature.settings.SettingsViewModel
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestSequencer
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt

@Composable
internal fun PlayerStageHost(
    controller: MediaController?,
    playerState: PlayerUiState,
    preferences: PlayerPreferences,
    navigationStyle: ZivNavigationStyle,
    settings: SettingsViewModel?,
    settingsPages: ZivPageStackState,
    canvas: PlayerCanvasGeometry,
    window: IntSize,
    progress: () -> Float,
    presentation: PlayerPresentationState,
    playerOpen: Boolean,
    expanded: Boolean,
    atMini: Boolean,
    atExpanded: Boolean,
    showsControls: Boolean,
    collapseRequested: Boolean,
    openingPending: Boolean,
    openingTarget: Boolean?,
    homeVideoRequest: Long?,
    coverOpening: HomeCoverOpening?,
    selectedOpening: HomeCoverOpening?,
    miniFrame: VideoFrame?,
    videoReady: Boolean,
    audioArtwork: Bitmap?,
    waitingArtwork: Bitmap?,
    travel: Float,
    showQueue: Boolean,
    playerReturnDestination: AppDestination,
    openingOrientation: PlayerOpeningOrientation,
    fullscreen: Boolean,
    rotationBasis: PlayerRotationBasis?,
    rotationUnavailable: Boolean,
    rotationActive: Boolean,
    pictureInPicture: Boolean,
    pictureInPictureTransition: Boolean,
    pictureInPictureImmediateTransition: Boolean,
    interactionEnabled: Boolean,
    brightness: Float?,
    videoOptions: List<PlayerQuickOption>,
    selectionNotice: MediaSelectionNotice?,
    onOpeningReady: () -> Unit,
    onRowOpeningSettled: () -> Unit,
    onCollapseSettled: () -> Unit,
    onRotationAnimationFinished: (Boolean, Boolean) -> Unit,
    onRotationAlignmentChange: (Boolean) -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
    onVideoBounds: (android.graphics.Rect) -> Unit,
    onOpenPlayer: () -> Unit,
    onLeavePlayer: () -> Unit,
    onSettlePresentation: (Boolean) -> Unit,
    onShowQueueChange: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onRetry: (() -> Unit)?,
    onSeekTo: (Long) -> Unit,
    onSeekPreviewTo: (Long) -> Unit,
    onSeekPreviewFinished: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onRepeatModeChange: (PlayerRepeatMode) -> Unit,
    onShuffleModeChange: ((Boolean) -> Unit)?,
    onSelectTrack: (PlayerTrackKind, String?) -> Unit,
    onAddSubtitle: () -> Unit,
    onBeginTemporarySpeed: () -> Long?,
    onTemporarySpeedChange: (Long, Float) -> Unit,
    onEndTemporarySpeed: (Long) -> Unit,
    onSelectVideoFit: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectQueueItem: (Int) -> Unit,
    onEnterPictureInPicture: () -> Unit,
    onOpenMediaFile: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        val rotationState = rememberPlayerRotation(
            fullscreen,
            rotationBasis,
            canvas,
            pictureInPicture,
            pictureInPictureTransition,
            rotationActive,
            pictureInPictureImmediateTransition,
            collapsed = !playerOpen && atMini,
            collapsing = !playerOpen || presentation.dragging && presentation.dragSource == "handle",
            allowWindowRequest = !openingPending && !presentation.dragging &&
                (homeVideoRequest == null || openingTarget == fullscreen) &&
                (!playerOpen && atMini || playerOpen && atExpanded),
            prepareOpening = openingPending && openingTarget == fullscreen && atMini && !presentation.dragging,
            hiddenByOpening = homeVideoRequest != null,
            onOpeningReady = onOpeningReady,
            onFinished = onRotationAnimationFinished,
        )
        val rotation = remember(rotationState) { { rotationState.value } }
        val targetRotation = if (pictureInPicture) 0f
        else if (pictureInPictureTransition) -canvas.compensation
        else if (fullscreen) 90f
        else 0f
        // Keep the starting control layout through the early frames. Switch its
        // responsive structure only halfway through the turn, while faded out.
        val layoutRotation by remember(rotationState) {
            derivedStateOf { (rotationState.value / 90f).roundToInt() * 90f }
        }
        val rotationAtTarget by remember(rotationState, targetRotation) {
            derivedStateOf { rotationState.value == targetRotation }
        }
        val rotationAtZero by remember(rotationState) { derivedStateOf { rotationState.value == 0f } }
        val aligned = rotationAtTarget && isVideoAlignedWithWindow(targetRotation, canvas.compensation)
        val rowOpeningSettled = playerOpen && atExpanded && playerState.playbackRequestSequence == homeVideoRequest &&
            openingTarget == fullscreen &&
            rotationAtTarget && (aligned || rotationUnavailable)
        LaunchedEffect(homeVideoRequest, rowOpeningSettled) {
            if (homeVideoRequest != null && rowOpeningSettled) {
                val requestId = homeVideoRequest
                withFrameNanos { }
                if (!playerOpen || requestId != homeVideoRequest || requestId != PlaybackRequestSequencer.current()) {
                    return@LaunchedEffect
                }
                onRowOpeningSettled()
            }
        }
        val logicalWindow = IntSize(canvas.width, canvas.height)
        val context = LocalContext.current
        val stageScope = rememberCoroutineScope()
        var videoTransform by remember(playerState.playbackIdentity) { mutableStateOf(VideoTransformState()) }
        var liveFrameCapture by remember { mutableStateOf<(suspend () -> Bitmap?)?>(null) }
        val opening = coverOpening
        val anchor = opening?.origin?.frame ?: miniFrame ?: VideoFrame(window.width * 0.15f, window.height * 0.85f, 56f, 36f)
        val fit = preferences.options.videoFit
        val audio = opening?.origin?.request?.audio ?: playerState.isAudioOnly
        val aspect = if (audio) 1f else videoTransform.effectiveAspectRatio(playerState.videoAspectRatio)
        val frame = remember(canvas.width, canvas.height, aspect, anchor, progress, rotation, fit, pictureInPicture, opening != null, audio) {
            {
                presentationFrame(
                    canvas.width.toFloat(),
                    canvas.height.toFloat(),
                    aspect,
                    anchor,
                    progress(),
                    rotation(),
                    fill = fit == VideoFit.FILL && !pictureInPicture && !audio,
                    stretch = fit == VideoFit.STRETCH && !pictureInPicture && !audio,
                    exactStart = true,
                    expandedScale = if (audio) 0.78f else 1f,
                )
            }
        }
        val controlInsets = playerControlInsets(layoutRotation, rotationBasis, canvas)
        SideEffect {
            presentation.turnsDuringExpansion = !rotationAtZero
            onRotationAlignmentChange(playerOpen && atExpanded && aligned && homeVideoRequest == null)
        }
        LaunchedEffect(
            collapseRequested,
            atMini,
            fullscreen,
            rotationAtZero,
            canvas.turns,
            rotationUnavailable,
            pictureInPicture,
            pictureInPictureTransition,
        ) {
            if (collapseRequested && atMini && !pictureInPicture && !pictureInPictureTransition) {
                if (fullscreen) onFullscreenChange(false)
                else if (rotationAtZero && (canvas.turns == 0 || rotationUnavailable)) onCollapseSettled()
            }
        }
        if (playerState.hasMedia) {
            // Prepare the one existing video output at its destination while the cover hides it.
            // Hidden video must not follow every cover-animation frame or publish moving PiP bounds.
            val videoFrame = remember(opening, frame, canvas, aspect, anchor, fit, rotation, pictureInPicture) {
                if (opening?.origin?.request?.audio == false) {
                    {
                        presentationFrame(
                            canvas.width.toFloat(),
                            canvas.height.toFloat(),
                            aspect,
                            anchor,
                            1f,
                            rotation(),
                            fill = fit == VideoFit.FILL && !pictureInPicture,
                            stretch = fit == VideoFit.STRETCH && !pictureInPicture,
                        )
                    }
                } else {
                    frame
                }
            }
            val videoProgress = if (opening?.origin?.request?.audio == false) ({ 1f }) else progress
            PersistentVideoStage(
                controller,
                playerState.canRenderVideo,
                aspect,
                logicalWindow,
                videoFrame,
                videoProgress,
                visible = homeVideoRequest == null && opening == null && videoReady &&
                    playerState.hasVideo && (!atMini || miniFrame != null) && (expanded || !settingsPages.canPop),
                miniCornerRadius = if (navigationStyle == ZivNavigationStyle.LIQUID_GLASS) 12.dp else 8.dp,
                useSurfaceView = preferDirectVideoOutput(
                    pictureInPicture,
                    pictureInPictureTransition,
                    playerOpen,
                    presentation.atExpanded,
                    presentation.dragging,
                    rotationAtTarget,
                    isVideoAlignedWithWindow(targetRotation, canvas.compensation),
                ),
                options = preferences.options,
                videoTransform = videoTransform,
                onCaptureAvailable = { liveFrameCapture = it },
                onBounds = onVideoBounds,
            )
            if (!pictureInPicture && (expanded || !settingsPages.canPop) &&
                (!showsControls || presentation.dragging) && playerState.hasVideo && opening == null && homeVideoRequest == null
            ) {
                VideoExpansionTouchTarget(frame, presentation, travel, onOpenPlayer, onSettlePresentation)
            }
        }
        if (opening != null && audio) {
            AudioAmbientBackdrop(opening.origin.bitmap, progress)
            PlayerArtworkStage(opening.origin.bitmap, true, frame, progress, "home_cover_opening")
        } else if (homeVideoRequest == null && playerState.isAudioOnly && expanded && !pictureInPicture) {
            AudioAmbientBackdrop(audioArtwork, progress)
            PlayerArtworkStage(audioArtwork, true, frame, progress, "player_audio_artwork")
        } else if (!videoReady && playerState.hasVideo && miniFrame != null && !expanded && !settingsPages.canPop) {
            PlayerArtworkStage(selectedOpening?.origin?.bitmap ?: waitingArtwork, false, frame, progress, "video_waiting_artwork")
        }
        val rowOpening = opening?.origin?.row != null
        val overlayActions = remember {
            PlayerOverlayActions(
                onLeavePlayer = onLeavePlayer,
                onPlayPause = onPlayPause,
                onSeekTo = onSeekTo,
                onPlaybackSpeedChange = onPlaybackSpeedChange,
                onVolumeChange = onVolumeChange,
                onRepeatModeChange = onRepeatModeChange,
                onSelectTrack = onSelectTrack,
                onAddSubtitle = onAddSubtitle,
                onBeginTemporarySpeed = onBeginTemporarySpeed,
                onTemporarySpeedChange = onTemporarySpeedChange,
                onEndTemporarySpeed = onEndTemporarySpeed,
                onSelectVideoFit = onSelectVideoFit,
                onSeekPreviewTo = onSeekPreviewTo,
                onSeekPreviewFinished = onSeekPreviewFinished,
                onPrevious = onPrevious,
                onNext = onNext,
                onShowQueueChange = onShowQueueChange,
                onBrightnessChange = onBrightnessChange,
                onRotate = {},
                onEnterPictureInPicture = onEnterPictureInPicture,
                onOpenMediaFile = onOpenMediaFile,
                onStop = onStop,
                onRetry = onRetry,
                onShuffleModeChange = onShuffleModeChange,
                onAudioDelayChange = {},
                onSubtitleDelayChange = {},
                onAudioBoostChange = {},
                onVideoTransformChange = {},
                onScreenshot = {},
                onSelectQueueItem = onSelectQueueItem,
            )
        }
        SideEffect {
            overlayActions.onLeavePlayer = onLeavePlayer
            overlayActions.onPlayPause = onPlayPause
            overlayActions.onSeekTo = onSeekTo
            overlayActions.onPlaybackSpeedChange = onPlaybackSpeedChange
            overlayActions.onVolumeChange = onVolumeChange
            overlayActions.onRepeatModeChange = onRepeatModeChange
            overlayActions.onSelectTrack = onSelectTrack
            overlayActions.onAddSubtitle = onAddSubtitle
            overlayActions.onBeginTemporarySpeed = onBeginTemporarySpeed
            overlayActions.onTemporarySpeedChange = onTemporarySpeedChange
            overlayActions.onEndTemporarySpeed = onEndTemporarySpeed
            overlayActions.onSelectVideoFit = onSelectVideoFit
            overlayActions.onSeekPreviewTo = onSeekPreviewTo
            overlayActions.onSeekPreviewFinished = onSeekPreviewFinished
            overlayActions.onPrevious = onPrevious
            overlayActions.onNext = onNext
            overlayActions.onShowQueueChange = onShowQueueChange
            overlayActions.onBrightnessChange = onBrightnessChange
            overlayActions.onRotate = {
                openingOrientation.manual(
                    playerState.playbackIdentity,
                    (rotationBasis?.landscape ?: false) != !fullscreen,
                )
                onFullscreenChange(!fullscreen)
            }
            overlayActions.onEnterPictureInPicture = onEnterPictureInPicture
            overlayActions.onOpenMediaFile = onOpenMediaFile
            overlayActions.onStop = onStop
            overlayActions.onRetry = onRetry
            overlayActions.onShuffleModeChange = onShuffleModeChange
            overlayActions.onAudioDelayChange = { ms ->
                settings?.update { it.copy(options = it.options.copy(audioDelayMs = ms)) }
            }
            overlayActions.onSubtitleDelayChange = { ms ->
                settings?.update { it.copy(options = it.options.copy(subtitleDelayMs = ms)) }
            }
            overlayActions.onAudioBoostChange = { boost ->
                settings?.update { it.copy(options = it.options.copy(audioBoostPercent = boost.coerceIn(0, 200))) }
            }
            overlayActions.onVideoTransformChange = { videoTransform = it }
            overlayActions.onScreenshot = {
                val uri = playerState.sourceUri
                val pos = playerState.positionMs
                stageScope.launch {
                    val ok = VideoFrameScreenshotExporter.captureAndSave(context, liveFrameCapture, uri, pos)
                    Toast.makeText(
                        context,
                        if (ok) R.string.player_screenshot_saved else R.string.player_screenshot_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            overlayActions.onSelectQueueItem = onSelectQueueItem
        }
        val overlaySnapshotRef = remember { PlayerOverlaySnapshotRef() }
        val activeOverlaySnapshot = if (rowOpening && overlaySnapshotRef.value != null) {
            overlaySnapshotRef.value!!
        } else {
            PlayerOverlaySnapshot(
                rotation = rotation,
                layoutRotation = layoutRotation,
                progress = progress,
                showsControls = showsControls,
                dragging = presentation.dragging,
                playerState = playerState,
                videoOptions = videoOptions,
                interactionEnabled = interactionEnabled,
                controlInsets = controlInsets,
                showQueue = showQueue,
                brightness = brightness,
                audioDelayMs = preferences.options.audioDelayMs,
                subtitleDelayMs = preferences.options.subtitleDelayMs,
                selectionNotice = selectionNotice,
                playerReturnDestination = playerReturnDestination,
                seekStepSeconds = preferences.seekStepSeconds,
                audioBoostPercent = preferences.options.audioBoostPercent,
                videoTransform = videoTransform,
                hasRetry = onRetry != null,
                hasShuffleModeChange = onShuffleModeChange != null,
                hasSettings = settings != null,
                hasScreenshot = playerState.hasVideo,
            ).also { overlaySnapshotRef.value = it }
        }
        PlayerFullscreenOverlayHost(
            snapshot = activeOverlaySnapshot,
            actions = overlayActions,
        )
        if ((showsControls && !presentation.dragging || presentation.dragging && presentation.dragSource == "handle") &&
            !pictureInPicture && !pictureInPictureTransition
        ) {
            RotatingPlayerViewport(rotation, layoutRotation) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.align(Alignment.TopCenter).size(72.dp, 22.dp)
                            .playerExpansionDrag(presentation, travel, onSettlePresentation, source = "handle"),
                    )
                }
            }
        }
    }
}

@Immutable
private data class PlayerOverlaySnapshot(
    val rotation: () -> Float,
    val layoutRotation: Float,
    val progress: () -> Float,
    val showsControls: Boolean,
    val dragging: Boolean,
    val playerState: PlayerUiState,
    val videoOptions: List<PlayerQuickOption>,
    val interactionEnabled: Boolean,
    val controlInsets: WindowInsets,
    val showQueue: Boolean,
    val brightness: Float?,
    val audioDelayMs: Int,
    val subtitleDelayMs: Int,
    val selectionNotice: MediaSelectionNotice?,
    val playerReturnDestination: AppDestination,
    val seekStepSeconds: Int,
    val audioBoostPercent: Int,
    val videoTransform: VideoTransformState,
    val hasRetry: Boolean,
    val hasShuffleModeChange: Boolean,
    val hasSettings: Boolean,
    val hasScreenshot: Boolean,
)

private class PlayerOverlaySnapshotRef {
    var value: PlayerOverlaySnapshot? = null
}

@Stable
private class PlayerOverlayActions(
    var onLeavePlayer: () -> Unit,
    var onPlayPause: () -> Unit,
    var onSeekTo: (Long) -> Unit,
    var onPlaybackSpeedChange: (Float) -> Unit,
    var onVolumeChange: (Float) -> Unit,
    var onRepeatModeChange: (PlayerRepeatMode) -> Unit,
    var onSelectTrack: (PlayerTrackKind, String?) -> Unit,
    var onAddSubtitle: () -> Unit,
    var onBeginTemporarySpeed: () -> Long?,
    var onTemporarySpeedChange: (Long, Float) -> Unit,
    var onEndTemporarySpeed: (Long) -> Unit,
    var onSelectVideoFit: (String) -> Unit,
    var onSeekPreviewTo: (Long) -> Unit,
    var onSeekPreviewFinished: () -> Unit,
    var onPrevious: () -> Unit,
    var onNext: () -> Unit,
    var onShowQueueChange: (Boolean) -> Unit,
    var onBrightnessChange: (Float) -> Unit,
    var onRotate: () -> Unit,
    var onEnterPictureInPicture: () -> Unit,
    var onOpenMediaFile: () -> Unit,
    var onStop: () -> Unit,
    var onRetry: (() -> Unit)?,
    var onShuffleModeChange: ((Boolean) -> Unit)?,
    var onAudioDelayChange: (Int) -> Unit,
    var onSubtitleDelayChange: (Int) -> Unit,
    var onAudioBoostChange: (Int) -> Unit,
    var onVideoTransformChange: (VideoTransformState) -> Unit,
    var onScreenshot: () -> Unit,
    var onSelectQueueItem: (Int) -> Unit,
)

@Composable
private fun PlayerFullscreenOverlayHost(
    snapshot: PlayerOverlaySnapshot,
    actions: PlayerOverlayActions,
) {
    val showsControls = snapshot.showsControls
    val dragging = snapshot.dragging
    val rotation = snapshot.rotation
    val layoutRotation = snapshot.layoutRotation
    val progress = snapshot.progress
    val playerState = snapshot.playerState
    val controlInsets = snapshot.controlInsets

    val onRetry = remember(actions, snapshot.hasRetry) {
        if (snapshot.hasRetry) ({ actions.onRetry?.invoke() ?: Unit }) else null
    }
    val onShuffleModeChange = remember(actions, snapshot.hasShuffleModeChange) {
        if (snapshot.hasShuffleModeChange) ({ enabled: Boolean -> actions.onShuffleModeChange?.invoke(enabled) ?: Unit }) else null
    }
    val onAudioDelayChange = remember(actions, snapshot.hasSettings) {
        if (snapshot.hasSettings) ({ ms: Int -> actions.onAudioDelayChange(ms) }) else null
    }
    val onSubtitleDelayChange = remember(actions, snapshot.hasSettings) {
        if (snapshot.hasSettings) ({ ms: Int -> actions.onSubtitleDelayChange(ms) }) else null
    }
    val onAudioBoostChange = remember(actions, snapshot.hasSettings) {
        if (snapshot.hasSettings) ({ boost: Int -> actions.onAudioBoostChange(boost) }) else null
    }
    val onScreenshot = remember(actions, snapshot.hasScreenshot) {
        if (snapshot.hasScreenshot) ({ actions.onScreenshot() }) else null
    }

    RotatingPlayerViewport(
        rotation,
        layoutRotation,
        Modifier
            .then(if (!showsControls || dragging) Modifier.clearAndSetSemantics { } else Modifier)
            .graphicsLayer {
                // Fade the overlay's drawing commands without a full-window
                // intermediate texture on every rotation frame.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                if (!showsControls && !dragging) {
                    alpha = 0f
                    return@graphicsLayer
                }
                val controlFade = cos((rotation() - layoutRotation) * Math.PI / 90).toFloat().coerceIn(0f, 1f)
                alpha = ((progress() - 0.65f) / 0.35f).coerceIn(0f, 1f) * controlFade
            },
        visible = showsControls && !dragging,
    ) {
        FullscreenPlayerScreen(
            playerState,
            {},
            { actions.onLeavePlayer() },
            { actions.onPlayPause() },
            { actions.onSeekTo(it) },
            { actions.onPlaybackSpeedChange(it) },
            { actions.onVolumeChange(it) },
            { actions.onRepeatModeChange(it) },
            { kind, id -> actions.onSelectTrack(kind, id) },
            { actions.onAddSubtitle() },
            { actions.onBeginTemporarySpeed() },
            { token, speed -> actions.onTemporarySpeedChange(token, speed) },
            { actions.onEndTemporarySpeed(it) },
            snapshot.videoOptions,
            { actions.onSelectVideoFit(it) },
            interactionEnabled = snapshot.interactionEnabled && showsControls && !dragging,
            drawBackground = false,
            audioContent = {},
            contentInsets = controlInsets,
            onSeekPreviewTo = { actions.onSeekPreviewTo(it) },
            onSeekPreviewFinished = { actions.onSeekPreviewFinished() },
            canPrevious = playerState.canPrevious,
            canNext = playerState.canNext,
            onPrevious = { actions.onPrevious() },
            onNext = { actions.onNext() },
            onQueue = { actions.onShowQueueChange(true) },
            queueVisible = snapshot.showQueue,
            brightness = snapshot.brightness,
            onBrightnessChange = { actions.onBrightnessChange(it) },
            onRotate = { actions.onRotate() },
            onPictureInPicture = { actions.onEnterPictureInPicture() },
            onOpenMedia = { actions.onOpenMediaFile() },
            onStop = { actions.onStop() },
            onRetry = onRetry,
            onShuffleModeChange = onShuffleModeChange,
            audioDelayMs = snapshot.audioDelayMs,
            subtitleDelayMs = snapshot.subtitleDelayMs,
            onAudioDelayChange = onAudioDelayChange,
            onSubtitleDelayChange = onSubtitleDelayChange,
            statusMessage = snapshot.selectionNotice?.toUserMessage(),
            exitDescription = stringResource(
                if (snapshot.playerReturnDestination in listOf(AppDestination.VIDEO, AppDestination.AUDIO)) {
                    io.github.joyelliot.zivplayer.feature.library.R.string.library_back_folders
                } else {
                    io.github.joyelliot.zivplayer.feature.player.R.string.player_back
                },
            ),
            seekStepSeconds = snapshot.seekStepSeconds,
            audioBoostPercent = snapshot.audioBoostPercent,
            onAudioBoostChange = onAudioBoostChange,
            videoTransform = snapshot.videoTransform,
            onVideoTransformChange = { actions.onVideoTransformChange(it) },
            onScreenshot = onScreenshot,
        )
        AnimatedVisibility(
            snapshot.showQueue && showsControls && !dragging,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
        ) {
            CompositionLocalProvider(LocalPlayerPanelVisibilityScope provides this) {
                PlayerQueuePanel(
                    playerState,
                    { actions.onShowQueueChange(false) },
                    { actions.onSelectQueueItem(it) },
                    controlInsets,
                )
            }
        }
    }
}
