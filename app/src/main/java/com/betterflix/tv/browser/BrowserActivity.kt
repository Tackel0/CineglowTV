package com.betterflix.tv.browser

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.betterflix.tv.BetterFlixApp
import com.betterflix.tv.data.DetectedStream
import com.betterflix.tv.data.RemoteCommand
import com.betterflix.tv.data.WebEpisodeItem
import com.betterflix.tv.data.WebSearchItem
import com.betterflix.tv.data.WebServerOption
import com.betterflix.tv.player.PlayerActivity
import com.betterflix.tv.ui.components.RemotePosterImage
import com.betterflix.tv.ui.theme.BetterFlixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

/**
 * Smart Fire TV & Tablet Site Hub powered by Mozilla GeckoView + uBlock Origin + BetterFlix Shield.
 *
 * Defaults to a clean, ad-free, remote-first native TV/Tablet UI ("TV-Modus") with:
 * - Native Search Bar that searches directly inside the opened streaming website
 * - Native Poster Cards Grid for search results & titles
 * - Automatic Season/Episode picker
 * - Automatic Streaming Source / Server Scanner ("Alle Quellen durchsuchen") + 1-click Media3 4K/Atmos playback
 * - 1-click switch to full Web View ("Web-Modus") whenever needed
 */
class BrowserActivity : AppCompatActivity() {

    private lateinit var app: BetterFlixApp
    private lateinit var geckoView: GeckoView
    private lateinit var geckoSession: GeckoSession
    private lateinit var cursorView: VirtualCursorView

    private val currentUrl = MutableStateFlow("")
    private val currentTitle = MutableStateFlow("")
    private val loadProgress = MutableStateFlow(0)
    private val canGoBack = MutableStateFlow(false)
    private val isTvHubMode = MutableStateFlow(true)
    private val isTouchMode = MutableStateFlow(false)
    private val isScanningServers = MutableStateFlow(false)
    private val searchQueryText = MutableStateFlow("")
    private val statusNotice = MutableStateFlow<String?>(null)

    private var initialSearchQuery: String = ""
    private var initialSearchSubmitted = false
    private var inHtmlFullscreen = false
    private var autoLaunchedForUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        app = application as BetterFlixApp
        val initialUrl = intent.getStringExtra(EXTRA_URL) ?: "https://studio.blender.org/films/"
        val initialTitle = intent.getStringExtra(EXTRA_TITLE) ?: ""
        initialSearchQuery = intent.getStringExtra(EXTRA_INITIAL_SEARCH).orEmpty().trim()
        searchQueryText.value = initialSearchQuery
        currentUrl.value = initialUrl
        currentTitle.value = initialTitle

