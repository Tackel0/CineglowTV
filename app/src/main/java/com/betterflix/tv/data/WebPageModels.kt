package com.betterflix.tv.data

/**
 * Generic item extracted from the active website for native Fire TV / Tablet browsing
 * (search results, series/movie cards, episode links, or stream hoster/server buttons).
 */
data class WebSearchItem(
    val title: String,
    val url: String,
    val imageUrl: String = "",
    val subtitle: String = ""
)

data class WebEpisodeItem(
    val label: String,
    val url: String,
    val season: Int? = null,
    val episode: Int? = null,
    val isActive: Boolean = false
)

data class WebServerOption(
    val id: String,
    val label: String,
    val languageHint: String = "",
    val targetUrl: String = "",
    val isActive: Boolean = false
)
