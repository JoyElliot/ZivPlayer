// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.core.net.toUri
import androidx.media3.session.MediaController
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.core.model.VideoFit
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.designsystem.LocalZivInsetSources
import io.github.joyelliot.zivplayer.designsystem.ZivAppearance
import io.github.joyelliot.zivplayer.designsystem.ZivNavigationStyle
import io.github.joyelliot.zivplayer.designsystem.ZivPredictiveBackHandler
import io.github.joyelliot.zivplayer.designsystem.ZivTheme
import io.github.joyelliot.zivplayer.designsystem.rememberZivPageStackState
import io.github.joyelliot.zivplayer.feature.library.LibraryViewModel
import io.github.joyelliot.zivplayer.feature.player.PlayerPlaybackStatus
import io.github.joyelliot.zivplayer.feature.player.PlayerQuickOption
import io.github.joyelliot.zivplayer.feature.player.PlayerRepeatMode
import io.github.joyelliot.zivplayer.feature.player.PlayerTrackKind
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem
import io.github.joyelliot.zivplayer.feature.settings.SettingsPage
import io.github.joyelliot.zivplayer.feature.settings.SettingsViewModel
import io.github.joyelliot.zivplayer.platform.playback.PlaybackRequestSequencer
import io.github.joyelliot.zivplayer.platform.playback.VideoSurfaceRequests
import kotlinx.coroutines.delay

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
    onCancelPendingPlayback: (Long) -> Unit = {},
    isPlaybackPending: (Long) -> Boolean = { true },
    onPlayPause: () -> Unit = {},
    onStop: () -> Unit = {},
    onRetry: (() -> Unit)? = null,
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
    onShuffleModeChange: ((Boolean) -> Unit)? = null,
    externalOpenRevision: Int = 0,
    onSelectTrack: (PlayerTrackKind, String?) -> Unit = { _, _ -> },
    onBeginSubtitleSelection: () -> Boolean = { false },
    onSubtitleSelected: (Uri?) -> Unit = {},
    onOpenRecent: (String) -> Unit = {},
    onForgetRecent: (String) -> Unit = {},
    onClearRecentHistory: (() -> Unit)? = null,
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
    onRowOpeningAnimatingChange: (Boolean) -> Unit = {},
    diagnostics: PlaybackDiagnostics? = null,
    diagnosticsMessage: String? = null,
    configurationMessage: String? = null,
    onDiagnosticsVisibilityChange: (Boolean) -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    onRequestMediaAccess: ((Boolean) -> Unit)? = null,
    supportsAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false,
    onOpenAllFilesAccessSettings: (() -> Unit)? = null,
    onShareMedia: ((List<LibraryMedia>) -> Unit)? = null,
    onDeleteMedia: ((List<LibraryMedia>) -> Unit)? = null,
) {
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val openingOrientation = rememberSaveable(saver = PlayerOpeningOrientation.Saver) { PlayerOpeningOrientation() }
    var openingPending by rememberSaveable { mutableStateOf(false) }
    var openingTarget by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var selectedVideoRequest by rememberSaveable { mutableStateOf<Long?>(null) }
    var rowPresented by rememberSaveable { mutableStateOf(false) }
    val homeVideoRequest by remember { derivedStateOf { if (rowPresented) null else selectedVideoRequest } }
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
    SideEffect { onVideoPresentationReady(homeVideoRequest == null && coverOpening == null && playerState.hasVideo && videoReady) }
    val homePages = rememberHomePagerState()
    val destination = if (playerOpen) AppDestination.PLAYER else homeDestinations[homePages.selectedPage]
    var playerReturnDestination by rememberSaveable { mutableStateOf(AppDestination.VIDEO) }
    val settingsPages = rememberZivPageStackState()
    val showDiagnostics = settingsPages.currentRoute == SettingsPage.DIAGNOSTICS.name
    var showQueue by remember { mutableStateOf(false) }
    var importKind by rememberSaveable { mutableStateOf(PlaybackResourceKind.FONT) }
    val preferences = settings?.preferences?.value ?: PlayerPreferences()
    val navigationStyle = ZivNavigationStyle.entries.firstOrNull { it.name == preferences.navigationStyle.name }
        ?: ZivNavigationStyle.LIQUID_GLASS
    val expanded = playerOpen || collapseRequested || pictureInPicture || presentation.hasVisibleFrame
    // The visible home is usable before WM acknowledges the return direction. Keep that
    // acknowledgement in expanded/collapseRequested solely for the window handoff lifecycle.
    val homeInteractive = !playerOpen && !pictureInPicture && !pictureInPictureTransition && presentation.homeExposed &&
        coverOpening?.origin?.request?.audio != false
    val pageState = rememberSaveableStateHolder()
    val libraryBackHandlers = remember { mutableStateMapOf<AppDestination, (() -> Unit)?>() }
    val libraryBack = libraryBackHandlers[destination]
    val focusManager = LocalFocusManager.current
    var handledExternalOpenRevision by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(externalOpenRevision) {
        if (externalOpenRevision > handledExternalOpenRevision) {
            handledExternalOpenRevision = externalOpenRevision
            collapseRequested = false
            playerOpen = true
            openingPending = false
            presentation.animateTo(true, rotating = fullscreen)
        }
    }
    fun selectHome(page: AppDestination) {
        library?.clearMessage()
        settings?.clearMessage()
        homePages.navigate(homeDestinations.indexOf(page))
    }
    fun openPlayerFrom(
        page: AppDestination,
        sourceUri: String? = null,
        mediaId: String? = null,
        newSelection: Boolean = true,
        homePreview: MediaPreviewRequest? = null,
        origin: HomePreviewOrigin? = null,
    ) {
        val directlyFromHome = homePreview != null
        val fromVideoRow = homePreview?.audio == false
        coverOpening = origin?.let {
            HomeCoverOpening(
                it,
                PlaybackRequestSequencer.current(),
                dock = if (it.request.audio) null else HomeOpeningDock(
                    playerState,
                    audioArtwork ?: currentPreview?.let(MediaPreviewLoader::peek),
                    recentMedia,
                    HomeLibraryContent(library, selectionNotice),
                    historyUnavailable,
                ),
            )
        }
        selectedOpening = coverOpening
        if (directlyFromHome) {
            selectedPreview = homePreview
            presentation.startFromOrigin()
        }
        // A history item may reopen with a session-only media ID. The new request sequence
        // and its source identify the clicked video even in that case.
        openingOrientation.open(
            sourceUri,
            mediaId.takeUnless { fromVideoRow },
            if (newSelection) playerState.playbackIdentity else null,
            keepEntryDirection = homePreview?.audio == true,
        )
        if (homePreview?.audio == true && fullscreen) onFullscreenChange(false)
        collapseRequested = false
        if (!playerOpen) playerReturnDestination = page
        homePages.snapToPage(homeDestinations.indexOf(playerReturnDestination))
        playerOpen = true
        openingTarget = null
        openingPending = presentation.atMini && !directlyFromHome
        if (!openingPending) {
            presentation.animateTo(true, rotating = !directlyFromHome && fullscreen, fromVideoRow = fromVideoRow)
        }
    }
    fun openPlayer() = openPlayerFrom(
        homeDestinations[homePages.selectedPage],
        playerState.sourceUri,
        playerState.mediaId,
        newSelection = false,
    )
    fun selectFromHome(page: AppDestination, preview: MediaPreviewRequest?, rowKey: String?, mediaId: String? = null, action: () -> Unit) {
        val before = PlaybackRequestSequencer.current()
        openPlayerFrom(page, preview?.sourceUri, mediaId, homePreview = preview, origin = previewOrigins.snapshot(rowKey))
        action()
        val sequence = PlaybackRequestSequencer.current().takeIf { it > before }
        selectedVideoRequest = sequence.takeIf { preview?.audio == false }
        rowPresented = false
        coverOpening = coverOpening?.copy(requestSequence = sequence)
        selectedOpening = coverOpening
    }
    fun leavePlayer() {
        // Keep ownership through the handoff so Back can also cancel a start still waiting in the service.
        selectedVideoRequest?.let(onCancelPendingPlayback)
        if (homeVideoRequest != null) {
            selectedOpening = null
            selectedPreview = null
        }
        selectedVideoRequest = null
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

    LaunchedEffect(homeVideoRequest) {
        val requestId = homeVideoRequest ?: return@LaunchedEffect
        // Includes registration and reconnection. A restored UI can outlive its process-local request.
        if (requestId == PlaybackRequestSequencer.current()) {
            delay(COMMAND_WAIT_TIMEOUT_MS)
            if (homeVideoRequest != requestId) return@LaunchedEffect
            if (requestId == PlaybackRequestSequencer.current()) onPlaybackFailed(requestId)
        }
        selectedOpening = null
        leavePlayer()
    }
    LaunchedEffect(pictureInPicture, pictureInPictureTransition) {
        if (pictureInPicture || pictureInPictureTransition) {
            selectedVideoRequest = null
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
            renderedFrame?.let { VideoSurfaceRequests.isCurrent(it.surfaceToken) && it.matches(playerState) } == true
        ) {
            revealedVideo = playerState.videoIdentity()
        }
        if (selectedOpening?.let {
                it.superseded(playerState) || it.accepts(playerState) &&
                    (playerState.isAudioOnly || revealedVideo == playerState.videoIdentity())
            } == true
        ) {
            selectedOpening = null
        }
    }
    LaunchedEffect(
        coverOpening,
        playerState.playbackIdentity,
        playerState.playbackStatus,
        playerState.playbackRequestSequence,
        playerState.isAudioOnly,
        videoReady,
        presentation.atExpanded,
        presentation.atMini,
        playerOpen,
        homeVideoRequest,
    ) {
        val opening = coverOpening ?: return@LaunchedEffect
        if (!playerOpen && presentation.atMini) {
            coverOpening = null
        } else if (!opening.origin.request.audio && homeVideoRequest != null && !opening.superseded(playerState)) {
            // Keep the row opaque until both the expansion and the window handoff have finished.
            return@LaunchedEffect
        } else if (!opening.origin.request.audio && presentation.atExpanded) {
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
    LaunchedEffect(
        playerOpen,
        openingOrientation.epoch,
        playerState.playbackIdentity,
        homeVideoRequest,
        playerState.sourceUri,
        playerState.mediaId,
        playerState.orientationAspectRatio,
        playerState.playbackStatus,
        preparedAudioOnly,
        rotationBasis,
        pictureInPicture,
    ) {
        if (playerOpen && !collapseRequested && !pictureInPicture && rotationBasis != null) {
            if (homeVideoRequest != null && playerState.playbackRequestSequence != homeVideoRequest) return@LaunchedEffect
            // Some containers never publish dimensions. Give a prepared track a chance to report
            // them before committing the entry direction for this item.
            val preparedWithoutSize = homeVideoRequest != null && playerState.orientationAspectRatio == null &&
                playerState.playbackStatus == PlayerPlaybackStatus.PAUSED && !preparedAudioOnly
            if (preparedWithoutSize) delay(1_500)
            openingOrientation.resolve(
                playerState.playbackIdentity,
                playerState.sourceUri,
                playerState.mediaId,
                playerState.orientationAspectRatio,
                rotationBasis.landscape,
                readyWithoutGeometry = preparedWithoutSize ||
                    playerState.playbackStatus in listOf(PlayerPlaybackStatus.ENDED, PlayerPlaybackStatus.ERROR) ||
                    preparedAudioOnly && playerState.playbackStatus in listOf(PlayerPlaybackStatus.PLAYING, PlayerPlaybackStatus.PAUSED),
            )?.let { target ->
                if (target != fullscreen || homeVideoRequest != null) onFullscreenChange(target)
                if (openingPending || homeVideoRequest != null) openingTarget = target
            }
        }
    }
    LaunchedEffect(selectionNotice, cancelledPlayback, homeVideoRequest, playerState.playbackRequestSequence) {
        val cancelled = cancelledPlayback != null && (
            cancelledPlayback == homeVideoRequest ||
                cancelledPlayback == (selectedOpening ?: coverOpening)?.requestSequence
            )
        val replaced = homeVideoRequest?.let { playerState.playbackRequestSequence > it } == true
        val waiting = openingPending || coverOpening != null || selectedOpening != null || homeVideoRequest != null
        val failed = selectionNotice in listOf(
            MediaSelectionNotice.OPEN_FAILED,
            MediaSelectionNotice.RECENT_ACCESS_LOST,
            MediaSelectionNotice.QUEUE_TOO_LARGE,
        )
        if (playerOpen && (cancelled || replaced || waiting && failed)) {
            selectedOpening = null
            leavePlayer()
        }
    }
    LaunchedEffect(rotationActive) {
        // The Activity can cancel a pending SAF/session request on stop without an error notice.
        // Close its waiting presentation too, so returning does not leave an invisible input shield.
        if (!rotationActive && (openingPending || coverOpening != null || homeVideoRequest != null) &&
            !pictureInPicture && !pictureInPictureTransition
        ) {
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
    LaunchedEffect(homePages.selectedPage) { focusManager.clearFocus() }
    val rowOpeningAnimating = coverOpening?.origin?.row != null && !presentation.atExpanded
    LaunchedEffect(rowOpeningAnimating) { onRowOpeningAnimatingChange(rowOpeningAnimating) }
    LaunchedEffect(destination, expanded) { onPlayerVisibilityChange(destination == AppDestination.PLAYER || expanded) }
    LaunchedEffect(destination, showDiagnostics, expanded, homePages.pager.isScrollInProgress, settingsPages.isTransitionRunning) {
        onDiagnosticsVisibilityChange(
            destination == AppDestination.SETTINGS && showDiagnostics && !expanded &&
                !homePages.pager.isScrollInProgress && !settingsPages.isTransitionRunning,
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            onRowOpeningAnimatingChange(false)
            onDiagnosticsVisibilityChange(false)
        }
    }

    BackHandler(enabled = (!homeInteractive || !settingsPages.canPop) && (!homeInteractive || destination != AppDestination.VIDEO || libraryBack != null)) {
        when {
            !homeInteractive -> leavePlayer()
            destination in listOf(AppDestination.VIDEO, AppDestination.AUDIO) && libraryBack != null -> libraryBack.invoke()
            destination != AppDestination.VIDEO -> selectHome(AppDestination.VIDEO)
        }
    }
    ZivPredictiveBackHandler(settingsPages, enabled = homeInteractive)

    val openFolder = rememberLauncherForActivityResult(OpenMediaFolder()) { selection ->
        selection?.let { library?.addFolder(it.uri.toString(), it.resultFlags) }
    }
    val importResource = rememberLauncherForActivityResult(OpenMediaDocument()) { selection ->
        selection?.let { settings?.importResource(it.uri.toString(), importKind) }
    }
    val importResourceFolder = rememberLauncherForActivityResult(OpenMediaFolder()) { selection ->
        selection?.let { settings?.importResourceFolder(it.uri.toString(), importKind) }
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
    val fitInsideLabel = stringResource(R.string.video_fit_inside)
    val fitCropLabel = stringResource(R.string.video_fit_crop)
    val fitStretchLabel = stringResource(R.string.video_fit_stretch)
    val videoOptions = remember(settings != null, preferences.options.videoFit, fitInsideLabel, fitCropLabel, fitStretchLabel) {
        if (settings != null) {
            VideoFit.entries.map { fit ->
                PlayerQuickOption(
                    fit.name,
                    when (fit) {
                        VideoFit.FIT -> fitInsideLabel
                        VideoFit.FILL -> fitCropLabel
                        VideoFit.STRETCH -> fitStretchLabel
                    },
                    preferences.options.videoFit == fit,
                )
            }
        } else {
            emptyList()
        }
    }
    val selectVideoFit: (String) -> Unit = { id ->
        VideoFit.entries.firstOrNull { it.name == id }?.let { fit ->
            settings?.update { current -> current.copy(options = current.options.copy(videoFit = fit)) }
        }
    }

    PendingPlaybackRequestEffect(
        controller = controller,
        pendingPlayback = pendingPlayback,
        homeVideoRequest = { homeVideoRequest },
        isPlaybackPending = isPlaybackPending,
        onPlaybackConsumed = onPlaybackConsumed,
        onPlaybackFailed = onPlaybackFailed,
    )

    val appearance = ZivAppearance.entries.firstOrNull { it.name == preferences.appearance.name } ?: ZivAppearance.SYSTEM
    ZivTheme(appearance = appearance) {
        PlayerWindowCanvas(rotationBasis, pictureInPicture, onWindowRotation) { canvas ->
            var canvasCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val homeInsets = rememberPlayerHomeInsets(rotationBasis, canvas, coverOpening?.origin?.takeIf { it.row != null }?.imeBottom)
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
                    val showsControls = !pipPresentation && presentation.showsControls && homeVideoRequest == null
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

                    val homeDock = coverOpening?.dock
                    HomeNavigationHost(
                        coverOpening = coverOpening,
                        window = window,
                        progress = progress,
                        compensation = canvas.compensation,
                        homeInteractive = homeInteractive,
                        settingsPages = settingsPages,
                        navigationStyle = navigationStyle,
                        homePages = homePages,
                        pageState = pageState,
                        playerState = homeDock?.state ?: playerState,
                        audioArtwork = if (homeDock != null) homeDock.artwork else audioArtwork,
                        presentation = presentation,
                        presentationScope = presentationScope,
                        travel = travel,
                        library = library,
                        settings = settings,
                        preferences = preferences,
                        recentMedia = homeDock?.history ?: recentMedia,
                        selectionNotice = selectionNotice,
                        historyUnavailable = homeDock?.historyUnavailable ?: historyUnavailable,
                        previewOrigins = previewOrigins,
                        diagnostics = diagnostics,
                        diagnosticsMessage = diagnosticsMessage,
                        configurationMessage = configurationMessage,
                        onSelectHome = ::selectHome,
                        onOpenPlayer = ::openPlayer,
                        onPlayPause = onPlayPause,
                        onSettlePresentation = ::settlePresentation,
                        onMiniFrame = { miniFrame = it },
                        onAddFolder = { openFolder.launch(Unit) },
                        onOpenLibraryItem = { pageDestination, item ->
                            selectFromHome(pageDestination, item.previewRequest(), item.previewRowKey) {
                                onDocumentSelected(OpenMediaDocumentResult(item.sourceUri.value.toUri(), 0))
                            }
                        },
                        onOpenLibraryQueue = { pageDestination, items, index ->
                            val item = items[index]
                            selectFromHome(pageDestination, item.previewRequest(), item.previewRowKey) {
                                onLibraryPlaylist(items, index)
                            }
                        },
                        onOpenMediaFile = { mimeTypes -> openMedia.launch(mimeTypes) },
                        onBrowseBackChanged = { pageDestination, handler -> libraryBackHandlers[pageDestination] = handler },
                        onSelectQueueItem = onSelectQueueItem,
                        onOpenRecentFromQueue = { pageDestination, id ->
                            selectFromHome(pageDestination, recentMedia.firstOrNull { it.mediaId == id }?.previewRequest(), id, mediaId = id) {
                                onOpenRecent(id)
                            }
                        },
                        onForgetRecent = onForgetRecent,
                        onClearRecentHistory = onClearRecentHistory,
                        onExportDiagnostics = onExportDiagnostics,
                        onImportResource = { kind -> importKind = kind; importResource.launch(arrayOf("*/*")) },
                        onImportResourceFolder = { kind -> importKind = kind; importResourceFolder.launch(Unit) },
                        onRequestMediaAccess = onRequestMediaAccess,
                        supportsAllFilesAccess = supportsAllFilesAccess,
                        allFilesAccessGranted = allFilesAccessGranted,
                        onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings,
                        onShareMedia = onShareMedia,
                        onDeleteMedia = onDeleteMedia,
                    )

                    Box(
                        Modifier.matchParentSize().graphicsLayer {
                            // The expanding list item supplies the background until the handoff.
                            alpha = if (coverOpening?.origin?.request?.audio == false) 0f else progress()
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }.background(Color.Black).then(
                            if (!homeInteractive) {
                                Modifier.pointerInput(Unit) {
                                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                                }
                            } else {
                                Modifier
                            },
                        ),
                    )

                    PlayerStageHost(
                        controller = controller,
                        playerState = playerState,
                        preferences = preferences,
                        navigationStyle = navigationStyle,
                        settings = settings,
                        settingsPages = settingsPages,
                        canvas = canvas,
                        window = window,
                        progress = progress,
                        presentation = presentation,
                        playerOpen = playerOpen,
                        expanded = expanded,
                        atMini = atMini,
                        atExpanded = atExpanded,
                        showsControls = showsControls,
                        collapseRequested = collapseRequested,
                        openingPending = openingPending,
                        openingTarget = openingTarget,
                        homeVideoRequest = homeVideoRequest,
                        coverOpening = coverOpening,
                        selectedOpening = selectedOpening,
                        miniFrame = miniFrame,
                        videoReady = videoReady,
                        audioArtwork = audioArtwork,
                        waitingArtwork = waitingArtwork,
                        travel = travel,
                        showQueue = showQueue,
                        playerReturnDestination = playerReturnDestination,
                        openingOrientation = openingOrientation,
                        fullscreen = fullscreen,
                        rotationBasis = rotationBasis,
                        rotationUnavailable = rotationUnavailable,
                        rotationActive = rotationActive,
                        pictureInPicture = pictureInPicture,
                        pictureInPictureTransition = pictureInPictureTransition,
                        pictureInPictureImmediateTransition = pictureInPictureImmediateTransition,
                        interactionEnabled = interactionEnabled,
                        brightness = brightness,
                        videoOptions = videoOptions,
                        selectionNotice = selectionNotice,
                        onOpeningReady = {
                            val stillAtMini = presentation.atMini && !presentation.dragging && playerOpen
                            openingPending = false
                            openingTarget = null
                            if (stillAtMini) presentation.animateTo(true, rotating = fullscreen)
                        },
                        onRowOpeningSettled = {
                            coverOpening = null
                            openingTarget = null
                            rowPresented = true
                        },
                        onCollapseSettled = { collapseRequested = false },
                        onRotationAnimationFinished = onRotationAnimationFinished,
                        onRotationAlignmentChange = onRotationAlignmentChange,
                        onFullscreenChange = onFullscreenChange,
                        onVideoBounds = onVideoBounds,
                        onOpenPlayer = ::openPlayer,
                        onLeavePlayer = ::leavePlayer,
                        onSettlePresentation = ::settlePresentation,
                        onShowQueueChange = { showQueue = it },
                        onPlayPause = onPlayPause,
                        onStop = onStop,
                        onRetry = onRetry,
                        onSeekTo = onSeekTo,
                        onSeekPreviewTo = onSeekPreviewTo,
                        onSeekPreviewFinished = onSeekPreviewFinished,
                        onPlaybackSpeedChange = onPlaybackSpeedChange,
                        onVolumeChange = onVolumeChange,
                        onBrightnessChange = onBrightnessChange,
                        onRepeatModeChange = onRepeatModeChange,
                        onShuffleModeChange = onShuffleModeChange,
                        onSelectTrack = onSelectTrack,
                        onAddSubtitle = launchSubtitle,
                        onBeginTemporarySpeed = onBeginTemporarySpeed,
                        onTemporarySpeedChange = onTemporarySpeedChange,
                        onEndTemporarySpeed = onEndTemporarySpeed,
                        onSelectVideoFit = selectVideoFit,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSelectQueueItem = onSelectQueueItem,
                        onEnterPictureInPicture = onEnterPictureInPicture,
                        onOpenMediaFile = { openMedia.launch(arrayOf("video/*", "audio/*")) },
                    )
                }
            }
        }
    }
}
