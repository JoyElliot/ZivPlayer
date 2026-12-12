// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaFileClassifier
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
import io.github.joyelliot.zivplayer.data.media.MediaPreviewRequest
import io.github.joyelliot.zivplayer.designsystem.ZivHomeScaffold
import io.github.joyelliot.zivplayer.designsystem.ZivNavigationBar
import io.github.joyelliot.zivplayer.designsystem.ZivNavigationItem
import io.github.joyelliot.zivplayer.designsystem.ZivNavigationStyle
import io.github.joyelliot.zivplayer.designsystem.ZivPageStack
import io.github.joyelliot.zivplayer.designsystem.ZivPageStackState
import io.github.joyelliot.zivplayer.designsystem.ZivPlaybackIcon
import io.github.joyelliot.zivplayer.feature.library.LibraryMediaKind
import io.github.joyelliot.zivplayer.feature.library.LibraryScreen
import io.github.joyelliot.zivplayer.feature.library.LibraryViewModel
import io.github.joyelliot.zivplayer.feature.library.LibraryWatchProgress
import io.github.joyelliot.zivplayer.feature.player.MiniPlayer
import io.github.joyelliot.zivplayer.feature.player.PlaybackQueueScreen
import io.github.joyelliot.zivplayer.feature.player.PlayerUiState
import io.github.joyelliot.zivplayer.feature.player.RecentMediaUiItem
import io.github.joyelliot.zivplayer.feature.settings.AboutScreen
import io.github.joyelliot.zivplayer.feature.settings.DiagnosticsScreen
import io.github.joyelliot.zivplayer.feature.settings.SettingsDetailScreen
import io.github.joyelliot.zivplayer.feature.settings.SettingsPage
import io.github.joyelliot.zivplayer.feature.settings.SettingsScreen
import io.github.joyelliot.zivplayer.feature.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal enum class AppDestination { VIDEO, AUDIO, PLAYER, SETTINGS, QUEUE }

internal val homeDestinations = listOf(
    AppDestination.VIDEO,
    AppDestination.AUDIO,
    AppDestination.QUEUE,
    AppDestination.SETTINGS,
)

@Immutable
private data class HomeContentSnapshot(
    val homeInteractive: Boolean,
    val settingsPages: ZivPageStackState,
    val navigationStyle: ZivNavigationStyle,
    val homePages: HomePagerState,
    val pageState: SaveableStateHolder,
    val dockState: PlayerUiState,
    val dockArtwork: Bitmap?,
    val frozenDock: HomeOpeningDock?,
    val presentation: PlayerPresentationState,
    val presentationScope: CoroutineScope,
    val travel: Float,
    val library: LibraryViewModel?,
    val settings: SettingsViewModel?,
    val preferences: PlayerPreferences,
    val recentMedia: List<RecentMediaUiItem>,
    val selectionNotice: MediaSelectionNotice?,
    val historyUnavailable: Boolean,
    val previewOrigins: HomePreviewOrigins,
    val diagnostics: PlaybackDiagnostics?,
    val diagnosticsMessage: String?,
    val configurationMessage: String?,
    val supportsAllFilesAccess: Boolean,
    val allFilesAccessGranted: Boolean,
    val hasClearRecentHistory: Boolean,
    val hasRequestMediaAccess: Boolean,
    val hasOpenAllFilesAccessSettings: Boolean,
    val hasShareMedia: Boolean,
    val hasDeleteMedia: Boolean,
)

private class HomeContentSnapshotRef {
    var value: HomeContentSnapshot? = null
}

@Stable
private class FrozenMiniArtworkState {
    var active by mutableStateOf(false)
    var artwork by mutableStateOf<Bitmap?>(null)
}