        val uiMode = (getSystemService(UI_MODE_SERVICE) as? UiModeManager)?.currentModeType
        val isTvDevice = uiMode == Configuration.UI_MODE_TYPE_TELEVISION
        isTouchMode.value = !isTvDevice

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.parseColor("#080B12"))
        }

        // GeckoView runs underneath (always live for rendering, uBlock Origin & stream sniffing)
        geckoView = GeckoView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isFocusable = false
            isFocusableInTouchMode = false
        }

        cursorView = VirtualCursorView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            targetView = geckoView
            cursorEnabled = false // Only active in Web-Modus on Fire TV
        }

        val overlayCompose = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                BetterFlixTheme {
                    SiteHubAndBrowserOverlay()
                }
            }
        }

        root.addView(geckoView)
        root.addView(cursorView)
        root.addView(overlayCompose)
        setContentView(root)

        setupGeckoSession(initialUrl)
        observeStreamsAndRemoteCommands()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN && ev.deviceId > 0) {
            if (!isTouchMode.value) {
                isTouchMode.value = true
                updateCursorState()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun setupGeckoSession(startUrl: String) {
        val settings = app.repository.settings.value
        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .useTrackingProtection(settings.adblockEnabled)
            .suspendMediaWhenInactive(false)
            .userAgentMode(
                if (settings.desktopUserAgent) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (settings.desktopUserAgent) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .displayMode(GeckoSessionSettings.DISPLAY_MODE_FULLSCREEN)
            .build()

        geckoSession = GeckoSession(sessionSettings)

        // CRITICAL FIX for embedded web video players: grant autoplay, storage access & EME/media permissions!
        geckoSession.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                return when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_TRACKING ->
                        GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                    else ->
                        GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
            }
        }

        geckoSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank()) {
                    currentUrl.value = url
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBackFlag: Boolean) {
                canGoBack.value = canGoBackFlag
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                // Strictly block popup ad tabs
                statusNotice.value = "🛡️ Popup blockiert"
                return null
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri
                if (uri.startsWith("intent://") || uri.startsWith("market://")) {
                    statusNotice.value = "🛡️ Weiterleitung blockiert"
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }

        geckoSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) currentTitle.value = title
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                inHtmlFullscreen = fullScreen
            }
        }

        geckoSession.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loadProgress.value = 12
                autoLaunchedForUrl = null
                isScanningServers.value = false
                app.geckoManager.resetPageDetections()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                loadProgress.value = progress
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loadProgress.value = 100
                app.geckoManager.rescanPage()
                if (initialSearchQuery.isNotBlank() && !initialSearchSubmitted) {
                    initialSearchSubmitted = true
                    triggerSiteSearch(initialSearchQuery)
                }
            }
        }

        val runtime = app.geckoManager.getRuntime()
        geckoSession.open(runtime)
        geckoView.setSession(geckoSession)
        app.geckoManager.syncConfigToExtension()
        geckoSession.loadUri(startUrl)
        app.repository.recordVisit(currentTitle.value, startUrl, isDirectStream = false)
    }

    private fun observeStreamsAndRemoteCommands() {
        lifecycleScope.launch {
            app.geckoManager.detectedStreams.collect { streams ->
                val settings = app.repository.settings.value
                if (settings.autoLaunchNativePlayer && streams.isNotEmpty() && !isScanningServers.value) {
                    val top = streams.first()
                    if (autoLaunchedForUrl != top.url) {
                        autoLaunchedForUrl = top.url
                        launchNativePlayer(top)
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                app.repository.remoteCommands.collect { cmd ->
                    when (cmd) {
                        is RemoteCommand.OpenBrowser -> geckoSession.loadUri(cmd.url)
                        is RemoteCommand.PlayStream -> {
                            PlayerActivity.start(
                                context = this@BrowserActivity,
                                streamUrl = cmd.url,
                                title = cmd.title,
                                sourcePageUrl = cmd.sourcePageUrl,
                                mimeType = cmd.mimeType,
                                headers = cmd.headers,
                                subtitleUrls = listOfNotNull(cmd.subtitleUrl),
                                resumePositionMs = cmd.resumePositionMs
                            )
                        }
                    }
                }
            }
        }
    }

    private fun triggerSiteSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        searchQueryText.value = clean
        statusNotice.value = "🔍 Suche „$clean“ auf dieser Website..."
        app.geckoManager.submitSiteSearch(clean)
    }

    private fun triggerScanAllSources() {
        isScanningServers.value = true
        statusNotice.value = "📡 Durchsuche alle Streaming-Quellen & stoße Player an..."
        app.geckoManager.scanAllServers()
        app.geckoManager.triggerEmbeddedPlayerPlay()
        lifecycleScope.launch {
            delay(8500)
            isScanningServers.value = false
            val count = app.geckoManager.detectedStreams.value.size
            statusNotice.value = if (count > 0) "✅ $count Stream(s) gefunden!" else "Tipp: Wechsle kurz in „Web-Ansicht“ und klicke Play — dann erscheint der Stream oben!"
        }
    }

    private fun launchNativePlayer(stream: DetectedStream) {
        val allStreams = app.geckoManager.detectedStreams.value
        val subs = app.geckoManager.detectedSubtitles.value
        val nextEp = app.geckoManager.detectedNextEpisode.value
        val resumePos = app.repository.findResumePosition(stream.url)

        PlayerActivity.start(
            context = this,
            streamUrl = stream.url,
            title = currentTitle.value.ifBlank { "CineglowTV Stream" },
            sourcePageUrl = currentUrl.value,
            mimeType = stream.mimeType,
            headers = stream.headers,
            subtitleUrls = subs.map { it.url },
            alternativeStreamUrls = allStreams.map { it.url },
            alternativeStreamLabels = allStreams.map {
                (it.qualityHint.ifBlank { "Stream" }) + " • " + it.url.takeLast(32)
            },
            alternativeStreamMimes = allStreams.map { it.mimeType },
            resumePositionMs = resumePos,
            nextEpisodeUrl = nextEp?.first,
            nextEpisodeTitle = nextEp?.second
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        if (event.action == KeyEvent.ACTION_DOWN && isDpadKey(code) && isTouchMode.value) {
            isTouchMode.value = false
            updateCursorState()
        }

        // MENU button toggles smoothly between TV-Modus (ad-free native UI) and Web-Modus
        if (event.action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO)
        ) {
            isTvHubMode.value = !isTvHubMode.value
            updateCursorState()
            return true
        }

        // PLAY button immediately launches the best detected stream in Media3 4K/Atmos player
        if (event.action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY)
        ) {
            val top = app.geckoManager.detectedStreams.value.firstOrNull()
            if (top != null) {
                launchNativePlayer(top)
                return true
            }
        }

        if (code == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
            when {
                inHtmlFullscreen -> {
                    geckoSession.exitFullScreen()
                    return true
                }
                !isTvHubMode.value -> {
                    // Return from raw Web-Modus back to clean TV-Modus first
                    isTvHubMode.value = true
                    updateCursorState()
                    return true
                }
                canGoBack.value -> {
                    geckoSession.goBack()
                    return true
                }
                else -> {
                    finish()
                    return true
                }
            }
        }

        // Route D-Pad to virtual cursor ONLY in raw Web-Modus on Fire TV
        if (!isTvHubMode.value && !isTouchMode.value) {
            if (event.action == KeyEvent.ACTION_DOWN && cursorView.handleKeyDown(code, event)) {
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && cursorView.handleKeyUp(code)) {
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun isDpadKey(code: Int): Boolean = code in setOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER
    )

    private fun updateCursorState() {
        cursorView.cursorEnabled = !isTvHubMode.value && !isTouchMode.value
    }

    @Composable
    private fun SiteHubAndBrowserOverlay() {
        val tvMode by isTvHubMode.collectAsState()
        val url by currentUrl.collectAsState()
        val title by currentTitle.collectAsState()
        val progress by loadProgress.collectAsState()
        val streams by app.geckoManager.detectedStreams.collectAsState()
        val cards by app.geckoManager.pageCards.collectAsState()
        val episodes by app.geckoManager.pageEpisodes.collectAsState()
        val servers by app.geckoManager.pageServers.collectAsState()
        val pageCookie by app.geckoManager.pageCookie.collectAsState()
        val blockedCount by app.geckoManager.blockedAdsCount.collectAsState()
        val uBlockStatus by app.geckoManager.uBlockStatus.collectAsState()
        val scanning by isScanningServers.collectAsState()
        val notice by statusNotice.collectAsState()
        val query by searchQueryText.collectAsState()
        val touchMode by isTouchMode.collectAsState()

        LaunchedEffect(notice) {
            if (notice != null) {
                delay(3200)
                statusNotice.value = null
            }
        }

        if (!tvMode) {
            // Compact Web-Modus floating bar (top) so user can switch right back to TV-Modus or launch 4K player
            Box(modifier = Modifier.fillMaxSize()) {
                if (progress in 1..99) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress / 100f)
                            .height(3.dp)
                            .background(Color(0xFFE50914))
                            .align(Alignment.TopStart)
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (streams.isNotEmpty()) {
                        SmallPillButton(
                            icon = Icons.Default.PlayArrow,
                            label = "4K/Atmos Player (${streams.size})",
                            accent = true,
                            onClick = { launchNativePlayer(streams.first()) }
                        )
                    }
                    SmallPillButton(
                        icon = Icons.Default.Tv,
                        label = if (touchMode) "TV-Modus" else "TV-Modus [MENÜ]",
                        accent = false,
                        onClick = {
                            isTvHubMode.value = true
                            updateCursorState()
                        }
                    )
                }
            }
            return
        }

        // DEFAULT: Clean, Ad-Free, Native Fire TV & Tablet Smart Hub UI
        // Focus the "Suchen" button (not the TextField directly) so Android TV doesn't auto-pop the keyboard over the posters!
        val primaryBtnFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { primaryBtnFocus.requestFocus() }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF0D1322), Color(0xFF070A10)))
                )
        ) {
            val isCompact = maxWidth < 720.dp
            val gridColumns = if (isCompact) 2 else if (maxWidth < 1020.dp) 3 else 4
            val hPad = if (isCompact) 16.dp else 32.dp

            Column(modifier = Modifier.fillMaxSize()) {
                // Loading indicator bar
                if (progress in 1..99) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress / 100f)
                            .height(3.dp)
                            .background(Color(0xFFE50914))
                    )
                }

                // TOP BAR: Back / Home + Native Search Bar + Mode Switch + Adblock Shield
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF101726))
                        .padding(horizontal = hPad, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmallPillButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            label = "Zurück",
                            onClick = {
                                if (canGoBack.value) geckoSession.goBack() else finish()
                            }
                        )
                        SmallPillButton(
                            icon = Icons.Default.Home,
                            label = "Start",
                            onClick = { finish() }
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title.ifBlank { "Website Hub" },
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${if (uBlockStatus.isNotBlank()) "🛡️ $uBlockStatus • " else ""}🛡️ $blockedCount Ads blockiert • $url",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!isCompact) {
                            SmallPillButton(
                                icon = Icons.Default.BookmarkAdd,
                                label = "Merken",
                                onClick = {
                                    val added = app.repository.toggleLibraryItem(
                                        title = title.ifBlank { "Serie / Film" },
                                        url = url,
                                        type = "website"
                                    )
                                    statusNotice.value = if (added) "❤️ Zur Bibliothek hinzugefügt" else "Aus Bibliothek entfernt"
                                }
                            )
                        }
                        SmallPillButton(
                            icon = Icons.Default.Refresh,
                            label = "Neu",
                            onClick = { geckoSession.reload() }
                        )
                        SmallPillButton(
                            icon = Icons.Default.Language,
                            label = "Web-Ansicht",
                            onClick = {
                                isTvHubMode.value = false
                                updateCursorState()
                            }
                        )
                    }

                    // BIG NATIVE FIRE TV & TABLET SEARCH BAR (searches inside the current website!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { searchQueryText.value = it },
                            placeholder = {
                                Text(
                                    "Serie oder Film auf dieser Website suchen (OK für Tastatur / Sprache)...",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFFE50914))
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { triggerSiteSearch(query) }),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = Color(0xFF0A0F1A),
                                unfocusedContainerColor = Color(0xFF0A0F1A),
                                focusedBorderColor = Color(0xFFE50914),
                                unfocusedBorderColor = Color(0xFF334155)
                            )
                        )

                        SmallPillButton(
                            icon = Icons.Default.Search,
                            label = "Suchen",
                            accent = true,
                            modifier = Modifier.focusRequester(primaryBtnFocus),
                            onClick = { triggerSiteSearch(query) }
                        )

                        if (servers.isNotEmpty() || streams.isNotEmpty()) {
                            SmallPillButton(
                                icon = Icons.Default.Radar,
                                label = if (scanning) "Scanne..." else "Quellen scannen",
                                accent = streams.isEmpty(),
                                onClick = { triggerScanAllSources() }
                            )
                        }
                    }

                    if (notice != null) {
                        Text(
                            text = notice!!,
                            color = Color(0xFF38BDF8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // MAIN SCROLLABLE NATIVE TV/TABLET CONTENT
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = hPad, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    // 1. DIRECT PLAYABLE STREAMS (4K / Dolby Atmos Media3 Ready!)
                    if (streams.isNotEmpty()) {
                        item {
                            Column {
                                Text(
                                    text = "▶ Abspielbare Streams — Direkt im 4K / Dolby Atmos Player starten (${streams.size})",
                                    color = Color(0xFF4ADE80),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(streams) { stream ->
                                        StreamLaunchCard(
                                            stream = stream,
                                            onClick = { launchNativePlayer(stream) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. DETECTED STREAMING SERVERS / HOSTERS / MIRRORS ON THIS PAGE
                    if (servers.isNotEmpty()) {
                        item {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "📡 Streaming-Quellen / Server dieser Seite (${servers.size})",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (scanning) {
                                        CircularProgressIndicator(
                                            color = Color(0xFFE50914),
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(servers) { srv ->
                                        ServerOptionCard(
                                            server = srv,
                                            onClick = {
                                                app.geckoManager.clearStreamsOnly()
                                                statusNotice.value = "📡 Lade Quelle „${srv.label}“..."
                                                if (srv.targetUrl.startsWith("http") && srv.targetUrl != url) {
                                                    geckoSession.loadUri(srv.targetUrl)
                                                } else {
                                                    app.geckoManager.activateServerOption(srv.id)
                                                    app.geckoManager.triggerEmbeddedPlayerPlay()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. DETECTED SEASONS & EPISODES (with Season Filter Tabs!)
                    if (episodes.isNotEmpty()) {
                        item {
                            val distinctSeasons = episodes.mapNotNull { it.season }.distinct().sorted()
                            var chosenSeason by remember(distinctSeasons) { mutableStateOf(distinctSeasons.firstOrNull()) }
                            val shownEpisodes = if (chosenSeason != null && distinctSeasons.size > 1) {
                                episodes.filter { it.season == chosenSeason }
                            } else {
                                episodes
                            }

                            Column {
                                Text(
                                    text = "📺 Staffeln & Folgen (${episodes.size})",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (distinctSeasons.size > 1) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(distinctSeasons) { sNum ->
                                            SmallPillButton(
                                                icon = Icons.Default.Tv,
                                                label = "Staffel $sNum",
                                                accent = chosenSeason == sNum,
                                                onClick = { chosenSeason = sNum }
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(shownEpisodes) { ep ->
                                        EpisodeChipCard(
                                            episode = ep,
                                            onClick = {
                                                statusNotice.value = "📺 Öffne ${ep.label}..."
                                                app.geckoManager.resetPageDetections()
                                                geckoSession.loadUri(ep.url)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. SEARCH RESULTS & PAGE MEDIA CARDS (Responsive Poster Grid)
                    if (cards.isNotEmpty()) {
                        item {
                            Text(
                                text = "🎬 Gefundene Serien & Filme (${cards.size})",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val rows = cards.chunked(gridColumns)
                        items(rows) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                rowItems.forEach { card ->
                                    MediaPosterCard(
                                        item = card,
                                        referer = url,
                                        cookie = pageCookie,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            statusNotice.value = "🎬 Öffne „${card.title}“..."
                                            app.geckoManager.resetPageDetections()
                                            geckoSession.loadUri(card.url)
                                        }
                                    )
                                }
                                repeat(gridColumns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else if (streams.isEmpty() && servers.isEmpty() && episodes.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF121826))
                                    .border(1.dp, Color(0xFF243047), RoundedCornerShape(16.dp))
                                    .padding(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (progress in 1..99) {
                                        CircularProgressIndicator(color = Color(0xFFE50914))
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text("Lade Seite & prüfe Quellen (werbefrei)...", color = Color.White, fontSize = 15.sp)
                                    } else {
                                        Text(
                                            text = "Nutze oben die Suchleiste für Serien & Filme oder wechsle kurz auf „Web-Ansicht“.",
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 15.sp
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        SmallPillButton(
                                            icon = Icons.Default.Language,
                                            label = "In Web-Ansicht wechseln",
                                            accent = true,
                                            onClick = {
                                                isTvHubMode.value = false
                                                updateCursorState()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StreamLaunchCard(stream: DetectedStream, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "streamCard")
        Row(
            modifier = Modifier
                .width(290.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(14.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF143524))
                .border(
                    width = if (focused) 2.5.dp else 1.5.dp,
                    color = if (focused) Color.White else Color(0xFF22C55E),
                    shape = RoundedCornerShape(14.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stream.qualityHint.ifBlank { "Direkter Stream" },
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = stream.url.substringAfter("://").take(38),
                    color = Color(0xFFDCFCE7),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    @Composable
    private fun ServerOptionCard(server: WebServerOption, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "srvCard")
        val bg = when {
            focused -> Color(0xFFE50914)
            server.isActive -> Color(0xFF1E3A5F)
            else -> Color(0xFF1A2234)
        }
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(server.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (server.languageHint.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF0F172A))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(server.languageHint, color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    @Composable
    private fun EpisodeChipCard(episode: WebEpisodeItem, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "epCard")
        val bg = when {
            focused -> Color(0xFFE50914)
            episode.isActive -> Color(0xFF7F1D1D)
            else -> Color(0xFF1A2234)
        }
        Box(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = episode.label,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }

    @Composable
    private fun MediaPosterCard(
        item: WebSearchItem,
        referer: String,
        cookie: String,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "posterCard")
        Column(
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(14.dp))
                .background(if (focused) Color(0xFF1F2937) else Color(0xFF121826))
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color(0xFFE50914) else Color(0xFF243047),
                    shape = RoundedCornerShape(14.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
        ) {
            RemotePosterImage(
                url = item.imageUrl,
                referer = referer,
                cookie = cookie,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            )
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp)
            )
        }
    }

    @Composable
    private fun SmallPillButton(
        icon: ImageVector,
        label: String,
        accent: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "pillBtn")
        val bg = when {
            focused -> Color(0xFFE50914)
            accent -> Color(0xFF991B1B)
            else -> Color(0xFF1E293B)
        }
        Row(
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(10.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }

    override fun onDestroy() {
        geckoSession.close()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_INITIAL_SEARCH = "extra_initial_search"

        fun start(context: Context, url: String, title: String = "", initialSearch: String = "") {
            val intent = Intent(context, BrowserActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                if (initialSearch.isNotBlank()) putExtra(EXTRA_INITIAL_SEARCH, initialSearch)
            }
            context.startActivity(intent)
        }
    }
}
