// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import io.github.joyelliot.zivplayer.designsystem.ZivTheme
import io.github.joyelliot.zivplayer.designsystem.ZivAppearance
import io.github.joyelliot.zivplayer.designsystem.*
import io.github.joyelliot.zivplayer.feature.library.LibraryScreen
import io.github.joyelliot.zivplayer.feature.library.LibraryMediaKind
import io.github.joyelliot.zivplayer.feature.settings.SettingsDetailScreen
import io.github.joyelliot.zivplayer.feature.settings.SettingsPage
import io.github.joyelliot.zivplayer.feature.settings.SettingsScreen
import io.github.joyelliot.zivplayer.feature.settings.DiagnosticsScreen
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.core.model.VideoFit
import io.github.joyelliot.zivplayer.feature.player.FullscreenPlayerScreen
import io.github.joyelliot.zivplayer.feature.player.PlayerQueuePanel
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickOption
import io.github.joyelliot.zivplayer.feature.player.MiniPlayer
import io.github.joyelliot.zivplayer.feature.player.PlaybackQueueScreen
import io.github.joyelliot.zivplayer.feature.player.PlayerRepeatMode
import io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestMetadata
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestSequencer
import io.github.joyelliot.zivplayer.platform.playback.PlaybackStartContract
import io.github.joyelliot.zivplayer.platform.playback.VideoSurfaceRequests
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.cos
import kotlin.math.roundToInt

