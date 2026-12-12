// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import io.github.joyelliot.zivplayer.core.model.TrackLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidecarSubtitleMatcherTest {
    @Test
    fun matchesExactAndDelimitedLanguageSuffixesOnly() {
        val candidates = listOf(
            SidecarSubtitleCandidate("file:///ep01.ass", "ep01.ass", 1024L),
            SidecarSubtitleCandidate("file:///ep01.zh.srt", "ep01.zh.srt", 1024L),
            SidecarSubtitleCandidate("file:///ep01 [Chinese].ass", "ep01 [Chinese].ass", 2048L),
            SidecarSubtitleCandidate("file:///ep010.ass", "ep010.ass", 1024L), // Must NOT match!
            SidecarSubtitleCandidate("file:///other.ass", "other.ass", 1024L),
            SidecarSubtitleCandidate("file:///ep01.nfo", "ep01.nfo", 512L),
            SidecarSubtitleCandidate("file:///ep01.empty.srt", "ep01.empty.srt", 0L),
        )

        val matched = SidecarSubtitleMatcher.match("ep01.mkv", candidates, TrackLanguage.MEDIA_DEFAULT)

        assertEquals(
            listOf("ep01.ass", "ep01 [Chinese].ass", "ep01.zh.srt"),
            matched.map { it.displayName },
        )
    }

    @Test
    fun preferredSubtitleLanguagePrioritizesMatchingLanguageOverExactFallback() {
        val candidates = listOf(
            SidecarSubtitleCandidate("file:///movie.en.ass", "Movie.en.ass", 1024L),
            SidecarSubtitleCandidate("file:///movie.chs.srt", "Movie.chs.srt", 1024L),
            SidecarSubtitleCandidate("file:///movie.ass", "Movie.ass", 1024L),
            SidecarSubtitleCandidate("file:///movie.sc.ass", "Movie.sc.ass", 1024L),
        )

        val matched = SidecarSubtitleMatcher.match("Movie.mkv", candidates, TrackLanguage.CHINESE)

        assertEquals("Movie.sc.ass", matched.first().displayName)
        assertEquals(listOf("Movie.sc.ass", "Movie.chs.srt", "Movie.ass", "Movie.en.ass"), matched.map { it.displayName })
    }

    @Test
    fun prefersAssOverSrtAndVttForEquivalentMatches() {
        val candidates = listOf(
            SidecarSubtitleCandidate("file:///film.vtt", "Film.vtt", 500L),
            SidecarSubtitleCandidate("file:///film.srt", "Film.srt", 500L),
            SidecarSubtitleCandidate("file:///film.ass", "Film.ass", 500L),
            SidecarSubtitleCandidate("file:///film.ssa", "Film.ssa", 500L),
        )

        val matched = SidecarSubtitleMatcher.match("Film.mp4", candidates, TrackLanguage.MEDIA_DEFAULT)

        assertEquals(listOf("Film.ass", "Film.ssa", "Film.srt", "Film.vtt"), matched.map { it.displayName })
    }

    @Test
    fun derivesSafParentDocumentIdAndPrimaryTreeContainment() {
        assertEquals("primary:Movies/Anime", deriveSafParentDocumentId("primary:Movies", "primary:Movies/Anime/ep01.mkv"))
        assertEquals("primary:Movies", deriveSafParentDocumentId("primary:Movies", "primary:Movies/ep01.mkv"))
        assertEquals("primary:", deriveSafParentDocumentId("primary:", "primary:ep01.mkv"))
        assertEquals(null, deriveSafParentDocumentId("primary:Movies", "primary:Movies"))
        assertEquals(null, deriveSafParentDocumentId("primary:Movies", "primary:Download/ep01.mkv"))

        assertTrue(primaryTreeCoversDocument("primary:Movies", "primary:Movies"))
        assertTrue(primaryTreeCoversDocument("primary:Movies", "primary:Movies/Anime"))
        assertTrue(primaryTreeCoversDocument("primary:", "primary:Movies/Anime"))
        assertFalse(primaryTreeCoversDocument("primary:Movies", "primary:Movies2"))
        assertFalse(primaryTreeCoversDocument("1234-5678:Movies", "primary:Movies"))
    }

    @Test
    fun recognizesSupportedFontFileNamesAndSiblingFontDirectories() {
        assertTrue(isSupportedFontFileName("NotoSansSC.ttf"))
        assertTrue(isSupportedFontFileName("SourceHan.OTF"))
        assertTrue(isSupportedFontFileName("MingLiU.ttc"))
        assertTrue(isSupportedFontFileName("web.woff2"))
        assertFalse(isSupportedFontFileName("readme.txt"))
        assertFalse(isSupportedFontFileName("video.mkv"))

        assertTrue(isFontsDirectoryName("fonts"))
        assertTrue(isFontsDirectoryName("Fonts"))
        assertTrue(isFontsDirectoryName("font"))
        assertFalse(isFontsDirectoryName("subtitles"))
    }
}
