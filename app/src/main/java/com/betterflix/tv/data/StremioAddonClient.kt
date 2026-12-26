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
 * Stremio-protocol HTTP Addon & Public Metadata (Cinemeta) client + built-in Open Cinema 4K demos.
 * Provides real CloudStream-style catalogs, HD posters/backdrops, Seasons, Episodes & Stream Sources.
 */
object StremioAddonClient {

    const val BUILT_IN_ADDON_ID = "builtin.open.cinema"
    const val CINEMETA_ADDON_ID = "com.linvo.cinemeta"
    const val CINEMETA_BASE = "https://v3-cinemeta.strem.io"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun builtInAddon(): InstalledAddon = InstalledAddon(
        id = BUILT_IN_ADDON_ID,
        name = "Open Cinema 4K & Player-Demos",
        manifestUrl = "builtin://open-cinema/manifest.json",
        baseUrl = "builtin://open-cinema",
        description = "Sofort abspielbare Open-Movies & Multi-Audio/Untertitel-Demo-Serien zum Testen von 4K/Atmos & Nächster Folge.",
        enabled = true,
        priority = 0,
        isBuiltIn = true
    )

    suspend fun fetchPopularSeries(): List<CatalogItem> = withContext(Dispatchers.IO) {
        fetchCinemetaCatalog("series", "top", "")
    }

    suspend fun fetchPopularMovies(): List<CatalogItem> = withContext(Dispatchers.IO) {
        fetchCinemetaCatalog("movie", "top", "")
    }

