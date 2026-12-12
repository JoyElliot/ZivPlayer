// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.model.PlaybackDiagnostics
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.data.media.MediaPreviewLoader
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
) {
    val frozenDock = coverOpening?.dock
    val dockState = frozenDock?.state ?: playerState
    val dockArtwork = if (frozenDock != null) frozenDock.artwork else audioArtwork

    HomeRowExpansionLayout(
        coverOpening?.origin,
        window,
        progress,
        compensation,
        Modifier.fillMaxSize().then(if (!homeInteractive) Modifier.clearAndSetSemantics { } else Modifier),
    ) {
        ZivPageStack(
            settingsPages,
            root = {
                ZivHomeScaffold(
                    style = navigationStyle,
                    bottomBar = {
                        ZivNavigationBar(
                            items = listOf(
                                ZivNavigationItem(
                                    stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_video),
                                    ZivPlaybackIcon.PLAY,
                                    "app_video",
                                ),
                                ZivNavigationItem(
                                    stringResource(io.github.joyelliot.zivplayer.feature.library.R.string.library_audio),
                                    ZivPlaybackIcon.AUDIO,
                                    "app_audio",
                                ),
                                ZivNavigationItem(
                                    stringResource(io.github.joyelliot.zivplayer.feature.player.R.string.player_queue_title),
                                    ZivPlaybackIcon.LIST,
                                    "app_queue",
                                ),
                                ZivNavigationItem(
                                    stringResource(io.github.joyelliot.zivplayer.feature.settings.R.string.settings_title),
                                    ZivPlaybackIcon.SETTINGS,
                                    "app_settings",
                                ),
                            ),
                            selectedIndex = homePages.selectedPage,
                            onSelect = { index -> onSelectHome(homeDestinations[index]) },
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
                                                    if (!dockState.hasVideo || frozenDock != null) {
                                                        PreviewImage(dockArtwork, dockState.isAudioOnly, Modifier.fillMaxSize())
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
                                        onOpen = { item -> onOpenLibraryItem(pageDestination, item) },
                                        onOpenQueue = { items, index -> onOpenLibraryQueue(pageDestination, items, index) },
                                        onOpenFile = {
                                            onOpenMediaFile(arrayOf(if (isAudioTab) "audio/*" else "video/*"))
                                        },
                                        onHistory = { onSelectHome(AppDestination.QUEUE) },
                                        onSettings = { onSelectHome(AppDestination.SETTINGS) },
                                        onBrowseBackChanged = { onBrowseBackChanged(pageDestination, it) },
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
                                        active = homeInteractive && !settingsPages.canPop && page == homePages.selectedPage,
                                        mediaAccess = tabAccess,
                                        onRequestMediaAccess = onRequestMediaAccess?.let { req -> { req(isAudioTab) } },
                                        onRefreshSystemLibrary = library?.let { vm -> { vm.refreshSystemLibrary() } },
                                    )
                                }

                                AppDestination.QUEUE -> PlaybackQueueScreen(
                                    dockState,
                                    frozenDock?.history ?: recentMedia,
                                    onSelectQueueItem,
                                    { id -> onOpenRecentFromQueue(pageDestination, id) },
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
