// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer

import android.app.Application
import android.net.Uri
import io.github.joyelliot.zivplayer.core.media.MediaPlaybackPreferencesRepository
import io.github.joyelliot.zivplayer.core.media.PlayerPreferencesRepository
import io.github.joyelliot.zivplayer.core.media.RecentMediaRepository
import io.github.joyelliot.zivplayer.core.model.PlaybackOptions
import io.github.joyelliot.zivplayer.core.model.PlaybackResourceId
import io.github.joyelliot.zivplayer.core.model.TrackLanguage
import io.github.joyelliot.zivplayer.data.media.DiagnosticsExporter
import io.github.joyelliot.zivplayer.data.media.DocumentTreeLibrary
import io.github.joyelliot.zivplayer.data.media.MediaDocumentRegistrar
import io.github.joyelliot.zivplayer.data.media.MediaRepositories
import io.github.joyelliot.zivplayer.platform.playback.DiscoveredFont
import io.github.joyelliot.zivplayer.platform.playback.DiscoveredSubtitle
import io.github.joyelliot.zivplayer.platform.playback.ManagedSubtitleResource
import io.github.joyelliot.zivplayer.platform.playback.PlaybackHistoryProvider
import io.github.joyelliot.zivplayer.platform.playback.PlaybackResourceLocations

class ZivPlayerApplication : Application(), AppContainerProvider, PlaybackHistoryProvider {
    override val appContainer: AppContainer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DefaultAppContainer(this)
    }

    val mediaRepositories: MediaRepositories get() = appContainer.mediaRepositories
    val playerPreferences: PlayerPreferencesRepository get() = appContainer.playerPreferences
    val documentTreeLibrary: DocumentTreeLibrary get() = appContainer.documentTreeLibrary
    val diagnosticsExporter: DiagnosticsExporter get() = appContainer.diagnosticsExporter
    val mediaDocumentRegistrar: MediaDocumentRegistrar get() = appContainer.mediaDocumentRegistrar

    override val recentMediaRepository: RecentMediaRepository get() = appContainer.recentMediaRepository
    override val playerPreferencesRepository: PlayerPreferencesRepository get() = appContainer.playerPreferences
    override val mediaPlaybackPreferencesRepository: MediaPlaybackPreferencesRepository
        get() = appContainer.mediaPlaybackPreferencesRepository

    override fun onCreate() {
        super.onCreate()
        appContainer.startMaintenance()
    }

    suspend fun awaitResourceMaintenance() = appContainer.awaitResourceMaintenance()

    suspend fun deletePlaybackResource(id: PlaybackResourceId) = appContainer.deletePlaybackResource(id)

    override suspend fun resolvePlaybackResources(options: PlaybackOptions): PlaybackResourceLocations =
        appContainer.resolvePlaybackResources(options)

    override suspend fun importSubtitleResource(uri: Uri): ManagedSubtitleResource =
        appContainer.importSubtitleResource(uri)

    override suspend fun findSubtitleResource(id: PlaybackResourceId): ManagedSubtitleResource? =
        appContainer.findSubtitleResource(id)

    override suspend fun discoverSidecarSubtitles(
        mediaUri: Uri,
        mediaTitle: String?,
        preferredLanguage: TrackLanguage,
    ): List<DiscoveredSubtitle> = appContainer.discoverSidecarSubtitles(mediaUri, mediaTitle, preferredLanguage)

    override suspend fun discoverSiblingFonts(mediaUri: Uri): List<DiscoveredFont> =
        appContainer.discoverSiblingFonts(mediaUri)
}
