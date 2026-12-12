// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.library

import io.github.joyelliot.zivplayer.core.media.DurableMediaUri
import io.github.joyelliot.zivplayer.core.media.LibraryFolder
import io.github.joyelliot.zivplayer.core.media.LibraryFolderStatus
import io.github.joyelliot.zivplayer.core.media.LibraryMedia
import io.github.joyelliot.zivplayer.core.media.MEDIASTORE_FOLDER_ID
import io.github.joyelliot.zivplayer.core.media.MediaLibraryRepository
import io.github.joyelliot.zivplayer.core.media.MediaStoreAccessState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initializationMarksInterruptedScansAndObservesRepository() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val gateway = FakeFolderGateway()
        val vm = LibraryViewModel(repo, gateway, TestMessages)

        advanceUntilIdle()

        assertEquals(1, gateway.interruptedMarks)
        assertTrue(vm.foldersLoaded.value)
        assertEquals(emptyList<LibraryFolder>(), vm.folders.value)

        val folder = sampleFolder("f1")
        val media = sampleMedia("f1", "movie.mkv")
        repo.folders.value = listOf(folder)
        repo.media.value = listOf(media)
        advanceUntilIdle()

        assertEquals(listOf(folder), vm.folders.value)
        assertEquals(listOf(media), vm.media.value)
    }

    @Test
    fun addFolderTriggersScanAndClearsProgressOnCompletion() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeFolderGateway(
            onScan = { folderId, onProgress ->
                onProgress(LibraryScanStatus(folderId, mediaFound = 3, directoriesVisited = 2))
                gate.await()
            },
        )
        val vm = LibraryViewModel(repo, gateway, TestMessages)
        advanceUntilIdle()

        vm.addFolder("content://tree/movies", 1)
        advanceUntilIdle()

        assertEquals(LibraryScanStatus("added-folder", 3, 2), vm.progress.value)
        assertEquals(listOf("added-folder"), gateway.scannedFolders)

        gate.complete(Unit)
        advanceUntilIdle()

        assertNull(vm.progress.value)
        assertNull(vm.message.value)
    }

    @Test
    fun switchingScanCancelsPreviousAndReportsOnlyLatestFolder() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var firstCancelled = false
        val gateway = FakeFolderGateway(
            onScan = { folderId, onProgress ->
                if (folderId == "f1") {
                    onProgress(LibraryScanStatus("f1", 1, 1))
                    try {
                        firstGate.await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        firstCancelled = true
                        throw e
                    }
                } else {
                    onProgress(LibraryScanStatus("f2", 5, 2))
                    secondGate.await()
                }
            },
        )
        val vm = LibraryViewModel(repo, gateway, TestMessages)
        advanceUntilIdle()

        vm.scan("f1")
        advanceUntilIdle()
        assertEquals("f1", vm.progress.value?.folderId)

        vm.scan("f2")
        advanceUntilIdle()
        assertTrue(firstCancelled)
        assertEquals(LibraryScanStatus("f2", 5, 2), vm.progress.value)

        secondGate.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.progress.value)
    }

    @Test
    fun removeActiveFolderCancelsScanAndReportsGrantReleaseStatus() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val scanGate = CompletableDeferred<Unit>()
        var scanCancelled = false
        val gateway = FakeFolderGateway(
            removeReturns = false,
            onScan = { _, _ ->
                try {
                    scanGate.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    scanCancelled = true
                    throw e
                }
            },
        )
        val vm = LibraryViewModel(repo, gateway, TestMessages)
        advanceUntilIdle()

        vm.scan("f1")
        advanceUntilIdle()
        vm.removeFolder("f1")
        advanceUntilIdle()

        assertTrue(scanCancelled)
        assertNull(vm.progress.value)
        assertEquals(listOf("f1"), gateway.removedFolders)
        assertEquals(TestMessages.folderRemovedOrphaned, vm.message.value)

        vm.clearMessage()
        assertNull(vm.message.value)
    }

    @Test
    fun favoriteAndHiddenToggleAndReportFailures() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val gateway = FakeFolderGateway()
        val vm = LibraryViewModel(repo, gateway, TestMessages)
        advanceUntilIdle()

        val item = sampleMedia("f1", "clip.mp4", favorite = false, hidden = true)
        vm.setFavorite(item)
        vm.setHidden(item)
        advanceUntilIdle()

        assertEquals(listOf(Triple("f1", item.sourceUri, true)), repo.favoriteCalls)
        assertEquals(listOf(Triple("f1", item.sourceUri, false)), repo.hiddenCalls)
        assertFalse(vm.message.value != null)

        repo.failNextMutation = IllegalStateException("disk busy")
        vm.setFavorite(item)
        advanceUntilIdle()
        assertEquals("disk busy", vm.message.value)
    }

    @Test
    fun mergesSystemMediaDeduplicatesAgainstSafAndRoutesSystemFlags() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val gateway = FakeFolderGateway()
        val vm = LibraryViewModel(repo, gateway, TestMessages)

        val safFolder = sampleFolder("saf-1")
        val safClip = sampleMedia("saf-1", "Movie.mkv")
        val systemFolder = LibraryFolder(
            id = MEDIASTORE_FOLDER_ID,
            sourceUri = DurableMediaUri("content://media/external/file"),
            name = "Device",
            status = LibraryFolderStatus.READY,
            lastScanEpochMs = 1_000L,
            mediaCount = 2,
        )
        val duplicateSystem = sampleMedia(MEDIASTORE_FOLDER_ID, "movie.mkv")
            .copy(sourceUri = DurableMediaUri("content://media/external/video/media/1"))
        val uniqueSystem = sampleMedia(MEDIASTORE_FOLDER_ID, "Trailer.mp4")
            .copy(sourceUri = DurableMediaUri("content://media/external/video/media/2"), sizeBytes = 4096L)

        repo.folders.value = listOf(safFolder)
        repo.media.value = listOf(safClip)
        gateway.systemFolders.value = listOf(systemFolder)
        gateway.systemMedia.value = listOf(duplicateSystem, uniqueSystem)
        gateway.videoAccess.value = MediaStoreAccessState.FULL
        advanceUntilIdle()

        assertEquals(listOf("saf-1", MEDIASTORE_FOLDER_ID), vm.folders.value.map { it.id })
        assertEquals(listOf("Movie.mkv", "Trailer.mp4"), vm.media.value.map { it.title })
        assertEquals(MediaStoreAccessState.FULL, vm.videoAccess.value)

        vm.setFavorite(uniqueSystem)
        vm.setHidden(uniqueSystem)
        vm.refreshSystemLibrary()
        advanceUntilIdle()

        assertEquals(listOf(uniqueSystem.sourceUri to true), gateway.systemFavorites)
        assertEquals(listOf(uniqueSystem.sourceUri to true), gateway.systemHidden)
        assertEquals(1, gateway.systemRefreshes)
    }

    @Test
    fun batchFavoriteAndHiddenPartitionSystemAndSafItemsCleanly() = runTest(dispatcher) {
        val repo = FakeLibraryRepository()
        val gateway = FakeFolderGateway()
        val vm = LibraryViewModel(repo, gateway, TestMessages)
        advanceUntilIdle()

        val safClip = sampleMedia("saf-1", "Movie.mkv")
        val systemClip = sampleMedia(MEDIASTORE_FOLDER_ID, "Clip.mp4")
            .copy(sourceUri = DurableMediaUri("content://media/external/video/media/9"))

        vm.setFavorites(listOf(safClip, systemClip), true)
        vm.setHiddenBatch(listOf(safClip, systemClip), true)
        advanceUntilIdle()

        assertEquals(listOf(Triple("saf-1", safClip.sourceUri, true)), repo.favoriteCalls)
        assertEquals(listOf(Triple("saf-1", safClip.sourceUri, true)), repo.hiddenCalls)
        assertEquals(listOf(systemClip.sourceUri to true), gateway.systemFavorites)
        assertEquals(listOf(systemClip.sourceUri to true), gateway.systemHidden)
    }

    private fun sampleFolder(id: String) = LibraryFolder(
        id = id,
        sourceUri = DurableMediaUri("content://tree/$id"),
        name = "Folder $id",
        status = LibraryFolderStatus.READY,
        lastScanEpochMs = 1_000L,
        mediaCount = 1,
    )

    private fun sampleMedia(
        folderId: String,
        title: String,
        favorite: Boolean = false,
        hidden: Boolean = false,
    ) = LibraryMedia(
        folderId = folderId,
        sourceUri = DurableMediaUri("content://doc/$title"),
        title = title,
        mimeType = "video/mp4",
        relativePath = title,
        sizeBytes = 2048L,
        modifiedEpochMs = 2_000L,
        favorite = favorite,
        hidden = hidden,
    )

    private class FakeLibraryRepository : MediaLibraryRepository {
        val folders = MutableStateFlow<List<LibraryFolder>>(emptyList())
        val media = MutableStateFlow<List<LibraryMedia>>(emptyList())
        val favoriteCalls = mutableListOf<Triple<String, DurableMediaUri, Boolean>>()
        val hiddenCalls = mutableListOf<Triple<String, DurableMediaUri, Boolean>>()
        var failNextMutation: Exception? = null

        override fun observeFolders(): Flow<List<LibraryFolder>> = folders
        override fun observeMedia(): Flow<List<LibraryMedia>> = media

        override suspend fun setFavorite(folderId: String, sourceUri: DurableMediaUri, favorite: Boolean) {
            failNextMutation?.let { failNextMutation = null; throw it }
            favoriteCalls += Triple(folderId, sourceUri, favorite)
        }

        override suspend fun setHidden(folderId: String, sourceUri: DurableMediaUri, hidden: Boolean) {
            failNextMutation?.let { failNextMutation = null; throw it }
            hiddenCalls += Triple(folderId, sourceUri, hidden)
        }
    }

    private class FakeFolderGateway(
        private val removeReturns: Boolean = true,
        private val onScan: suspend (String, (LibraryScanStatus) -> Unit) -> Unit = { _, _ -> },
    ) : LibraryFolderGateway {
        var interruptedMarks = 0
        val scannedFolders = mutableListOf<String>()
        val removedFolders = mutableListOf<String>()
        val systemFolders = MutableStateFlow<List<LibraryFolder>>(emptyList())
        val systemMedia = MutableStateFlow<List<LibraryMedia>>(emptyList())
        val videoAccess = MutableStateFlow(MediaStoreAccessState.DENIED)
        val audioAccess = MutableStateFlow(MediaStoreAccessState.DENIED)
        val systemFavorites = mutableListOf<Pair<DurableMediaUri, Boolean>>()
        val systemHidden = mutableListOf<Pair<DurableMediaUri, Boolean>>()
        var systemRefreshes = 0

        override fun observeSystemFolders(): Flow<List<LibraryFolder>> = systemFolders
        override fun observeSystemMedia(): Flow<List<LibraryMedia>> = systemMedia
        override fun observeVideoAccess(): Flow<MediaStoreAccessState> = videoAccess
        override fun observeAudioAccess(): Flow<MediaStoreAccessState> = audioAccess
        override fun refreshSystemLibrary() { systemRefreshes++ }
        override suspend fun setSystemFavorite(sourceUri: DurableMediaUri, favorite: Boolean) {
            systemFavorites += sourceUri to favorite
        }
        override suspend fun setSystemHidden(sourceUri: DurableMediaUri, hidden: Boolean) {
            systemHidden += sourceUri to hidden
        }

        override suspend fun markInterruptedScans() {
            interruptedMarks++
        }

        override suspend fun addFolder(treeUri: String, grantFlags: Int): LibraryFolder = LibraryFolder(
            id = "added-folder",
            sourceUri = DurableMediaUri(treeUri),
            name = "Added",
            status = LibraryFolderStatus.NEVER_SCANNED,
            lastScanEpochMs = null,
            mediaCount = 0,
        )

        override suspend fun scan(folderId: String, onProgress: (LibraryScanStatus) -> Unit) {
            scannedFolders += folderId
            onScan(folderId, onProgress)
        }

        override suspend fun removeFolder(folderId: String): Boolean {
            removedFolders += folderId
            return removeReturns
        }
    }

    private object TestMessages : LibraryMessages {
        override val readFoldersFailed = "read-folders-failed"
        override val readMediaFailed = "read-media-failed"
        override val scanFailed = "scan-failed"
        override val scanCancelled = "scan-cancelled"
        override val folderRemoved = "folder-removed"
        override val folderRemovedOrphaned = "folder-removed-orphaned"
        override val operationFailed = "operation-failed"
    }
}
