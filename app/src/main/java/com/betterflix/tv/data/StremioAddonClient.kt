package com.betterflix.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Clean Stremio-protocol HTTP Addon client + built-in Open Cinema 4K/Multi-Audio showcase catalog.
 * Allows users to attach any Stremio-compatible addon (manifest.json) via Fire TV or QR Phone Companion.
 */
object StremioAddonClient {

    const val BUILT_IN_ADDON_ID = "builtin.open.cinema"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun builtInAddon(): InstalledAddon = InstalledAddon(
        id = BUILT_IN_ADDON_ID,
        name = "Open Cinema 4K & Test-Katalog",
        manifestUrl = "builtin://open-cinema/manifest.json",
        baseUrl = "builtin://open-cinema",
        description = "Legale 4K / Multi-Audio / Untertitel Demo-Filme & Serien zum sofortigen Testen des Media3 Players.",
        enabled = true,
        priority = 0,
        isBuiltIn = true
    )

    suspend fun fetchAddonManifest(rawManifestUrl: String): InstalledAddon? = withContext(Dispatchers.IO) {
        try {
            val normalized = normalizeManifestUrl(rawManifestUrl)
            val body = httpGet(normalized) ?: return@withContext null
            val json = JSONObject(body)
            val id = json.optString("id").ifBlank { normalized.hashCode().toString() }
            val name = json.optString("name").ifBlank { "HTTP Addon" }
            val desc = json.optString("description", "")
            val base = normalized.substringBefore("/manifest.json").trimEnd('/')
            InstalledAddon(
                id = id,
                name = name,
                manifestUrl = normalized,
                baseUrl = base,
                description = desc,
                enabled = true
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun searchAcrossAddons(
        addons: List<InstalledAddon>,
        query: String
    ): List<CatalogItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val results = mutableListOf<CatalogItem>()
        for (addon in addons.filter { it.enabled }) {
            if (addon.isBuiltIn) {
                val matches = builtInCatalog().filter {
                    q.isBlank() ||
                        it.title.contains(q, ignoreCase = true) ||
                        it.description.contains(q, ignoreCase = true)
                }
                results.addAll(matches)
                continue
            }
            try {
                val manifestStr = httpGet(addon.manifestUrl) ?: continue
                val manifest = JSONObject(manifestStr)
                val catalogs = manifest.optJSONArray("catalogs") ?: continue
                val encodedQ = URLEncoder.encode(q, "UTF-8")
                for (i in 0 until minOf(catalogs.length(), 3)) {
                    val cat = catalogs.optJSONObject(i) ?: continue
                    val type = cat.optString("type", "movie")
                    val catId = cat.optString("id", "top")
                    val url = if (q.isNotBlank()) {
                        "${addon.baseUrl}/catalog/$type/$catId/search=$encodedQ.json"
                    } else {
                        "${addon.baseUrl}/catalog/$type/$catId.json"
                    }
                    val resp = httpGet(url) ?: continue
                    val metas = JSONObject(resp).optJSONArray("metas") ?: continue
                    for (j in 0 until minOf(metas.length(), 16)) {
                        val m = metas.optJSONObject(j) ?: continue
                        val itemId = m.optString("id")
                        val title = m.optString("name")
                        if (itemId.isBlank() || title.isBlank()) continue
                        results.add(
                            CatalogItem(
                                id = itemId,
                                type = m.optString("type", type),
                                title = title,
                                posterUrl = m.optString("poster", ""),
                                backdropUrl = m.optString("background", ""),
                                description = m.optString("description", ""),
                                year = m.optString("releaseInfo", ""),
                                rating = m.optString("imdbRating", ""),
                                addonId = addon.id,
                                addonBaseUrl = addon.baseUrl
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        results.distinctBy { "${it.type}:${it.id}" }
    }

    suspend fun fetchMetaAndEpisodes(item: CatalogItem): Pair<CatalogItem, List<AddonEpisode>> =
        withContext(Dispatchers.IO) {
            if (item.addonId == BUILT_IN_ADDON_ID) {
                return@withContext item to builtInEpisodesFor(item.id)
            }
            try {
                val url = "${item.addonBaseUrl}/meta/${item.type}/${URLEncoder.encode(item.id, "UTF-8")}.json"
                val resp = httpGet(url) ?: return@withContext item to emptyList()
                val meta = JSONObject(resp).optJSONObject("meta") ?: return@withContext item to emptyList()
                val enriched = item.copy(
                    description = meta.optString("description", item.description),
                    backdropUrl = meta.optString("background", item.backdropUrl),
                    posterUrl = meta.optString("poster", item.posterUrl),
                    year = meta.optString("releaseInfo", item.year),
                    rating = meta.optString("imdbRating", item.rating)
                )
                val videos = meta.optJSONArray("videos") ?: JSONArray()
                val eps = mutableListOf<AddonEpisode>()
                for (i in 0 until videos.length()) {
                    val v = videos.optJSONObject(i) ?: continue
                    val epId = v.optString("id")
                    if (epId.isBlank()) continue
                    eps.add(
                        AddonEpisode(
                            id = epId,
                            title = v.optString("title", "Folge ${v.optInt("episode", i + 1)}"),
                            season = v.optInt("season", 1),
                            episode = v.optInt("episode", i + 1),
                            overview = v.optString("overview", ""),
                            thumbnailUrl = v.optString("thumbnail", "")
                        )
                    )
                }
                enriched to eps.sortedWith(compareBy({ it.season }, { it.episode }))
            } catch (_: Exception) {
                item to emptyList()
            }
        }

    suspend fun fetchStreams(
        addons: List<InstalledAddon>,
        type: String,
        mediaId: String,
        preferredLang: String
    ): List<AddonStreamOption> = withContext(Dispatchers.IO) {
        val out = mutableListOf<AddonStreamOption>()
        if (mediaId.startsWith("builtin:")) {
            out.addAll(builtInStreamsFor(mediaId))
        }
        val encId = URLEncoder.encode(mediaId, "UTF-8")
        for (addon in addons.filter { it.enabled && !it.isBuiltIn }) {
            try {
                val resp = httpGet("${addon.baseUrl}/stream/$type/$encId.json") ?: continue
                val streams = JSONObject(resp).optJSONArray("streams") ?: continue
                for (i in 0 until streams.length()) {
                    val s = streams.optJSONObject(i) ?: continue
                    val streamUrl = s.optString("url")
                    if (!streamUrl.startsWith("http")) continue
                    val title = s.optString("title", s.optString("name", "Stream ${i + 1}"))
                    val headers = mutableMapOf<String, String>()
                    val reqHeaders = s.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                    if (reqHeaders != null) {
                        val keys = reqHeaders.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            headers[k] = reqHeaders.optString(k, "")
                        }
                    }
                    val subs = mutableListOf<DetectedSubtitle>()
                    val subArr = s.optJSONArray("subtitles")
                    if (subArr != null) {
                        for (j in 0 until subArr.length()) {
                            val subObj = subArr.optJSONObject(j) ?: continue
                            val subUrl = subObj.optString("url")
                            if (subUrl.startsWith("http")) {
                                subs.add(
                                    DetectedSubtitle(
                                        url = subUrl,
                                        label = subObj.optString("lang", "Untertitel"),
                                        language = subObj.optString("lang", "und")
                                    )
                                )
                            }
                        }
                    }
                    out.add(
                        AddonStreamOption(
                            title = title,
                            url = streamUrl,
                            addonName = addon.name,
                            qualityLabel = inferBadge(title + " " + streamUrl),
                            headers = headers,
                            subtitles = subs
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
        out.sortedByDescending { rankStream(it, preferredLang) }
    }

    fun rankStream(stream: AddonStreamOption, preferredLang: String): Int {
        val text = (stream.title + " " + stream.qualityLabel + " " + stream.url).lowercase()
        var score = 0
        if (text.contains("2160") || text.contains("4k") || text.contains("uhd")) score += 50
        else if (text.contains("1080")) score += 30
        else if (text.contains("720")) score += 15
        if (text.contains("atmos") || text.contains("eac3") || text.contains("ddp") || text.contains("truehd")) score += 35
        if (text.contains("hdr") || text.contains("dv") || text.contains("dolby vision")) score += 20
        if (preferredLang.equals("de", true) && (text.contains("deutsch") || text.contains("german") || text.contains("ger"))) score += 45
        if (preferredLang.equals("en", true) && (text.contains("english") || text.contains("eng"))) score += 45
        return score
    }

    private fun inferBadge(text: String): String {
        val lower = text.lowercase()
        val parts = mutableListOf<String>()
        when {
            lower.contains("2160") || lower.contains("4k") -> parts.add("4K")
            lower.contains("1080") -> parts.add("1080p")
            lower.contains("720") -> parts.add("720p")
        }
        if (lower.contains("atmos")) parts.add("Atmos")
        if (lower.contains("hdr")) parts.add("HDR")
        if (lower.contains("m3u8")) parts.add("HLS")
        return parts.joinToString(" • ").ifBlank { "Stream" }
    }

    private fun normalizeManifestUrl(raw: String): String {
        var url = BetterFlixRepository.normalizeUrl(raw).trimEnd('/')
        if (url.startsWith("stremio://", ignoreCase = true)) {
            url = "https://" + url.removePrefix("stremio://")
        }
        return if (url.endsWith("/manifest.json")) url else "$url/manifest.json"
    }

    private fun httpGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CineglowTV/2.0")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    fun builtInCatalog(): List<CatalogItem> = listOf(
        CatalogItem(
            id = "builtin:bipbop",
            type = "movie",
            title = "Multi-Audio & Untertitel 4K/HLS Demo",
            description = "Offizieller Apple fMP4 HLS-Teststream mit mehreren Tonspuren und Untertiteln zum direkten Prüfen von Audio-, Untertitel- und Qualitätsauswahl im Media3-Player.",
            year = "Demo",
            rating = "HLS",
            addonId = BUILT_IN_ADDON_ID
        ),
        CatalogItem(
            id = "builtin:tears",
            type = "movie",
            title = "Tears of Steel (Open Movie)",
            description = "Blender Foundation Sci-Fi Open Movie in voller Qualität — ideal zum Testen von Seekbar, Audio-Boost, Zoom/Seitenverhältnis und Resume.",
            year = "2012",
            rating = "CC",
            addonId = BUILT_IN_ADDON_ID
        ),
        CatalogItem(
            id = "builtin:open-series",
            type = "series",
            title = "Blender Open Cinema Anthology",
            description = "Demo-Serie mit mehreren Folgen zum Testen der Staffel-/Episodenliste, Weiter-Schauen-Fortschritt und automatischem Nächste-Folge-Countdown.",
            year = "2024",
            rating = "Serie",
            addonId = BUILT_IN_ADDON_ID
        )
    )

    private fun builtInEpisodesFor(id: String): List<AddonEpisode> = when (id) {
        "builtin:open-series" -> listOf(
            AddonEpisode("builtin:open-series:1:1", "S01E01 — Big Buck Bunny", 1, 1, "Open-Movie Episode 1"),
            AddonEpisode("builtin:open-series:1:2", "S01E02 — Tears of Steel", 1, 2, "Open-Movie Episode 2"),
            AddonEpisode("builtin:open-series:1:3", "S01E03 — Sintel", 1, 3, "Open-Movie Episode 3")
        )
        else -> emptyList()
    }

    private fun builtInStreamsFor(mediaId: String): List<AddonStreamOption> = when (mediaId) {
        "builtin:bipbop" -> listOf(
            AddonStreamOption(
                title = "Master HLS • Multi-Audio & Untertitel",
                url = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
                addonName = "Open Cinema",
                qualityLabel = "HLS • Multi-Audio",
                mimeType = "application/x-mpegURL"
            )
        )
        "builtin:tears", "builtin:open-series:1:2" -> listOf(
            AddonStreamOption(
                title = "Tears of Steel • Full HD MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        "builtin:open-series:1:1" -> listOf(
            AddonStreamOption(
                title = "Big Buck Bunny • Full HD MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        "builtin:open-series:1:3" -> listOf(
            AddonStreamOption(
                title = "Sintel • Full HD MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        else -> emptyList()
    }
}
