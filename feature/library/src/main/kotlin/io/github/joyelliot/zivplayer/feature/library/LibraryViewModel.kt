// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.core.media.MediaLibraryRepository
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.Locale

data class LibraryScanStatus(val folderId: String, val mediaFound: Int, val directoriesVisited: Int)

interface LibraryFolderGateway {
    suspend fun markInterruptedScans()
    suspend fun addFolder(treeUri: String, grantFlags: Int): LibraryFolder
    suspend fun scan(folderId: String, onProgress: (LibraryScanStatus) -> Unit = {})
    suspend fun removeFolder(folderId: String): Boolean
    fun observeSystemFolders(): Flow<List<LibraryFolder>> = flowOf(emptyList())
    fun observeSystemMedia(): Flow<List<LibraryMedia>> = flowOf(emptyList())
    fun observeVideoAccess(): Flow<MediaStoreAccessState> = flowOf(MediaStoreAccessState.DENIED)
    fun observeAudioAccess(): Flow<MediaStoreAccessState> = flowOf(MediaStoreAccessState.DENIED)
    fun refreshSystemLibrary() = Unit
    suspend fun setSystemFavorite(sourceUri: DurableMediaUri, favorite: Boolean) = Unit
    suspend fun setSystemFavorites(sourceUris: Collection<DurableMediaUri>, favorite: Boolean) {
        sourceUris.forEach { setSystemFavorite(it, favorite) }
    }
    suspend fun setSystemHidden(sourceUri: DurableMediaUri, hidden: Boolean) = Unit
    suspend fun setSystemHiddenBatch(sourceUris: Collection<DurableMediaUri>, hidden: Boolean) {
        sourceUris.forEach { setSystemHidden(it, hidden) }
    }
}

interface LibraryMessages {
    val readFoldersFailed: String
    val readMediaFailed: String
    val scanFailed: String
    val scanCancelled: String
    val folderRemoved: String
    val folderRemovedOrphaned: String
    val operationFailed: String
}

class AndroidLibraryMessages(private val context: Context) : LibraryMessages {
    override val readFoldersFailed: String get() = context.getString(R.string.library_err_read_folders)
    override val readMediaFailed: String get() = context.getString(R.string.library_err_read_media)
    override val scanFailed: String get() = context.getString(R.string.library_err_scan_failed)
    override val scanCancelled: String get() = context.getString(R.string.library_scan_cancelled)
    override val folderRemoved: String get() = context.getString(R.string.library_folder_removed)
    override val folderRemovedOrphaned: String get() = context.getString(R.string.library_folder_removed_orphaned)
    override val operationFailed: String get() = context.getString(R.string.library_err_operation)
}

