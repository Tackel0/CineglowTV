package com.betterflix.tv.browser

import android.content.Context
import android.util.Log
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.DetectedStream
import com.betterflix.tv.data.DetectedSubtitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

class GeckoRuntimeManager(
    private val appContext: Context,
    private val repository: BetterFlixRepository
) {
    private var runtimeInstance: GeckoRuntime? = null
    private var nativePort: WebExtension.Port? = null

    private val _detectedStreams = MutableStateFlow<List<DetectedStream>>(emptyList())
    val detectedStreams: StateFlow<List<DetectedStream>> = _detectedStreams.asStateFlow()

    private val _detectedSubtitles = MutableStateFlow<List<DetectedSubtitle>>(emptyList())
    val detectedSubtitles: StateFlow<List<DetectedSubtitle>> = _detectedSubtitles.asStateFlow()

    private val _detectedNextEpisode = MutableStateFlow<Pair<String, String>?>(null)
    val detectedNextEpisode: StateFlow<Pair<String, String>?> = _detectedNextEpisode.asStateFlow()

    private val _blockedAdsCount = MutableStateFlow(0)
    val blockedAdsCount: StateFlow<Int> = _blockedAdsCount.asStateFlow()

    private val _uBlockStatus = MutableStateFlow<String>("")
    val uBlockStatus: StateFlow<String> = _uBlockStatus.asStateFlow()

    @Synchronized
    fun getRuntime(): GeckoRuntime {
        runtimeInstance?.let { return it }

        val settings = repository.settings.value
        val cbSettings = ContentBlocking.Settings.Builder()
            .antiTracking(
                if (settings.adblockEnabled) ContentBlocking.AntiTracking.STRICT
                else ContentBlocking.AntiTracking.NONE
            )
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY)
            .enhancedTrackingProtectionLevel(
                if (settings.adblockEnabled) ContentBlocking.EtpLevel.STRICT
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
        installBuiltInShield(rt)
        return rt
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
        }
    }

    fun addDetectedStream(stream: DetectedStream) {
        val current = _detectedStreams.value.toMutableList()
        if (current.any { it.url == stream.url }) return
        // Prioritize master HLS/DASH playlists and 4K/1080p hints at the top
        current.add(0, stream)
        val ranked = current.sortedByDescending { scoreStream(it) }.take(20)
        _detectedStreams.value = ranked
    }

    fun resetPageDetections() {
        _detectedStreams.value = emptyList()
        _detectedSubtitles.value = emptyList()
        _detectedNextEpisode.value = null
        _blockedAdsCount.value = 0
        try {
            nativePort?.postMessage(JSONObject().put("type", "reset_page"))
        } catch (_: Exception) {
        }
    }

    fun syncConfigToExtension() {
        val s = repository.settings.value
        try {
            nativePort?.postMessage(
                JSONObject()
                    .put("adblockEnabled", s.adblockEnabled)
                    .put("blockPopups", s.blockPopups)
            )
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
                        onComplete(true, _uBlockStatus.value)
                    } else {
                        _uBlockStatus.value = "uBlock Origin konnte nicht geladen werden"
                        onComplete(false, _uBlockStatus.value)
                    }
                },
                { err ->
                    val msg = "Fehler: ${err?.message ?: "Unbekannt"}"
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
