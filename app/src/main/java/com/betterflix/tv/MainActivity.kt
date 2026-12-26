package com.betterflix.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.betterflix.tv.browser.BrowserActivity
import com.betterflix.tv.companion.QrCodeGenerator
import com.betterflix.tv.data.AppSettings
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.LanguageOptions
import com.betterflix.tv.data.RemoteCommand
import com.betterflix.tv.data.StreamingSource
import com.betterflix.tv.data.VideoQualityPreference
import com.betterflix.tv.data.WatchProgress
import com.betterflix.tv.player.PlayerActivity
import com.betterflix.tv.ui.theme.BetterFlixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var app: BetterFlixApp

    private enum class NavTab(val label: String, val icon: ImageVector) {
        HOME("Start", Icons.Default.Home),
        SEARCH("Suchen", Icons.Default.Search),
        QR("QR-Sync", Icons.Default.QrCode2),
        SETTINGS("Optionen", Icons.Default.Settings)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as BetterFlixApp

        // Pre-warm GeckoView & auto-install uBlock Origin in background so ads are blocked immediately!
        lifecycleScope.launch {
            delay(400)
            runCatching { app.geckoManager.getRuntime() }
        }

        lifecycleScope.launch {
            app.repository.remoteCommands.collect { cmd ->
                when (cmd) {
                    is RemoteCommand.OpenBrowser -> {
                        BrowserActivity.start(this@MainActivity, cmd.url, cmd.title)
                    }
                    is RemoteCommand.PlayStream -> {
                        PlayerActivity.start(
                            context = this@MainActivity,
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

        setContent {
            BetterFlixTheme {
                CineglowRootScreen()
            }
        }
    }

    private fun openSource(source: StreamingSource, initialSearch: String = "") {
        if (source.isDirectStream) {
            val resumeMs = app.repository.findResumePosition(source.url)
            PlayerActivity.start(
                context = this,
                streamUrl = source.url,
                title = source.name,
                subtitleUrls = listOfNotNull(source.subtitleUrl),
                resumePositionMs = resumeMs
            )
        } else {
            BrowserActivity.start(this, source.url, source.name, initialSearch)
        }
    }

    private fun resumeWatchProgress(item: WatchProgress) {
        val resumePos = if (item.durationMs > 0L && item.progressFraction > 0.95f) 0L else item.positionMs
        PlayerActivity.start(
            context = this,
            streamUrl = item.streamUrl,
            title = item.title,
            sourcePageUrl = item.sourcePageUrl,
            headers = item.headers,
            subtitleUrls = item.subtitleUrls,
            resumePositionMs = resumePos,
            nextEpisodeUrl = item.nextEpisodeUrl,
            nextEpisodeTitle = item.nextEpisodeTitle
        )
    }

    private fun openNextEpisode(item: WatchProgress) {
        val nextUrl = item.nextEpisodeUrl ?: item.sourcePageUrl
        if (nextUrl.isBlank()) return
        val nextTitle = item.nextEpisodeTitle ?: "${item.seriesTitle.ifBlank { item.title }} (Nächste Folge)"
        if (!item.nextEpisodeIsPage && BetterFlixRepository.looksLikeDirectStream(nextUrl)) {
            PlayerActivity.start(
                context = this,
                streamUrl = nextUrl,
                title = nextTitle,
                sourcePageUrl = item.sourcePageUrl,
                headers = item.headers,
                resumePositionMs = 0L
            )
        } else {
            BrowserActivity.start(this, nextUrl, nextTitle)
        }
    }

    @Composable
    private fun CineglowRootScreen() {
        var currentTab by remember { mutableStateOf(NavTab.HOME) }
        val continueWatching by app.repository.continueWatching.collectAsState()
        val sources by app.repository.sources.collectAsState()
        val recent by app.repository.recentHistory.collectAsState()
        val settings by app.repository.settings.collectAsState()
        val serverUrl by app.companionServer.serverUrl.collectAsState()
        val uBlockStatus by app.geckoManager.uBlockStatus.collectAsState()

        BackHandler(enabled = currentTab != NavTab.HOME) {
            currentTab = NavTab.HOME
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF0E1424), Color(0xFF070A10)))
                )
        ) {
            val isPortraitTablet = maxWidth < 700.dp

            if (isPortraitTablet) {
                // Tablet Portrait Layout: Content + Bottom Navigation Bar
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f)) {
                        TabContent(
                            tab = currentTab,
                            isCompact = true,
                            continueWatching = continueWatching,
                            sources = sources,
                            recent = recent,
                            settings = settings,
                            serverUrl = serverUrl,
                            uBlockStatus = uBlockStatus,
                            onSelectTab = { currentTab = it }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0D1320))
                            .border(1.dp, Color(0xFF1E293B))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        NavTab.entries.forEach { tab ->
                            BottomNavItem(
                                tab = tab,
                                selected = currentTab == tab,
                                onClick = {
                                    if (tab == NavTab.QR) app.companionServer.refreshAddress()
                                    currentTab = tab
                                }
                            )
                        }
                    }
                }
            } else {
                // Fire TV & Landscape Tablet Layout: Classic Netflix-style Left Navigation Rail
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(116.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF0B101C))
                            .border(1.dp, Color(0xFF1B2436))
                            .padding(vertical = 22.dp, horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "CINE",
                            color = Color(0xFFE50914),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "GLOW",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = 2.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        NavTab.entries.forEach { tab ->
                            RailNavItem(
                                tab = tab,
                                selected = currentTab == tab,
                                onClick = {
                                    if (tab == NavTab.QR) app.companionServer.refreshAddress()
                                    currentTab = tab
                                }
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        // Shield / uBlock Indicator
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (settings.adblockEnabled) Color(0xFF4ADE80) else Color(0xFF64748B),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (settings.uBlockInstalled) "uBlock" else if (settings.adblockEnabled) "Shield" else "Aus",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        TabContent(
                            tab = currentTab,
                            isCompact = false,
                            continueWatching = continueWatching,
                            sources = sources,
                            recent = recent,
                            settings = settings,
                            serverUrl = serverUrl,
                            uBlockStatus = uBlockStatus,
                            onSelectTab = { currentTab = it }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun TabContent(
        tab: NavTab,
        isCompact: Boolean,
        continueWatching: List<WatchProgress>,
        sources: List<StreamingSource>,
        recent: List<StreamingSource>,
        settings: AppSettings,
        serverUrl: String,
        uBlockStatus: String,
        onSelectTab: (NavTab) -> Unit
    ) {
        when (tab) {
            NavTab.HOME -> HomeTabView(
                isCompact = isCompact,
                continueWatching = continueWatching,
                sources = sources,
                recent = recent,
                settings = settings,
                uBlockStatus = uBlockStatus,
                onGoSearch = { onSelectTab(NavTab.SEARCH) },
                onGoQr = {
                    app.companionServer.refreshAddress()
                    onSelectTab(NavTab.QR)
                }
            )
            NavTab.SEARCH -> SearchTabView(isCompact = isCompact, sources = sources)
            NavTab.QR -> QrSyncTabView(isCompact = isCompact, serverUrl = serverUrl)
            NavTab.SETTINGS -> SettingsTabView(
                isCompact = isCompact,
                settings = settings,
                sources = sources,
                uBlockStatus = uBlockStatus
            )
        }
    }

    @Composable
    private fun HomeTabView(
        isCompact: Boolean,
        continueWatching: List<WatchProgress>,
        sources: List<StreamingSource>,
        recent: List<StreamingSource>,
        settings: AppSettings,
        uBlockStatus: String,
        onGoSearch: () -> Unit,
        onGoQr: () -> Unit
    ) {
        val hPad = if (isCompact) 18.dp else 34.dp
        val initialFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { initialFocus.requestFocus() }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            // Hero Quick-Search & Status Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CineglowTV",
                            color = Color.White,
                            fontSize = if (isCompact) 24.sp else 30.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "🔊 ${LanguageOptions.labelFor(settings.preferredAudioLang)} • " +
                                "💬 ${LanguageOptions.labelFor(settings.preferredSubtitleLang)} • " +
                                (if (settings.dolbyAtmosPassthrough) "Dolby Atmos AN" else "Stereo") +
                                " • " + (uBlockStatus.ifBlank { if (settings.adblockEnabled) "Adblock AN" else "Adblock AUS" }),
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FocusButton(
                            icon = Icons.Default.Search,
                            label = "Serie / Film suchen",
                            accent = true,
                            modifier = if (continueWatching.isEmpty() && sources.isEmpty()) Modifier.focusRequester(initialFocus) else Modifier,
                            onClick = onGoSearch
                        )
                        if (!isCompact) {
                            FocusButton(
                                icon = Icons.Default.QrCode2,
                                label = "QR-Code",
                                onClick = onGoQr
                            )
                        }
                    }
                }
            }

            // 1. WEITER SCHAUEN (Always prominently at the top!)
            item {
                Column {
                    Text(
                        text = "▶ Weiter schauen",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (continueWatching.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF121826))
                                .border(1.dp, Color(0xFF243047), RoundedCornerShape(14.dp))
                                .padding(18.dp)
                        ) {
                            Text(
                                text = "Hier erscheinen automatisch deine zuletzt geschauten Serien & Filme mit Fortschrittsbalken und „Nächste Folge“-Button.",
                                color = Color(0xFF94A3B8),
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            itemsIndexed(continueWatching, key = { _, item -> item.id }) { idx, item ->
                                ContinueWatchingTile(
                                    item = item,
                                    modifier = if (idx == 0) Modifier.focusRequester(initialFocus) else Modifier,
                                    onResume = { resumeWatchProgress(item) },
                                    onNextEpisode = { openNextEpisode(item) }
                                )
                            }
                        }
                    }
                }
            }

            // 2. MEINE STREAMING-QUELLEN (Clean single-focus cards — predictable D-Pad navigation!)
            item {
                Column {
                    Text(
                        text = "📺 Meine Streaming-Websites & Quellen",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(sources, key = { _, item -> item.id }) { idx, src ->
                            CleanSourceCard(
                                rank = idx + 1,
                                source = src,
                                modifier = if (idx == 0 && continueWatching.isEmpty()) Modifier.focusRequester(initialFocus) else Modifier,
                                onClick = { openSource(src) }
                            )
                        }
                    }
                }
            }

            // 3. ZULETZT GEÖFFNET
            if (recent.isNotEmpty()) {
                item {
                    Column {
                        Text(
                            text = "🕒 Zuletzt geöffnet",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(recent) { item ->
                                CleanHistoryCard(item) { openSource(item) }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SearchTabView(isCompact: Boolean, sources: List<StreamingSource>) {
        var query by remember { mutableStateOf("") }
        var directUrl by remember { mutableStateOf("") }
        val hPad = if (isCompact) 18.dp else 36.dp
        val searchFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) {
            runCatching { searchFocus.requestFocus() }
        }

        val webSources = sources.filterNot { it.isDirectStream }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Text("🔍 Serie oder Film suchen", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Gib einen Titel ein und wähle unten deine Streaming-Website — CineglowTV öffnet sie werbefrei im TV-Modus, sucht automatisch und scannt alle verfügbaren Quellen.",
                    color = Color(0xFF94A3B8),
                    fontSize = 14.sp
                )
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Titel eingeben (z. B. Serien- oder Filmname)...", color = Color(0xFF64748B)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFFE50914)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val first = webSources.firstOrNull()
                        if (first != null && query.isNotBlank()) {
                            openSource(first, initialSearch = query)
                        }
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocus),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0xFF121826),
                        unfocusedContainerColor = Color(0xFF121826),
                        focusedBorderColor = Color(0xFFE50914),
                        unfocusedBorderColor = Color(0xFF334155)
                    )
                )
            }

            item {
                Text("Website zum Durchsuchen wählen:", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(webSources) { idx, src ->
                        CleanSourceCard(
                            rank = idx + 1,
                            source = src,
                            actionHint = if (query.isNotBlank()) "🔍 „$query“ suchen" else "Öffnen & suchen",
                            onClick = { openSource(src, initialSearch = query) }
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text("🌐 Oder beliebige Website / direkten 4K-Stream öffnen:", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = directUrl,
                        onValueChange = { directUrl = it },
                        placeholder = { Text("https://...", color = Color(0xFF64748B)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color(0xFF121826),
                            unfocusedContainerColor = Color(0xFF121826),
                            focusedBorderColor = Color(0xFFE50914),
                            unfocusedBorderColor = Color(0xFF334155)
                        )
                    )
                    FocusButton(
                        icon = Icons.Default.Language,
                        label = "Öffnen",
                        accent = true,
                        onClick = {
                            if (directUrl.isNotBlank()) {
                                val normalized = BetterFlixRepository.normalizeUrl(directUrl)
                                if (BetterFlixRepository.looksLikeDirectStream(normalized)) {
                                    PlayerActivity.start(this@MainActivity, normalized, "Direkt-Stream")
                                } else {
                                    BrowserActivity.start(this@MainActivity, normalized)
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun QrSyncTabView(isCompact: Boolean, serverUrl: String) {
        val qrBitmap = remember(serverUrl) {
            if (serverUrl.isNotBlank()) QrCodeGenerator.generate(serverUrl, 440) else null
        }
        val hPad = if (isCompact) 20.dp else 44.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isCompact) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    QrBox(qrBitmap)
                    QrInstructions(serverUrl)
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QrBox(qrBitmap)
                    Column(modifier = Modifier.weight(1f)) {
                        QrInstructions(serverUrl)
                    }
                }
            }
        }
    }

    @Composable
    private fun QrBox(qrBitmap: android.graphics.Bitmap?) {
        if (qrBitmap != null) {
            Box(
                modifier = Modifier
                    .size(250.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(12.dp)
            ) {
                Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    private fun QrInstructions(serverUrl: String) {
        Text("📱 Quellen per Handy hinzufügen", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "1. Verbinde dein Handy mit demselben WLAN.\n" +
                "2. Scanne den QR-Code mit der Smartphone-Kamera.\n" +
                "3. Füge bequem Streaming-Websites, direkte 4K/Atmos-Streams oder Untertitel (.srt/.vtt) hinzu — sie erscheinen sofort auf der Startseite!",
            color = Color(0xFFCBD5E1),
            fontSize = 15.sp,
            lineHeight = 22.sp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF121826))
                .border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = serverUrl.ifBlank { "Kein WLAN erkannt" },
                color = Color(0xFF38BDF8),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    @Composable
    private fun SettingsTabView(
        isCompact: Boolean,
        settings: AppSettings,
        sources: List<StreamingSource>,
        uBlockStatus: String
    ) {
        val hPad = if (isCompact) 18.dp else 36.dp
        val update: ((AppSettings) -> AppSettings) -> Unit = { transform ->
            app.repository.updateSettings(transform)
            app.geckoManager.syncConfigToExtension()
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("⚙️ Player, Audio, Untertitel & Adblock", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
            }
            item {
                SettingRow(
                    title = "Bevorzugte Audio-Sprache (1. Wahl)",
                    value = LanguageOptions.labelFor(settings.preferredAudioLang)
                ) {
                    val list = LanguageOptions.audioLanguages.map { it.first }
                    val next = list[(list.indexOf(settings.preferredAudioLang) + 1) % list.size]
                    update { it.copy(preferredAudioLang = next) }
                }
            }
            item {
                SettingRow(
                    title = "Fallback Audio-Sprache (2. Wahl)",
                    value = LanguageOptions.labelFor(settings.secondaryAudioLang)
                ) {
                    val list = LanguageOptions.audioLanguages.map { it.first }
                    val next = list[(list.indexOf(settings.secondaryAudioLang) + 1) % list.size]
                    update { it.copy(secondaryAudioLang = next) }
                }
            }
            item {
                SettingRow(
                    title = "Bevorzugte Untertitel-Sprache",
                    value = LanguageOptions.labelFor(settings.preferredSubtitleLang)
                ) {
                    val list = LanguageOptions.subtitleLanguages.map { it.first }
                    val next = list[(list.indexOf(settings.preferredSubtitleLang) + 1) % list.size]
                    update { it.copy(preferredSubtitleLang = next) }
                }
            }
            item {
                SettingRow(
                    title = "Maximale Video-Auflösung",
                    value = settings.maxQuality.label
                ) {
                    val list = VideoQualityPreference.entries
                    val next = list[(list.indexOf(settings.maxQuality) + 1) % list.size]
                    update { it.copy(maxQuality = next) }
                }
            }
            item {
                SettingRow(
                    title = "Dolby Atmos / Surround HDMI-Passthrough",
                    value = if (settings.dolbyAtmosPassthrough) "AN (E-AC-3 JOC / AC3 / DTS)" else "AUS"
                ) {
                    update { it.copy(dolbyAtmosPassthrough = !it.dolbyAtmosPassthrough) }
                }
            }
            item {
                SettingRow(
                    title = "⏭ Nächste Folge automatisch abspielen (10s Countdown)",
                    value = if (settings.autoPlayNextEpisode) "AN" else "AUS"
                ) {
                    update { it.copy(autoPlayNextEpisode = !it.autoPlayNextEpisode) }
                }
            }
            item {
                SettingRow(
                    title = "🛡️ Werbe- & Popup-Blocker (Shield + uBlock Origin)",
                    value = if (settings.adblockEnabled) "AN (Streng)" else "AUS"
                ) {
                    update { it.copy(adblockEnabled = !it.adblockEnabled, blockPopups = !it.adblockEnabled) }
                }
            }
            item {
                SettingRow(
                    title = "🛡️ uBlock Origin Status (automatisch aktiviert)",
                    value = uBlockStatus.ifBlank { if (settings.uBlockInstalled) "Aktiv • Neu prüfen" else "Jetzt installieren" }
                ) {
                    app.geckoManager.installUBlockOrigin()
                }
            }
            item {
                SettingRow(
                    title = "Erkannte Video-Streams automatisch im 4K-Player starten",
                    value = if (settings.autoLaunchNativePlayer) "AN" else "AUS"
                ) {
                    update { it.copy(autoLaunchNativePlayer = !it.autoLaunchNativePlayer) }
                }
            }

            // Source Priority & Delete Management cleanly isolated inside Settings
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Text("📋 Gespeicherte Quellen verwalten & sortieren", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            itemsIndexed(sources, key = { _, s -> s.id }) { idx, src ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141C2D))
                        .border(1.dp, Color(0xFF243047), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("#${idx + 1} ${src.name}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(src.url, color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MiniBtn(Icons.Default.ArrowUpward) { app.repository.moveSourcePriority(src.id, -1) }
                    MiniBtn(Icons.Default.ArrowDownward) { app.repository.moveSourcePriority(src.id, 1) }
                    MiniBtn(Icons.Default.Delete) { app.repository.removeSource(src.id) }
                }
            }
        }
    }

    @Composable
    private fun ContinueWatchingTile(
        item: WatchProgress,
        modifier: Modifier = Modifier,
        onResume: () -> Unit,
        onNextEpisode: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "cwTile")

        Column(
            modifier = Modifier.width(310.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Single clean focusable main card -> OK immediately resumes playback!
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (focused) Color(0xFF1F293B) else Color(0xFF121826))
                    .border(
                        width = if (focused) 2.5.dp else 1.dp,
                        color = if (focused) Color(0xFFE50914) else Color(0xFF2B3852),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onResume)
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFE50914))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = item.episodeTag.ifBlank { "Film" },
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (item.remainingMinutes > 0) "${item.remainingMinutes} min übrig" else "Weiter",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = item.seriesTitle.ifBlank { item.title },
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "▶ OK zum Weiterschauen",
                    color = if (focused) Color(0xFFFF8A8A) else Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF2A364F))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(item.progressFraction.coerceAtLeast(0.05f))
                            .height(6.dp)
                            .background(Color(0xFFE50914))
                    )
                }
            }

            if (item.hasNextEpisodeAction) {
                FocusButton(
                    icon = Icons.Default.SkipNext,
                    label = "Nächste Folge starten",
                    accent = false,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onNextEpisode
                )
            }
        }
    }

    @Composable
    private fun CleanSourceCard(
        rank: Int,
        source: StreamingSource,
        actionHint: String = "",
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "srcCard")
        Column(
            modifier = modifier
                .width(260.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(16.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF26334D),
                    shape = RoundedCornerShape(16.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#$rank • ${source.category}",
                    color = if (focused) Color(0xFFFFE4E6) else Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = if (source.isDirectStream) Icons.Default.PlayArrow else Icons.Default.Language,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = source.name,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = actionHint.ifBlank { source.url.substringAfter("://") },
                color = if (focused) Color.White else Color(0xFF94A3B8),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    @Composable
    private fun CleanHistoryCard(source: StreamingSource, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "histCard")
        Column(
            modifier = Modifier
                .width(220.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF243047),
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(14.dp)
        ) {
            Text(source.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(source.url, color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    @Composable
    private fun RailNavItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "railScale")
        val bg = when {
            focused -> Color(0xFFE50914)
            selected -> Color(0xFF1E293B)
            else -> Color.Transparent
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else if (selected) 1.dp else 0.dp,
                    color = if (focused) Color.White else if (selected) Color(0xFFE50914) else Color.Transparent,
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = if (focused || selected) Color.White else Color(0xFF94A3B8),
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tab.label,
                color = if (focused || selected) Color.White else Color(0xFF94A3B8),
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }

    @Composable
    private fun BottomNavItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) Color(0xFF1E293B) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(tab.icon, contentDescription = tab.label, tint = if (selected) Color(0xFFE50914) else Color(0xFF94A3B8), modifier = Modifier.size(22.dp))
            Text(tab.label, color = if (selected) Color.White else Color(0xFF94A3B8), fontSize = 11.sp)
        }
    }

    @Composable
    private fun FocusButton(
        icon: ImageVector,
        label: String,
        accent: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "focusBtn")
        val bg = when {
            focused -> Color(0xFFE50914)
            accent -> Color(0xFF991B1B)
            else -> Color(0xFF1E293B)
        }
        Row(
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(11.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(11.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(7.dp))
            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun SettingRow(title: String, value: String, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "setRow")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF1A2234))
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Text(value, color = if (focused) Color.White else Color(0xFF38BDF8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable
    private fun MiniBtn(icon: ImageVector, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF1E293B))
                .border(1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(8.dp))
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(7.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}
