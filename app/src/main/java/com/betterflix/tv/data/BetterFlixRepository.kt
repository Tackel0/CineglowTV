package com.betterflix.tv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class BetterFlixRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _sources = MutableStateFlow<List<StreamingSource>>(loadSources())
    val sources: StateFlow<List<StreamingSource>> = _sources.asStateFlow()

    private val _addons = MutableStateFlow<List<InstalledAddon>>(loadAddons())
    val addons: StateFlow<List<InstalledAddon>> = _addons.asStateFlow()

    private val _library = MutableStateFlow<List<LibraryItem>>(loadLibrary())
    val library: StateFlow<List<LibraryItem>> = _library.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _recentHistory = MutableStateFlow<List<StreamingSource>>(loadHistory())
    val recentHistory: StateFlow<List<StreamingSource>> = _recentHistory.asStateFlow()

    private val _continueWatching = MutableStateFlow<List<WatchProgress>>(loadWatchProgress())
    val continueWatching: StateFlow<List<WatchProgress>> = _continueWatching.asStateFlow()

    private val _remoteCommands = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = 8)
    val remoteCommands: SharedFlow<RemoteCommand> = _remoteCommands.asSharedFlow()

    fun emitRemoteCommand(command: RemoteCommand) {
        _remoteCommands.tryEmit(command)
    }

    // --- Streaming Website / Direct Stream Sources ---

    fun addSource(
        name: String,
        rawUrl: String,
        category: String = "Streaming",
        preferredLanguage: String = "",
        isDirectStream: Boolean = false,
        subtitleUrl: String? = null
    ): StreamingSource {
        val normalizedUrl = normalizeUrl(rawUrl)
        val trimmedName = name.trim().ifEmpty { extractHostLabel(normalizedUrl) }
        val current = _sources.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.url.equals(normalizedUrl, ignoreCase = true) }

        val source = if (existingIdx >= 0) {
            current[existingIdx].copy(
                name = trimmedName,
                category = category.ifBlank { "Streaming" },
                preferredLanguage = preferredLanguage,
                isDirectStream = isDirectStream || looksLikeDirectStream(normalizedUrl),
                subtitleUrl = subtitleUrl?.takeIf { it.isNotBlank() }
            ).also { current[existingIdx] = it }
        } else {
            StreamingSource(
                name = trimmedName,
                url = normalizedUrl,
                category = category.ifBlank { "Streaming" },
                priority = current.size,
                preferredLanguage = preferredLanguage,
                isDirectStream = isDirectStream || looksLikeDirectStream(normalizedUrl),
                subtitleUrl = subtitleUrl?.takeIf { it.isNotBlank() }
            ).also { current.add(0, it) }
        }

        val reindexed = current.mapIndexed { idx, item -> item.copy(priority = idx) }
        saveSources(reindexed)
        _sources.value = reindexed
        return source
    }

    fun removeSource(id: String) {
        val updated = _sources.value
            .filterNot { it.id == id }
            .mapIndexed { idx, item -> item.copy(priority = idx) }
        saveSources(updated)
        _sources.value = updated
    }

    fun moveSourcePriority(id: String, delta: Int) {
        val list = _sources.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val newIdx = (idx + delta).coerceIn(0, list.lastIndex)
        if (newIdx == idx) return
        val item = list.removeAt(idx)
        list.add(newIdx, item)
        val reindexed = list.mapIndexed { i, src -> src.copy(priority = i) }
        saveSources(reindexed)
        _sources.value = reindexed
    }

    // --- CloudStream-style Library (Merkliste / Am Schauen / Gesehen) ---

    fun toggleLibraryItem(
        title: String,
        url: String,
        posterUrl: String = "",
        type: String = "series",
        status: LibraryStatus = LibraryStatus.PLAN_TO_WATCH,
        isDirectStream: Boolean = false,
        addonId: String = "",
        mediaId: String = ""
    ): Boolean {
        val current = _library.value.toMutableList()
        val existing = current.indexOfFirst {
            (mediaId.isNotBlank() && it.mediaId == mediaId) ||
                (url.isNotBlank() && it.url.equals(url, ignoreCase = true))
        }
        return if (existing >= 0) {
            current.removeAt(existing)
            persistLibrary(current)
            _library.value = current
            false
        } else {
            current.add(
                0,
                LibraryItem(
                    title = title.ifBlank { extractHostLabel(url) },
                    url = url,
                    posterUrl = posterUrl,
                    type = type,
                    status = status,
                    isDirectStream = isDirectStream,
                    addonId = addonId,
                    mediaId = mediaId
                )
            )
            persistLibrary(current)
            _library.value = current
            true
        }
    }

    fun updateLibraryStatus(id: String, status: LibraryStatus) {
        val updated = _library.value.map { if (it.id == id) it.copy(status = status) else it }
        persistLibrary(updated)
        _library.value = updated
    }

    fun removeLibraryItem(id: String) {
        val updated = _library.value.filterNot { it.id == id }
        persistLibrary(updated)
        _library.value = updated
    }

    fun isInLibrary(url: String, mediaId: String = ""): Boolean = _library.value.any {
        (mediaId.isNotBlank() && it.mediaId == mediaId) ||
            (url.isNotBlank() && it.url.equals(url, ignoreCase = true))
    }

    // --- Stremio-protocol HTTP Addons ---

    fun addOrUpdateAddon(addon: InstalledAddon) {
        val list = _addons.value.toMutableList()
        list.removeAll { it.id == addon.id || it.manifestUrl.equals(addon.manifestUrl, ignoreCase = true) }
        list.add(0, addon)
        val reindexed = list.mapIndexed { idx, a -> a.copy(priority = idx) }
        persistAddons(reindexed)
        _addons.value = reindexed
    }

    fun toggleAddonEnabled(id: String) {
        val updated = _addons.value.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        persistAddons(updated)
        _addons.value = updated
    }

    fun removeAddon(id: String) {
        val updated = _addons.value.filterNot { it.id == id && !it.isBuiltIn }
        persistAddons(updated)
        _addons.value = updated
    }

    // --- History & Continue Watching ---

    fun recordVisit(name: String, url: String, isDirectStream: Boolean = false) {
        val normalized = normalizeUrl(url)
        val cleanName = name.ifBlank { extractHostLabel(normalized) }
        val current = _recentHistory.value.toMutableList()
        current.removeAll { it.url.equals(normalized, ignoreCase = true) }
        current.add(
            0,
            StreamingSource(
                name = cleanName,
                url = normalized,
                category = if (isDirectStream) "Stream" else "Verlauf",
                isDirectStream = isDirectStream,
                addedAt = System.currentTimeMillis()
            )
        )
        val trimmed = current.take(16)
        saveHistory(trimmed)
        _recentHistory.value = trimmed
    }

    fun savePlaybackProgress(
        title: String,
        streamUrl: String,
        sourcePageUrl: String,
        mimeType: String = "",
        headers: Map<String, String>,
        subtitleUrls: List<String>,
        positionMs: Long,
        durationMs: Long,
        explicitNextUrl: String? = null,
        explicitNextTitle: String? = null,
        explicitNextIsPage: Boolean = false
    ) {
        if (streamUrl.isBlank()) return
        val epInfo = EpisodeParser.parse(title, sourcePageUrl.ifBlank { streamUrl })
        val seriesKey = if (epInfo != null) {
            "series:${epInfo.seriesTitle.lowercase()}"
        } else {
            "item:${(sourcePageUrl.ifBlank { streamUrl }).lowercase()}"
        }

        val predictedNextStream = explicitNextUrl?.takeIf { it.isNotBlank() }
            ?: EpisodeParser.predictNextUrl(sourcePageUrl)?.takeIf { it != sourcePageUrl }
            ?: EpisodeParser.predictNextUrl(streamUrl)?.takeIf { it != streamUrl }

        val nextIsPage = when {
            !explicitNextUrl.isNullOrBlank() -> explicitNextIsPage
            !predictedNextStream.isNullOrBlank() -> !looksLikeDirectStream(predictedNextStream)
            else -> sourcePageUrl.isNotBlank()
        }

        val nextTitle = explicitNextTitle?.takeIf { it.isNotBlank() }
            ?: epInfo?.let { "${it.seriesTitle} ${it.nextEpisodeLabel}" }

        val entry = WatchProgress(
            id = seriesKey,
            title = title.ifBlank { extractHostLabel(sourcePageUrl.ifBlank { streamUrl }) },
            streamUrl = streamUrl,
            sourcePageUrl = sourcePageUrl,
            mimeType = mimeType,
            headers = headers,
            subtitleUrls = subtitleUrls,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            seriesTitle = epInfo?.seriesTitle ?: "",
            seasonNumber = epInfo?.season,
            episodeNumber = epInfo?.episode,
            nextEpisodeUrl = predictedNextStream ?: sourcePageUrl.takeIf { it.isNotBlank() && epInfo != null },
            nextEpisodeTitle = nextTitle,
            nextEpisodeIsPage = nextIsPage,
            lastWatchedAt = System.currentTimeMillis()
        )

        val current = _continueWatching.value.toMutableList()
        current.removeAll { it.id == entry.id || it.streamUrl.equals(streamUrl, ignoreCase = true) }
        current.add(0, entry)
        val trimmed = current.take(20)
        persistWatchProgress(trimmed)
        _continueWatching.value = trimmed
    }

    fun removeWatchProgress(id: String) {
        val updated = _continueWatching.value.filterNot { it.id == id }
        persistWatchProgress(updated)
        _continueWatching.value = updated
    }

    fun findResumePosition(streamUrl: String): Long {
        val found = _continueWatching.value.firstOrNull { it.streamUrl.equals(streamUrl, ignoreCase = true) }
            ?: return 0L
        return if (found.durationMs > 0L && found.progressFraction > 0.95f) 0L else found.positionMs
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        saveSettings(updated)
        _settings.value = updated
    }

    // --- Persistence helpers ---

    private fun loadSources(): List<StreamingSource> {
        val json = prefs.getString(KEY_SOURCES, null)
        if (json.isNullOrBlank()) {
            val defaults = defaultStarterSources()
            saveSources(defaults)
            return defaults
        }
        return parseSourceArray(json)
    }

    private fun saveSources(sources: List<StreamingSource>) {
        prefs.edit().putString(KEY_SOURCES, serializeSourceArray(sources)).apply()
    }

    private fun loadAddons(): List<InstalledAddon> {
        val json = prefs.getString(KEY_ADDONS, null)
        val parsed = if (json.isNullOrBlank()) mutableListOf() else parseAddons(json).toMutableList()
        if (parsed.none { it.id == StremioAddonClient.BUILT_IN_ADDON_ID }) {
            parsed.add(StremioAddonClient.builtInAddon())
        }
        return parsed.sortedBy { it.priority }
    }

    private fun persistAddons(list: List<InstalledAddon>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("name", a.name)
                    put("manifestUrl", a.manifestUrl)
                    put("baseUrl", a.baseUrl)
                    put("description", a.description)
                    put("enabled", a.enabled)
                    put("priority", a.priority)
                    put("isBuiltIn", a.isBuiltIn)
                }
            )
        }
        prefs.edit().putString(KEY_ADDONS, arr.toString()).apply()
    }

    private fun parseAddons(json: String): List<InstalledAddon> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            InstalledAddon(
                id = o.optString("id"),
                name = o.optString("name", "Addon"),
                manifestUrl = o.optString("manifestUrl"),
                baseUrl = o.optString("baseUrl"),
                description = o.optString("description", ""),
                enabled = o.optBoolean("enabled", true),
                priority = o.optInt("priority", i),
                isBuiltIn = o.optBoolean("isBuiltIn", false)
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun loadLibrary(): List<LibraryItem> {
        val json = prefs.getString(KEY_LIBRARY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val st = LibraryStatus.entries.firstOrNull { it.name == o.optString("status") }
                    ?: LibraryStatus.PLAN_TO_WATCH
                LibraryItem(
                    id = o.optString("id", i.toString()),
                    title = o.optString("title", "Titel"),
                    url = o.optString("url", ""),
                    posterUrl = o.optString("posterUrl", ""),
                    type = o.optString("type", "series"),
                    status = st,
                    isDirectStream = o.optBoolean("isDirectStream", false),
                    addonId = o.optString("addonId", ""),
                    mediaId = o.optString("mediaId", ""),
                    addedAt = o.optLong("addedAt", System.currentTimeMillis())
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistLibrary(list: List<LibraryItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("posterUrl", item.posterUrl)
                    put("type", item.type)
                    put("status", item.status.name)
                    put("isDirectStream", item.isDirectStream)
                    put("addonId", item.addonId)
                    put("mediaId", item.mediaId)
                    put("addedAt", item.addedAt)
                }
            )
        }
        prefs.edit().putString(KEY_LIBRARY, arr.toString()).apply()
    }

    private fun loadHistory(): List<StreamingSource> {
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return parseSourceArray(json)
    }

    private fun saveHistory(history: List<StreamingSource>) {
        prefs.edit().putString(KEY_HISTORY, serializeSourceArray(history)).apply()
    }

    private fun loadWatchProgress(): List<WatchProgress> {
        val json = prefs.getString(KEY_WATCH_PROGRESS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            val result = mutableListOf<WatchProgress>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val headersObj = obj.optJSONObject("headers")
                val headers = mutableMapOf<String, String>()
                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        headers[k] = headersObj.optString(k, "")
                    }
                }
                val subsArr = obj.optJSONArray("subtitleUrls")
                val subs = mutableListOf<String>()
                if (subsArr != null) {
                    for (j in 0 until subsArr.length()) {
                        val s = subsArr.optString(j)
                        if (s.isNotBlank()) subs.add(s)
                    }
                }
                val sNum = if (obj.has("seasonNumber") && !obj.isNull("seasonNumber")) obj.optInt("seasonNumber") else null
                val eNum = if (obj.has("episodeNumber") && !obj.isNull("episodeNumber")) obj.optInt("episodeNumber") else null
                result.add(
                    WatchProgress(
                        id = obj.optString("id", i.toString()),
                        title = obj.optString("title", "Video"),
                        streamUrl = obj.optString("streamUrl", ""),
                        sourcePageUrl = obj.optString("sourcePageUrl", ""),
                        mimeType = obj.optString("mimeType", ""),
                        headers = headers,
                        subtitleUrls = subs,
                        positionMs = obj.optLong("positionMs", 0L),
                        durationMs = obj.optLong("durationMs", 0L),
                        seriesTitle = obj.optString("seriesTitle", ""),
                        seasonNumber = sNum,
                        episodeNumber = eNum,
                        nextEpisodeUrl = obj.optString("nextEpisodeUrl", "").takeIf { it.isNotBlank() },
                        nextEpisodeTitle = obj.optString("nextEpisodeTitle", "").takeIf { it.isNotBlank() },
                        nextEpisodeIsPage = obj.optBoolean("nextEpisodeIsPage", false),
                        lastWatchedAt = obj.optLong("lastWatchedAt", System.currentTimeMillis())
                    )
                )
            }
            result.sortedByDescending { it.lastWatchedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistWatchProgress(list: List<WatchProgress>) {
        val arr = JSONArray()
        for (item in list) {
            val hObj = JSONObject()
            item.headers.forEach { (k, v) -> hObj.put(k, v) }
            val sArr = JSONArray()
            item.subtitleUrls.forEach { sArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("streamUrl", item.streamUrl)
                    put("sourcePageUrl", item.sourcePageUrl)
                    put("mimeType", item.mimeType)
                    put("headers", hObj)
                    put("subtitleUrls", sArr)
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("seriesTitle", item.seriesTitle)
                    if (item.seasonNumber != null) put("seasonNumber", item.seasonNumber)
                    if (item.episodeNumber != null) put("episodeNumber", item.episodeNumber)
                    put("nextEpisodeUrl", item.nextEpisodeUrl ?: "")
                    put("nextEpisodeTitle", item.nextEpisodeTitle ?: "")
                    put("nextEpisodeIsPage", item.nextEpisodeIsPage)
                    put("lastWatchedAt", item.lastWatchedAt)
                }
            )
        }
        prefs.edit().putString(KEY_WATCH_PROGRESS, arr.toString()).apply()
    }

    private fun serializeSourceArray(list: List<StreamingSource>): String {
        val arr = JSONArray()
        for (src in list) {
            arr.put(
                JSONObject().apply {
                    put("id", src.id)
                    put("name", src.name)
                    put("url", src.url)
                    put("category", src.category)
                    put("priority", src.priority)
                    put("preferredLanguage", src.preferredLanguage)
                    put("isDirectStream", src.isDirectStream)
                    put("subtitleUrl", src.subtitleUrl ?: "")
                    put("addedAt", src.addedAt)
                }
            )
        }
        return arr.toString()
    }

    private fun parseSourceArray(json: String): List<StreamingSource> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            StreamingSource(
                id = obj.optString("id", i.toString()),
                name = obj.optString("name", "Quelle"),
                url = obj.optString("url", ""),
                category = obj.optString("category", "Streaming"),
                priority = obj.optInt("priority", i),
                preferredLanguage = obj.optString("preferredLanguage", ""),
                isDirectStream = obj.optBoolean("isDirectStream", false),
                subtitleUrl = obj.optString("subtitleUrl", "").takeIf { it.isNotBlank() },
                addedAt = obj.optLong("addedAt", System.currentTimeMillis())
            )
        }.sortedBy { it.priority }
    } catch (_: Exception) {
        emptyList()
    }

    private fun loadSettings(): AppSettings {
        val quality = VideoQualityPreference.entries
            .firstOrNull { it.name == prefs.getString(KEY_MAX_QUALITY, VideoQualityPreference.MAX_4K.name) }
            ?: VideoQualityPreference.MAX_4K
        val resize = PlayerResizeMode.entries
            .firstOrNull { it.name == prefs.getString(KEY_RESIZE_MODE, PlayerResizeMode.FIT.name) }
            ?: PlayerResizeMode.FIT
        val subTheme = SubtitleTheme.entries
            .firstOrNull { it.name == prefs.getString(KEY_SUB_THEME, SubtitleTheme.CLASSIC_WHITE.name) }
            ?: SubtitleTheme.CLASSIC_WHITE
        return AppSettings(
            preferredAudioLang = prefs.getString(KEY_AUDIO_LANG, "de") ?: "de",
            secondaryAudioLang = prefs.getString(KEY_AUDIO_LANG_2, "en") ?: "en",
            preferredSubtitleLang = prefs.getString(KEY_SUB_LANG, "de") ?: "de",
            forcedSubtitlesOnly = prefs.getBoolean(KEY_FORCED_SUBS, false),
            subtitleScale = prefs.getFloat(KEY_SUB_SCALE, 1.15f),
            subtitleTheme = subTheme,
            maxQuality = quality,
            resizeMode = resize,
            audioBoostDb = prefs.getInt(KEY_AUDIO_BOOST, 0),
            skipIntroSeconds = prefs.getInt(KEY_SKIP_INTRO, 85),
            dolbyAtmosPassthrough = prefs.getBoolean(KEY_ATMOS_PASSTHROUGH, true),
            adblockEnabled = prefs.getBoolean(KEY_ADBLOCK, true),
            blockPopups = prefs.getBoolean(KEY_BLOCK_POPUPS, true),
            autoLaunchNativePlayer = prefs.getBoolean(KEY_AUTO_PLAYER, false),
            autoPlayNextEpisode = prefs.getBoolean(KEY_AUTO_NEXT_EP, true),
            desktopUserAgent = prefs.getBoolean(KEY_DESKTOP_UA, true),
            uBlockInstalled = prefs.getBoolean(KEY_UBLOCK_INSTALLED, false)
        )
    }

    private fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putString(KEY_AUDIO_LANG, s.preferredAudioLang)
            .putString(KEY_AUDIO_LANG_2, s.secondaryAudioLang)
            .putString(KEY_SUB_LANG, s.preferredSubtitleLang)
            .putBoolean(KEY_FORCED_SUBS, s.forcedSubtitlesOnly)
            .putFloat(KEY_SUB_SCALE, s.subtitleScale)
            .putString(KEY_SUB_THEME, s.subtitleTheme.name)
            .putString(KEY_MAX_QUALITY, s.maxQuality.name)
            .putString(KEY_RESIZE_MODE, s.resizeMode.name)
            .putInt(KEY_AUDIO_BOOST, s.audioBoostDb)
            .putInt(KEY_SKIP_INTRO, s.skipIntroSeconds)
            .putBoolean(KEY_ATMOS_PASSTHROUGH, s.dolbyAtmosPassthrough)
            .putBoolean(KEY_ADBLOCK, s.adblockEnabled)
            .putBoolean(KEY_BLOCK_POPUPS, s.blockPopups)
            .putBoolean(KEY_AUTO_PLAYER, s.autoLaunchNativePlayer)
            .putBoolean(KEY_AUTO_NEXT_EP, s.autoPlayNextEpisode)
            .putBoolean(KEY_DESKTOP_UA, s.desktopUserAgent)
            .putBoolean(KEY_UBLOCK_INSTALLED, s.uBlockInstalled)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "betterflix_prefs"
        private const val KEY_SOURCES = "sources_json"
        private const val KEY_ADDONS = "addons_json"
        private const val KEY_LIBRARY = "library_json"
        private const val KEY_HISTORY = "history_json"
        private const val KEY_WATCH_PROGRESS = "watch_progress_json"
        private const val KEY_AUDIO_LANG = "pref_audio_lang"
        private const val KEY_AUDIO_LANG_2 = "pref_audio_lang_2"
        private const val KEY_SUB_LANG = "pref_sub_lang"
        private const val KEY_FORCED_SUBS = "pref_forced_subs"
        private const val KEY_SUB_SCALE = "pref_sub_scale"
        private const val KEY_SUB_THEME = "pref_sub_theme"
        private const val KEY_MAX_QUALITY = "pref_max_quality"
        private const val KEY_RESIZE_MODE = "pref_resize_mode"
        private const val KEY_AUDIO_BOOST = "pref_audio_boost"
        private const val KEY_SKIP_INTRO = "pref_skip_intro"
        private const val KEY_ATMOS_PASSTHROUGH = "pref_atmos_passthrough"
        private const val KEY_ADBLOCK = "pref_adblock"
        private const val KEY_BLOCK_POPUPS = "pref_block_popups"
        private const val KEY_AUTO_PLAYER = "pref_auto_player"
        private const val KEY_AUTO_NEXT_EP = "pref_auto_next_ep"
        private const val KEY_DESKTOP_UA = "pref_desktop_ua"
        private const val KEY_UBLOCK_INSTALLED = "pref_ublock_installed"

        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "https://www.google.com"
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("stremio://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }

        fun looksLikeDirectStream(url: String): Boolean {
            val lower = url.lowercase().substringBefore('?')
            return lower.endsWith(".m3u8") ||
                lower.endsWith(".mpd") ||
                lower.endsWith(".mp4") ||
                lower.endsWith(".mkv") ||
                lower.endsWith(".webm")
        }

        fun extractHostLabel(url: String): String {
            return try {
                val host = java.net.URI(url).host ?: url
                host.removePrefix("www.").replaceFirstChar { it.uppercase() }
            } catch (_: Exception) {
                url.take(24)
            }
        }

        private fun defaultStarterSources(): List<StreamingSource> = listOf(
            StreamingSource(
                id = "demo-hls-multi",
                name = "Media3 Multi-Audio & Untertitel Test",
                url = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
                category = "Player-Demo",
                priority = 0,
                isDirectStream = true
            ),
            StreamingSource(
                id = "demo-blender",
                name = "Blender Open Movies",
                url = "https://studio.blender.org/films/",
                category = "Open Cinema",
                priority = 1,
                isDirectStream = false
            ),
            StreamingSource(
                id = "demo-archive",
                name = "Internet Archive Movies",
                url = "https://archive.org/details/movies",
                category = "Open Archive",
                priority = 2,
                isDirectStream = false
            )
        )
    }
}