@Stable
private class HomeNavigationActions(
    var onSelectHome: (AppDestination) -> Unit,
    var onOpenPlayer: () -> Unit,
    var onPlayPause: () -> Unit,
    var onSettlePresentation: (Boolean) -> Unit,
    var onMiniFrame: (VideoFrame?) -> Unit,
    var onAddFolder: () -> Unit,
    var onOpenLibraryItem: (AppDestination, LibraryMedia) -> Unit,
    var onOpenLibraryQueue: (AppDestination, List<LibraryMedia>, Int) -> Unit,
    var onOpenMediaFile: (Array<String>) -> Unit,
    var onBrowseBackChanged: (AppDestination, (() -> Unit)?) -> Unit,
    var onSelectQueueItem: (Int) -> Unit,
    var onOpenRecentFromQueue: (AppDestination, String) -> Unit,
    var onForgetRecent: (String) -> Unit,
    var onClearRecentHistory: (() -> Unit)?,
    var onExportDiagnostics: () -> Unit,
    var onImportResource: (PlaybackResourceKind) -> Unit,
    var onImportResourceFolder: (PlaybackResourceKind) -> Unit,
    var onRequestMediaAccess: ((Boolean) -> Unit)?,
    var onOpenAllFilesAccessSettings: (() -> Unit)?,
    var onShareMedia: ((List<LibraryMedia>) -> Unit)?,
    var onDeleteMedia: ((List<LibraryMedia>) -> Unit)?,
)

