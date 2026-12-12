// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MediaLibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class LibraryScanStatus(val folderId: String, val mediaFound: Int, val directoriesVisited: Int)

interface LibraryFolderGateway {
    suspend fun markInterruptedScans()
    suspend fun addFolder(treeUri: String, grantFlags: Int): LibraryFolder
    suspend fun scan(folderId: String, onProgress: (LibraryScanStatus) -> Unit = {})
    suspend fun removeFolder(folderId: String): Boolean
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
            repository.observeFolders().catch { message.value = messages.readFoldersFailed }
                .collect { folders.value = it; foldersLoaded.value = true }
        }
        viewModelScope.launch {
            repository.observeMedia().catch { message.value = messages.readMediaFailed }
                .collect { media.value = it }
        }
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
        repository.setFavorite(item.folderId, item.sourceUri, !item.favorite)
    }

    fun setHidden(item: LibraryMedia) = operation {
        repository.setHidden(item.folderId, item.sourceUri, !item.hidden)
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