/** Scans have their own job; opening media never cancels a library index update. */
class LibraryViewModel(
    private val repository: MediaLibraryRepository,
    private val folderGateway: LibraryFolderGateway,
    private val messages: LibraryMessages,
) : ViewModel() {
    val folders = mutableStateOf<List<LibraryFolder>>(emptyList())
    val foldersLoaded = mutableStateOf(false)
    val media = mutableStateOf<List<LibraryMedia>>(emptyList())
    val videoAccess = mutableStateOf(MediaStoreAccessState.DENIED)
    val audioAccess = mutableStateOf(MediaStoreAccessState.DENIED)
    val progress = mutableStateOf<LibraryScanStatus?>(null)
    val message = mutableStateOf<String?>(null)
    private var scanJob: Job? = null
    private var scanFolderId: String? = null
    private var scanRequest = 0L
    private val scanUpdates = Channel<Pair<Long, LibraryScanStatus>>(Channel.CONFLATED)
    private val initialization = operation { folderGateway.markInterruptedScans() }

    init {
        viewModelScope.launch {
            for ((request, update) in scanUpdates) if (request == scanRequest) progress.value = update
        }
        viewModelScope.launch {
            combine(
                repository.observeFolders(),
                folderGateway.observeSystemFolders().catch { emit(emptyList()) },
            ) { safFolders, systemFolders -> safFolders + systemFolders }
                .catch { message.value = messages.readFoldersFailed }
                .collect { folders.value = it; foldersLoaded.value = true }
        }
        viewModelScope.launch {
            combine(
                repository.observeMedia(),
                folderGateway.observeSystemMedia().catch { emit(emptyList()) },
            ) { safMedia, systemMedia -> mergeLibraryMediaItems(safMedia, systemMedia) }
                .catch { message.value = messages.readMediaFailed }
                .collect { media.value = it }
        }
        viewModelScope.launch {
            folderGateway.observeVideoAccess().catch { emit(MediaStoreAccessState.DENIED) }
                .collect { videoAccess.value = it }
        }
        viewModelScope.launch {
            folderGateway.observeAudioAccess().catch { emit(MediaStoreAccessState.DENIED) }
                .collect { audioAccess.value = it }
        }
    }

    fun refreshSystemLibrary() {
        folderGateway.refreshSystemLibrary()
    }

    fun addFolder(treeUri: String, grantFlags: Int) = operation {
        val folder = folderGateway.addFolder(treeUri, grantFlags)
        scan(folder.id)
    }

    fun scan(folderId: String) {
        // One provider scan at a time. Switching folders first cancels the preceding scan.
        val request = ++scanRequest
        val previous = scanJob
        previous?.cancel()
        scanFolderId = folderId
        scanJob = viewModelScope.launch {
            previous?.join()
            initialization.join()
            if (request != scanRequest) return@launch
            progress.value = LibraryScanStatus(folderId, 0, 0)
            message.value = null
            try {
                folderGateway.scan(folderId) { update ->
                    // Scanners run on IO; publish Compose state on the main dispatcher.
                    scanUpdates.trySend(request to update)
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                message.value = failure.message ?: messages.scanFailed
            } finally {
                if (request == scanRequest) {
                    progress.value = null
                    scanFolderId = null
                }
            }
        }
    }

    fun cancelScan() {
        ++scanRequest
        scanJob?.cancel()
        scanFolderId = null
        progress.value = null
        message.value = messages.scanCancelled
    }

    fun removeFolder(id: String) = operation {
        if (scanFolderId == id) {
            val pending = scanJob
            cancelScan()
            pending?.join()
        }
        val released = folderGateway.removeFolder(id)
        message.value = if (released) messages.folderRemoved else messages.folderRemovedOrphaned
    }

    fun setFavorite(item: LibraryMedia) = operation {
        if (item.folderId == MEDIASTORE_FOLDER_ID) {
            folderGateway.setSystemFavorite(item.sourceUri, !item.favorite)
        } else {
            repository.setFavorite(item.folderId, item.sourceUri, !item.favorite)
        }
    }

    fun setFavorites(items: List<LibraryMedia>, favorite: Boolean) = operation {
        val (systemItems, safItems) = items.partition { it.folderId == MEDIASTORE_FOLDER_ID }
        if (systemItems.isNotEmpty()) {
            folderGateway.setSystemFavorites(systemItems.map { it.sourceUri }, favorite)
        }
        safItems.forEach { item ->
            repository.setFavorite(item.folderId, item.sourceUri, favorite)
        }
    }

    fun setHidden(item: LibraryMedia) = operation {
        if (item.folderId == MEDIASTORE_FOLDER_ID) {
            folderGateway.setSystemHidden(item.sourceUri, !item.hidden)
        } else {
            repository.setHidden(item.folderId, item.sourceUri, !item.hidden)
        }
    }

    fun setHiddenBatch(items: List<LibraryMedia>, hidden: Boolean) = operation {
        val (systemItems, safItems) = items.partition { it.folderId == MEDIASTORE_FOLDER_ID }
        if (systemItems.isNotEmpty()) {
            folderGateway.setSystemHiddenBatch(systemItems.map { it.sourceUri }, hidden)
        }
        safItems.forEach { item ->
            repository.setHidden(item.folderId, item.sourceUri, hidden)
        }
    }

    fun clearMessage() {
        message.value = null
    }

    private fun operation(action: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            action()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            message.value = failure.message ?: messages.operationFailed
        }
    }
}

internal fun mergeLibraryMediaItems(
    safMedia: List<LibraryMedia>,
    systemMedia: List<LibraryMedia>,
): List<LibraryMedia> {
    if (safMedia.isEmpty()) return systemMedia
    if (systemMedia.isEmpty()) return safMedia
    val safFingerprints = safMedia.mapTo(HashSet(safMedia.size)) { item ->
        item.title.lowercase(Locale.ROOT) to item.sizeBytes
    }
    val safUris = safMedia.mapTo(HashSet(safMedia.size)) { it.sourceUri.value }
    val filteredSystem = systemMedia.filter { item ->
        item.sourceUri.value !in safUris &&
            (item.sizeBytes == null || (item.title.lowercase(Locale.ROOT) to item.sizeBytes) !in safFingerprints)
    }
    return safMedia + filteredSystem
}