@Composable
internal fun HomeNavigationHost(
    coverOpening: HomeCoverOpening?,
    window: IntSize,
    progress: () -> Float,
    compensation: Float,
    homeInteractive: Boolean,
    settingsPages: ZivPageStackState,
    navigationStyle: ZivNavigationStyle,
    homePages: HomePagerState,
    pageState: SaveableStateHolder,
    playerState: PlayerUiState,
    audioArtwork: Bitmap?,
    presentation: PlayerPresentationState,
    presentationScope: CoroutineScope,
    travel: Float,
    library: LibraryViewModel?,
    settings: SettingsViewModel?,
    preferences: PlayerPreferences,
    recentMedia: List<RecentMediaUiItem>,
    selectionNotice: MediaSelectionNotice?,
    historyUnavailable: Boolean,
    previewOrigins: HomePreviewOrigins,
    diagnostics: PlaybackDiagnostics?,
    diagnosticsMessage: String?,
    configurationMessage: String?,
    onSelectHome: (AppDestination) -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onSettlePresentation: (Boolean) -> Unit,
    onMiniFrame: (VideoFrame?) -> Unit,
    onAddFolder: () -> Unit,
    onOpenLibraryItem: (AppDestination, LibraryMedia) -> Unit,
    onOpenLibraryQueue: (AppDestination, List<LibraryMedia>, Int) -> Unit,
    onOpenMediaFile: (Array<String>) -> Unit,
    onBrowseBackChanged: (AppDestination, (() -> Unit)?) -> Unit,
    onSelectQueueItem: (Int) -> Unit,
    onOpenRecentFromQueue: (AppDestination, String) -> Unit,
    onForgetRecent: (String) -> Unit,
    onClearRecentHistory: (() -> Unit)?,
    onExportDiagnostics: () -> Unit,
    onImportResource: (PlaybackResourceKind) -> Unit,
    onImportResourceFolder: (PlaybackResourceKind) -> Unit,
    onRequestMediaAccess: ((Boolean) -> Unit)? = null,
    supportsAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false,
    onOpenAllFilesAccessSettings: (() -> Unit)? = null,
    onShareMedia: ((List<LibraryMedia>) -> Unit)? = null,
    onDeleteMedia: ((List<LibraryMedia>) -> Unit)? = null,
) {
    val rowOpening = coverOpening?.origin?.row != null
    val frozenDock = coverOpening?.dock
    val dockState = frozenDock?.state ?: playerState
    val dockArtwork = if (frozenDock != null) frozenDock.artwork else audioArtwork

    val actions = remember {
        HomeNavigationActions(
            onSelectHome = onSelectHome,
            onOpenPlayer = onOpenPlayer,
            onPlayPause = onPlayPause,
            onSettlePresentation = onSettlePresentation,
            onMiniFrame = onMiniFrame,
            onAddFolder = onAddFolder,
            onOpenLibraryItem = onOpenLibraryItem,
            onOpenLibraryQueue = onOpenLibraryQueue,
            onOpenMediaFile = onOpenMediaFile,
            onBrowseBackChanged = onBrowseBackChanged,
            onSelectQueueItem = onSelectQueueItem,
            onOpenRecentFromQueue = onOpenRecentFromQueue,
            onForgetRecent = onForgetRecent,
            onClearRecentHistory = onClearRecentHistory,
            onExportDiagnostics = onExportDiagnostics,
            onImportResource = onImportResource,
            onImportResourceFolder = onImportResourceFolder,
            onRequestMediaAccess = onRequestMediaAccess,
            onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings,
            onShareMedia = onShareMedia,
            onDeleteMedia = onDeleteMedia,
        )
    }
    SideEffect {
        actions.onSelectHome = onSelectHome
        actions.onOpenPlayer = onOpenPlayer
        actions.onPlayPause = onPlayPause
        actions.onSettlePresentation = onSettlePresentation
        actions.onMiniFrame = onMiniFrame
        actions.onAddFolder = onAddFolder
        actions.onOpenLibraryItem = onOpenLibraryItem
        actions.onOpenLibraryQueue = onOpenLibraryQueue
        actions.onOpenMediaFile = onOpenMediaFile
        actions.onBrowseBackChanged = onBrowseBackChanged
        actions.onSelectQueueItem = onSelectQueueItem
        actions.onOpenRecentFromQueue = onOpenRecentFromQueue
        actions.onForgetRecent = onForgetRecent
        actions.onClearRecentHistory = onClearRecentHistory
        actions.onExportDiagnostics = onExportDiagnostics
        actions.onImportResource = onImportResource
        actions.onImportResourceFolder = onImportResourceFolder
        actions.onRequestMediaAccess = onRequestMediaAccess
        actions.onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings
        actions.onShareMedia = onShareMedia
        actions.onDeleteMedia = onDeleteMedia
    }

    // If a video was playing in the MiniPlayer when another video row is tapped, swap in its cached
    // artwork only inside the 44dp MiniVideoAnchor slot so the rest of the home tree skips recomposition.
    val frozenMiniFallback = remember { FrozenMiniArtworkState() }
    val showMiniVideoFallback = rowOpening && frozenDock != null && frozenDock.state.hasVideo
    val fallbackArtwork = if (showMiniVideoFallback) frozenDock.artwork else null
    if (frozenMiniFallback.active != showMiniVideoFallback) frozenMiniFallback.active = showMiniVideoFallback
    if (frozenMiniFallback.artwork !== fallbackArtwork) frozenMiniFallback.artwork = fallbackArtwork

    val freezeHome = rowOpening || (!homeInteractive && !presentation.dragging && presentation.atExpanded)
    val snapshotRef = remember { HomeContentSnapshotRef() }
    val activeSnapshot = if (freezeHome && snapshotRef.value != null) {
        snapshotRef.value!!
    } else {
        HomeContentSnapshot(
            homeInteractive = homeInteractive,
            settingsPages = settingsPages,
            navigationStyle = navigationStyle,
            homePages = homePages,
            pageState = pageState,
            dockState = dockState,
            dockArtwork = dockArtwork,
            frozenDock = frozenDock,
            presentation = presentation,
            presentationScope = presentationScope,
            travel = travel,
            library = library,
            settings = settings,
            preferences = preferences,
            recentMedia = recentMedia,
            selectionNotice = selectionNotice,
            historyUnavailable = historyUnavailable,
            previewOrigins = previewOrigins,
            diagnostics = diagnostics,
            diagnosticsMessage = diagnosticsMessage,
            configurationMessage = configurationMessage,
            supportsAllFilesAccess = supportsAllFilesAccess,
            allFilesAccessGranted = allFilesAccessGranted,
            hasClearRecentHistory = onClearRecentHistory != null,
            hasRequestMediaAccess = onRequestMediaAccess != null,
            hasOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings != null,
            hasShareMedia = onShareMedia != null,
            hasDeleteMedia = onDeleteMedia != null,
        ).also { snapshotRef.value = it }
    }

    HomeRowExpansionLayout(
        coverOpening?.origin,
        window,
        progress,
        compensation,
        Modifier.fillMaxSize().then(if (!homeInteractive) Modifier.clearAndSetSemantics { } else Modifier),
    ) {
        HomeNavigationContent(
            snapshot = activeSnapshot,
            actions = actions,
            frozenMiniFallback = frozenMiniFallback,
        )
    }
}