    private fun fetchCinemetaCatalog(type: String, catalogId: String, query: String): List<CatalogItem> {
        return try {
            val url = if (query.isNotBlank()) {
                "$CINEMETA_BASE/catalog/$type/$catalogId/search=${URLEncoder.encode(query, "UTF-8")}.json"
            } else {
                "$CINEMETA_BASE/catalog/$type/$catalogId.json"
            }
            val resp = httpGet(url) ?: return emptyList()
            val metas = JSONObject(resp).optJSONArray("metas") ?: return emptyList()
            val result = mutableListOf<CatalogItem>()
            for (i in 0 until minOf(metas.length(), 28)) {
                val m = metas.optJSONObject(i) ?: continue
                val id = m.optString("id")
                val name = m.optString("name")
                if (id.isBlank() || name.isBlank()) continue
                val poster = m.optString("poster", "").ifBlank {
                    "https://images.metahub.space/poster/medium/$id/img"
                }
                val backdrop = m.optString("background", "").ifBlank {
                    "https://images.metahub.space/background/medium/$id/img"
                }
                result.add(
                    CatalogItem(
                        id = id,
                        type = m.optString("type", type),
                        title = name,
                        posterUrl = poster,
                        backdropUrl = backdrop,
                        description = m.optString("description", ""),
                        year = m.optString("releaseInfo", ""),
                        rating = m.optString("imdbRating", ""),
                        addonId = CINEMETA_ADDON_ID,
                        addonBaseUrl = CINEMETA_BASE
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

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

        // 1. Always search public Cinemeta metadata catalog (Movies & Series) when user searches
        if (q.isNotBlank()) {
            results.addAll(fetchCinemetaCatalog("series", "top", q))
            results.addAll(fetchCinemetaCatalog("movie", "top", q))
        }

        // 2. Search built-in Open Cinema demos + all user-installed HTTP addons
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
            val metaBase = item.addonBaseUrl.ifBlank { CINEMETA_BASE }
            try {
                val url = "$metaBase/meta/${item.type}/${URLEncoder.encode(item.id, "UTF-8")}.json"
                val resp = httpGet(url) ?: return@withContext item to emptyList()
                val meta = JSONObject(resp).optJSONObject("meta") ?: return@withContext item to emptyList()
                val enriched = item.copy(
                    title = meta.optString("name", item.title).ifBlank { item.title },
                    description = meta.optString("description", item.description),
                    backdropUrl = meta.optString("background", item.backdropUrl).ifBlank { item.backdropUrl },
                    posterUrl = meta.optString("poster", item.posterUrl).ifBlank { item.posterUrl },
                    year = meta.optString("releaseInfo", item.year),
                    rating = meta.optString("imdbRating", item.rating)
                )
                val videos = meta.optJSONArray("videos") ?: JSONArray()
                val eps = mutableListOf<AddonEpisode>()
                for (i in 0 until videos.length()) {
                    val v = videos.optJSONObject(i) ?: continue
                    val epId = v.optString("id")
                    if (epId.isBlank()) continue
                    val seasonNum = v.optInt("season", 1)
                    val epNum = v.optInt("episode", v.optInt("number", i + 1))
                    // Cinemeta uses "name", other addons use "title"
                    val epTitle = v.optString("name")
                        .ifBlank { v.optString("title") }
                        .ifBlank { "Folge $epNum" }
                    eps.add(
                        AddonEpisode(
                            id = epId,
                            title = epTitle,
                            season = seasonNum,
                            episode = epNum,
                            overview = v.optString("overview", v.optString("description", "")),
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
            .header("User-Agent", "CineglowTV/2.1")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    fun builtInCatalog(): List<CatalogItem> = listOf(
        CatalogItem(
            id = "builtin:open-series",
            type = "series",
            title = "Blender Open Cinema Anthology",
            posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2012/09/01_thom_celia_bridge.jpg",
            description = "Offizielle Creative-Commons Demo-Serie mit 2 Staffeln & sofort abspielbaren HD-Quellen zum Testen von Staffel-Tabs, Episoden-Karten, Quellen-Auswahl und Nächste-Folge-Countdown.",
            year = "2024",
            rating = "HD • 2 Staffeln",
            addonId = BUILT_IN_ADDON_ID
        ),
        CatalogItem(
            id = "builtin:tears",
            type = "movie",
            title = "Tears of Steel (Open Movie)",
            posterUrl = "https://mango.blender.org/wp-content/uploads/2012/09/01_thom_celia_bridge.jpg",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2012/09/01_thom_celia_bridge.jpg",
            description = "Blender Foundation Sci-Fi Open Movie — sofort abspielbar im nativen Media3 Player mit Audio-Boost, Zoom, Geschwindigkeit & Resume.",
            year = "2012",
            rating = "1080p",
            addonId = BUILT_IN_ADDON_ID
        ),
        CatalogItem(
            id = "builtin:bipbop",
            type = "movie",
            title = "Multi-Audio & Untertitel HLS Demo",
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/06/sintel_trailer_1080p.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/06/sintel_trailer_1080p.jpg",
            description = "Offizieller Apple fMP4 HLS-Teststream mit 3 Tonspuren & 2 Untertitelspuren zum Testen von Audio-, Untertitel- & Qualitätsauswahl.",
            year = "Demo",
            rating = "HLS",
            addonId = BUILT_IN_ADDON_ID
        )
    )

    private fun builtInEpisodesFor(id: String): List<AddonEpisode> = when (id) {
        "builtin:open-series" -> listOf(
            AddonEpisode(
                "builtin:open-series:1:1",
                "Big Buck Bunny",
                1,
                1,
                "Staffel 1 Folge 1 — Klassischer Blender Open Movie in Full HD.",
                "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217"
            ),
            AddonEpisode(
                "builtin:open-series:1:2",
                "Tears of Steel",
                1,
                2,
                "Staffel 1 Folge 2 — Sci-Fi Live-Action & VFX Open Movie.",
                "https://mango.blender.org/wp-content/uploads/2012/09/01_thom_celia_bridge.jpg"
            ),
            AddonEpisode(
                "builtin:open-series:2:1",
                "Sintel",
                2,
                1,
                "Staffel 2 Folge 1 — Fantasy Open Movie von Blender Studio.",
                "https://durian.blender.org/wp-content/uploads/2010/06/sintel_trailer_1080p.jpg"
            ),
            AddonEpisode(
                "builtin:open-series:2:2",
                "Multi-Audio & Untertitel Test",
                2,
                2,
                "Staffel 2 Folge 2 — HLS Stream mit 3 Audio-Spuren und 2 Untertitel-Spuren.",
                "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217"
            )
        )
        else -> emptyList()
    }

    private fun builtInStreamsFor(mediaId: String): List<AddonStreamOption> = when (mediaId) {
        "builtin:bipbop", "builtin:open-series:2:2" -> listOf(
            AddonStreamOption(
                title = "Master HLS • Multi-Audio (3 Tonspuren) & Untertitel (2)",
                url = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
                addonName = "Open Cinema",
                qualityLabel = "HLS • Multi-Audio",
                mimeType = "application/x-mpegURL"
            )
        )
        "builtin:tears", "builtin:open-series:1:2" -> listOf(
            AddonStreamOption(
                title = "Tears of Steel • Full HD Direct MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        "builtin:open-series:1:1" -> listOf(
            AddonStreamOption(
                title = "Big Buck Bunny • Full HD Direct MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        "builtin:open-series:2:1" -> listOf(
            AddonStreamOption(
                title = "Sintel • Full HD Direct MP4",
                url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                addonName = "Open Cinema",
                qualityLabel = "1080p • MP4",
                mimeType = "video/mp4"
            )
        )
        else -> emptyList()
    }
}
