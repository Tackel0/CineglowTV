package com.betterflix.tv.data

import java.util.Locale

data class EpisodeInfo(
    val seriesTitle: String,
    val season: Int,
    val episode: Int,
    val nextEpisodeLabel: String
)

/**
 * Parses season & episode numbers from titles or URLs (e.g. S01E03, 1x03, Staffel 1 Folge 3,
 * episode-4, ep04) and computes the next episode label & predicted next stream/page URL.
 */
object EpisodeParser {

    private val seasonEpisodePatterns = listOf(
        // S01E03, S1 E3, s02.e10, S01-E04
        Regex("""(?i)\bS(\d{1,2})[\s._-]*E(\d{1,3})\b"""),
        // 1x03, 2x12
        Regex("""(?i)\b(\d{1,2})x(\d{1,3})\b"""),
        // Staffel 1 Folge 3 / Season 2 Episode 5
        Regex("""(?i)(?:staffel|season)\s*(\d{1,2})\s*[,:\-–|/]*\s*(?:folge|episode|ep\.?)\s*(\d{1,3})""")
    )

    private val episodeOnlyPatterns = listOf(
        Regex("""(?i)\b(?:folge|episode|ep)[\s._-]*(\d{1,3})\b"""),
        Regex("""(?i)[/_-]e(\d{1,3})(?:[/_.\-?]|$)""")
    )

    fun parse(title: String, url: String = ""): EpisodeInfo? {
        val combined = "$title $url"
        for (regex in seasonEpisodePatterns) {
            val match = regex.find(combined)
            if (match != null) {
                val season = match.groupValues[1].toIntOrNull() ?: continue
                val episode = match.groupValues[2].toIntOrNull() ?: continue
                val nextEp = episode + 1
                val cleanTitle = cleanSeriesName(title, match.value)
                return EpisodeInfo(
                    seriesTitle = cleanTitle,
                    season = season,
                    episode = episode,
                    nextEpisodeLabel = formatTag(season, nextEp)
                )
            }
        }

        for (regex in episodeOnlyPatterns) {
            val match = regex.find(combined)
            if (match != null) {
                val episode = match.groupValues[1].toIntOrNull() ?: continue
                val nextEp = episode + 1
                val cleanTitle = cleanSeriesName(title, match.value)
                return EpisodeInfo(
                    seriesTitle = cleanTitle,
                    season = 1,
                    episode = episode,
                    nextEpisodeLabel = formatTag(1, nextEp)
                )
            }
        }

        return null
    }

    /**
     * Attempts to increment the episode number in a URL (e.g. S01E03 -> S01E04, episode-3 -> episode-4)
     * while preserving zero-padding.
     */
    fun predictNextUrl(url: String): String? {
        if (url.isBlank()) return null

        val sxeRegex = Regex("""(?i)(S\d{1,2}[\s._-]*E)(\d{1,3})""")
        sxeRegex.find(url)?.let { m ->
            val numStr = m.groupValues[2]
            val nextNum = (numStr.toIntOrNull() ?: return null) + 1
            val padded = nextNum.toString().padStart(numStr.length, '0')
            return url.replaceRange(m.range, m.groupValues[1] + padded)
        }

        val xRegex = Regex("""(?i)(\b\d{1,2}x)(\d{1,3})\b""")
        xRegex.find(url)?.let { m ->
            val numStr = m.groupValues[2]
            val nextNum = (numStr.toIntOrNull() ?: return null) + 1
            val padded = nextNum.toString().padStart(numStr.length, '0')
            return url.replaceRange(m.range, m.groupValues[1] + padded)
        }

        val epRegex = Regex("""(?i)((?:episode|folge|ep)[/_.\-]*)(\d{1,3})""")
        epRegex.find(url)?.let { m ->
            val numStr = m.groupValues[2]
            val nextNum = (numStr.toIntOrNull() ?: return null) + 1
            val padded = nextNum.toString().padStart(numStr.length, '0')
            return url.replaceRange(m.range, m.groupValues[1] + padded)
        }

        return null
    }

    fun formatTag(season: Int, episode: Int): String =
        String.format(Locale.US, "S%02dE%02d", season, episode)

    private fun cleanSeriesName(title: String, matchedToken: String): String {
        val stripped = title.replace(matchedToken, "", ignoreCase = true)
            .replace(Regex("""[\s\-–|:]+$"""), "")
            .trim()
        return stripped.ifBlank { title.ifBlank { "Serie" } }
    }
}