@Composable
private fun HomeNavigationContent(
    snapshot: HomeContentSnapshot,
    actions: HomeNavigationActions,
    frozenMiniFallback: FrozenMiniArtworkState,
) {
    val homeInteractive = snapshot.homeInteractive
    val settingsPages = snapshot.settingsPages
    val navigationStyle = snapshot.navigationStyle
    val homePages = snapshot.homePages
    val pageState = snapshot.pageState
    val dockState = snapshot.dockState
    val dockArtwork = snapshot.dockArtwork
    val frozenDock = snapshot.frozenDock
    val presentation = snapshot.presentation
    val presentationScope = snapshot.presentationScope
    val travel = snapshot.travel
    val library = snapshot.library
    val settings = snapshot.settings
    val preferences = snapshot.preferences
    val recentMedia = snapshot.recentMedia
    val selectionNotice = snapshot.selectionNotice
    val historyUnavailable = snapshot.historyUnavailable
    val previewOrigins = snapshot.previewOrigins
    val diagnostics = snapshot.diagnostics
    val diagnosticsMessage = snapshot.diagnosticsMessage
    val configurationMessage = snapshot.configurationMessage
    val supportsAllFilesAccess = snapshot.supportsAllFilesAccess
    val allFilesAccessGranted = snapshot.allFilesAccessGranted

    val videoLabel = stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_video)
    val audioLabel = stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_audio)
    val queueLabel = stringResource(io.github.joyelliot.zivplayer.feature.player.R.string.player_queue_title)
    val settingsLabel = stringResource(io.github.joyelliot.zivplayer.feature.settings.R.string.settings_title)
    val showSettingsAllFilesBadge = supportsAllFilesAccess && !allFilesAccessGranted
    val navItems = remember(videoLabel, audioLabel, queueLabel, settingsLabel, showSettingsAllFilesBadge) {
        listOf(
            ZivNavigationItem(videoLabel, ZivPlaybackIcon.PLAY, "app_video"),
            ZivNavigationItem(audioLabel, ZivPlaybackIcon.AUDIO, "app_audio"),
            ZivNavigationItem(queueLabel, ZivPlaybackIcon.LIST, "app_queue"),
            ZivNavigationItem(settingsLabel, ZivPlaybackIcon.SETTINGS, "app_settings", showBadge = showSettingsAllFilesBadge),
        )
    }
    val onSelectTab = remember(actions) { { index: Int -> actions.onSelectHome(homeDestinations[index]) } }
    val onOpenPlayer = remember(actions) { { actions.onOpenPlayer() } }
    val onPlayPause = remember(actions) { { actions.onPlayPause() } }
    val onSettlePresentation = remember(actions) { { open: Boolean -> actions.onSettlePresentation(open) } }
    val onMiniFrame = remember(actions) { { frame: VideoFrame? -> actions.onMiniFrame(frame) } }
    val onAddFolder = remember(actions) { { actions.onAddFolder() } }
    val onSelectQueueItem = remember(actions) { { index: Int -> actions.onSelectQueueItem(index) } }
    val onForgetRecent = remember(actions) { { id: String -> actions.onForgetRecent(id) } }
    val onExportDiagnostics = remember(actions) { { actions.onExportDiagnostics() } }
    val onImportResource = remember(actions) { { kind: PlaybackResourceKind -> actions.onImportResource(kind) } }
    val onImportResourceFolder = remember(actions) { { kind: PlaybackResourceKind -> actions.onImportResourceFolder(kind) } }
    val onClearRecentHistory = remember(actions, snapshot.hasClearRecentHistory) {
        if (snapshot.hasClearRecentHistory) ({ actions.onClearRecentHistory?.invoke() ?: Unit }) else null
    }
    val onOpenAllFilesAccessSettings = remember(actions, snapshot.hasOpenAllFilesAccessSettings) {
        if (snapshot.hasOpenAllFilesAccessSettings) ({ actions.onOpenAllFilesAccessSettings?.invoke() ?: Unit }) else null
    }
    val onShareMedia = remember(actions, snapshot.hasShareMedia) {
        if (snapshot.hasShareMedia) ({ items: List<LibraryMedia> -> actions.onShareMedia?.invoke(items) ?: Unit }) else null
    }
    val onDeleteMedia = remember(actions, snapshot.hasDeleteMedia) {
        if (snapshot.hasDeleteMedia) ({ items: List<LibraryMedia> -> actions.onDeleteMedia?.invoke(items) ?: Unit }) else null
    }

    ZivPageStack(
        settingsPages,
        root = {
            ZivHomeScaffold(
                style = navigationStyle,
                bottomBar = {
                    ZivNavigationBar(
                        items = navItems,
                        selectedIndex = homePages.selectedPage,
                        onSelect = onSelectTab,
                        nowPlaying = if (dockState.hasMedia) {
                            {
                                MiniPlayer(
                                    dockState,
                                    onOpenPlayer,
                                    onPlayPause,
                                    Modifier.playerExpansionDrag(presentation, travel, onSettlePresentation),
                                    videoAnchor = {
                                        MiniVideoAnchor(
                                            navigationStyle,
                                            content = {
                                                val miniFallbackActive = frozenMiniFallback.active
                                                if (!dockState.hasVideo || frozenDock != null || miniFallbackActive) {
                                                    val artwork = if (miniFallbackActive) frozenMiniFallback.artwork else dockArtwork
                                                    PreviewImage(artwork, dockState.isAudioOnly, Modifier.fillMaxSize())
                                                }
                                            },
                                            onFrame = onMiniFrame,
                                        )
                                    },
                                )
                            }
                        } else {
                            null
                        },
                        nowPlayingProgress = dockState.durationMs?.takeIf { it > 0 }?.let { dockState.timelineProgress },
                        freezeBackdropMotion = frozenDock != null,
                    )
                },
            ) { bottomPadding ->
                HomePager(homePages) { page ->
                    val pageDestination = homeDestinations[page]
                    pageState.SaveableStateProvider(pageDestination.name) {
                        when (pageDestination) {
                            AppDestination.VIDEO, AppDestination.AUDIO -> {
                                val isAudioTab = pageDestination == AppDestination.AUDIO
                                val shown = frozenDock?.library ?: HomeLibraryContent(library, selectionNotice)
                                val tabAccess = if (library == null) MediaStoreAccessState.FULL
                                else if (isAudioTab) library.audioAccess.value else library.videoAccess.value
                                val activeHistory = frozenDock?.history ?: recentMedia
                                val watchProgressByUri = remember(activeHistory) {
                                    buildMap {
                                        activeHistory.forEach { entry ->
                                            val uri = entry.sourceUri ?: return@forEach
                                            val pos = entry.positionMs ?: 0L
                                            if (pos > 0L || entry.completed) {
                                                putIfAbsent(
                                                    uri,
                                                    LibraryWatchProgress(
                                                        mediaId = entry.mediaId,
                                                        sourceUri = uri,
                                                        title = entry.title,
                                                        mimeType = entry.mimeType,
                                                        positionMs = pos,
                                                        durationMs = entry.durationMs,
                                                        completed = entry.completed,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                                val continueWatchingVideos = remember(activeHistory, isAudioTab) {
                                    if (isAudioTab) {
                                        emptyList()
                                    } else {
                                        activeHistory.mapNotNull { entry ->
                                            val uri = entry.sourceUri ?: return@mapNotNull null
                                            val pos = entry.positionMs ?: return@mapNotNull null
                                            if (pos <= 0L || entry.completed || MediaFileClassifier.isAudio(entry.title, entry.mimeType)) {
                                                return@mapNotNull null
                                            }
                                            LibraryWatchProgress(
                                                mediaId = entry.mediaId,
                                                sourceUri = uri,
                                                title = entry.title,
                                                mimeType = entry.mimeType,
                                                positionMs = pos,
                                                durationMs = entry.durationMs,
                                                completed = false,
                                            )
                                        }.take(10)
                                    }
                                }
                                val onRequestAccess = remember(actions, snapshot.hasRequestMediaAccess, isAudioTab) {
                                    if (snapshot.hasRequestMediaAccess) ({ actions.onRequestMediaAccess?.invoke(isAudioTab) ?: Unit }) else null
                                }
                                LibraryScreen(
                                    folders = shown.folders,
                                    media = shown.media,
                                    scanningFolderId = shown.scan?.folderId,
                                    scannedCount = shown.scan?.mediaFound ?: 0,
                                    message = shown.message ?: shown.notice?.toUserMessage(),
                                    onAddFolder = onAddFolder,
                                    onScan = { library?.scan(it) },
                                    onCancelScan = { library?.cancelScan() },
                                    onRemoveFolder = { library?.removeFolder(it) },
                                    onFavorite = { library?.setFavorite(it) },
                                    onHidden = { library?.setHidden(it) },
                                    onOpen = { item -> actions.onOpenLibraryItem(pageDestination, item) },
                                    onOpenQueue = { items, index -> actions.onOpenLibraryQueue(pageDestination, items, index) },
                                    onOpenFile = {
                                        actions.onOpenMediaFile(arrayOf(if (isAudioTab) "audio/*" else "video/*"))
                                    },
                                    onHistory = { actions.onSelectHome(AppDestination.QUEUE) },
                                    onSettings = { actions.onSelectHome(AppDestination.SETTINGS) },
                                    onBrowseBackChanged = { actions.onBrowseBackChanged(pageDestination, it) },
                                    foldersLoaded = shown.loaded,
                                    bottomPadding = bottomPadding,
                                    mediaKind = if (isAudioTab) LibraryMediaKind.AUDIO else LibraryMediaKind.VIDEO,
                                    mediaPreview = {
                                        MediaPreview(
                                            it.previewRequest(),
                                            it.previewRowKey,
                                            origins = previewOrigins.takeIf { page == homePages.selectedPage },
                                            active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                        )
                                    },
                                    mediaThumbnail = { item, mod ->
                                        MediaPreview(
                                            item.previewRequest(),
                                            item.previewRowKey,
                                            modifier = mod,
                                            origins = previewOrigins.takeIf { page == homePages.selectedPage },
                                            active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                            fill = true,
                                        )
                                    },
                                    active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                    mediaAccess = tabAccess,
                                    onRequestMediaAccess = onRequestAccess,
                                    onRefreshSystemLibrary = library?.let { vm -> { vm.refreshSystemLibrary() } },
                                    watchProgress = watchProgressByUri,
                                    continueWatching = continueWatchingVideos,
                                    recentPreview = { recent, mod ->
                                        MediaPreview(
                                            MediaPreviewRequest(recent.sourceUri, false),
                                            recent.mediaId,
                                            modifier = mod,
                                            origins = null,
                                            active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                            fill = true,
                                        )
                                    },
                                    onOpenRecent = { id -> actions.onOpenRecentFromQueue(pageDestination, id) },
                                    onBatchFavorite = library?.let { vm -> { items, favorite -> vm.setFavorites(items, favorite) } },
                                    onBatchHidden = library?.let { vm -> { items, hidden -> vm.setHiddenBatch(items, hidden) } },
                                    onShareMedia = onShareMedia,
                                    onDeleteMedia = onDeleteMedia,
                                    supportsAllFilesAccess = supportsAllFilesAccess,
                                    allFilesAccessGranted = allFilesAccessGranted,
                                    onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings,
                                )
                            }

                            AppDestination.QUEUE -> PlaybackQueueScreen(
                                dockState,
                                frozenDock?.history ?: recentMedia,
                                onSelectQueueItem,
                                { id -> actions.onOpenRecentFromQueue(pageDestination, id) },
                                onForgetRecent,
                                (if (frozenDock == null) selectionNotice else frozenDock.library.notice)?.toUserMessage()
                                    ?: if (frozenDock?.historyUnavailable ?: historyUnavailable) {
                                        stringResource(R.string.media_history_unavailable)
                                    } else {
                                        null
                                    },
                                bottomPadding = bottomPadding,
                                active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                historyPreview = {
                                    MediaPreview(
                                        it.previewRequest(),
                                        it.mediaId,
                                        origins = previewOrigins.takeIf { page == homePages.selectedPage },
                                        active = homeInteractive && page == homePages.selectedPage,
                                    )
                                },
                                onClearHistory = onClearRecentHistory,
                            )

                            AppDestination.SETTINGS -> {
                                var cacheNotice by remember { mutableStateOf<String?>(null) }
                                val context = LocalContext.current
                                val clearedText = stringResource(
                                    io.github.joyelliot.zivplayer.feature.settings.R.string.settings_preview_cache_cleared,
                                )
                                SettingsScreen(
                                    message = cacheNotice ?: configurationMessage ?: settings?.message?.value,
                                    onOpenPage = {
                                        homePages.snapToPage(homeDestinations.indexOf(AppDestination.SETTINGS))
                                        settingsPages.push(it.name)
                                    },
                                    onReset = { settings?.update { PlayerPreferences() } },
                                    bottomPadding = bottomPadding,
                                    onClearPreviewCache = {
                                        presentationScope.launch {
                                            MediaPreviewLoader.clearCache(context)
                                            cacheNotice = clearedText
                                        }
                                    },
                                    skipHiddenFiles = preferences.skipHiddenFiles,
                                    onSkipHiddenFilesChange = settings?.let { vm ->
                                        { enabled -> vm.update { it.copy(skipHiddenFiles = enabled) } }
                                    },
                                    supportsAllFilesAccess = supportsAllFilesAccess,
                                    allFilesAccessGranted = allFilesAccessGranted,
                                    onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings,
                                )
                            }

                            AppDestination.PLAYER -> Unit
                        }
                    }
                }
            }
        },
        page = { entry ->
            val page = SettingsPage.entries.firstOrNull { it.name == entry.route } ?: SettingsPage.GENERAL
            when (page) {
                SettingsPage.DIAGNOSTICS -> DiagnosticsScreen(
                    snapshot = diagnostics,
                    device = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
                    message = diagnosticsMessage,
                    onBack = { settingsPages.pop() },
                    onExport = onExportDiagnostics,
                )

                SettingsPage.ABOUT -> AboutScreen(
                    versionName = "${BuildConfig.VERSION_NAME} (${BuildConfig.DISTRIBUTION_CHANNEL})",
                    engineSummary = diagnostics?.engineVersion?.let { "$it + libass" } ?: "Media3 ExoPlayer + libass",
                    onBack = { settingsPages.pop() },
                )

                else -> SettingsDetailScreen(
                    page = page,
                    value = preferences,
                    resources = settings?.resources?.value.orEmpty(),
                    message = configurationMessage ?: settings?.message?.value,
                    busy = settings?.busy?.value ?: false,
                    onUpdate = { settings?.update(it) },
                    onImport = onImportResource,
                    onImportFolder = onImportResourceFolder,
                    onDelete = { settings?.deleteResource(it) },
                    onBack = { settingsPages.pop() },
                    onOpenPage = { settingsPages.push(it.name) },
                    supportsAllFilesAccess = supportsAllFilesAccess,
                    allFilesAccessGranted = allFilesAccessGranted,
                    onOpenAllFilesAccessSettings = onOpenAllFilesAccessSettings,
                )
            }
        },
    )
}

@Composable
internal fun MediaSelectionNotice.toUserMessage(): String = when (this) {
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
