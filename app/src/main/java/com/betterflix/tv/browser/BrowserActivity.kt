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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.betterflix.tv.BetterFlixApp
import com.betterflix.tv.data.DetectedStream
import com.betterflix.tv.data.RemoteCommand
import com.betterflix.tv.player.PlayerActivity
import com.betterflix.tv.ui.theme.BetterFlixTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

class BrowserActivity : AppCompatActivity() {

    private lateinit var app: BetterFlixApp
    private lateinit var geckoView: GeckoView
    private lateinit var geckoSession: GeckoSession
    private lateinit var cursorView: VirtualCursorView

    private val currentUrl = MutableStateFlow("")
    private val currentTitle = MutableStateFlow("")
    private val loadProgress = MutableStateFlow(0)
    private val canGoBack = MutableStateFlow(false)
    private val isMenuOpen = MutableStateFlow(false)
    private val isStreamPickerOpen = MutableStateFlow(false)
    private val isTouchMode = MutableStateFlow(false)
    private val statusNotice = MutableStateFlow<String?>(null)
    private var inHtmlFullscreen = false
    private var autoLaunchedForUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        app = application as BetterFlixApp
        val initialUrl = intent.getStringExtra(EXTRA_URL) ?: "https://studio.blender.org/films/"
        val initialTitle = intent.getStringExtra(EXTRA_TITLE) ?: ""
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
            setBackgroundColor(android.graphics.Color.BLACK)
        }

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
            cursorEnabled = isTvDevice
        }

        val hudCompose = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                BetterFlixTheme {
                    BrowserHudOverlay()
                }
            }
        }

        root.addView(geckoView)
        root.addView(cursorView)
        root.addView(hudCompose)
        setContentView(root)

        setupGeckoSession(initialUrl)
        observeStreamsAndRemoteCommands()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // On tablets/phones, automatically hide the virtual D-Pad cursor when user touches the screen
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

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession>? {
                if (app.repository.settings.value.blockPopups) {
                    statusNotice.value = "🛡️ Popup blockiert"
                    return null
                }
                session.loadUri(uri)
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
                if (!title.isNullOrBlank()) {
                    currentTitle.value = title
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                inHtmlFullscreen = fullScreen
            }
        }

        geckoSession.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loadProgress.value = 10
                autoLaunchedForUrl = null
                app.geckoManager.resetPageDetections()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                loadProgress.value = progress
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loadProgress.value = 100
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
                if (settings.autoLaunchNativePlayer && streams.isNotEmpty()) {
                    val top = streams.first()
                    if (autoLaunchedForUrl != top.url) {
                        autoLaunchedForUrl = top.url
                        launchNativePlayer(top)
                    }
                }
            }
        }
        lifecycleScope.launch {
            app.repository.remoteCommands.collect { cmd ->
                when (cmd) {
                    is RemoteCommand.OpenBrowser -> {
                        isMenuOpen.value = false
                        isStreamPickerOpen.value = false
                        updateCursorState()
                        geckoSession.loadUri(cmd.url)
                    }
                    is RemoteCommand.PlayStream -> {
                        PlayerActivity.start(
                            context = this@BrowserActivity,
                            streamUrl = cmd.url,
                            title = cmd.title,
                            sourcePageUrl = cmd.sourcePageUrl,
                            headers = cmd.headers,
                            subtitleUrls = listOfNotNull(cmd.subtitleUrl),
                            resumePositionMs = cmd.resumePositionMs
                        )
                    }
                }
            }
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
            title = currentTitle.value.ifBlank { "BetterFlix Stream" },
            sourcePageUrl = currentUrl.value,
            headers = stream.headers,
            subtitleUrls = subs.map { it.url },
            alternativeStreamUrls = allStreams.map { it.url },
            alternativeStreamLabels = allStreams.map {
                (it.qualityHint.ifBlank { "Stream" }) + " • " + it.url.takeLast(32)
            },
            resumePositionMs = resumePos,
            nextEpisodeUrl = nextEp?.first,
            nextEpisodeTitle = nextEp?.second
        )
    }

    private fun openStreamAction() {
        val streams = app.geckoManager.detectedStreams.value
        when {
            streams.size == 1 -> {
                isMenuOpen.value = false
                updateCursorState()
                launchNativePlayer(streams.first())
            }
            streams.size > 1 -> {
                isMenuOpen.value = false
                isStreamPickerOpen.value = true
                updateCursorState()
            }
            else -> {
                Toast.makeText(
                    this,
                    "Starte zuerst kurz das Video auf der Website — BetterFlix erkennt den Stream automatisch.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        // Switch seamlessly to Fire TV D-Pad mode when remote navigation keys are pressed
        if (event.action == KeyEvent.ACTION_DOWN && isDpadKey(code) && isTouchMode.value) {
            isTouchMode.value = false
            updateCursorState()
        }

        if (event.action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO || code == KeyEvent.KEYCODE_BOOKMARK)
        ) {
            if (isStreamPickerOpen.value) {
                isStreamPickerOpen.value = false
            } else {
                isMenuOpen.value = !isMenuOpen.value
            }
            updateCursorState()
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN &&
            (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY)
        ) {
            val streams = app.geckoManager.detectedStreams.value
            if (streams.isNotEmpty()) {
                openStreamAction()
                return true
            }
        }

        if (code == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN) {
            when {
                isStreamPickerOpen.value -> {
                    isStreamPickerOpen.value = false
                    updateCursorState()
                    return true
                }
                isMenuOpen.value -> {
                    isMenuOpen.value = false
                    updateCursorState()
                    return true
                }
                inHtmlFullscreen -> {
                    geckoSession.exitFullScreen()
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

        if (!isMenuOpen.value && !isStreamPickerOpen.value && !isTouchMode.value) {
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
        cursorView.cursorEnabled = !isTouchMode.value && !isMenuOpen.value && !isStreamPickerOpen.value
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun BrowserHudOverlay() {
        val url by currentUrl.collectAsState()
        val title by currentTitle.collectAsState()
        val progress by loadProgress.collectAsState()
        val streams by app.geckoManager.detectedStreams.collectAsState()
        val blockedCount by app.geckoManager.blockedAdsCount.collectAsState()
        val settings by app.repository.settings.collectAsState()
        val menuOpen by isMenuOpen.collectAsState()
        val pickerOpen by isStreamPickerOpen.collectAsState()
        val touchMode by isTouchMode.collectAsState()
        val notice by statusNotice.collectAsState()

        LaunchedEffect(notice) {
            if (notice != null) {
                kotlinx.coroutines.delay(2400)
                statusNotice.value = null
            }
        }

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

            // Floating status / Tablet touch quick-controls pill (top-right)
            if (!menuOpen && !pickerOpen) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (notice != null) {
                        StatusChip(text = notice!!, bg = Color(0xDD1E293B))
                    }
                    if (streams.isNotEmpty()) {
                        StatusChip(
                            text = if (touchMode) "▶ 4K/Atmos Player (${streams.size})"
                            else "▶ ${streams.size} Stream(s) • [PLAY/MENÜ] 4K Player",
                            bg = Color(0xF0E50914),
                            onClick = if (touchMode) ({ openStreamAction() }) else null
                        )
                    } else {
                        StatusChip(
                            text = if (touchMode) "🛡️ $blockedCount Ads" else "🛡️ $blockedCount Ads • [MENÜ]",
                            bg = Color(0xCC0F172A),
                            onClick = if (touchMode) ({
                                isMenuOpen.value = true
                                updateCursorState()
                            }) else null
                        )
                    }
                    if (touchMode) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xDD1E293B))
                                .border(1.dp, Color(0xFF475569), RoundedCornerShape(20.dp))
                                .clickable {
                                    isMenuOpen.value = true
                                    updateCursorState()
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Menu, contentDescription = "Menü", tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Menü", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Browser Action Menu Overlay (Works smoothly with both Fire TV D-Pad & Tablet Touch)
            if (menuOpen) {
                val firstFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    runCatching { firstFocus.requestFocus() }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xAA000000))
                        .clickable {
                            isMenuOpen.value = false
                            updateCursorState()
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(Color(0xF5101522))
                            .clickable(enabled = false) {}
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title.ifBlank { "BetterFlix Browser" },
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = url,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusChip(
                                text = "🛡️ $blockedCount Ads",
                                bg = Color(0xFF1E293B)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HudActionButton(
                                icon = Icons.Default.PlayArrow,
                                label = if (streams.isNotEmpty()) "4K/Atmos Player (${streams.size})" else "Kein Stream erkannt",
                                accent = streams.isNotEmpty(),
                                modifier = Modifier.focusRequester(firstFocus),
                                onClick = { openStreamAction() }
                            )

                            HudActionButton(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                label = "Zurück",
                                onClick = {
                                    if (canGoBack.value) geckoSession.goBack()
                                    isMenuOpen.value = false
                                    updateCursorState()
                                }
                            )

                            HudActionButton(
                                icon = Icons.Default.Refresh,
                                label = "Neu laden",
                                onClick = {
                                    geckoSession.reload()
                                    isMenuOpen.value = false
                                    updateCursorState()
                                }
                            )

                            HudActionButton(
                                icon = Icons.Default.Shield,
                                label = if (settings.adblockEnabled) "Adblock: AN" else "Adblock: AUS",
                                onClick = {
                                    app.repository.updateSettings { it.copy(adblockEnabled = !it.adblockEnabled) }
                                    app.geckoManager.syncConfigToExtension()
                                    geckoSession.reload()
                                    isMenuOpen.value = false
                                    updateCursorState()
                                }
                            )

                            HudActionButton(
                                icon = Icons.Default.BookmarkAdd,
                                label = "Als Quelle speichern",
                                onClick = {
                                    app.repository.addSource(name = title, rawUrl = url)
                                    statusNotice.value = "⭐ Quelle gespeichert"
                                    isMenuOpen.value = false
                                    updateCursorState()
                                }
                            )

                            HudActionButton(
                                icon = Icons.Default.Home,
                                label = "Startseite",
                                onClick = { finish() }
                            )

                            HudActionButton(
                                icon = Icons.Default.Close,
                                label = "Schließen",
                                onClick = {
                                    isMenuOpen.value = false
                                    updateCursorState()
                                }
                            )
                        }
                    }
                }
            }

            // Detected Streams Picker Modal
            if (pickerOpen) {
                val listFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    runCatching { listFocus.requestFocus() }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xCC000000))
                        .clickable {
                            isStreamPickerOpen.value = false
                            updateCursorState()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color(0xFF121826),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(18.dp))
                            .clickable(enabled = false) {}
                    ) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Erkannte Video-Streams (Media3 4K / Atmos)",
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                HudActionButton(
                                    icon = Icons.Default.Close,
                                    label = "Schließen",
                                    onClick = {
                                        isStreamPickerOpen.value = false
                                        updateCursorState()
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Wähle einen Stream — Sprache, Untertitel, Fortschritt & Atmos-Passthrough werden automatisch angewendet.",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(14.dp))

                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.height(300.dp)
                            ) {
                                items(streams) { stream ->
                                    var focused by remember { mutableStateOf(false) }
                                    val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "streamScale")
                                    val isFirst = streams.firstOrNull() == stream
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer { scaleX = scale; scaleY = scale }
                                            .then(if (isFirst) Modifier.focusRequester(listFocus) else Modifier)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (focused) Color(0xFFE50914) else Color(0xFF1E293B))
                                            .border(
                                                width = if (focused) 2.dp else 1.dp,
                                                color = if (focused) Color.White else Color(0xFF334155),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .clickable {
                                                isStreamPickerOpen.value = false
                                                updateCursorState()
                                                launchNativePlayer(stream)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stream.qualityHint.ifBlank { "Video Stream" },
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp
                                            )
                                            Text(
                                                text = stream.url,
                                                color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8),
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White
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
    private fun StatusChip(text: String, bg: Color, onClick: (() -> Unit)? = null) {
        val base = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 12.dp, vertical = 7.dp)
        Box(modifier = base) {
            Text(text = text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable
    private fun HudActionButton(
        icon: ImageVector,
        label: String,
        accent: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "hudBtn")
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
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    override fun onDestroy() {
        geckoSession.close()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"

        fun start(context: Context, url: String, title: String = "") {
            val intent = Intent(context, BrowserActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
            }
            context.startActivity(intent)
        }
    }
}
