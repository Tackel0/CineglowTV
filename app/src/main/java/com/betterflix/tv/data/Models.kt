package com.betterflix.tv.data

import java.util.UUID

enum class VideoQualityPreference(val label: String, val maxWidth: Int, val maxHeight: Int) {
    MAX_4K("Maximum (4K / UHD)", Int.MAX_VALUE, Int.MAX_VALUE),
    HD_1080("Full HD (1080p)", 1920, 1080),
    HD_720("HD (720p)", 1280, 720)
}

enum class PlayerResizeMode(val label: String) {
    FIT("Anpassen (Original)"),
    ZOOM("Zoom (Vollbild)"),
    FILL("Strecken")
}

enum class SubtitleTheme(val label: String) {
    CLASSIC_WHITE("Weiß + Schatten"),
    CINEMA_YELLOW("Gelb (Kino)"),
    HIGH_CONTRAST("Schwarz hinterlegt")
}

enum class LibraryStatus(val label: String) {
    WATCHING("Am Schauen"),
    PLAN_TO_WATCH("Merkliste"),
    COMPLETED("Gesehen")
}

data class LibraryItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val posterUrl: String = "",
    val type: String = "series", // "movie", "series", "website"
    val status: LibraryStatus = LibraryStatus.PLAN_TO_WATCH,
    val isDirectStream: Boolean = false,
    val addonId: String = "",
    val mediaId: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

data class InstalledAddon(
    val id: String,
    val name: String,
    val manifestUrl: String,
    val baseUrl: String,
    val description: String = "",
    val enabled: Boolean = true,
    val priority: Int = 0,
    val isBuiltIn: Boolean = false
)

data class CatalogItem(
    val id: String,
    val type: String, // "movie" or "series"
    val title: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val description: String = "",
    val year: String = "",
    val rating: String = "",
    val addonId: String = "",
    val addonBaseUrl: String = ""
)

data class AddonEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val overview: String = "",
    val thumbnailUrl: String = ""
)

data class AddonStreamOption(
    val title: String,
    val url: String,
    val addonName: String = "",
    val qualityLabel: String = "",
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String = "",
    val subtitles: List<DetectedSubtitle> = emptyList()
)

data class StreamingSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val category: String = "Streaming",
    val priority: Int = 0,
    val preferredLanguage: String = "",
    val isDirectStream: Boolean = false,
    val subtitleUrl: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

data class WatchProgress(
    val id: String,
    val title: String,
    val streamUrl: String,
    val sourcePageUrl: String = "",
    val mimeType: String = "",
    val headers: Map<String, String> = emptyMap(),
    val subtitleUrls: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val seriesTitle: String = "",
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val nextEpisodeUrl: String? = null,
    val nextEpisodeTitle: String? = null,
    val nextEpisodeIsPage: Boolean = false,
    val lastWatchedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val remainingMinutes: Int
        get() = if (durationMs > positionMs) ((durationMs - positionMs) / 60_000L).toInt().coerceAtLeast(1) else 0

    val isSeries: Boolean
        get() = seasonNumber != null && episodeNumber != null

    val episodeTag: String
        get() = if (seasonNumber != null && episodeNumber != null) {
            EpisodeParser.formatTag(seasonNumber, episodeNumber)
        } else {
            ""
        }

    val hasNextEpisodeAction: Boolean
        get() = !nextEpisodeUrl.isNullOrBlank() || (isSeries && sourcePageUrl.isNotBlank())
}

data class DetectedStream(
    val url: String,
    val mimeType: String = "",
    val title: String = "",
    val headers: Map<String, String> = emptyMap(),
    val qualityHint: String = "",
    val detectedAt: Long = System.currentTimeMillis()
)

data class DetectedSubtitle(
    val url: String,
    val label: String = "Untertitel",
    val language: String = "und",
    val mimeType: String = "text/vtt"
)

data class AppSettings(
    val preferredAudioLang: String = "de",
    val secondaryAudioLang: String = "en",
    val preferredSubtitleLang: String = "de",
    val forcedSubtitlesOnly: Boolean = false,
    val subtitleScale: Float = 1.15f,
    val subtitleTheme: SubtitleTheme = SubtitleTheme.CLASSIC_WHITE,
    val maxQuality: VideoQualityPreference = VideoQualityPreference.MAX_4K,
    val resizeMode: PlayerResizeMode = PlayerResizeMode.FIT,
    val audioBoostDb: Int = 0, // 0..15 dB LoudnessEnhancer boost
    val skipIntroSeconds: Int = 85,
    val dolbyAtmosPassthrough: Boolean = true,
    val adblockEnabled: Boolean = true,
    val blockPopups: Boolean = true,
    val autoLaunchNativePlayer: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val desktopUserAgent: Boolean = true,
    val uBlockInstalled: Boolean = false
)

sealed class RemoteCommand {
    data class OpenBrowser(val url: String, val title: String = "") : RemoteCommand()
    data class PlayStream(
        val url: String,
        val title: String = "Stream",
        val sourcePageUrl: String = "",
        val mimeType: String = "",
        val subtitleUrl: String? = null,
        val headers: Map<String, String> = emptyMap(),
        val resumePositionMs: Long = 0L
    ) : RemoteCommand()
}

object LanguageOptions {
    val audioLanguages = listOf(
        "de" to "Deutsch",
        "en" to "Englisch",
        "tr" to "Türkisch",
        "fr" to "Französisch",
        "es" to "Spanisch",
        "it" to "Italienisch",
        "ja" to "Japanisch",
        "und" to "Original / Standard"
    )

    val subtitleLanguages = listOf(
        "off" to "Aus",
        "de" to "Deutsch",
        "en" to "Englisch",
        "tr" to "Türkisch",
        "fr" to "Französisch",
        "es" to "Spanisch",
        "it" to "Italienisch",
        "ja" to "Japanisch"
    )

    fun labelFor(code: String): String {
        return (audioLanguages + subtitleLanguages).firstOrNull { it.first.equals(code, ignoreCase = true) }?.second
            ?: code.uppercase()
    }
}
