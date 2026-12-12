// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.joyelliot.zivplayer.core.media.PlaybackResource
import io.github.joyelliot.zivplayer.core.media.PlaybackResourceKind
import io.github.joyelliot.zivplayer.core.model.PlayerPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZivPlayerApplication
    val preferences = mutableStateOf(PlayerPreferences())
    val resources = mutableStateOf<List<PlaybackResource>>(emptyList())
    val message = mutableStateOf<String?>(null)
    val busy = mutableStateOf(false)
    val loaded = mutableStateOf(false)
    private var pendingUpdates = 0

    init {
        viewModelScope.launch {
            app.playerPreferences.preferences.catch { message.value = app.getString(R.string.settings_err_read) }
                .collect { if (pendingUpdates == 0) preferences.value = it; loaded.value = true }
        }
        viewModelScope.launch {
            app.mediaRepositories.resources.resources.catch { message.value = app.getString(R.string.settings_err_read_resources) }
                .collect { resources.value = it }
        }
    }

    fun update(transform: (PlayerPreferences) -> PlayerPreferences) {
        if (!loaded.value) return
        // Lifecycle callbacks must see an explicit background/PiP toggle immediately.
        preferences.value = transform(preferences.value)
        pendingUpdates++
        operation {
            try { app.playerPreferences.update(transform) }
            finally {
                pendingUpdates--
                if (pendingUpdates == 0) preferences.value = app.playerPreferences.preferences.first()
            }
        }
    }

    fun importResource(uri: Uri, kind: PlaybackResourceKind) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                app.awaitResourceMaintenance()
                val resource = app.mediaRepositories.resources.import(uri, kind)
                message.value = app.getString(R.string.settings_imported, resource.title)
            } catch (failure: CancellationException) { throw failure
            } catch (failure: Exception) { message.value = failure.message ?: app.getString(R.string.settings_err_import)
            } finally { busy.value = false }
        }
    }

    fun importResourceFolder(treeUri: Uri, kind: PlaybackResourceKind) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                app.awaitResourceMaintenance()
                val imported = app.mediaRepositories.resources.importDirectory(treeUri, kind)
                message.value = if (imported.isEmpty()) app.getString(R.string.settings_import_folder_empty)
                else app.resources.getQuantityString(R.plurals.settings_import_folder_count, imported.size, imported.size)
            } catch (failure: CancellationException) { throw failure
            } catch (failure: Exception) { message.value = failure.message ?: app.getString(R.string.settings_err_import_folder)
            } finally { busy.value = false }
        }
    }

    fun deleteResource(resource: PlaybackResource) = operation {
        app.deletePlaybackResource(resource.id)
        message.value = app.getString(R.string.settings_resource_deleted)
    }

    fun clearMessage() { message.value = null }

    private fun operation(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (failure: CancellationException) { throw failure
        } catch (failure: Exception) { message.value = failure.message ?: app.getString(R.string.settings_err_save) }
    }
}
