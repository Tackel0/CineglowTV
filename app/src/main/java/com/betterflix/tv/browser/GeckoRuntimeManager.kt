package com.betterflix.tv.browser

import android.content.Context
import android.util.Log
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.DetectedStream
import com.betterflix.tv.data.DetectedSubtitle
import com.betterflix.tv.data.WebEpisodeItem
import com.betterflix.tv.data.WebSearchItem
import com.betterflix.tv.data.WebServerOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

class GeckoRuntimeManager(
    private val appContext: Context,
    private val repository: BetterFlixRepository
) {
    private var runtimeInstance: GeckoRuntime? = null
    private var nativePort: WebExtension.Port? = null
    private var uBlockAutoInstallAttempted = false

    private val _detectedStreams = MutableStateFlow<List<DetectedStream>>(emptyList())
    val detectedStreams: StateFlow<List<DetectedStream>> = _detectedStreams.asStateFlow()

    private val _detectedSubtitles = MutableStateFlow<List<DetectedSubtitle>>(emptyList())
    val detectedSubtitles: StateFlow<List<DetectedSubtitle>> = _detectedSubtitles.asStateFlow()

    private val _detectedNextEpisode = MutableStateFlow<Pair<String, String>?>(null)
    val detectedNextEpisode: StateFlow<Pair<String, String>?> = _detectedNextEpisode.asStateFlow()

    private val _pageCards = MutableStateFlow<List<WebSearchItem>>(emptyList())
    val pageCards: StateFlow<List<WebSearchItem>> = _pageCards.asStateFlow()

    private val _pageEpisodes = MutableStateFlow<List<WebEpisodeItem>>(emptyList())
    val pageEpisodes: StateFlow<List<WebEpisodeItem>> = _pageEpisodes.asStateFlow()

    private val _pageServers = MutableStateFlow<List<WebServerOption>>(emptyList())
    val pageServers: StateFlow<List<WebServerOption>> = _pageServers.asStateFlow()

    private val _pageCookie = MutableStateFlow("")
    val pageCookie: StateFlow<String> = _pageCookie.asStateFlow()

    private val _blockedAdsCount = MutableStateFlow(0)
    val blockedAdsCount: StateFlow<Int> = _blockedAdsCount.asStateFlow()

    private val _uBlockStatus = MutableStateFlow("")
    val uBlockStatus: StateFlow<String> = _uBlockStatus.asStateFlow()

    @Synchronized
    fun getRuntime(): GeckoRuntime {
        runtimeInstance?.let { return it }

        val settings = repository.settings.value
        // Use ACCEPT_NON_TRACKERS + STANDARD ETP so cross-origin embedded video player iframes load & play properly,
        // while uBlock Origin + BetterFlix Shield aggressively block actual ads & popunders!
        val cbSettings = ContentBlocking.Settings.Builder()
            .antiTracking(
                if (settings.adblockEnabled) ContentBlocking.AntiTracking.DEFAULT
                else ContentBlocking.AntiTracking.NONE
            )
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS)
            .enhancedTrackingProtectionLevel(
                if (settings.adblockEnabled) ContentBlocking.EtpLevel.DEFAULT
                else ContentBlocking.EtpLevel.NONE
            )
            .build()

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .consoleOutput(false)
            .contentBlocking(cbSettings)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
            .automaticFontSizeAdjustment(true)
            .build()

        val rt = GeckoRuntime.create(appContext, runtimeSettings)
        runtimeInstance = rt
        // Required by GeckoView so WebExtension installs (like uBlock Origin) are approved without failing on InstallPrompt!
        rt.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                return GeckoResult.fromValue(
                    WebExtension.PermissionPromptResponse(true, true, false)
                )
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>
            ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.ALLOW)

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>
            ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.ALLOW)
        })
        installBuiltInShield(rt)
        ensureUBlockOriginActive(rt)
        return rt
    }

    /**
     * Automatically checks whether uBlock Origin is installed in GeckoView; if not (and adblock is enabled),
     * installs Mozilla's official uBlock Origin XPI automatically in the background so ads are blocked immediately.
     */
    private fun ensureUBlockOriginActive(runtime: GeckoRuntime) {
        if (uBlockAutoInstallAttempted) return
        uBlockAutoInstallAttempted = true
        if (!repository.settings.value.adblockEnabled) return

        runtime.webExtensionController.list().accept(
            { list ->
                val alreadyInstalled = list?.any {
                    it.id.contains("uBlock", ignoreCase = true) ||
                        it.metaData.name?.contains("uBlock", ignoreCase = true) == true
                } == true
                if (alreadyInstalled) {
                    repository.updateSettings { it.copy(uBlockInstalled = true) }
                    _uBlockStatus.value = "uBlock Origin aktiv"
                } else {
                    installUBlockOrigin()
                }
            },
            {
                installUBlockOrigin()
            }
        )
    }

    private fun installBuiltInShield(runtime: GeckoRuntime) {
        val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                if (message is JSONObject) {
                    handleExtensionMessage(message)
                }
                return null
            }

            override fun onConnect(port: WebExtension.Port) {
                nativePort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        if (message is JSONObject) {
                            handleExtensionMessage(message)
                        }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (nativePort === port) {
                            nativePort = null
                        }
                    }
                })
                syncConfigToExtension()
            }
        }

        runtime.webExtensionController
            .ensureBuiltIn(SHIELD_EXTENSION_URI, SHIELD_EXTENSION_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        Log.i(TAG, "BetterFlix Shield WebExtension ready")
                        ext.setMessageDelegate(messageDelegate, NATIVE_APP_NAME)
                    }
                },
                { err ->
                    Log.e(TAG, "Failed to install built-in shield extension", err)
                }
            )
    }

    private fun handleExtensionMessage(json: JSONObject) {
        when (json.optString("type")) {
            "ad_blocked", "popup_blocked" -> {
                val count = json.optInt("count", _blockedAdsCount.value + 1)
                _blockedAdsCount.value = count
            }

            "stream_detected" -> {
                val url = json.optString("url")
                if (url.isBlank()) return
                val mimeType = json.optString("mimeType", "")
                val hint = json.optString("qualityHint", "")
                val headersJson = json.optJSONObject("headers")
                val headers = mutableMapOf<String, String>()
                if (headersJson != null) {
                    val keys = headersJson.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        headers[k] = headersJson.optString(k, "")
                    }
                }
                addDetectedStream(
                    DetectedStream(
                        url = url,
                        mimeType = mimeType,
                        qualityHint = hint,
                        headers = headers
                    )
                )
            }

            "subtitle_detected" -> {
                val url = json.optString("url")
                if (url.isBlank()) return
                val label = json.optString("label", "Untertitel")
                val lang = json.optString("language", "und")
                val mime = json.optString("mimeType", "text/vtt")
                val current = _detectedSubtitles.value
                if (current.none { it.url == url }) {
                    _detectedSubtitles.value = current + DetectedSubtitle(
                        url = url,
                        label = label,
                        language = lang,
                        mimeType = mime
                    )
                }
            }

            "next_episode_detected" -> {
                val url = json.optString("url")
                if (url.isNotBlank()) {
                    val label = json.optString("label", "Nächste Folge")
                    _detectedNextEpisode.value = url to label
                }
            }

            "page_catalog" -> {
                parsePageCatalog(json)
            }
        }
    }

    private fun parsePageCatalog(json: JSONObject) {
        val cookie = json.optString("pageCookie", "")
        if (cookie.isNotBlank()) _pageCookie.value = cookie

        val cardsArr = json.optJSONArray("cards") ?: JSONArray()
        val cards = mutableListOf<WebSearchItem>()
        for (i in 0 until cardsArr.length()) {
            val obj = cardsArr.optJSONObject(i) ?: continue
            val url = obj.optString("url")
            val title = obj.optString("title")
            if (url.isNotBlank() && title.isNotBlank()) {
                cards.add(
                    WebSearchItem(
                        title = title,
                        url = url,
                        imageUrl = obj.optString("imageUrl", ""),
                        subtitle = obj.optString("subtitle", "")
                    )
                )
            }
        }
        _pageCards.value = cards

        val epArr = json.optJSONArray("episodes") ?: JSONArray()
        val episodes = mutableListOf<WebEpisodeItem>()
        for (i in 0 until epArr.length()) {
            val obj = epArr.optJSONObject(i) ?: continue
            val url = obj.optString("url")
            val label = obj.optString("label")
            if (url.isNotBlank() && label.isNotBlank()) {
                episodes.add(
                    WebEpisodeItem(
                        label = label,
                        url = url,
                        season = if (obj.has("season") && !obj.isNull("season")) obj.optInt("season") else null,
                        episode = if (obj.has("episode") && !obj.isNull("episode")) obj.optInt("episode") else null,
                        isActive = obj.optBoolean("isActive", false)
                    )
                )
            }
        }
        _pageEpisodes.value = episodes

        val srvArr = json.optJSONArray("servers") ?: JSONArray()
        val servers = mutableListOf<WebServerOption>()
        for (i in 0 until srvArr.length()) {
            val obj = srvArr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val label = obj.optString("label")
            if (id.isNotBlank() && label.isNotBlank()) {
                servers.add(
                    WebServerOption(
                        id = id,
                        label = label,
                        languageHint = obj.optString("languageHint", ""),
                        targetUrl = obj.optString("targetUrl", ""),
                        isActive = obj.optBoolean("isActive", false)
                    )
                )
            }
        }
        _pageServers.value = servers
    }

    fun addDetectedStream(stream: DetectedStream) {
        val current = _detectedStreams.value.toMutableList()
        if (current.any { it.url == stream.url }) return
        current.add(0, stream)
        val ranked = current.sortedByDescending { scoreStream(it) }.take(24)
        _detectedStreams.value = ranked
    }

    fun clearStreamsOnly() {
        _detectedStreams.value = emptyList()
        _detectedSubtitles.value = emptyList()
    }

    fun resetPageDetections() {
        _detectedStreams.value = emptyList()
        _detectedSubtitles.value = emptyList()
        _detectedNextEpisode.value = null
        _pageCards.value = emptyList()
        _pageEpisodes.value = emptyList()
        _pageServers.value = emptyList()
        _blockedAdsCount.value = 0
        postToExtension(JSONObject().put("type", "reset_page"))
    }

    fun submitSiteSearch(query: String) {
        if (query.isBlank()) return
        postToExtension(JSONObject().put("type", "site_search").put("query", query.trim()))
    }

    fun activateServerOption(serverId: String) {
        postToExtension(JSONObject().put("type", "activate_server").put("serverId", serverId))
    }

    fun scanAllServers() {
        postToExtension(JSONObject().put("type", "scan_all_servers"))
    }

    fun triggerEmbeddedPlayerPlay() {
        postToExtension(JSONObject().put("type", "trigger_player_play"))
    }

    fun rescanPage() {
        postToExtension(JSONObject().put("type", "rescan_page"))
    }

    fun syncConfigToExtension() {
        val s = repository.settings.value
        postToExtension(
            JSONObject()
                .put("adblockEnabled", s.adblockEnabled)
                .put("blockPopups", s.blockPopups)
        )
    }

    private fun postToExtension(payload: JSONObject) {
        try {
            nativePort?.postMessage(payload)
        } catch (_: Exception) {
        }
    }

    fun installUBlockOrigin(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val runtime = getRuntime()
        _uBlockStatus.value = "Installiere uBlock Origin..."
        runtime.webExtensionController
            .install(UBLOCK_ORIGIN_XPI_URL)
            .accept(
                { ext ->
                    if (ext != null) {
                        repository.updateSettings { it.copy(uBlockInstalled = true) }
                        _uBlockStatus.value = "uBlock Origin aktiv (v${ext.metaData.version})"
                        Log.i(TAG, "SUCCESS: ${_uBlockStatus.value}")
                        onComplete(true, _uBlockStatus.value)
                    } else {
                        _uBlockStatus.value = "uBlock Origin konnte nicht geladen werden"
                        onComplete(false, _uBlockStatus.value)
                    }
                },
                { err ->
                    val msg = "uBlock Hinweis: ${err?.message ?: "Offline/Fehler"}"
                    Log.e(TAG, "uBlock install failed", err)
                    _uBlockStatus.value = msg
                    onComplete(false, msg)
                }
            )
    }

    companion object {
        private const val TAG = "GeckoRuntimeManager"
        private const val SHIELD_EXTENSION_URI = "resource://android/assets/extensions/betterflix_shield/"
        private const val SHIELD_EXTENSION_ID = "betterflix-shield@betterflix.app"
        private const val NATIVE_APP_NAME = "betterflix_bridge"
        private const val UBLOCK_ORIGIN_XPI_URL =
            "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"

        fun scoreStream(stream: DetectedStream): Int {
            val lower = stream.url.lowercase()
            var score = 0
            if (lower.contains(".m3u8") || stream.mimeType.contains("mpegurl", true)) score += 40
            if (lower.contains(".mpd") || stream.mimeType.contains("dash", true)) score += 35
            if (lower.contains("master") || lower.contains("playlist") || lower.contains("index")) score += 20
            if (lower.contains("2160") || lower.contains("4k") || lower.contains("uhd")) score += 30
            if (lower.contains("1080")) score += 15
            if (lower.contains(".mkv")) score += 25
            return score
        }
    }
}