@Composable
fun ZivPlayerApp(
    controller: MediaController? = null,
    playerState: PlayerUiState = PlayerUiState(),
    pendingPlayback: PendingMediaPlayback? = null,
    cancelledPlayback: Long? = null,
    recentMedia: List<RecentMediaUiItem> = emptyList(),
    selectionNotice: MediaSelectionNotice? = null,
    historyUnavailable: Boolean = false,
    onDocumentSelected: (OpenMediaDocumentResult) -> Unit = {},
    onLibraryPlaylist: (List<LibraryMedia>, Int) -> Unit = { _, _ -> },
    onSelectQueueItem: (Int) -> Unit = {},
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onPlaybackConsumed: (Long) -> Unit = {},
    onPlaybackFailed: (Long) -> Unit = {},
    isPlaybackPending: (Long) -> Boolean = { true },
    onPlayPause: () -> Unit = {},
    onStop: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onSeekPreviewTo: (Long) -> Unit = {},
    onSeekPreviewFinished: () -> Unit = {},
    onPlaybackSpeedChange: (Float) -> Unit = {},
    onBeginTemporarySpeed: () -> Long? = { null },
    onTemporarySpeedChange: (Long, Float) -> Unit = { _, _ -> },
    onEndTemporarySpeed: (Long) -> Unit = {},
    interactionEnabled: Boolean = true,
    onVolumeChange: (Float) -> Unit = {},
    brightness: Float? = null,
    onBrightnessChange: (Float) -> Unit = {},
    onRepeatModeChange: (PlayerRepeatMode) -> Unit = {},
    onSelectTrack: (PlayerTrackKind, String?) -> Unit = { _, _ -> },
    onBeginSubtitleSelection: () -> Boolean = { false },
    onSubtitleSelected: (Uri?) -> Unit = {},
    onOpenRecent: (String) -> Unit = {},
    onForgetRecent: (String) -> Unit = {},
    library: LibraryViewModel? = null,
    settings: SettingsViewModel? = null,
    fullscreen: Boolean = false,
    rotationBasis: PlayerRotationBasis? = null,
    rotationUnavailable: Boolean = false,
    rotationActive: Boolean = true,
    onRotationAnimationFinished: (Boolean, Boolean) -> Unit = { _, _ -> },
    onWindowRotation: (Int) -> Unit = {},
    onRotationAlignmentChange: (Boolean) -> Unit = {},
    pictureInPicture: Boolean = false,
    pictureInPictureTransition: Boolean = false,
    pictureInPictureImmediateTransition: Boolean = false,
    onVideoBounds: (android.graphics.Rect) -> Unit = {},
    onVideoPresentationReady: (Boolean) -> Unit = {},
    onFullscreenChange: (Boolean) -> Unit = {},
    onEnterPictureInPicture: () -> Unit = {},
    onCancelPictureInPicture: () -> Unit = {},
    onPlayerVisibilityChange: (Boolean) -> Unit = {},
    diagnostics: PlaybackDiagnostics? = null,
    diagnosticsMessage: String? = null,
    configurationMessage: String? = null,
    onDiagnosticsVisibilityChange: (Boolean) -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
) {
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val openingOrientation = rememberSaveable(saver = PlayerOpeningOrientation.Saver) { PlayerOpeningOrientation() }
    var openingPending by rememberSaveable { mutableStateOf(false) }
    var openingTarget by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var collapseRequested by rememberSaveable { mutableStateOf(false) }
    val presentationScope = rememberCoroutineScope()
    val presentation = remember { PlayerPresentationState(presentationScope, playerOpen && !openingPending) }
    var miniFrame by remember { mutableStateOf<VideoFrame?>(null) }
    val previewOrigins = remember { HomePreviewOrigins() }
    var coverOpening by remember { mutableStateOf<HomeCoverOpening?>(null) }
    var selectedOpening by remember { mutableStateOf<HomeCoverOpening?>(null) }
    var revealedVideo by remember { mutableStateOf<Triple<String?, Long, Int>?>(null) }
    var selectedPreview by remember { mutableStateOf<MediaPreviewRequest?>(null) }
    val renderedFrame by VideoSurfaceRequests.renderedFrame.collectAsState()
    val videoReady = revealedVideo == playerState.videoIdentity() && selectedOpening?.accepts(playerState) != false
    val currentPreview = selectedPreview?.takeIf { it.sourceUri == playerState.sourceUri }
        ?: playerState.sourceUri?.let { MediaPreviewRequest(it, playerState.isAudioOnly) }
    val audioArtwork = rememberMediaPreview(currentPreview?.takeIf { it.audio })
    val waitingArtwork = rememberMediaPreview((selectedOpening?.origin?.request ?: currentPreview)?.takeIf { !it.audio }, active = !videoReady)
    SideEffect { onVideoPresentationReady(playerState.hasVideo && videoReady) }
    val homePages = rememberHomePagerState()
    val destination = if (playerOpen) AppDestination.PLAYER else homeDestinations[homePages.selectedPage]
    var playerReturnDestination by rememberSaveable { mutableStateOf(AppDestination.VIDEO) }
    val settingsPages = rememberZivPageStackState()
    val showDiagnostics = settingsPages.currentRoute == SettingsPage.DIAGNOSTICS.name
    var showQueue by remember { mutableStateOf(false) }
    var importKind by rememberSaveable { mutableStateOf(PlaybackResourceKind.FONT) }
    val preferences = settings?.preferences?.value ?: PlayerPreferences()
    val navigationStyle = ZivNavigationStyle.valueOf(preferences.navigationStyle.name)
    val expanded = playerOpen || collapseRequested || pictureInPicture || presentation.hasVisibleFrame
    // The visible home is usable before WM acknowledges the return direction. Keep that
    // acknowledgement in expanded/collapseRequested solely for the window handoff lifecycle.
    val homeInteractive = !playerOpen && !pictureInPicture && !pictureInPictureTransition && presentation.homeExposed &&
        coverOpening?.origin?.request?.audio != false
    val pageState = rememberSaveableStateHolder()
    val libraryBackHandlers = remember { mutableStateMapOf<AppDestination, (() -> Unit)?>() }
    val libraryBack = libraryBackHandlers[destination]
    val focusManager = LocalFocusManager.current
    fun selectHome(page: AppDestination) {
        homePages.navigate(homeDestinations.indexOf(page))
    }
    fun openPlayerFrom(page: AppDestination, sourceUri: String? = null, mediaId: String? = null,
        newSelection: Boolean = true, directlyFromHome: Boolean = false) {
        val origin = if (newSelection) previewOrigins.snapshot(sourceUri) else null
        coverOpening = origin?.let { HomeCoverOpening(it, PlaybackRequestSequencer.current(),
            dock = if (it.request.audio) null else HomeOpeningDock(playerState, audioArtwork)) }
        selectedOpening = coverOpening
        if (origin != null) {
            selectedPreview = origin.request
            presentation.startFromOrigin()
        }
        openingOrientation.open(sourceUri, mediaId, if (newSelection) playerState.playbackIdentity else null,
            keepEntryDirection = directlyFromHome)
        if (directlyFromHome && fullscreen) onFullscreenChange(false)
        collapseRequested = false
        if (!playerOpen) playerReturnDestination = page
        homePages.snapToPage(homeDestinations.indexOf(playerReturnDestination))
        playerOpen = true
        openingTarget = null
        openingPending = presentation.atMini && !directlyFromHome
        if (!openingPending) presentation.animateTo(true, rotating = !directlyFromHome && fullscreen,
            fromHomeCover = directlyFromHome && origin?.request?.audio == false)
    }
    fun openPlayer() = openPlayerFrom(homeDestinations[homePages.selectedPage], playerState.sourceUri, playerState.mediaId, newSelection = false)
    fun selectFromHome(page: AppDestination, uri: String?, mediaId: String? = null, action: () -> Unit) {
        openPlayerFrom(page, uri, mediaId, directlyFromHome = true)
        action()
        coverOpening = coverOpening?.let { it.copy(requestSequence = PlaybackRequestSequencer.current().takeIf { sequence -> sequence > it.afterSequence }) }
        selectedOpening = coverOpening
    }
    fun leavePlayer() {
        if (presentation.atExpanded) coverOpening = null
        onCancelPictureInPicture()
        showQueue = false
        homePages.snapToPage(homeDestinations.indexOf(playerReturnDestination))
        playerOpen = false
        openingPending = false
        openingTarget = null
        // Keep the expanded endpoint; progress rotates and shrinks toward the logical mini slot.
        collapseRequested = true
        presentation.animateTo(false)
    }
    LaunchedEffect(pictureInPicture, pictureInPictureTransition) {
        if (pictureInPicture || pictureInPictureTransition) {
            coverOpening = null
            collapseRequested = false
            playerOpen = true
            openingPending = false
            openingTarget = null
            presentation.animateTo(true)
        }
    }
    LaunchedEffect(presentation.dragging) {
        if (presentation.dragging) {
            // A finger owns the current frame. Late metadata may animate the orientation,
            // but can no longer seed an angle or start an automatic expansion over that gesture.
            openingPending = false
            openingTarget = null
        }
        if (presentation.dragging && !playerOpen && !collapseRequested) {
            openingOrientation.open(playerState.sourceUri, playerState.mediaId)
            playerReturnDestination = homeDestinations[homePages.selectedPage]
            playerOpen = true
        }
    }
    // FILE_LOADED/READY can precede the first complete native track snapshot. Only positive
    // audio discovery without a video track proves that waiting for video dimensions is futile.
    val preparedAudioOnly = !playerState.hasVideo && playerState.tracks.any { it.kind == PlayerTrackKind.AUDIO }
    LaunchedEffect(renderedFrame, playerState.videoIdentity(), selectedOpening) {
        if (selectedOpening?.accepts(playerState) != false &&
            renderedFrame?.let { VideoSurfaceRequests.isCurrent(it.surfaceToken) && it.matches(playerState) } == true) {
            revealedVideo = playerState.videoIdentity()
        }
        if (selectedOpening?.let { it.superseded(playerState) || it.accepts(playerState) &&
                (playerState.isAudioOnly || revealedVideo == playerState.videoIdentity()) } == true) selectedOpening = null
    }
    LaunchedEffect(coverOpening, playerState.playbackIdentity, playerState.playbackStatus,
        playerState.playbackRequestSequence, playerState.isAudioOnly, videoReady,
        presentation.atExpanded, presentation.atMini, playerOpen) {
        val opening = coverOpening ?: return@LaunchedEffect
        if (!playerOpen && presentation.atMini) {
            coverOpening = null
        } else if (!opening.origin.request.audio && presentation.atExpanded) {
            // The preview is a short visual response, independent of media discovery/rendering.
            coverOpening = null
        } else if (opening.accepts(playerState)) {
            val ready = playerState.isAudioOnly || playerState.playbackStatus in
                listOf(PlayerPlaybackStatus.ERROR, PlayerPlaybackStatus.ENDED, PlayerPlaybackStatus.STOPPED) ||
                videoReady
            if (presentation.atExpanded && ready) coverOpening = null
        } else if (opening.superseded(playerState)) {
            // Automatic next/repeat or a replacement request must not retain the previous cover.
            coverOpening = null
        }
    }
    LaunchedEffect(playerOpen, openingOrientation.epoch, playerState.playbackIdentity,
        playerState.sourceUri, playerState.mediaId, playerState.orientationAspectRatio, playerState.playbackStatus,
        preparedAudioOnly, rotationBasis, pictureInPicture) {
        if (playerOpen && !collapseRequested && !pictureInPicture && rotationBasis != null) {
            openingOrientation.resolve(playerState.playbackIdentity, playerState.sourceUri, playerState.mediaId,
                playerState.orientationAspectRatio, rotationBasis.landscape,
                readyWithoutGeometry = playerState.playbackStatus in listOf(PlayerPlaybackStatus.ENDED, PlayerPlaybackStatus.ERROR) ||
                    preparedAudioOnly && playerState.playbackStatus in listOf(PlayerPlaybackStatus.PLAYING, PlayerPlaybackStatus.PAUSED))?.let { target ->
                if (target != fullscreen) onFullscreenChange(target)
                if (openingPending) openingTarget = target
            }
        }
    }
    LaunchedEffect(selectionNotice, cancelledPlayback) {
        val cancelled = cancelledPlayback != null && cancelledPlayback == (selectedOpening ?: coverOpening)?.requestSequence
        if (cancelled || (openingPending || coverOpening != null || selectedOpening != null) &&
            selectionNotice in listOf(MediaSelectionNotice.OPEN_FAILED, MediaSelectionNotice.RECENT_ACCESS_LOST, MediaSelectionNotice.QUEUE_TOO_LARGE)) {
            selectedOpening = null
            leavePlayer()
        }
    }
    LaunchedEffect(rotationActive) {
        // The Activity can cancel a pending SAF/session request on stop without an error notice.
        // Close its waiting presentation too, so returning does not leave an invisible input shield.
        if (!rotationActive && (openingPending || coverOpening != null) && !pictureInPicture && !pictureInPictureTransition) {
            selectedOpening = null
            leavePlayer()
        }
    }
    LaunchedEffect(expanded) {
        if (expanded) {
            focusManager.clearFocus(force = true)
            homePages.snapToPage(if (playerOpen) homeDestinations.indexOf(playerReturnDestination) else homePages.selectedPage)
        }
    }
    LaunchedEffect(homePages.selectedPage) {
        focusManager.clearFocus()
    }
    LaunchedEffect(destination, expanded) { onPlayerVisibilityChange(destination == AppDestination.PLAYER || expanded) }
    LaunchedEffect(destination, showDiagnostics, expanded, homePages.pager.isScrollInProgress, settingsPages.isTransitionRunning) {
        onDiagnosticsVisibilityChange(destination == AppDestination.SETTINGS && showDiagnostics && !expanded && !homePages.pager.isScrollInProgress && !settingsPages.isTransitionRunning)
    }
    DisposableEffect(Unit) { onDispose { onDiagnosticsVisibilityChange(false) } }
    BackHandler(enabled = (!homeInteractive || !settingsPages.canPop) && (!homeInteractive || destination != AppDestination.VIDEO || libraryBack != null)) {
        when {
            !homeInteractive -> leavePlayer()
            destination in listOf(AppDestination.VIDEO, AppDestination.AUDIO) && libraryBack != null -> libraryBack.invoke()
            destination != AppDestination.VIDEO -> selectHome(AppDestination.VIDEO)
        }
    }
    ZivPredictiveBackHandler(settingsPages, enabled = homeInteractive)
    val openFolder = rememberLauncherForActivityResult(OpenMediaFolder()) { selection ->
        selection?.let { library?.addFolder(it) }
    }
    val importResource = rememberLauncherForActivityResult(OpenMediaDocument()) { selection ->
        selection?.let { settings?.importResource(it.uri, importKind) }
    }
    val importResourceFolder = rememberLauncherForActivityResult(OpenMediaFolder()) { selection ->
        selection?.let { settings?.importResourceFolder(it.uri, importKind) }
    }
    val openMedia = rememberLauncherForActivityResult(OpenMediaDocument()) { selection ->
        selection?.let { openPlayerFrom(homeDestinations[homePages.selectedPage], it.uri.toString()); onDocumentSelected(it) }
    }
    val openSubtitle = rememberLauncherForActivityResult(OpenMediaDocument()) { selection ->
        onSubtitleSelected(selection?.uri)
    }
    val launchSubtitle: () -> Unit = {
        if (onBeginSubtitleSelection()) openSubtitle.launch(arrayOf("*/*"))
    }
    val videoOptions = if (settings != null) VideoFit.entries.map { fit ->
        PlayerQuickOption(fit.name, stringResource(when (fit) {
            VideoFit.FIT -> R.string.video_fit_inside
            VideoFit.FILL -> R.string.video_fit_crop
            VideoFit.STRETCH -> R.string.video_fit_stretch
        }), preferences.options.videoFit == fit)
    } else emptyList()
    val selectVideoFit: (String) -> Unit = { id ->
        VideoFit.entries.firstOrNull { it.name == id }?.let { fit ->
            settings?.update { current -> current.copy(options = current.options.copy(videoFit = fit)) }
        }
    }
    LaunchedEffect(controller, pendingPlayback?.requestId) {
        val activeController = controller ?: return@LaunchedEffect
        val request = pendingPlayback ?: return@LaunchedEffect
        if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
        val document = request.document
        val mediaItems = request.documents.map { queuedDocument ->
        val metadata = MediaMetadata.Builder().apply {
            setExtras(
                Bundle().apply {
                    putString(PlaybackRequestMetadata.TOKEN_EXTRA, request.dispatchToken)
                    putLong(PlaybackRequestMetadata.SEQUENCE_EXTRA, request.requestId)
                },
            )
            queuedDocument.metadata.title?.let(::setTitle)
            queuedDocument.metadata.artist?.let(::setArtist)
            queuedDocument.metadata.album?.let(::setAlbumTitle)
            queuedDocument.metadata.artworkLocator?.let { setArtworkUri(it.toUri()) }
        }.build()
        MediaItem.Builder().setMediaId(queuedDocument.mediaId.value).setUri(queuedDocument.sourceUri.toUri())
            .apply { queuedDocument.mimeType?.let(::setMimeType) }.setMediaMetadata(metadata).build()
        }
        try {
            if (!activeController.isConnected) {
                throw PlaybackControllerDisconnectedException()
            }
            val currentItem = activeController.currentMediaItem
            val previousError = activeController.playerError
            val requestAlreadyApplied = previousError == null &&
                activeController.playbackState != Player.STATE_ENDED &&
                currentItem?.mediaId == document.mediaId.value &&
                currentItem.mediaMetadata.extras
                    ?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == request.dispatchToken
            if (!requestAlreadyApplied) {
                val sameActiveMedia = currentItem?.mediaId == document.mediaId.value
                val startPositionMs = when {
                    sameActiveMedia && (
                        activeController.playbackState == Player.STATE_IDLE ||
                            activeController.playbackState == Player.STATE_ENDED
                        ) -> 0L
                    sameActiveMedia && activeController.playerError == null -> maxOf(
                        request.startPositionMs,
                        activeController.currentPosition.coerceAtLeast(0L),
                    )

                    else -> request.startPositionMs
                }
                activeController.awaitCommand(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
                activeController.setMediaItems(mediaItems, request.startIndex, startPositionMs)
            }
            activeController.awaitRequestInstalled(request.dispatchToken, previousError)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            activeController.awaitCommand(Player.COMMAND_PREPARE)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            activeController.prepare()
            activeController.awaitPlaybackStart(document.mediaId.value, request.dispatchToken, request.requestId)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            if (PlaybackRequestSequencer.current() != request.requestId) {
                onPlaybackConsumed(request.requestId)
                return@LaunchedEffect
            }
            activeController.awaitPlaybackReady(request.dispatchToken, expectedSequence = request.requestId)
            if (!isPlaybackPending(request.requestId)) return@LaunchedEffect
            onPlaybackConsumed(request.requestId)
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (_: PlaybackControllerDisconnectedException) {
            // Keep the request pending; a fresh controller will replay it after reconnect.
        } catch (_: Exception) {
            onPlaybackFailed(request.requestId)
        }
    }

    ZivTheme(appearance = ZivAppearance.valueOf(preferences.appearance.name)) {
        PlayerWindowCanvas(rotationBasis, pictureInPicture, onWindowRotation) { canvas ->
            var canvasCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val homeInsets = rememberPlayerHomeInsets(rotationBasis, canvas)
            Box(Modifier.fillMaxSize().onGloballyPositioned { canvasCoordinates = it }) {
                CompositionLocalProvider(
                    LocalPlayerCanvasCoordinates provides canvasCoordinates,
                    LocalZivInsetSources provides homeInsets,
                ) {
                    val window = IntSize(canvas.width, canvas.height)
                    val pipPresentation = pictureInPicture || pictureInPictureTransition
                    val progress = remember(pipPresentation, presentation) {
                        { if (pipPresentation) 1f else presentation.progress }
                    }
                    val atMini = !pipPresentation && presentation.atMini
                    val atExpanded = pipPresentation || presentation.atExpanded
                    val showsControls = !pipPresentation && presentation.showsControls
                    val travel = window.height * 0.65f
                    fun settlePresentation(open: Boolean) {
                        openingPending = false
                        openingTarget = null
                        collapseRequested = !open
                        if (open && !playerOpen) {
                            playerReturnDestination = homeDestinations[homePages.selectedPage]
                            openingOrientation.open(playerState.sourceUri, playerState.mediaId)
                        }
                        playerOpen = open
                        if (!open) showQueue = false
                    }
                    val frozenDock = coverOpening?.dock
                    val dockState = frozenDock?.state ?: playerState
                    val dockArtwork = if (frozenDock != null) frozenDock.artwork else audioArtwork
                    Box(Modifier.fillMaxSize()
                        .then(if (!homeInteractive) Modifier.clearAndSetSemantics { } else Modifier)) {
                        ZivPageStack(settingsPages, root = {
                            ZivHomeScaffold(style = navigationStyle, bottomBar = {
                                ZivNavigationBar(
                                    items = listOf(
                                        ZivNavigationItem(stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_video), ZivPlaybackIcon.PLAY, "app_video"),
                                        ZivNavigationItem(stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_audio), ZivPlaybackIcon.AUDIO, "app_audio"),
                                        ZivNavigationItem(stringResource(io.github.joyelliot.zivplayer.feature.player.R.string.player_queue_title), ZivPlaybackIcon.LIST, "app_queue"),
                                        ZivNavigationItem(stringResource(io.github.joyelliot.zivplayer.feature.settings.R.string.settings_title), ZivPlaybackIcon.SETTINGS, "app_settings"),
                                    ),
                                    selectedIndex = homePages.selectedPage,
                                    onSelect = { index -> selectHome(homeDestinations[index]) },
                                    nowPlaying = if (dockState.hasMedia) ({ MiniPlayer(dockState, ::openPlayer, onPlayPause,
                                        Modifier.playerExpansionDrag(presentation, travel, ::settlePresentation), videoAnchor = {
                                            MiniVideoAnchor(navigationStyle, content = {
                                                if (!dockState.hasVideo) PreviewImage(dockArtwork, dockState.isAudioOnly, Modifier.fillMaxSize())
                                            }) { miniFrame = it }
                                        }) }) else null,
                                    nowPlayingProgress = dockState.durationMs?.takeIf { it > 0 }?.let { dockState.timelineProgress },
                                    freezeBackdropMotion = frozenDock != null,
                                )
                            }) { bottomPadding ->
                                HomePager(homePages) { page ->
                                    val pageDestination = homeDestinations[page]
                                    pageState.SaveableStateProvider(pageDestination.name) {
                                        when (pageDestination) {
                                            AppDestination.VIDEO, AppDestination.AUDIO -> {
                                                LibraryScreen(
                                                    folders = library?.folders?.value.orEmpty(), media = library?.media?.value.orEmpty(),
                                                    scanningFolderId = library?.progress?.value?.folderId, scannedCount = library?.progress?.value?.mediaFound ?: 0,
                                                    message = library?.message?.value ?: selectionNotice?.toUserMessage(), onAddFolder = { openFolder.launch(Unit) },
                                                    onScan = { library?.scan(it) }, onCancelScan = { library?.cancelScan() },
                                                    onRemoveFolder = { library?.removeFolder(it) }, onFavorite = { library?.setFavorite(it) }, onHidden = { library?.setHidden(it) },
                                                    onOpen = { item -> selectFromHome(pageDestination, item.sourceUri.value) { onDocumentSelected(OpenMediaDocumentResult(Uri.parse(item.sourceUri.value), 0)) } },
                                                    onOpenQueue = { items, index -> selectFromHome(pageDestination, items.getOrNull(index)?.sourceUri?.value) { onLibraryPlaylist(items, index) } },
                                                    onOpenFile = { openMedia.launch(arrayOf(if (pageDestination == AppDestination.AUDIO) "audio/*" else "video/*")) },
                                                    onHistory = { selectHome(AppDestination.QUEUE) },
                                                    onSettings = { selectHome(AppDestination.SETTINGS) },
                                                    onBrowseBackChanged = { libraryBackHandlers[pageDestination] = it },
                                                    foldersLoaded = library?.foldersLoaded?.value ?: true,
                                                    bottomPadding = bottomPadding,
                                                    mediaKind = if (pageDestination == AppDestination.AUDIO) LibraryMediaKind.AUDIO else LibraryMediaKind.VIDEO,
                                                    mediaPreview = { MediaPreview(it.previewRequest(), origins = previewOrigins.takeIf { page == homePages.selectedPage },
                                                        active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage) },
                                                    active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                                )
                                            }
                                            AppDestination.QUEUE -> PlaybackQueueScreen(dockState, recentMedia, onSelectQueueItem,
                                                { selectFromHome(pageDestination, recentMedia.firstOrNull { item -> item.mediaId == it }?.sourceUri, mediaId = it) { onOpenRecent(it) } }, onForgetRecent,
                                                selectionNotice?.toUserMessage() ?: if (historyUnavailable) stringResource(R.string.media_history_unavailable) else null,
                                                bottomPadding = bottomPadding, active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                                historyPreview = { MediaPreview(it.previewRequest(), origins = previewOrigins.takeIf { page == homePages.selectedPage },
                                                    active = homeInteractive && page == homePages.selectedPage) })
                                            AppDestination.SETTINGS -> SettingsScreen(
                                                message = configurationMessage ?: settings?.message?.value,
                                                onOpenPage = {
                                                    homePages.snapToPage(homeDestinations.indexOf(AppDestination.SETTINGS))
                                                    settingsPages.push(it.name)
                                                },
                                                onReset = { settings?.update { PlayerPreferences() } },
                                                bottomPadding = bottomPadding,
                                            )
                                            AppDestination.PLAYER -> Unit
                                        }
                                    }
                                }
                            }
                        }, page = { entry ->
                            val page = SettingsPage.valueOf(entry.route)
                            if (page == SettingsPage.DIAGNOSTICS) DiagnosticsScreen(
                                snapshot = diagnostics, device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}",
                                message = diagnosticsMessage, onBack = { settingsPages.pop() }, onExport = onExportDiagnostics,
                            ) else SettingsDetailScreen(
                                page = page, value = preferences, resources = settings?.resources?.value.orEmpty(),
                                message = configurationMessage ?: settings?.message?.value, busy = settings?.busy?.value ?: false,
                                onUpdate = { settings?.update(it) },
                                onImport = { kind -> importKind = kind; importResource.launch(arrayOf("*/*")) },
                                onImportFolder = { kind -> importKind = kind; importResourceFolder.launch(Unit) },
                                onDelete = { settings?.deleteResource(it) }, onBack = { settingsPages.pop() },
                                onOpenPage = { settingsPages.push(it.name) },
                            )
                        })
                    }
                    Box(Modifier.matchParentSize().graphicsLayer {
                        // The expanding black frame supplies the home-video background until its endpoint.
                        alpha = if (coverOpening?.origin?.request?.audio == false) 0f else progress()
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }.background(Color.Black)
                        .then(if (!homeInteractive) Modifier.pointerInput(Unit) {
                            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                        } else Modifier))
                    Box(Modifier.fillMaxSize()) {
                        val rotationState = rememberPlayerRotation(fullscreen, rotationBasis, canvas, pictureInPicture,
                            pictureInPictureTransition, rotationActive, pictureInPictureImmediateTransition,
                            collapsed = !playerOpen && atMini,
                            collapsing = !playerOpen || presentation.dragging && presentation.dragSource == "handle",
                            allowWindowRequest = !openingPending && !presentation.dragging &&
                                (!playerOpen && atMini || playerOpen && atExpanded),
                            prepareOpening = openingPending && openingTarget == fullscreen && atMini && !presentation.dragging,
                            onOpeningReady = {
                                val stillAtMini = presentation.atMini && !presentation.dragging && playerOpen
                                openingPending = false
                                openingTarget = null
                                if (stillAtMini) presentation.animateTo(true, rotating = fullscreen)
                            },
                            onFinished = onRotationAnimationFinished)
                        val rotation = remember(rotationState) { { rotationState.value } }
                        val targetRotation = if (pictureInPicture) 0f else if (pictureInPictureTransition) -canvas.compensation
                            else if (fullscreen) 90f else 0f
                        // Keep the starting control layout through the early frames. Switch its
                        // responsive structure only halfway through the turn, while faded out.
                        val layoutRotation by remember(rotationState) {
                            derivedStateOf { (rotationState.value / 90f).roundToInt() * 90f }
                        }
                        val rotationAtTarget by remember(rotationState, targetRotation) {
                            derivedStateOf { rotationState.value == targetRotation }
                        }
                        val rotationAtZero by remember(rotationState) { derivedStateOf { rotationState.value == 0f } }
                        val logicalWindow = IntSize(canvas.width, canvas.height)
                        val opening = coverOpening
                        val anchor = opening?.origin?.frame ?: miniFrame ?: VideoFrame(window.width * 0.15f, window.height * 0.85f, 56f, 36f)
                        val fit = preferences.options.videoFit
                        val audio = opening?.origin?.request?.audio ?: playerState.isAudioOnly
                        val aspect = if (audio) 1f else playerState.videoAspectRatio
                        val frame = remember(canvas.width, canvas.height, aspect, anchor, progress, rotation, fit, pictureInPicture, opening != null, audio) {
                            { presentationFrame(canvas.width.toFloat(), canvas.height.toFloat(), aspect,
                                anchor, progress(), rotation(),
                                fill = fit == VideoFit.FILL && !pictureInPicture && !audio,
                                stretch = fit == VideoFit.STRETCH && !pictureInPicture && !audio,
                                exactStart = opening != null || audio, expandedScale = if (audio) 0.78f else 1f) }
                        }
                        val controlInsets = playerControlInsets(layoutRotation, rotationBasis, canvas)
                        SideEffect {
                            presentation.turnsDuringExpansion = !rotationAtZero
                            onRotationAlignmentChange(playerOpen && atExpanded && rotationAtTarget &&
                                isVideoAlignedWithWindow(targetRotation, canvas.compensation))
                        }
                        LaunchedEffect(collapseRequested, atMini, fullscreen, rotationAtZero, canvas.turns, rotationUnavailable,
                            pictureInPicture, pictureInPictureTransition) {
                            if (collapseRequested && atMini && !pictureInPicture && !pictureInPictureTransition) {
                                if (fullscreen) onFullscreenChange(false)
                                else if (rotationAtZero && (canvas.turns == 0 || rotationUnavailable)) collapseRequested = false
                            }
                        }
                        if (playerState.hasMedia) {
                            // Prepare the one existing video output at its destination while the cover hides it.
                            // Hidden video must not follow every cover-animation frame or publish moving PiP bounds.
                            val videoFrame = remember(opening, frame, canvas, aspect, anchor, fit, rotation, pictureInPicture) {
                                if (opening?.origin?.request?.audio == false) {
                                    { presentationFrame(canvas.width.toFloat(), canvas.height.toFloat(), aspect,
                                        anchor, 1f, rotation(), fill = fit == VideoFit.FILL && !pictureInPicture,
                                        stretch = fit == VideoFit.STRETCH && !pictureInPicture) }
                                } else frame
                            }
                            val videoProgress = if (opening?.origin?.request?.audio == false) ({ 1f }) else progress
                            PersistentVideoStage(controller, playerState.canRenderVideo, playerState.videoAspectRatio,
                                logicalWindow, videoFrame, videoProgress, visible = opening == null && videoReady && playerState.hasVideo && (expanded || !settingsPages.canPop),
                                miniCornerRadius = if (navigationStyle == ZivNavigationStyle.LIQUID_GLASS) 12.dp else 8.dp,
                                useSurfaceView = preferDirectVideoOutput(pictureInPicture, pictureInPictureTransition,
                                    playerOpen, presentation.atExpanded, presentation.dragging, rotationAtTarget,
                                    isVideoAlignedWithWindow(targetRotation, canvas.compensation)),
                                options = preferences.options,
                                onBounds = onVideoBounds)
                            if (!pictureInPicture && (expanded || !settingsPages.canPop) &&
                                (!showsControls || presentation.dragging) && playerState.hasVideo && opening == null)
                                VideoExpansionTouchTarget(frame, presentation, travel, ::openPlayer, ::settlePresentation)
                        }
                        if (opening != null) {
                            val coverFrame = remember(opening, canvas.width, canvas.height, progress, frame) {
                                if (opening.origin.request.audio) frame else {
                                    { homeCoverFrame(canvas.width.toFloat(), canvas.height.toFloat(), opening.origin.frame, progress()) }
                                }
                            }
                            if (audio) PlayerArtworkStage(opening.origin.bitmap, true, coverFrame, progress, "home_cover_opening")
                            else HomeVideoOpeningStage(opening.origin.bitmap, opening.origin.frame, coverFrame, progress,
                                windowRotation = canvas.compensation)
                        } else if (playerState.isAudioOnly && expanded && !pictureInPicture) {
                            PlayerArtworkStage(audioArtwork, true, frame, progress, "player_audio_artwork")
                        } else if (!videoReady && playerState.hasVideo && !expanded && !settingsPages.canPop) {
                            PlayerArtworkStage(selectedOpening?.origin?.bitmap ?: waitingArtwork, false, frame, progress, "video_waiting_artwork")
                        }
                        RotatingPlayerViewport(rotation, layoutRotation, Modifier
                            .then(if (!showsControls || presentation.dragging) Modifier.clearAndSetSemantics { } else Modifier)
                            .graphicsLayer {
                                // Fade the overlay's drawing commands without a full-window
                                // intermediate texture on every rotation frame.
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                                val controlFade = cos((rotation() - layoutRotation) * Math.PI / 90).toFloat().coerceIn(0f, 1f)
                                alpha = ((progress() - 0.65f) / 0.35f).coerceIn(0f, 1f) * controlFade
                            },
                            visible = showsControls && !presentation.dragging) {
                            FullscreenPlayerScreen(playerState, {}, ::leavePlayer, onPlayPause, onSeekTo,
                                onPlaybackSpeedChange, onVolumeChange, onRepeatModeChange, onSelectTrack, launchSubtitle,
                                onBeginTemporarySpeed, onTemporarySpeedChange, onEndTemporarySpeed, videoOptions, selectVideoFit,
                                interactionEnabled = interactionEnabled && showsControls && !presentation.dragging,
                                drawBackground = false,
                                audioContent = {},
                                contentInsets = controlInsets,
                                onSeekPreviewTo = onSeekPreviewTo, onSeekPreviewFinished = onSeekPreviewFinished,
                                canPrevious = playerState.canPrevious, canNext = playerState.canNext, onPrevious = onPrevious, onNext = onNext,
                                onQueue = { showQueue = true }, queueVisible = showQueue,
                                brightness = brightness, onBrightnessChange = onBrightnessChange,
                                onRotate = {
                                    openingOrientation.manual(playerState.playbackIdentity,
                                        (rotationBasis?.landscape ?: false) != !fullscreen)
                                    onFullscreenChange(!fullscreen)
                                },
                                onPictureInPicture = onEnterPictureInPicture,
                                onOpenMedia = { openMedia.launch(arrayOf("video/*", "audio/*")) }, onStop = onStop,
                                statusMessage = selectionNotice?.toUserMessage(),
                                exitDescription = stringResource(if (playerReturnDestination in listOf(AppDestination.VIDEO, AppDestination.AUDIO))
                                    io.github.joyelliot.zivplayer.feature.library.R.string.library_back_folders
                                else io.github.joyelliot.zivplayer.feature.player.R.string.player_back),
                                seekStepSeconds = preferences.seekStepSeconds)
                            AnimatedVisibility(showQueue && showsControls && !presentation.dragging,
                                enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
                                PlayerQueuePanel(playerState, { showQueue = false }, onSelectQueueItem, controlInsets)
                            }
                        }
                        if ((showsControls && !presentation.dragging || presentation.dragging && presentation.dragSource == "handle") &&
                            !pictureInPicture && !pictureInPictureTransition) {
                            RotatingPlayerViewport(rotation, layoutRotation) {
                                Box(Modifier.fillMaxSize()) {
                                    Box(Modifier.align(Alignment.TopCenter).size(72.dp, 22.dp)
                                        .playerExpansionDrag(presentation, travel, ::settlePresentation, source = "handle"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class AppDestination { VIDEO, AUDIO, PLAYER, SETTINGS, QUEUE }
private val homeDestinations = listOf(AppDestination.VIDEO, AppDestination.AUDIO, AppDestination.QUEUE, AppDestination.SETTINGS)

@Composable
private fun MediaSelectionNotice.toUserMessage(): String = when (this) {
    MediaSelectionNotice.SESSION_ONLY_PERMISSION ->
        stringResource(R.string.media_session_only_permission)

    MediaSelectionNotice.SESSION_ONLY_HISTORY ->
        stringResource(R.string.media_session_only_history)

    MediaSelectionNotice.OPEN_FAILED -> stringResource(R.string.media_open_failed)
    MediaSelectionNotice.QUEUE_TOO_LARGE -> stringResource(R.string.media_queue_too_large)
    MediaSelectionNotice.RECENT_ACCESS_LOST ->
        stringResource(R.string.media_recent_access_lost)

    MediaSelectionNotice.HISTORY_UNAVAILABLE ->
        stringResource(R.string.media_history_unavailable)

    MediaSelectionNotice.HISTORY_FORGOTTEN ->
        stringResource(R.string.media_history_forgotten)

    MediaSelectionNotice.HISTORY_FORGOTTEN_WITH_ORPHANED_GRANT ->
        stringResource(R.string.media_history_forgotten_orphaned_grant)

    MediaSelectionNotice.HISTORY_FORGET_FAILED ->
        stringResource(R.string.media_history_forget_failed)
}

private suspend fun MediaController.awaitCommand(command: Int) {
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            awaitCommandWithoutTimeout(command)
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while awaiting playback command $command.")
    }
}

private suspend fun MediaController.awaitCommandWithoutTimeout(command: Int) {
    while (true) {
        if (!isConnected) {
            throw PlaybackControllerDisconnectedException()
        }
        if (isCommandAvailable(command)) {
            return
        }
        playerError?.let { throw it }
        suspendCancellableCoroutine { continuation ->
            var completed = false
            lateinit var listener: Player.Listener
            fun resumeWhenReady() {
                if (!completed && continuation.isActive) {
                    val error = playerError
                    val disconnected = !isConnected
                    val commandAvailable = !disconnected && isCommandAvailable(command)
                    if (disconnected || commandAvailable || error != null) {
                        completed = true
                        removeListenerOnApplicationLooper(listener)
                        when {
                            disconnected -> continuation.resumeWithException(
                                PlaybackControllerDisconnectedException(),
                            )

                            commandAvailable -> continuation.resume(Unit)
                            else -> continuation.resumeWithException(checkNotNull(error))
                        }
                    }
                }
            }
            listener = object : Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    resumeWhenReady()
                }

                override fun onPlayerErrorChanged(error: PlaybackException?) = resumeWhenReady()

                override fun onEvents(player: Player, events: Player.Events) = resumeWhenReady()
            }
            addListener(listener)
            continuation.invokeOnCancellation {
                if (!completed) {
                    completed = true
                    removeListenerOnApplicationLooper(listener)
                }
            }
            resumeWhenReady()
        }
    }
}

private suspend fun MediaController.awaitPlaybackStart(mediaId: String, token: String, sequence: Long) {
    if (!isConnected) throw PlaybackControllerDisconnectedException()
    val future = sendCustomCommand(SessionCommand(PlaybackStartContract.ACTION, Bundle.EMPTY), Bundle().apply {
        putString(PlaybackStartContract.MEDIA_ID, mediaId)
        putString(PlaybackStartContract.TOKEN, token)
        putLong(PlaybackStartContract.SEQUENCE, sequence)
    })
    // The service owns preparation deadlines. Cancelling this UI wait (for example on
    // recreation) must not cancel a still-current request; explicit transport actions
    // invalidate its shared sequence instead.
    val result = suspendCancellableCoroutine<SessionResult> { continuation ->
        future.addListener({
            if (continuation.isActive) continuation.resumeWith(runCatching { future.get() })
        }, com.google.common.util.concurrent.MoreExecutors.directExecutor())
    }
    if (!isConnected || result.resultCode == SessionError.ERROR_SESSION_DISCONNECTED) {
        throw PlaybackControllerDisconnectedException()
    }
    check(result.resultCode == SessionResult.RESULT_SUCCESS) { "The playback request could not start." }
}

private suspend fun MediaController.awaitPlaybackReady(dispatchToken: String, expectedSequence: Long? = null) {
    fun superseded() = expectedSequence != null && PlaybackRequestSequencer.current() != expectedSequence
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            while (true) {
                if (superseded()) return@withTimeout
                if (!isConnected) {
                    throw PlaybackControllerDisconnectedException()
                }
                playerError?.let { throw it }
                if (isPlaybackReady(dispatchToken)) {
                    return@withTimeout
                }
                suspendCancellableCoroutine { continuation ->
                    var completed = false
                    lateinit var listener: Player.Listener
                    fun resumeWhenSettled() {
                        if (!completed && continuation.isActive) {
                            val error = playerError
                            val disconnected = !isConnected
                            val obsolete = superseded()
                            val playbackReady = !disconnected && error == null &&
                                isPlaybackReady(dispatchToken)
                            if (obsolete || disconnected || error != null || playbackReady) {
                                completed = true
                                removeListenerOnApplicationLooper(listener)
                                when {
                                    obsolete -> continuation.resume(Unit)
                                    disconnected -> continuation.resumeWithException(
                                        PlaybackControllerDisconnectedException(),
                                    )

                                    error != null -> continuation.resumeWithException(error)
                                    else -> continuation.resume(Unit)
                                }
                            }
                        }
                    }
                    listener = object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            resumeWhenSettled()
                        }

                        override fun onPlayerErrorChanged(error: PlaybackException?) {
                            resumeWhenSettled()
                        }
                    }
                    addListener(listener)
                    continuation.invokeOnCancellation {
                        if (!completed) {
                            completed = true
                            removeListenerOnApplicationLooper(listener)
                        }
                    }
                    resumeWhenSettled()
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while preparing the selected media.")
    }
}

private suspend fun MediaController.awaitRequestInstalled(
    dispatchToken: String,
    ignoredPreviousError: PlaybackException?,
) {
    try {
        withTimeout(COMMAND_WAIT_TIMEOUT_MS) {
            while (true) {
                if (!isConnected) {
                    throw PlaybackControllerDisconnectedException()
                }
                playerError?.takeUnless { it === ignoredPreviousError }?.let { throw it }
                if (isRequestInstalled(dispatchToken)) {
                    return@withTimeout
                }
                suspendCancellableCoroutine { continuation ->
                    var completed = false
                    lateinit var listener: Player.Listener
                    fun resumeWhenInstalled() {
                        if (!completed && continuation.isActive) {
                            val disconnected = !isConnected
                            val error = playerError?.takeUnless { it === ignoredPreviousError }
                            val requestInstalled = !disconnected &&
                                isRequestInstalled(dispatchToken)
                            if (disconnected || error != null || requestInstalled) {
                                completed = true
                                removeListenerOnApplicationLooper(listener)
                                when {
                                    disconnected -> continuation.resumeWithException(
                                        PlaybackControllerDisconnectedException(),
                                    )

                                    error != null -> continuation.resumeWithException(error)
                                    else -> continuation.resume(Unit)
                                }
                            }
                        }
                    }
                    listener = object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            resumeWhenInstalled()
                        }

                        override fun onPlayerErrorChanged(error: PlaybackException?) {
                            resumeWhenInstalled()
                        }
                    }
                    addListener(listener)
                    continuation.invokeOnCancellation {
                        if (!completed) {
                            completed = true
                            removeListenerOnApplicationLooper(listener)
                        }
                    }
                    resumeWhenInstalled()
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("Timed out while installing the selected media.")
    }
}

private fun MediaController.isPlaybackReady(dispatchToken: String): Boolean {
    val tokenMatches = currentMediaItem?.mediaMetadata?.extras
        ?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == dispatchToken
    return tokenMatches &&
        (playbackState == Player.STATE_ENDED || isPlaying)
}

private fun MediaController.isRequestInstalled(dispatchToken: String): Boolean =
    playerError == null && currentMediaItem?.mediaMetadata?.extras
        ?.getString(PlaybackRequestMetadata.TOKEN_EXTRA) == dispatchToken

private fun MediaController.removeListenerOnApplicationLooper(listener: Player.Listener) {
    if (Looper.myLooper() == applicationLooper) {
        removeListener(listener)
    } else {
        Handler(applicationLooper).post { removeListener(listener) }
    }
}

private class PlaybackControllerDisconnectedException : IllegalStateException(
    "Playback service disconnected while handling a media request.",
)

private const val COMMAND_WAIT_TIMEOUT_MS = 20_000L
