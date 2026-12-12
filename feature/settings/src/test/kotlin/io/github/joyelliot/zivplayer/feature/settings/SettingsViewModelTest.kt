// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.settings

import io.github.joyelliot.zivplayer.core.media.PlaybackResource
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.media.PlayerPreferencesRepository
import io.github.joyelliot.zivplayer.core.model.PlaybackResourceId
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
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
class SettingsViewModelTest {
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
    fun updateIsIgnoredBeforeInitialPreferencesLoad() = runTest(dispatcher) {
        val prefsFlow = MutableSharedFlow<PlayerPreferences>(replay = 1)
        var updateCalls = 0
        val repo = object : PlayerPreferencesRepository {
            override val preferences: Flow<PlayerPreferences> = prefsFlow
            override suspend fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
                updateCalls++
            }
        }
        val vm = SettingsViewModel(repo, FakeResourceGateway(), TestMessages)

        // Not yet loaded — update must be dropped so defaults never overwrite stored preferences.
        vm.update { it.copy(backgroundPlayback = false) }
        advanceUntilIdle()

        assertFalse(vm.loaded.value)
        assertEquals(0, updateCalls)

        prefsFlow.emit(PlayerPreferences(backgroundPlayback = false))
        advanceUntilIdle()

        assertTrue(vm.loaded.value)
        assertFalse(vm.preferences.value.backgroundPlayback)
    }

    @Test
    fun optimisticUpdateIsImmediateAndReconcilesAfterPersistence() = runTest(dispatcher) {
        val writeGate = CompletableDeferred<Unit>()
        val repo = FakePreferencesRepository(
            initial = PlayerPreferences(backgroundPlayback = true),
            onUpdate = { writeGate.await() },
        )
        val vm = SettingsViewModel(repo, FakeResourceGateway(), TestMessages)
        advanceUntilIdle()

        vm.update { it.copy(backgroundPlayback = false) }
        // Lifecycle callbacks observe the optimistic toggle synchronously.
        assertFalse(vm.preferences.value.backgroundPlayback)

        // A stale upstream emission during an in-flight write must not clobber the optimistic state.
        repo.state.value = PlayerPreferences(backgroundPlayback = true)
        advanceUntilIdle()
        assertFalse(vm.preferences.value.backgroundPlayback)

        writeGate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.preferences.value.backgroundPlayback)
        assertFalse(repo.state.value.backgroundPlayback)
    }

    @Test
    fun importResourceAwaitsMaintenanceBlocksReentrancyAndReportsResult() = runTest(dispatcher) {
        val importGate = CompletableDeferred<Unit>()
        val gateway = FakeResourceGateway(
            onImport = { uri, kind ->
                importGate.await()
                PlaybackResource(
                    id = PlaybackResourceId("a".repeat(64)),
                    kind = kind,
                    title = "NotoSans.ttf",
                    extension = "ttf",
                    sizeBytes = 4096L,
                    fontFamily = "Noto Sans",
                )
            },
        )
        val vm = SettingsViewModel(FakePreferencesRepository(), gateway, TestMessages)
        advanceUntilIdle()

        vm.importResource("content://font/1", PlaybackResourceKind.FONT)
        assertTrue(vm.busy.value)

        // Concurrent import must be ignored while busy.
        vm.importResource("content://font/2", PlaybackResourceKind.FONT)
        advanceUntilIdle()
        assertEquals(1, gateway.maintenanceCalls)
        assertEquals(1, gateway.importCalls)

        importGate.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.busy.value)
        assertEquals("imported:NotoSans.ttf", vm.message.value)
    }

    @Test
    fun importResourceFolderHandlesEmptyAndNonEmptyAndDeleteUpdatesMessage() = runTest(dispatcher) {
        val resource = PlaybackResource(
            id = PlaybackResourceId("b".repeat(64)),
            kind = PlaybackResourceKind.FONT,
            title = "Font.otf",
            extension = "otf",
            sizeBytes = 1024L,
        )
        val gateway = FakeResourceGateway(directoryResults = ArrayDeque(listOf(emptyList(), listOf(resource, resource))))
        val vm = SettingsViewModel(FakePreferencesRepository(), gateway, TestMessages)
        advanceUntilIdle()

        vm.importResourceFolder("content://tree/empty", PlaybackResourceKind.FONT)
        advanceUntilIdle()
        assertEquals(TestMessages.importFolderEmpty, vm.message.value)

        vm.importResourceFolder("content://tree/fonts", PlaybackResourceKind.FONT)
        advanceUntilIdle()
        assertEquals("imported-folder:2", vm.message.value)

        vm.deleteResource(resource)
        advanceUntilIdle()
        assertEquals(listOf(resource.id), gateway.deletedIds)
        assertEquals(TestMessages.resourceDeleted, vm.message.value)

        vm.clearMessage()
        assertNull(vm.message.value)
    }

    private class FakePreferencesRepository(
        initial: PlayerPreferences = PlayerPreferences(),
        private val onUpdate: suspend () -> Unit = {},
    ) : PlayerPreferencesRepository {
        val state = MutableStateFlow(initial)
        override val preferences: Flow<PlayerPreferences> = state

        override suspend fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
            onUpdate()
            state.value = transform(state.value)
        }
    }

    private class FakeResourceGateway(
        private val onImport: suspend (String, PlaybackResourceKind) -> PlaybackResource = { _, _ ->
            error("Unexpected import")
        },
        private val directoryResults: ArrayDeque<List<PlaybackResource>> = ArrayDeque(),
    ) : PlaybackResourceGateway {
        override val resources = MutableStateFlow<List<PlaybackResource>>(emptyList())
        var maintenanceCalls = 0
        var importCalls = 0
        val deletedIds = mutableListOf<PlaybackResourceId>()

        override suspend fun awaitMaintenance() {
            maintenanceCalls++
        }

        override suspend fun import(uri: String, kind: PlaybackResourceKind): PlaybackResource {
            importCalls++
            return onImport(uri, kind)
        }

        override suspend fun importDirectory(treeUri: String, kind: PlaybackResourceKind): List<PlaybackResource> =
            directoryResults.removeFirst()

        override suspend fun delete(id: PlaybackResourceId) {
            deletedIds += id
        }
    }

    private object TestMessages : SettingsMessages {
        override val readSettingsFailed = "read-settings-failed"
        override val readResourcesFailed = "read-resources-failed"
        override fun imported(title: String) = "imported:$title"
        override val importFailed = "import-failed"
        override val importFolderEmpty = "import-folder-empty"
        override fun importedFromFolder(count: Int) = "imported-folder:$count"
        override val importFolderFailed = "import-folder-failed"
        override val resourceDeleted = "resource-deleted"
        override val saveFailed = "save-failed"
    }
}
