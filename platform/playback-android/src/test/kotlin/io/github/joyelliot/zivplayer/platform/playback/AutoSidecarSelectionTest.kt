// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.platform.playback

import io.github.joyelliot.zivplayer.core.media.MediaPlaybackPreferences
import io.github.joyelliot.zivplayer.core.media.SavedSubtitle
import io.github.joyelliot.zivplayer.core.media.SavedTrackSelection
import io.github.joyelliot.zivplayer.core.model.PlaybackResourceId
import io.github.joyelliot.zivplayer.core.model.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoSidecarSelectionTest {
    private val discovered = listOf(
        DiscoveredSubtitle("file:///ep01.zh.ass", "ep01.zh.ass"),
        DiscoveredSubtitle("file:///ep01.en.srt", "ep01.en.srt"),
    )

    @Test
    fun selectsTopRankedSidecarWhenNoSavedSubtitlePreferenceExists() {
        val chosen = selectAutoSidecar(MediaPlaybackPreferences(), discovered)
        assertEquals("ep01.zh.ass", chosen?.title)
    }

    @Test
    fun neverOverridesExplicitSubtitlesDisabledOrEmbeddedTrackSelection() {
        assertNull(selectAutoSidecar(MediaPlaybackPreferences(subtitlesDisabled = true), discovered))
        assertNull(
            selectAutoSidecar(
                MediaPlaybackPreferences(
                    subtitle = SavedTrackSelection(TrackKind.SUBTITLE, index = 0, language = "ja", external = false),
                ),
                discovered,
            ),
        )
    }

    @Test
    fun restoresPreviouslySelectedAutoSidecarWithoutDuplicatingSavedResources() {
        val chosen = selectAutoSidecar(
            MediaPlaybackPreferences(
                subtitle = SavedTrackSelection(TrackKind.SUBTITLE, index = 0, label = "ep01.en.srt", external = true),
            ),
            discovered,
        )
        assertEquals("ep01.en.srt", chosen?.title)

        // If already present in saved managed externalSubtitles, do not auto-attach a duplicate.
        val duplicated = selectAutoSidecar(
            MediaPlaybackPreferences(
                subtitle = SavedTrackSelection(TrackKind.SUBTITLE, index = 0, label = "ep01.en.srt", external = true),
                externalSubtitles = listOf(SavedSubtitle(PlaybackResourceId("a".repeat(64)), "ep01.en.srt")),
            ),
            discovered,
        )
        assertNull(duplicated)
    }

    @Test
    fun selectAutoSidecarsMountsAllSiblingTracksWithPrimaryLast() {
        val three = discovered + DiscoveredSubtitle("file:///ep01.ja.ass", "ep01.ja.ass")
        val mounted = selectAutoSidecars(MediaPlaybackPreferences(), three)

        assertEquals(listOf("ep01.en.srt", "ep01.ja.ass", "ep01.zh.ass"), mounted.map { it.title })

        val whenDisabled = selectAutoSidecars(MediaPlaybackPreferences(subtitlesDisabled = true), three)
        assertEquals(listOf("ep01.zh.ass", "ep01.en.srt", "ep01.ja.ass"), whenDisabled.map { it.title })
    }
}
