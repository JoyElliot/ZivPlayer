// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.joyelliot.zivplayer.data.media

import io.github.joyelliot.zivplayer.core.model.TrackLanguage
import java.util.Locale

data class SidecarSubtitleCandidate(
    val uri: String,
    val displayName: String,
    val sizeBytes: Long? = null,
)

/** Matches and ranks sibling external subtitle files against a video's display name. */
object SidecarSubtitleMatcher {
    private const val MAX_SUBTITLE_BYTES = 8L * 1024 * 1024
    private const val MAX_RESULTS = 4

    private val formatPriority = mapOf(
        "ass" to 0,
        "ssa" to 1,
        "srt" to 2,
        "vtt" to 3,
        "ttml" to 4,
        "sub" to 5,
    )

    private val delimiters = setOf('.', '_', '-', ' ', '[', '(', '\u3010', '\uFF08')
    private val tokenSeparators = charArrayOf('.', '_', '-', ' ', '[', ']', '(', ')', '\u3010', '\u3011', '\uFF08', '\uFF09')

    private val languageAliases: Map<TrackLanguage, Set<String>> = mapOf(
        TrackLanguage.CHINESE to setOf(
            "zh", "zho", "chi", "chs", "cht", "sc", "tc", "cn", "tw", "hk", "hans", "hant",
            "chinese", "简体", "繁体", "简中", "繁中", "中字", "中文", "双语", "简日", "繁日", "简英", "繁英",
        ),
        TrackLanguage.ENGLISH to setOf("en", "eng", "english", "us", "uk"),
        TrackLanguage.JAPANESE to setOf("ja", "jp", "jpn", "japanese", "日字", "日语", "日文"),
        TrackLanguage.KOREAN to setOf("ko", "kr", "kor", "korean", "韩字", "韩语", "韩文"),
        TrackLanguage.FRENCH to setOf("fr", "fra", "fre", "french"),
        TrackLanguage.GERMAN to setOf("de", "deu", "ger", "german"),
        TrackLanguage.SPANISH to setOf("es", "spa", "spanish"),
        TrackLanguage.RUSSIAN to setOf("ru", "rus", "russian"),
    )

    fun isSubtitleFileName(displayName: String): Boolean {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in formatPriority
    }

    fun match(
        videoDisplayName: String,
        candidates: List<SidecarSubtitleCandidate>,
        preferredLanguage: TrackLanguage = TrackLanguage.MEDIA_DEFAULT,
    ): List<SidecarSubtitleCandidate> {
        val stem = extractStem(videoDisplayName) ?: return emptyList()
        val preferredTokens = languageAliases[preferredLanguage].orEmpty()

        data class Ranked(
            val candidate: SidecarSubtitleCandidate,
            val preferredRank: Int,
            val exactRank: Int,
            val formatRank: Int,
        )

        val matched = candidates.mapNotNull { candidate ->
            if (candidate.sizeBytes != null && (candidate.sizeBytes <= 0L || candidate.sizeBytes > MAX_SUBTITLE_BYTES)) {
                return@mapNotNull null
            }
            val dot = candidate.displayName.lastIndexOf('.')
            if (dot <= 0 || dot == candidate.displayName.lastIndex) return@mapNotNull null
            val ext = candidate.displayName.substring(dot + 1).lowercase(Locale.ROOT)
            val formatRank = formatPriority[ext] ?: return@mapNotNull null
            val base = candidate.displayName.substring(0, dot)
            val isExact = base.equals(stem, ignoreCase = true)
            val isPrefixed = !isExact &&
                base.length > stem.length &&
                base.startsWith(stem, ignoreCase = true) &&
                base[stem.length] in delimiters
            if (!isExact && !isPrefixed) return@mapNotNull null

            val suffix = if (isPrefixed) base.substring(stem.length) else ""
            val languageMatched = preferredTokens.isNotEmpty() && matchesLanguage(suffix, preferredTokens)
            Ranked(
                candidate = candidate,
                preferredRank = if (preferredTokens.isEmpty() || languageMatched) 0 else 1,
                exactRank = if (isExact) 0 else 1,
                formatRank = formatRank,
            )
        }

        return matched
            .sortedWith(
                compareBy<Ranked> { it.preferredRank }
                    .thenBy { it.exactRank }
                    .thenBy { it.formatRank }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.candidate.displayName },
            )
            .take(MAX_RESULTS)
            .map { it.candidate }
    }

    internal fun extractStem(fileName: String): String? {
        val trimmed = fileName.trim()
        val dot = trimmed.lastIndexOf('.')
        if (dot <= 0) return null
        return trimmed.substring(0, dot).takeIf { it.isNotBlank() }
    }

    private fun matchesLanguage(suffix: String, aliases: Set<String>): Boolean {
        if (suffix.isBlank()) return false
        val tokens = suffix.split(*tokenSeparators)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
        return tokens.any { token -> token in aliases }
    }
}
