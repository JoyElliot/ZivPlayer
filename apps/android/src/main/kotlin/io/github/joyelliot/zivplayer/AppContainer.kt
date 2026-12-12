// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaLibraryRepository
import io.github.joyelliot.zivplayer.core.media.MediaPlaybackPreferencesRepository
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import io.github.joyelliot.zivplayer.core.media.PlaybackResource
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.media.PlayerPreferencesRepository
import io.github.joyelliot.zivplayer.core.media.RecentMediaRepository
import io.github.joyelliot.zivplayer.core.model.PlaybackOptions
import io.github.joyelliot.zivplayer.core.model.PlaybackResourceId
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import io.github.joyelliot.zivplayer.core.model.TrackLanguage
import io.github.joyelliot.zivplayer.data.media.DataStorePlayerPreferences
import io.github.joyelliot.zivplayer.data.media.DiagnosticsExporter
import io.github.joyelliot.zivplayer.data.media.DocumentTreeLibrary
import io.github.joyelliot.zivplayer.data.media.MediaDocumentRegistrar
import io.github.joyelliot.zivplayer.data.media.MediaRepositories
import io.github.joyelliot.zivplayer.data.media.MediaStoreLibrary
import io.github.joyelliot.zivplayer.data.media.SidecarSubtitleResolver
import io.github.joyelliot.zivplayer.feature.library.AndroidLibraryMessages
import io.github.joyelliot.zivplayer.feature.library.LibraryFolderGateway
import io.github.joyelliot.zivplayer.feature.library.LibraryScanStatus
import io.github.joyelliot.zivplayer.feature.library.LibraryViewModel
import io.github.joyelliot.zivplayer.feature.settings.AndroidSettingsMessages
import io.github.joyelliot.zivplayer.feature.settings.PlaybackResourceGateway
import io.github.joyelliot.zivplayer.feature.settings.SettingsViewModel
import io.github.joyelliot.zivplayer.platform.playback.DiscoveredFont
import io.github.joyelliot.zivplayer.platform.playback.DiscoveredSubtitle
import io.github.joyelliot.zivplayer.platform.playback.ManagedSubtitleResource
import io.github.joyelliot.zivplayer.platform.playback.PlaybackResourceLocations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

interface AppContainer {
    val mediaRepositories: MediaRepositories
    val recentMediaRepository: RecentMediaRepository
    val mediaPlaybackPreferencesRepository: MediaPlaybackPreferencesRepository
    val mediaLibraryRepository: MediaLibraryRepository
    val playerPreferences: PlayerPreferencesRepository
    val documentTreeLibrary: DocumentTreeLibrary
    val diagnosticsExporter: DiagnosticsExporter
    val mediaDocumentRegistrar: MediaDocumentRegistrar
    val libraryFolderGateway: LibraryFolderGateway
    val playbackResourceGateway: PlaybackResourceGateway
    val viewModelFactory: ViewModelProvider.Factory

