package com.betterflix.tv.companion

import android.content.Context
import android.util.Log
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.RemoteCommand
import com.betterflix.tv.data.StremioAddonClient
import com.betterflix.tv.data.VideoQualityPreference
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight embedded HTTP server running on the Fire TV Stick's local Wi-Fi network.
 * Users scan the QR code with their smartphone to add streaming websites, direct 4K/Atmos
 * streams, external subtitles, reorder source priorities, or change player settings.
 */
class QrCompanionServer(
    private val context: Context,
    private val repository: BetterFlixRepository
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    private val _serverUrl = MutableStateFlow("")
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    var boundPort: Int = DEFAULT_PORT
        private set

    fun start() {
        if (running.getAndSet(true)) return
        executor.execute {
            val socket = openServerSocket()
            if (socket == null) {
                running.set(false)
                return@execute
            }
            serverSocket = socket
            boundPort = socket.localPort
            refreshAddress()
            Log.i(TAG, "Companion HTTP server listening on ${_serverUrl.value}")

            while (running.get()) {
                try {
                    val client = socket.accept()
                    executor.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }
    }

    fun refreshAddress(): String {
        val ip = detectLanIpAddress() ?: "127.0.0.1"
        val url = "http://$ip:$boundPort"
        _serverUrl.value = url
        return url
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private fun openServerSocket(): ServerSocket? {
        for (port in DEFAULT_PORT..(DEFAULT_PORT + 15)) {
            try {
                return ServerSocket(port).apply { reuseAddress = true }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 10_000
                val input = BufferedInputStream(client.getInputStream())
                val output = BufferedOutputStream(client.getOutputStream())

                val rawHeader = readHttpHeader(input)
                if (rawHeader.isBlank()) return

                val lines = rawHeader.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty().split(" ")
                if (requestLine.size < 2) return

                val method = requestLine[0].uppercase()
                val path = requestLine[1].substringBefore('?')

                var contentLength = 0
                for (line in lines.drop(1)) {
                    val idx = line.indexOf(':')
                    if (idx > 0 && line.substring(0, idx).equals("Content-Length", ignoreCase = true)) {
                        contentLength = line.substring(idx + 1).trim().toIntOrNull() ?: 0
                    }
                }

                val body = if (contentLength in 1..262_144) {
                    val buf = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(buf, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(buf, 0, read, StandardCharsets.UTF_8)
                } else {
                    ""
                }

                routeRequest(method, path, body, output)
            } catch (e: Exception) {
                Log.w(TAG, "Companion request error: ${e.message}")
            }
        }
    }

    private fun readHttpHeader(input: BufferedInputStream): String {
        val sb = StringBuilder()
        var prev3 = 0
        var prev2 = 0
        var prev1 = 0
        while (sb.length < 16_384) {
            val b = input.read()
            if (b == -1) break
            sb.append(b.toChar())
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                break
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }
        return sb.toString()
    }

    private fun routeRequest(
        method: String,
        path: String,
        body: String,
        output: BufferedOutputStream
    ) {
        when {
            method == "GET" && (path == "/" || path == "/index.html") -> {
                writeResponse(output, 200, "text/html; charset=utf-8", MOBILE_HTML)
            }

            method == "GET" && path == "/api/state" -> {
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/sources" -> {
                val json = JSONObject(body)
                val url = json.optString("url").trim()
                if (url.isEmpty()) {
                    writeResponse(output, 400, "application/json", """{"ok":false,"error":"URL fehlt"}""")
                    return
                }
                val name = json.optString("name").trim()
                val category = json.optString("category", "Streaming").trim()
                val lang = json.optString("preferredLanguage", "").trim()
                val isDirect = json.optBoolean("isDirectStream", false)
                val subUrl = json.optString("subtitleUrl", "").trim().takeIf { it.isNotEmpty() }
                val openNow = json.optBoolean("openNow", false)

                val saved = repository.addSource(
                    name = name,
                    rawUrl = url,
                    category = category,
                    preferredLanguage = lang,
                    isDirectStream = isDirect,
                    subtitleUrl = subUrl
                )
                if (openNow) {
                    if (saved.isDirectStream) {
                        repository.emitRemoteCommand(
                            RemoteCommand.PlayStream(
                                url = saved.url,
                                title = saved.name,
                                subtitleUrl = saved.subtitleUrl
                            )
                        )
                    } else {
                        repository.emitRemoteCommand(RemoteCommand.OpenBrowser(saved.url, saved.name))
                    }
                }
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/sources/delete" -> {
                val json = JSONObject(body)
                val id = json.optString("id")
                if (id.isNotBlank()) repository.removeSource(id)
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/sources/move" -> {
                val json = JSONObject(body)
                val id = json.optString("id")
                val delta = json.optInt("delta", 0)
                if (id.isNotBlank() && delta != 0) repository.moveSourcePriority(id, delta)
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/open" -> {
                val json = JSONObject(body)
                val rawUrl = json.optString("url").trim()
                if (rawUrl.isEmpty()) {
                    writeResponse(output, 400, "application/json", """{"ok":false,"error":"URL fehlt"}""")
                    return
                }
                val url = BetterFlixRepository.normalizeUrl(rawUrl)
                val title = json.optString("name", "").trim()
                val isDirect = json.optBoolean("isDirectStream", BetterFlixRepository.looksLikeDirectStream(url))
                val subtitleUrl = json.optString("subtitleUrl", "").trim().takeIf { it.isNotEmpty() }

                if (isDirect) {
                    repository.emitRemoteCommand(
                        RemoteCommand.PlayStream(url = url, title = title.ifBlank { "Handy-Stream" }, subtitleUrl = subtitleUrl)
                    )
                } else {
                    repository.emitRemoteCommand(RemoteCommand.OpenBrowser(url = url, title = title))
                }
                writeResponse(output, 200, "application/json", """{"ok":true}""")
            }

            method == "POST" && path == "/api/addons" -> {
                val json = JSONObject(body)
                val manifestUrl = json.optString("manifestUrl").trim()
                if (manifestUrl.isEmpty()) {
                    writeResponse(output, 400, "application/json", """{"ok":false,"error":"Manifest-URL fehlt"}""")
                    return
                }
                val installed = runBlocking { StremioAddonClient.fetchAddonManifest(manifestUrl) }
                if (installed == null) {
                    writeResponse(output, 400, "application/json", """{"ok":false,"error":"Addon manifest.json nicht erreichbar"}""")
                    return
                }
                repository.addOrUpdateAddon(installed)
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/addons/delete" -> {
                val json = JSONObject(body)
                val id = json.optString("id")
                if (id.isNotBlank()) repository.removeAddon(id)
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            method == "POST" && path == "/api/settings" -> {
                val json = JSONObject(body)
                repository.updateSettings { current ->
                    val quality = VideoQualityPreference.entries
                        .firstOrNull { it.name == json.optString("maxQuality", current.maxQuality.name) }
                        ?: current.maxQuality
                    current.copy(
                        preferredAudioLang = json.optString("preferredAudioLang", current.preferredAudioLang),
                        secondaryAudioLang = json.optString("secondaryAudioLang", current.secondaryAudioLang),
                        preferredSubtitleLang = json.optString("preferredSubtitleLang", current.preferredSubtitleLang),
                        dolbyAtmosPassthrough = json.optBoolean("dolbyAtmosPassthrough", current.dolbyAtmosPassthrough),
                        adblockEnabled = json.optBoolean("adblockEnabled", current.adblockEnabled),
                        blockPopups = json.optBoolean("blockPopups", current.blockPopups),
                        autoLaunchNativePlayer = json.optBoolean("autoLaunchNativePlayer", current.autoLaunchNativePlayer),
                        autoPlayNextEpisode = json.optBoolean("autoPlayNextEpisode", current.autoPlayNextEpisode),
                        maxQuality = quality
                    )
                }
                writeResponse(output, 200, "application/json; charset=utf-8", buildStateJson())
            }

            else -> {
                writeResponse(output, 404, "text/plain; charset=utf-8", "Not Found")
            }
        }
    }

    private fun buildStateJson(): String {
        val sourcesArr = JSONArray()
        for (s in repository.sources.value) {
            sourcesArr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                    put("category", s.category)
                    put("priority", s.priority)
                    put("preferredLanguage", s.preferredLanguage)
                    put("isDirectStream", s.isDirectStream)
                    put("subtitleUrl", s.subtitleUrl ?: "")
                }
            )
        }
        val st = repository.settings.value
        val settingsObj = JSONObject().apply {
            put("preferredAudioLang", st.preferredAudioLang)
            put("secondaryAudioLang", st.secondaryAudioLang)
            put("preferredSubtitleLang", st.preferredSubtitleLang)
            put("dolbyAtmosPassthrough", st.dolbyAtmosPassthrough)
            put("adblockEnabled", st.adblockEnabled)
            put("blockPopups", st.blockPopups)
            put("autoLaunchNativePlayer", st.autoLaunchNativePlayer)
            put("autoPlayNextEpisode", st.autoPlayNextEpisode)
            put("maxQuality", st.maxQuality.name)
        }
        val cwArr = JSONArray()
        for (cw in repository.continueWatching.value) {
            cwArr.put(
                JSONObject().apply {
                    put("id", cw.id)
                    put("title", cw.title)
                    put("episodeTag", cw.episodeTag)
                    put("remainingMinutes", cw.remainingMinutes)
                    put("streamUrl", cw.streamUrl)
                    put("sourcePageUrl", cw.sourcePageUrl)
                    put("positionMs", cw.positionMs)
                }
            )
        }
        return JSONObject().apply {
            put("ok", true)
            put("sources", sourcesArr)
            put("continueWatching", cwArr)
            put("settings", settingsObj)
        }.toString()
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        statusCode: Int,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            else -> "Not Found"
        }
        val header = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    companion object {
        private const val TAG = "QrCompanionServer"
        private const val DEFAULT_PORT = 8787

        fun detectLanIpAddress(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                var fallback: String? = null
                while (interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val host = addr.hostAddress ?: continue
                            if (nif.name.startsWith("wlan") || nif.name.startsWith("eth")) {
                                return host
                            }
                            if (fallback == null) fallback = host
                        }
                    }
                }
                fallback
            } catch (_: Exception) {
                null
            }
        }

        private val MOBILE_HTML = """
<!doctype html>
<html lang="de">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>BetterFlix Fire TV Fernbedienung</title>
<style>
  :root { --bg:#0a0c12; --card:#131a29; --accent:#e50914; --text:#f8fafc; --muted:#94a3b8; --border:#243047; }
  * { box-sizing:border-box; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; }
  body { margin:0; padding:16px; background:var(--bg); color:var(--text); max-width:560px; margin-inline:auto; }
  h1 { margin:4px 0 2px; font-size:24px; }
  .sub { color:var(--muted); font-size:13px; margin-bottom:18px; }
  .card { background:var(--card); border:1px solid var(--border); border-radius:14px; padding:16px; margin-bottom:16px; }
  h2 { margin:0 0 12px; font-size:16px; }
  label { display:block; font-size:12px; color:var(--muted); margin:10px 0 4px; }
  input, select { width:100%; padding:11px 12px; border-radius:10px; border:1px solid var(--border); background:#0c111d; color:var(--text); font-size:15px; }
  .row { display:flex; gap:8px; margin-top:12px; }
  button { flex:1; padding:12px; border:none; border-radius:10px; font-weight:600; font-size:14px; cursor:pointer; color:#fff; background:#23304a; }
  button.primary { background:var(--accent); }
  .check { display:flex; align-items:center; gap:8px; margin-top:10px; font-size:14px; }
  .check input { width:auto; }
  .item { display:flex; align-items:center; justify-content:space-between; gap:8px; padding:10px; background:#0d1322; border-radius:10px; margin-bottom:8px; border:1px solid #1e293b; }
  .item-meta { min-width:0; flex:1; }
  .item-name { font-weight:600; font-size:14px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .item-url { color:var(--muted); font-size:11px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .mini { padding:7px 10px; font-size:12px; flex:0 0 auto; }
  .toast { position:fixed; bottom:18px; left:50%; transform:translateX(-50%); background:#16a34a; color:#fff; padding:10px 18px; border-radius:99px; font-size:13px; display:none; }
</style>
</head>
<body>
  <h1>🎬 BetterFlix Companion</h1>
  <div class="sub">Quellen, 4K/Atmos-Streams & Einstellungen direkt auf deinen Fire TV Stick senden</div>

  <div class="card">
    <h2>➕ Website oder Stream hinzufügen</h2>
    <label>Name (optional)</label>
    <input id="srcName" placeholder="z. B. Meine Streaming-Seite" />
    <label>Website-URL oder direkter Video-Link (.m3u8 / .mpd / .mp4 / .mkv)</label>
    <input id="srcUrl" placeholder="https://..." inputmode="url" />
    <label>Kategorie</label>
    <input id="srcCat" value="Streaming" />
    <label>Externer Untertitel-Link (.srt / .vtt — optional)</label>
    <input id="srcSub" placeholder="https://.../deutsch.srt" inputmode="url" />
    <label class="check"><input type="checkbox" id="srcDirect" /> Direkt im nativen 4K / Dolby Atmos Player öffnen</label>
    <div class="row">
      <button class="primary" onclick="addSource(false)">Speichern</button>
      <button onclick="addSource(true)">Speichern &amp; auf TV öffnen</button>
    </div>
  </div>

  <div class="card">
    <h2>🧩 Stremio / HTTP-Addon hinzufügen</h2>
    <label>Addon Manifest-URL (z. B. https://.../manifest.json)</label>
    <input id="addonUrl" placeholder="https://.../manifest.json" inputmode="url" />
    <div class="row"><button class="primary" onclick="addAddon()">Addon installieren</button></div>
  </div>

  <div class="card">
    <h2>📺 Gespeicherte Quellen (Priorität)</h2>
    <div id="sourceList">Lade...</div>
  </div>

  <div class="card">
    <h2>⚙️ Player &amp; Adblock Einstellungen</h2>
    <label>Bevorzugte Audio-Sprache</label>
    <select id="audioLang">
      <option value="de">Deutsch</option><option value="en">Englisch</option>
      <option value="tr">Türkisch</option><option value="fr">Französisch</option>
      <option value="es">Spanisch</option><option value="und">Original</option>
    </select>
    <label>Bevorzugte Untertitel-Sprache</label>
    <select id="subLang">
      <option value="de">Deutsch</option><option value="en">Englisch</option>
      <option value="off">Aus</option><option value="tr">Türkisch</option>
    </select>
    <label>Maximale Video-Auflösung</label>
    <select id="maxQuality">
      <option value="MAX_4K">Maximum (4K UHD / HDR)</option>
      <option value="HD_1080">Full HD (1080p)</option>
      <option value="HD_720">HD (720p)</option>
    </select>
    <label class="check"><input type="checkbox" id="atmos" /> Dolby Atmos / Surround HDMI-Passthrough</label>
    <label class="check"><input type="checkbox" id="adblock" /> Werbe- &amp; Tracker-Blocker aktiv</label>
    <label class="check"><input type="checkbox" id="popups" /> Popups &amp; Werbe-Tabs blockieren</label>
    <label class="check"><input type="checkbox" id="autoPlayer" /> Erkannte Videos automatisch im 4K-Player starten</label>
    <label class="check"><input type="checkbox" id="autoNext" /> Nächste Folge automatisch abspielen (10s Countdown)</label>
    <div class="row"><button class="primary" onclick="saveSettings()">Einstellungen auf TV anwenden</button></div>
  </div>

  <div class="toast" id="toast">Gespeichert!</div>
<script>
function showToast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg; t.style.display = 'block';
  setTimeout(() => t.style.display = 'none', 2200);
}
async function loadState() {
  const r = await fetch('/api/state');
  const data = await r.json();
  renderSources(data.sources || []);
  const s = data.settings || {};
  document.getElementById('audioLang').value = s.preferredAudioLang || 'de';
  document.getElementById('subLang').value = s.preferredSubtitleLang || 'de';
  document.getElementById('maxQuality').value = s.maxQuality || 'MAX_4K';
  document.getElementById('atmos').checked = !!s.dolbyAtmosPassthrough;
  document.getElementById('adblock').checked = !!s.adblockEnabled;
  document.getElementById('popups').checked = !!s.blockPopups;
  document.getElementById('autoPlayer').checked = !!s.autoLaunchNativePlayer;
  document.getElementById('autoNext').checked = s.autoPlayNextEpisode !== false;
}
function renderSources(list) {
  const el = document.getElementById('sourceList');
  if (!list.length) { el.innerHTML = '<div style="color:#94a3b8;font-size:13px">Noch keine Quellen gespeichert.</div>'; return; }
  el.innerHTML = list.map((s, idx) => `
    <div class="item">
      <div class="item-meta">
        <div class="item-name">#${'$'}{idx+1} ${'$'}{esc(s.name)} ${'$'}{s.isDirectStream ? '🎬' : '🌐'}</div>
        <div class="item-url">${'$'}{esc(s.url)}</div>
      </div>
      <button class="mini primary" onclick='openSource(${'$'}{JSON.stringify(s)})'>TV ▶</button>
      <button class="mini" onclick="moveSource('${'$'}{s.id}',-1)">▲</button>
      <button class="mini" onclick="moveSource('${'$'}{s.id}',1)">▼</button>
      <button class="mini" onclick="delSource('${'$'}{s.id}')">✕</button>
    </div>`).join('');
}
function esc(t){ return (t||'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c])); }
async function addSource(openNow) {
  const url = document.getElementById('srcUrl').value.trim();
  if (!url) { alert('Bitte eine URL eingeben'); return; }
  await fetch('/api/sources', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({
      name: document.getElementById('srcName').value.trim(),
      url, category: document.getElementById('srcCat').value.trim(),
      subtitleUrl: document.getElementById('srcSub').value.trim(),
      isDirectStream: document.getElementById('srcDirect').checked,
      openNow
    })
  });
  document.getElementById('srcName').value = '';
  document.getElementById('srcUrl').value = '';
  document.getElementById('srcSub').value = '';
  showToast(openNow ? 'Auf Fire TV gestartet!' : 'Quelle hinzugefügt!');
  loadState();
}
async function addAddon() {
  const manifestUrl = document.getElementById('addonUrl').value.trim();
  if (!manifestUrl) { alert('Bitte eine manifest.json URL eingeben'); return; }
  const r = await fetch('/api/addons', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({ manifestUrl })
  });
  if (r.ok) {
    document.getElementById('addonUrl').value = '';
    showToast('Addon installiert!');
  } else {
    alert('Addon konnte nicht geladen werden (manifest.json prüfen)');
  }
}
async function openSource(s) {
  await fetch('/api/open', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify(s) });
  showToast('Wird auf dem Fire TV geöffnet...');
}
async function moveSource(id, delta) {
  await fetch('/api/sources/move', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({id, delta}) });
  loadState();
}
async function delSource(id) {
  await fetch('/api/sources/delete', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({id}) });
  showToast('Quelle entfernt');
  loadState();
}
async function saveSettings() {
  await fetch('/api/settings', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({
      preferredAudioLang: document.getElementById('audioLang').value,
      preferredSubtitleLang: document.getElementById('subLang').value,
      maxQuality: document.getElementById('maxQuality').value,
      dolbyAtmosPassthrough: document.getElementById('atmos').checked,
      adblockEnabled: document.getElementById('adblock').checked,
      blockPopups: document.getElementById('popups').checked,
      autoLaunchNativePlayer: document.getElementById('autoPlayer').checked,
      autoPlayNextEpisode: document.getElementById('autoNext').checked
    })
  });
  showToast('TV-Einstellungen aktualisiert!');
}
loadState();
</script>
</body>
</html>
        """.trimIndent()
    }
}
