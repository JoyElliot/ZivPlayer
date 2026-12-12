// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.feature.settings

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.joyelliot.zivplayer.core.media.PlaybackResource
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.media.PlayerPreferencesRepository
import io.github.joyelliot.zivplayer.core.model.PlaybackResourceId
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

interface PlaybackResourceGateway {
    val resources: Flow<List<PlaybackResource>>
    suspend fun awaitMaintenance()
    suspend fun import(uri: String, kind: PlaybackResourceKind): PlaybackResource
    suspend fun importDirectory(treeUri: String, kind: PlaybackResourceKind): List<PlaybackResource>
    suspend fun delete(id: PlaybackResourceId)
}

interface SettingsMessages {
    val readSettingsFailed: String
    val readResourcesFailed: String
    fun imported(title: String): String
    val importFailed: String
    val importFolderEmpty: String
    fun importedFromFolder(count: Int): String
    val importFolderFailed: String
    val resourceDeleted: String
    val saveFailed: String
}

class AndroidSettingsMessages(private val context: Context) : SettingsMessages {
    override val readSettingsFailed: String get() = context.getString(R.string.settings_err_read)
    override val readResourcesFailed: String get() = context.getString(R.string.settings_err_read_resources)
    override fun imported(title: String): String = context.getString(R.string.settings_imported, title)
    override val importFailed: String get() = context.getString(R.string.settings_err_import)
    override val importFolderEmpty: String get() = context.getString(R.string.settings_import_folder_empty)
    override fun importedFromFolder(count: Int): String =
        context.resources.getQuantityString(R.plurals.settings_import_folder_count, count, count)
    override val importFolderFailed: String get() = context.getString(R.string.settings_err_import_folder)
    override val resourceDeleted: String get() = context.getString(R.string.settings_resource_deleted)
    override val saveFailed: String get() = context.getString(R.string.settings_err_save)
}

class SettingsViewModel(
    private val preferencesRepository: PlayerPreferencesRepository,
    private val resourceGateway: PlaybackResourceGateway,
    private val messages: SettingsMessages,
) : ViewModel() {
    val preferences = mutableStateOf(PlayerPreferences())
    val resources = mutableStateOf<List<PlaybackResource>>(emptyList())
    val message = mutableStateOf<String?>(null)
    val busy = mutableStateOf(false)
    val loaded = mutableStateOf(false)
    private var pendingUpdates = 0

    init {
        viewModelScope.launch {
            preferencesRepository.preferences.catch { message.value = messages.readSettingsFailed }
                .collect { if (pendingUpdates == 0) preferences.value = it; loaded.value = true }
        }
        viewModelScope.launch {
            resourceGateway.resources.catch { message.value = messages.readResourcesFailed }
                .collect { resources.value = it }
        }
    }

    fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
        if (!loaded.value) return
        // Lifecycle callbacks must see an explicit background/PiP toggle immediately.
        preferences.value = transform(preferences.value)
        pendingUpdates++
        operation {
            try {
                preferencesRepository.update(transform)
            } finally {
                pendingUpdates--
                if (pendingUpdates == 0) preferences.value = preferencesRepository.preferences.first()
            }
        }
    }

    fun importResource(uri: String, kind: PlaybackResourceKind) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                resourceGateway.awaitMaintenance()
                val resource = resourceGateway.import(uri, kind)
                message.value = messages.imported(resource.title)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                message.value = failure.message ?: messages.importFailed
            } finally {
                busy.value = false
            }
        }
    }

    fun importResourceFolder(treeUri: String, kind: PlaybackResourceKind) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                resourceGateway.awaitMaintenance()
                val imported = resourceGateway.importDirectory(treeUri, kind)
                message.value = if (imported.isEmpty()) messages.importFolderEmpty
                else messages.importedFromFolder(imported.size)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                message.value = failure.message ?: messages.importFolderFailed
            } finally {
                busy.value = false
            }
        }
    }

    fun deleteResource(resource: PlaybackResource) = operation {
        resourceGateway.delete(resource.id)
        message.value = messages.resourceDeleted
    }

    fun clearMessage() {
        message.value = null
    }

    private fun operation(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            message.value = failure.message ?: messages.saveFailed
        }
    }
}