    fun startMaintenance()
    suspend fun awaitResourceMaintenance()
    suspend fun deletePlaybackResource(id: PlaybackResourceId)
    suspend fun resolveSubtitleFont(id: PlaybackResourceId): File?
    suspend fun resolvePlaybackResources(options: PlaybackOptions): PlaybackResourceLocations
    suspend fun importSubtitleResource(uri: Uri): ManagedSubtitleResource
    suspend fun findSubtitleResource(id: PlaybackResourceId): ManagedSubtitleResource?
    suspend fun discoverSidecarSubtitles(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<DiscoveredSubtitle>
    suspend fun discoverSiblingFonts(mediaUri: Uri): List<DiscoveredFont>
}

interface AppContainerProvider {
    val appContainer: AppContainer
}

class DefaultAppContainer(
    private val application: Application,
) : AppContainer {
    override val mediaRepositories: MediaRepositories by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaRepositories(application)
    }
    private val storedPreferences: DataStorePlayerPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DataStorePlayerPreferences(application)
    }
    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resourceMaintenance by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        maintenanceScope.async(start = CoroutineStart.LAZY) {
            mediaRepositories.resources.reconcile(storedPreferences)
        }
    }

    override val recentMediaRepository: RecentMediaRepository get() = mediaRepositories.recent
    override val mediaPlaybackPreferencesRepository: MediaPlaybackPreferencesRepository
        get() = mediaRepositories.playbackPreferences
    override val mediaLibraryRepository: MediaLibraryRepository get() = mediaRepositories.library

    override val playerPreferences: PlayerPreferencesRepository = object : PlayerPreferencesRepository {
        override val preferences: Flow<PlayerPreferences> = flow {
            awaitResourceMaintenance()
            emitAll(storedPreferences.preferences)
        }

        override suspend fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
            awaitResourceMaintenance()
            mediaRepositories.resources.updatePreferences(storedPreferences, transform)
        }
    }

    override val documentTreeLibrary: DocumentTreeLibrary by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DocumentTreeLibrary(application, mediaRepositories)
    }

    private val mediaStoreLibrary: MediaStoreLibrary by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaStoreLibrary(
            context = application,
            hasAllFilesAccess = StorageAccessCapability::hasAllFilesAccess,
            skipHiddenFilesFlow = storedPreferences.preferences.map { it.skipHiddenFiles },
        )
    }

    private val sidecarSubtitleResolver: SidecarSubtitleResolver by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SidecarSubtitleResolver(application, StorageAccessCapability::hasAllFilesAccess)
    }

    override val diagnosticsExporter: DiagnosticsExporter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DiagnosticsExporter(application)
    }

    override val mediaDocumentRegistrar: MediaDocumentRegistrar by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MediaDocumentRegistrar.create(
            context = application,
            repository = recentMediaRepository,
            operationMutex = mediaRepositories.documentOperations,
            hasAllFilesAccess = StorageAccessCapability::hasAllFilesAccess,
        )
    }

    override val libraryFolderGateway: LibraryFolderGateway by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        object : LibraryFolderGateway {
            override suspend fun markInterruptedScans() {
                mediaRepositories.library.markInterruptedScans()
            }

            override suspend fun addFolder(treeUri: String, grantFlags: Int): LibraryFolder =
                documentTreeLibrary.addFolder(treeUri.toUri(), grantFlags)

            override suspend fun scan(folderId: String, onProgress: (LibraryScanStatus) -> Unit) {
                documentTreeLibrary.scan(folderId) { progress ->
                    onProgress(LibraryScanStatus(progress.folderId, progress.mediaFound, progress.directoriesVisited))
                }
            }

            override suspend fun removeFolder(folderId: String): Boolean =
                documentTreeLibrary.removeFolder(folderId)

            override fun observeSystemFolders(): Flow<List<LibraryFolder>> = mediaStoreLibrary.folders
            override fun observeSystemMedia(): Flow<List<LibraryMedia>> = mediaStoreLibrary.media
            override fun observeVideoAccess(): Flow<MediaStoreAccessState> = mediaStoreLibrary.videoAccess
            override fun observeAudioAccess(): Flow<MediaStoreAccessState> = mediaStoreLibrary.audioAccess
            override fun refreshSystemLibrary() = mediaStoreLibrary.refresh()
            override suspend fun setSystemFavorite(sourceUri: DurableMediaUri, favorite: Boolean) =
                mediaStoreLibrary.setFavorite(sourceUri, favorite)
            override suspend fun setSystemFavorites(sourceUris: Collection<DurableMediaUri>, favorite: Boolean) =
                mediaStoreLibrary.setFavorites(sourceUris, favorite)
            override suspend fun setSystemHidden(sourceUri: DurableMediaUri, hidden: Boolean) =
                mediaStoreLibrary.setHidden(sourceUri, hidden)
            override suspend fun setSystemHiddenBatch(sourceUris: Collection<DurableMediaUri>, hidden: Boolean) =
                mediaStoreLibrary.setHiddenBatch(sourceUris, hidden)
        }
    }

    override val playbackResourceGateway: PlaybackResourceGateway by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        object : PlaybackResourceGateway {
            override val resources: Flow<List<PlaybackResource>> get() = mediaRepositories.resources.resources
            override suspend fun awaitMaintenance() = awaitResourceMaintenance()
            override suspend fun import(uri: String, kind: PlaybackResourceKind): PlaybackResource =
                mediaRepositories.resources.import(uri.toUri(), kind)

            override suspend fun importDirectory(treeUri: String, kind: PlaybackResourceKind): List<PlaybackResource> =
                mediaRepositories.resources.importDirectory(treeUri.toUri(), kind)

            override suspend fun delete(id: PlaybackResourceId) = deletePlaybackResource(id)
        }
    }

    override val viewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
            modelClass.isAssignableFrom(PlaybackControllerViewModel::class.java) ->
                PlaybackControllerViewModel(application.applicationContext) as T

            modelClass.isAssignableFrom(MediaSelectionViewModel::class.java) ->
                MediaSelectionViewModel(
                    repository = recentMediaRepository,
                    registrar = mediaDocumentRegistrar,
                    playerPreferences = playerPreferences,
                    releaseUnusedTreeGrants = documentTreeLibrary::releaseUnusedTreeGrants,
                ) as T

            modelClass.isAssignableFrom(LibraryViewModel::class.java) ->
                LibraryViewModel(
                    repository = mediaLibraryRepository,
                    folderGateway = libraryFolderGateway,
                    messages = AndroidLibraryMessages(application.applicationContext),
                ) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(
                    preferencesRepository = playerPreferences,
                    resourceGateway = playbackResourceGateway,
                    messages = AndroidSettingsMessages(application.applicationContext),
                ) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    override fun startMaintenance() {
        resourceMaintenance.start()
    }

    override suspend fun awaitResourceMaintenance() {
        resourceMaintenance.await()
    }

    override suspend fun deletePlaybackResource(id: PlaybackResourceId) {
        awaitResourceMaintenance()
        mediaRepositories.resources.delete(id, storedPreferences)
    }

    override suspend fun resolveSubtitleFont(id: PlaybackResourceId): File? = withContext(Dispatchers.IO) {
        runCatching { mediaRepositories.resources.resolve(id, PlaybackResourceKind.FONT) }.getOrNull()
    }

    override suspend fun resolvePlaybackResources(options: PlaybackOptions): PlaybackResourceLocations =
        withContext(Dispatchers.IO) {
            val resources = mediaRepositories.resources
            options.subtitleFont?.let { resources.resolve(it, PlaybackResourceKind.FONT) }
            val fonts = resources.fontsDirectory().apply { check(isDirectory || mkdirs()) }
            PlaybackResourceLocations(
                fonts.absolutePath,
                options.shaders.ids.map { resources.resolve(it, PlaybackResourceKind.SHADER).absolutePath },
            )
        }

    override suspend fun importSubtitleResource(uri: Uri): ManagedSubtitleResource {
        val resource = mediaRepositories.resources.import(uri, PlaybackResourceKind.SUBTITLE)
        return ManagedSubtitleResource(resource.id, mediaRepositories.resources.contentUri(resource), resource.title)
    }

    override suspend fun findSubtitleResource(id: PlaybackResourceId): ManagedSubtitleResource? {
        val resource = mediaRepositories.resources.find(id)?.takeIf { it.kind == PlaybackResourceKind.SUBTITLE }
            ?: return null
        mediaRepositories.resources.resolve(id, PlaybackResourceKind.SUBTITLE)
        return ManagedSubtitleResource(resource.id, mediaRepositories.resources.contentUri(resource), resource.title)
    }

    override suspend fun discoverSidecarSubtitles(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<DiscoveredSubtitle> = sidecarSubtitleResolver
        .discover(mediaUri, mediaTitle, preferredLanguage)
        .map { DiscoveredSubtitle(it.uri, it.displayName) }

    override suspend fun discoverSiblingFonts(mediaUri: Uri): List<DiscoveredFont> =
        sidecarSubtitleResolver.discoverSiblingFonts(mediaUri)
            .map { DiscoveredFont(it.uri, it.fileName) }
}
