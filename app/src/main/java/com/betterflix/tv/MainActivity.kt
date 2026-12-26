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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.betterflix.tv.browser.BrowserActivity
import com.betterflix.tv.companion.QrCodeGenerator
import com.betterflix.tv.data.AddonEpisode
import com.betterflix.tv.data.AddonStreamOption
import com.betterflix.tv.data.AppSettings
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.CatalogItem
import com.betterflix.tv.data.InstalledAddon
import com.betterflix.tv.data.LanguageOptions
import com.betterflix.tv.data.LibraryItem
import com.betterflix.tv.data.LibraryStatus
import com.betterflix.tv.data.PlayerResizeMode
import com.betterflix.tv.data.RemoteCommand
import com.betterflix.tv.data.StreamingSource
import com.betterflix.tv.data.StremioAddonClient
import com.betterflix.tv.data.SubtitleTheme
import com.betterflix.tv.data.VideoQualityPreference
import com.betterflix.tv.data.WatchProgress
import com.betterflix.tv.player.PlayerActivity
import com.betterflix.tv.ui.components.RemotePosterImage
import com.betterflix.tv.ui.screens.CloudStreamDetailScreen
import com.betterflix.tv.ui.theme.BetterFlixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var app: BetterFlixApp

    private enum class NavTab(val label: String, val icon: ImageVector) {
        HOME("Start", Icons.Default.Home),
        SEARCH("Suchen", Icons.Default.Search),
        LIBRARY("Bibliothek", Icons.Default.Bookmarks),
        EXTENSIONS("Addons/QR", Icons.Default.Extension),
        SETTINGS("Optionen", Icons.Default.Settings)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as BetterFlixApp

        // Pre-warm GeckoView & auto-install uBlock Origin in background
        lifecycleScope.launch {
            delay(400)
            runCatching { app.geckoManager.getRuntime() }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                app.repository.remoteCommands.collect { cmd ->
                    when (cmd) {
                        is RemoteCommand.OpenBrowser -> BrowserActivity.start(this@MainActivity, cmd.url, cmd.title)
                        is RemoteCommand.PlayStream -> {
                            PlayerActivity.start(
                                context = this@MainActivity,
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
            mimeType = item.mimeType,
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
        var selectedCatalogItem by remember { mutableStateOf<CatalogItem?>(null) }

        val continueWatching by app.repository.continueWatching.collectAsState()
        val sources by app.repository.sources.collectAsState()
        val addons by app.repository.addons.collectAsState()
        val library by app.repository.library.collectAsState()
        val recent by app.repository.recentHistory.collectAsState()
        val settings by app.repository.settings.collectAsState()
        val serverUrl by app.companionServer.serverUrl.collectAsState()
        val uBlockStatus by app.geckoManager.uBlockStatus.collectAsState()

        var homeCatalog by remember { mutableStateOf<List<CatalogItem>>(StremioAddonClient.builtInCatalog()) }
        var popularSeries by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
        var popularMovies by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }

        LaunchedEffect(addons) {
            homeCatalog = StremioAddonClient.searchAcrossAddons(addons, "")
        }
        LaunchedEffect(Unit) {
            launch { popularSeries = StremioAddonClient.fetchPopularSeries() }
            launch { popularMovies = StremioAddonClient.fetchPopularMovies() }
        }

        BackHandler(enabled = selectedCatalogItem != null || currentTab != NavTab.HOME) {
            if (selectedCatalogItem != null) {
                selectedCatalogItem = null
            } else {
                currentTab = NavTab.HOME
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0E1424), Color(0xFF070A10))))
        ) {
            val isPortraitTablet = maxWidth < 700.dp

            if (selectedCatalogItem != null) {
                val chosen = selectedCatalogItem!!
                CloudStreamDetailScreen(
                    item = chosen,
                    addons = addons,
                    webSources = sources.filterNot { it.isDirectStream },
                    settings = settings,
                    isInLibrary = app.repository.isInLibrary("", chosen.id),
                    isCompact = isPortraitTablet,
                    onBack = { selectedCatalogItem = null },
                    onToggleLibrary = { m ->
                        app.repository.toggleLibraryItem(
                            title = m.title,
                            url = "",
                            posterUrl = m.posterUrl,
                            type = m.type,
                            addonId = m.addonId,
                            mediaId = m.id
                        )
                    },
                    onOpenExtensions = {
                        selectedCatalogItem = null
                        app.companionServer.refreshAddress()
                        currentTab = NavTab.EXTENSIONS
                    },
                    onSearchOnWebsite = { src, q ->
                        selectedCatalogItem = null
                        openSource(src, initialSearch = q)
                    },
                    onPlayStream = { st, allStreams, playTitle, nextEpTitle ->
                        PlayerActivity.start(
                            context = this@MainActivity,
                            streamUrl = st.url,
                            title = playTitle,
                            mimeType = st.mimeType,
                            headers = st.headers,
                            subtitleUrls = st.subtitles.map { it.url },
                            alternativeStreamUrls = allStreams.map { it.url },
                            alternativeStreamLabels = allStreams.map { "${it.qualityLabel} • ${it.title}" },
                            alternativeStreamMimes = allStreams.map { it.mimeType },
                            resumePositionMs = app.repository.findResumePosition(st.url),
                            nextEpisodeTitle = nextEpTitle
                        )
                    }
                )
            } else if (isPortraitTablet) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f)) {
                        TabRouter(
                            tab = currentTab,
                            isCompact = true,
                            continueWatching = continueWatching,
                            sources = sources,
                            addons = addons,
                            library = library,
                            recent = recent,
                            homeCatalog = homeCatalog,
                            popularSeries = popularSeries,
                            popularMovies = popularMovies,
                            settings = settings,
                            serverUrl = serverUrl,
                            uBlockStatus = uBlockStatus,
                            onSelectTab = { currentTab = it },
                            onOpenCatalogItem = { selectedCatalogItem = it }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0D1320))
                            .border(1.dp, Color(0xFF1E293B))
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        NavTab.entries.forEach { tab ->
                            BottomNavItem(tab, currentTab == tab) {
                                if (tab == NavTab.EXTENSIONS) app.companionServer.refreshAddress()
                                currentTab = tab
                            }
                        }
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(114.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF0B101C))
                            .border(1.dp, Color(0xFF1B2436))
                            .padding(vertical = 20.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("CINE", color = Color(0xFFE50914), fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Text("GLOW", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp)
                        Spacer(modifier = Modifier.height(10.dp))

                        NavTab.entries.forEach { tab ->
                            RailNavItem(tab, currentTab == tab) {
                                if (tab == NavTab.EXTENSIONS) app.companionServer.refreshAddress()
                                currentTab = tab
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))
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
                        TabRouter(
                            tab = currentTab,
                            isCompact = false,
                            continueWatching = continueWatching,
                            sources = sources,
                            addons = addons,
                            library = library,
                            recent = recent,
                            homeCatalog = homeCatalog,
                            popularSeries = popularSeries,
                            popularMovies = popularMovies,
                            settings = settings,
                            serverUrl = serverUrl,
                            uBlockStatus = uBlockStatus,
                            onSelectTab = { currentTab = it },
                            onOpenCatalogItem = { selectedCatalogItem = it }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun TabRouter(
        tab: NavTab,
        isCompact: Boolean,
        continueWatching: List<WatchProgress>,
        sources: List<StreamingSource>,
        addons: List<InstalledAddon>,
        library: List<LibraryItem>,
        recent: List<StreamingSource>,
        homeCatalog: List<CatalogItem>,
        popularSeries: List<CatalogItem>,
        popularMovies: List<CatalogItem>,
        settings: AppSettings,
        serverUrl: String,
        uBlockStatus: String,
        onSelectTab: (NavTab) -> Unit,
        onOpenCatalogItem: (CatalogItem) -> Unit
    ) {
        when (tab) {
            NavTab.HOME -> HomeTabView(
                isCompact = isCompact,
                continueWatching = continueWatching,
                sources = sources,
                homeCatalog = homeCatalog,
                popularSeries = popularSeries,
                popularMovies = popularMovies,
                settings = settings,
                uBlockStatus = uBlockStatus,
                onGoSearch = { onSelectTab(NavTab.SEARCH) },
                onGoExtensions = {
                    app.companionServer.refreshAddress()
                    onSelectTab(NavTab.EXTENSIONS)
                },
                onOpenCatalogItem = onOpenCatalogItem
            )
            NavTab.SEARCH -> SearchTabView(
                isCompact = isCompact,
                sources = sources,
                addons = addons,
                onOpenCatalogItem = onOpenCatalogItem
            )
            NavTab.LIBRARY -> LibraryTabView(
                isCompact = isCompact,
                library = library,
                recent = recent,
                onOpenCatalogItem = onOpenCatalogItem
            )
            NavTab.EXTENSIONS -> ExtensionsAndQrTabView(
                isCompact = isCompact,
                addons = addons,
                serverUrl = serverUrl
            )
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
        homeCatalog: List<CatalogItem>,
        popularSeries: List<CatalogItem>,
        popularMovies: List<CatalogItem>,
        settings: AppSettings,
        uBlockStatus: String,
        onGoSearch: () -> Unit,
        onGoExtensions: () -> Unit,
        onOpenCatalogItem: (CatalogItem) -> Unit
    ) {
        val hPad = if (isCompact) 18.dp else 34.dp
        val initialFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { initialFocus.requestFocus() } }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Cinema Hero Banner
            item {
                val hero = continueWatching.firstOrNull()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF1F1016), Color(0xFF121A2D), Color(0xFF0C1220))
                            )
                        )
                        .border(1.dp, Color(0xFF2B3852), RoundedCornerShape(20.dp))
                        .padding(if (isCompact) 18.dp else 26.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (hero != null) "WEITER SCHAUEN • ${hero.episodeTag.ifBlank { "FILM" }}" else "CINEGLOW TV • 4K & DOLBY ATMOS",
                            color = Color(0xFFE50914),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = hero?.seriesTitle?.ifBlank { hero.title } ?: "Dein Heimkino für Fire TV & Tablet",
                            color = Color.White,
                            fontSize = if (isCompact) 22.sp else 28.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (hero != null) {
                                "${hero.title} • ${if (hero.remainingMinutes > 0) "${hero.remainingMinutes} min übrig" else "Bereit zum Start"}"
                            } else {
                                "🔊 ${LanguageOptions.labelFor(settings.preferredAudioLang)} • 💬 ${LanguageOptions.labelFor(settings.preferredSubtitleLang)} • " +
                                    (if (settings.dolbyAtmosPassthrough) "Dolby Atmos AN" else "Stereo") + " • " +
                                    (uBlockStatus.ifBlank { if (settings.adblockEnabled) "uBlock / Shield AN" else "Adblock AUS" })
                            },
                            color = Color(0xFFCBD5E1),
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (hero != null) {
                                FocusButton(
                                    icon = Icons.Default.PlayArrow,
                                    label = "Weiter schauen",
                                    accent = true,
                                    modifier = Modifier.focusRequester(initialFocus),
                                    onClick = { resumeWatchProgress(hero) }
                                )
                                if (hero.hasNextEpisodeAction) {
                                    FocusButton(
                                        icon = Icons.Default.SkipNext,
                                        label = "Nächste Folge",
                                        onClick = { openNextEpisode(hero) }
                                    )
                                }
                            } else {
                                FocusButton(
                                    icon = Icons.Default.Search,
                                    label = "Serie / Film suchen",
                                    accent = true,
                                    modifier = Modifier.focusRequester(initialFocus),
                                    onClick = onGoSearch
                                )
                                FocusButton(
                                    icon = Icons.Default.Extension,
                                    label = "QR / Addons",
                                    onClick = onGoExtensions
                                )
                            }
                        }
                    }
                }
            }

            // 1. WEITER SCHAUEN ROW
            if (continueWatching.isNotEmpty()) {
                item {
                    Column {
                        Text("▶ Zuletzt geschaut", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(continueWatching, key = { it.id }) { item ->
                                ContinueWatchingTile(
                                    item = item,
                                    onResume = { resumeWatchProgress(item) },
                                    onNextEpisode = { openNextEpisode(item) }
                                )
                            }
                        }
                    }
                }
            }

            // 2. BELIEBTE SERIEN (CloudStream 2:3 HD Poster Row)
            if (popularSeries.isNotEmpty()) {
                item {
                    Column {
                        Text("🔥 Beliebte Serien", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(popularSeries, key = { "ser:${it.id}" }) { cat ->
                                VerticalPosterCard(item = cat) { onOpenCatalogItem(cat) }
                            }
                        }
                    }
                }
            }

            // 3. BELIEBTE FILME (CloudStream 2:3 HD Poster Row)
            if (popularMovies.isNotEmpty()) {
                item {
                    Column {
                        Text("🎬 Beliebte Filme", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(popularMovies, key = { "mov:${it.id}" }) { cat ->
                                VerticalPosterCard(item = cat) { onOpenCatalogItem(cat) }
                            }
                        }
                    }
                }
            }

            // 4. OPEN CINEMA & ADDON KATALOG (Instant Playable 2-Season Demo Series + Movies!)
            if (homeCatalog.isNotEmpty()) {
                item {
                    Column {
                        Text("🎞️ Open Cinema 4K & Addon-Katalog", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(homeCatalog, key = { "${it.type}:${it.id}" }) { cat ->
                                CatalogPosterCard(item = cat) { onOpenCatalogItem(cat) }
                            }
                        }
                    }
                }
            }

            // 5. MEINE STREAMING-WEBSITES & QUELLEN
            item {
                Column {
                    Text("📺 Meine Streaming-Websites & Quellen", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(sources, key = { _, s -> s.id }) { idx, src ->
                            CleanSourceCard(rank = idx + 1, source = src) { openSource(src) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SearchTabView(
        isCompact: Boolean,
        sources: List<StreamingSource>,
        addons: List<InstalledAddon>,
        onOpenCatalogItem: (CatalogItem) -> Unit
    ) {
        var query by remember { mutableStateOf("") }
        var directUrl by remember { mutableStateOf("") }
        var addonResults by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }
        var searching by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val hPad = if (isCompact) 18.dp else 34.dp
        val searchBtnFocus = remember { FocusRequester() }

        LaunchedEffect(Unit) { runCatching { searchBtnFocus.requestFocus() } }

        fun runAddonSearch() {
            scope.launch {
                searching = true
                addonResults = StremioAddonClient.searchAcrossAddons(addons, query)
                searching = false
            }
        }

        val webSources = sources.filterNot { it.isDirectStream }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Text("🔍 Globale Suche (Addons & Websites)", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Suche gleichzeitig in allen aktiven Addons oder starte die werbefreie TV-Suche direkt auf einer deiner Streaming-Websites.",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Serien- oder Filmtitel eingeben...", color = Color(0xFF64748B)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFFE50914)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runAddonSearch() }),
                        modifier = Modifier.weight(1f),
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
                    FocusButton(Icons.Default.Search, "Suchen", accent = true, modifier = Modifier.focusRequester(searchBtnFocus)) { runAddonSearch() }
                }
            }

            if (searching) {
                item { CircularProgressIndicator(color = Color(0xFFE50914)) }
            } else if (addonResults.isNotEmpty()) {
                item {
                    Column {
                        Text("🎬 Addon-Treffer (${addonResults.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(addonResults) { item ->
                                VerticalPosterCard(item) { onOpenCatalogItem(item) }
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    Text("🌐 Direkt auf deiner Streaming-Website suchen:", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(webSources) { idx, src ->
                            CleanSourceCard(
                                rank = idx + 1,
                                source = src,
                                actionHint = if (query.isNotBlank()) "🔍 „$query“ suchen" else "Öffnen & suchen"
                            ) { openSource(src, initialSearch = query) }
                        }
                    }
                }
            }

            item {
                Text("🔗 Beliebige URL oder direkten 4K-Stream öffnen:", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
                    FocusButton(Icons.Default.Language, "Öffnen", accent = true) {
                        if (directUrl.isNotBlank()) {
                            val normalized = BetterFlixRepository.normalizeUrl(directUrl)
                            if (BetterFlixRepository.looksLikeDirectStream(normalized)) {
                                PlayerActivity.start(this@MainActivity, normalized, "Direkt-Stream")
                            } else {
                                BrowserActivity.start(this@MainActivity, normalized)
                            }
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun LibraryTabView(
        isCompact: Boolean,
        library: List<LibraryItem>,
        recent: List<StreamingSource>,
        onOpenCatalogItem: (CatalogItem) -> Unit
    ) {
        var filter by remember { mutableStateOf<LibraryStatus?>(null) }
        val hPad = if (isCompact) 18.dp else 34.dp
        val filtered = if (filter == null) library else library.filter { it.status == filter }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text("📚 Meine Bibliothek & Merkliste", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusButton(Icons.Default.Bookmarks, "Alle (${library.size})", accent = filter == null) { filter = null }
                    LibraryStatus.entries.forEach { st ->
                        val cnt = library.count { it.status == st }
                        FocusButton(Icons.Default.Bookmark, "${st.label} ($cnt)", accent = filter == st) { filter = st }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF121826))
                            .border(1.dp, Color(0xFF243047), RoundedCornerShape(14.dp))
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "Noch keine Einträge in dieser Kategorie. Nutze „❤️ Merken“ auf jeder Serien-/Film-Detailseite oder im Browser!",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                items(filtered, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF131B2C))
                            .border(1.dp, Color(0xFF26334D), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.status.label} • ${item.url.ifBlank { item.mediaId }}", color = Color(0xFF94A3B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FocusButton(Icons.Default.PlayArrow, "Öffnen", accent = true) {
                            if (item.mediaId.isNotBlank() && item.addonId.isNotBlank()) {
                                onOpenCatalogItem(
                                    CatalogItem(
                                        id = item.mediaId,
                                        type = item.type,
                                        title = item.title,
                                        posterUrl = item.posterUrl,
                                        addonId = item.addonId
                                    )
                                )
                            } else if (item.isDirectStream) {
                                PlayerActivity.start(this@MainActivity, item.url, item.title)
                            } else {
                                BrowserActivity.start(this@MainActivity, item.url, item.title)
                            }
                        }
                        FocusButton(Icons.Default.Bookmark, "Status") {
                            val list = LibraryStatus.entries
                            val next = list[(list.indexOf(item.status) + 1) % list.size]
                            app.repository.updateLibraryStatus(item.id, next)
                        }
                        MiniBtn(Icons.Default.Delete) { app.repository.removeLibraryItem(item.id) }
                    }
                }
            }

            if (recent.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("🕒 Verlauf (${recent.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent) { r -> CleanHistoryCard(r) { openSource(r) } }
                    }
                }
            }
        }
    }

    @Composable
    private fun ExtensionsAndQrTabView(
        isCompact: Boolean,
        addons: List<InstalledAddon>,
        serverUrl: String
    ) {
        var manifestInput by remember { mutableStateOf("") }
        var installMsg by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        val hPad = if (isCompact) 18.dp else 34.dp
        val qrBitmap = remember(serverUrl) {
            if (serverUrl.isNotBlank()) QrCodeGenerator.generate(serverUrl, 380) else null
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // QR Phone Companion Section
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF121826))
                        .border(1.dp, Color(0xFF2B3852), RoundedCornerShape(18.dp))
                        .padding(20.dp)
                ) {
                    if (isCompact) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (qrBitmap != null) QrImageBox(qrBitmap, 180)
                            QrTextBlock(serverUrl)
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (qrBitmap != null) QrImageBox(qrBitmap, 190)
                            Column(modifier = Modifier.weight(1f)) { QrTextBlock(serverUrl) }
                        }
                    }
                }
            }

            // Install Stremio / HTTP Addon directly
            item {
                Text("🧩 Stremio / HTTP-Addon hinzufügen (manifest.json)", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manifestInput,
                        onValueChange = { manifestInput = it },
                        placeholder = { Text("https://.../manifest.json", color = Color(0xFF64748B)) },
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
                    FocusButton(Icons.Default.Add, "Installieren", accent = true) {
                        if (manifestInput.isNotBlank()) {
                            scope.launch {
                                installMsg = "Lade manifest.json..."
                                val addon = StremioAddonClient.fetchAddonManifest(manifestInput)
                                if (addon != null) {
                                    app.repository.addOrUpdateAddon(addon)
                                    manifestInput = ""
                                    installMsg = "✅ „${addon.name}“ installiert!"
                                } else {
                                    installMsg = "❌ Konnte manifest.json nicht laden."
                                }
                            }
                        }
                    }
                }
                if (installMsg.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(installMsg, color = Color(0xFF38BDF8), fontSize = 13.sp)
                }
            }

            // Installed Addons List
            item {
                Text("Installierte Erweiterungen (${addons.size})", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            items(addons, key = { it.id }) { addon ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141C2D))
                        .border(1.dp, Color(0xFF243047), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(addon.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(addon.description.ifBlank { addon.manifestUrl }, color = Color(0xFF94A3B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FocusButton(
                        icon = Icons.Default.Extension,
                        label = if (addon.enabled) "Aktiv" else "Aus",
                        accent = addon.enabled
                    ) { app.repository.toggleAddonEnabled(addon.id) }
                    if (!addon.isBuiltIn) {
                        MiniBtn(Icons.Default.Delete) { app.repository.removeAddon(addon.id) }
                    }
                }
            }
        }
    }

    @Composable
    private fun MediaDetailScreen(
        item: CatalogItem,
        addons: List<InstalledAddon>,
        settings: AppSettings,
        isCompact: Boolean,
        onBack: () -> Unit
    ) {
        var meta by remember(item) { mutableStateOf(item) }
        var episodes by remember(item) { mutableStateOf<List<AddonEpisode>>(emptyList()) }
        var selectedEpisode by remember(item) { mutableStateOf<AddonEpisode?>(null) }
        var streams by remember(item) { mutableStateOf<List<AddonStreamOption>>(emptyList()) }
        var loading by remember(item) { mutableStateOf(true) }
        var inLibrary by remember(item) { mutableStateOf(app.repository.isInLibrary("", item.id)) }
        val hPad = if (isCompact) 18.dp else 36.dp

        LaunchedEffect(item) {
            loading = true
            val (enriched, eps) = StremioAddonClient.fetchMetaAndEpisodes(item)
            meta = enriched
            episodes = eps
            val targetId = eps.firstOrNull()?.id ?: item.id
            selectedEpisode = eps.firstOrNull()
            streams = StremioAddonClient.fetchStreams(addons, item.type, targetId, settings.preferredAudioLang)
            loading = false
        }

        LaunchedEffect(selectedEpisode) {
            val ep = selectedEpisode ?: return@LaunchedEffect
            loading = true
            streams = StremioAddonClient.fetchStreams(addons, item.type, ep.id, settings.preferredAudioLang)
            loading = false
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    FocusButton(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") { onBack() }
                    FocusButton(
                        icon = if (inLibrary) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        label = if (inLibrary) "In Bibliothek ✓" else "Merken",
                        accent = inLibrary
                    ) {
                        inLibrary = app.repository.toggleLibraryItem(
                            title = meta.title,
                            url = "",
                            posterUrl = meta.posterUrl,
                            type = meta.type,
                            addonId = meta.addonId,
                            mediaId = meta.id
                        )
                    }
                }
            }

            item {
                Text(meta.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                if (meta.year.isNotBlank() || meta.rating.isNotBlank()) {
                    Text("${meta.year}  •  ${meta.rating}", color = Color(0xFF38BDF8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (meta.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(meta.description, color = Color(0xFFCBD5E1), fontSize = 14.sp, lineHeight = 20.sp)
                }
            }

            if (episodes.isNotEmpty()) {
                item {
                    Text("📺 Folgen (${episodes.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(episodes) { ep ->
                            val isSel = selectedEpisode?.id == ep.id
                            FocusButton(
                                icon = Icons.Default.PlayArrow,
                                label = ep.title,
                                accent = isSel
                            ) { selectedEpisode = ep }
                        }
                    }
                }
            }

            item {
                Text("▶ Verfügbare 4K / Dolby Atmos Quellen (${streams.size})", color = Color(0xFF4ADE80), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            if (loading) {
                item { CircularProgressIndicator(color = Color(0xFFE50914)) }
            } else if (streams.isEmpty()) {
                item {
                    Text("Keine direkten Streams von aktiven Addons gefunden.", color = Color(0xFF94A3B8), fontSize = 14.sp)
                }
            } else {
                items(streams) { st ->
                    val nextEp = selectedEpisode?.let { cur ->
                        val idx = episodes.indexOfFirst { it.id == cur.id }
                        episodes.getOrNull(idx + 1)
                    }
                    val playTitle = selectedEpisode?.let { "${meta.title} — ${it.title}" } ?: meta.title
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF142820))
                            .border(1.5.dp, Color(0xFF22C55E), RoundedCornerShape(14.dp))
                            .focusable()
                            .clickable {
                                PlayerActivity.start(
                                    context = this@MainActivity,
                                    streamUrl = st.url,
                                    title = playTitle,
                                    mimeType = st.mimeType,
                                    headers = st.headers,
                                    subtitleUrls = st.subtitles.map { it.url },
                                    alternativeStreamUrls = streams.map { it.url },
                                    alternativeStreamLabels = streams.map { "${it.qualityLabel} • ${it.title}" },
                                    alternativeStreamMimes = streams.map { it.mimeType },
                                    resumePositionMs = app.repository.findResumePosition(st.url),
                                    nextEpisodeTitle = nextEp?.title
                                )
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("${st.qualityLabel} • ${st.addonName}", color = Color(0xFFBBF7D0), fontSize = 12.sp)
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingsTabView(
        isCompact: Boolean,
        settings: AppSettings,
        sources: List<StreamingSource>,
        uBlockStatus: String
    ) {
        val hPad = if (isCompact) 18.dp else 34.dp
        val update: ((AppSettings) -> AppSettings) -> Unit = { transform ->
            app.repository.updateSettings(transform)
            app.geckoManager.syncConfigToExtension()
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Text("⚙️ Audio, Dolby Atmos & Video", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            item {
                SettingRow("Bevorzugte Audio-Sprache (1. Wahl)", LanguageOptions.labelFor(settings.preferredAudioLang)) {
                    val list = LanguageOptions.audioLanguages.map { it.first }
                    update { it.copy(preferredAudioLang = list[(list.indexOf(settings.preferredAudioLang) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("Fallback Audio-Sprache (2. Wahl)", LanguageOptions.labelFor(settings.secondaryAudioLang)) {
                    val list = LanguageOptions.audioLanguages.map { it.first }
                    update { it.copy(secondaryAudioLang = list[(list.indexOf(settings.secondaryAudioLang) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("Maximale Auflösung", settings.maxQuality.label) {
                    val list = VideoQualityPreference.entries
                    update { it.copy(maxQuality = list[(list.indexOf(settings.maxQuality) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("Dolby Atmos / Surround HDMI-Passthrough", if (settings.dolbyAtmosPassthrough) "AN (E-AC-3 JOC / AC3 / DTS)" else "AUS") {
                    update { it.copy(dolbyAtmosPassthrough = !it.dolbyAtmosPassthrough) }
                }
            }
            item {
                SettingRow("🔊 Audio-Boost (Lautstärke-Verstärker)", if (settings.audioBoostDb > 0) "+${settings.audioBoostDb} dB" else "Aus (0 dB)") {
                    val lvls = listOf(0, 5, 10, 15)
                    update { it.copy(audioBoostDb = lvls[(lvls.indexOf(settings.audioBoostDb) + 1) % lvls.size]) }
                }
            }
            item {
                SettingRow("📐 Standard-Seitenverhältnis", settings.resizeMode.label) {
                    val list = PlayerResizeMode.entries
                    update { it.copy(resizeMode = list[(list.indexOf(settings.resizeMode) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("⏩ Intro überspringen (Sprunglänge)", "${settings.skipIntroSeconds} Sekunden") {
                    val opts = listOf(60, 85, 90, 120)
                    update { it.copy(skipIntroSeconds = opts[(opts.indexOf(settings.skipIntroSeconds) + 1) % opts.size]) }
                }
            }
            item {
                SettingRow("⏭ Nächste Folge automatisch abspielen", if (settings.autoPlayNextEpisode) "AN (10s Countdown)" else "AUS") {
                    update { it.copy(autoPlayNextEpisode = !it.autoPlayNextEpisode) }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Text("💬 Untertitel", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            item {
                SettingRow("Bevorzugte Untertitel-Sprache", LanguageOptions.labelFor(settings.preferredSubtitleLang)) {
                    val list = LanguageOptions.subtitleLanguages.map { it.first }
                    update { it.copy(preferredSubtitleLang = list[(list.indexOf(settings.preferredSubtitleLang) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("Untertitel-Stil", settings.subtitleTheme.label) {
                    val list = SubtitleTheme.entries
                    update { it.copy(subtitleTheme = list[(list.indexOf(settings.subtitleTheme) + 1) % list.size]) }
                }
            }
            item {
                SettingRow("Untertitel-Größe", "${(settings.subtitleScale * 100).toInt()}%") {
                    val scales = listOf(0.9f, 1.15f, 1.4f, 1.7f)
                    val idx = scales.indexOfFirst { kotlin.math.abs(it - settings.subtitleScale) < 0.08f }
                    update { it.copy(subtitleScale = scales[(idx + 1) % scales.size]) }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Text("🛡️ Adblocker & Browser", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            item {
                SettingRow("Werbe- & Popup-Blocker (Shield + uBlock)", if (settings.adblockEnabled) "AN" else "AUS") {
                    update { it.copy(adblockEnabled = !it.adblockEnabled, blockPopups = !it.adblockEnabled) }
                }
            }
            item {
                SettingRow("uBlock Origin (Firefox-Addon)", uBlockStatus.ifBlank { if (settings.uBlockInstalled) "Aktiv • Neu prüfen" else "Jetzt installieren" }) {
                    app.geckoManager.installUBlockOrigin()
                }
            }
            item {
                SettingRow("Erkannte Streams automatisch im 4K-Player starten", if (settings.autoLaunchNativePlayer) "AN" else "AUS") {
                    update { it.copy(autoLaunchNativePlayer = !it.autoLaunchNativePlayer) }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Text("📋 Gespeicherte Websites verwalten", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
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
    private fun QrImageBox(qrBitmap: android.graphics.Bitmap, sizeDp: Int) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .padding(8.dp)
        ) {
            Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
        }
    }

    @Composable
    private fun QrTextBlock(serverUrl: String) {
        Text("📱 QR-Sync vom Smartphone", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Scanne den QR-Code im selben WLAN, um bequem Websites, Stremio-Addons (manifest.json), direkte 4K/Atmos-Streams oder Untertitel hinzuzufügen.",
            color = Color(0xFFCBD5E1),
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0F1A))
                .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(serverUrl.ifBlank { "Kein WLAN erkannt" }, color = Color(0xFF38BDF8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable
    private fun VerticalPosterCard(item: CatalogItem, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "vPoster")
        Column(
            modifier = Modifier
                .width(152.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(13.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color(0xFF26334D), RoundedCornerShape(13.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
        ) {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                RemotePosterImage(url = item.posterUrl, modifier = Modifier.fillMaxSize())
                if (item.rating.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC0A0F1A))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("★ ${item.rating}", color = Color(0xFFFACC15), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = item.year.ifBlank { item.type.uppercase() },
                    color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun CatalogPosterCard(item: CatalogItem, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "catCard")
        Column(
            modifier = Modifier
                .width(210.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(14.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color(0xFF26334D), RoundedCornerShape(14.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
        ) {
            RemotePosterImage(
                url = item.posterUrl,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f)
            )
            Column(modifier = Modifier.padding(12.dp)) {
                Text(item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = listOf(item.type.uppercase(), item.year, item.rating).filter { it.isNotBlank() }.joinToString(" • "),
                    color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
            }
        }
    }

    @Composable
    private fun ContinueWatchingTile(item: WatchProgress, onResume: () -> Unit, onNextEpisode: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "cwTile")
        Column(modifier = Modifier.width(290.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (focused) Color(0xFF1F293B) else Color(0xFF121826))
                    .border(if (focused) 2.5.dp else 1.dp, if (focused) Color(0xFFE50914) else Color(0xFF2B3852), RoundedCornerShape(15.dp))
                    .onFocusChanged { focused = it.isFocused }
                    .clickable(onClick = onResume)
                    .padding(15.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(item.episodeTag.ifBlank { "FILM" }, color = Color(0xFFE50914), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (item.remainingMinutes > 0) "${item.remainingMinutes} min übrig" else "Weiter", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(item.seriesTitle.ifBlank { item.title }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF2A364F))) {
                    Box(modifier = Modifier.fillMaxWidth(item.progressFraction.coerceAtLeast(0.05f)).height(5.dp).background(Color(0xFFE50914)))
                }
            }
            if (item.hasNextEpisodeAction) {
                FocusButton(Icons.Default.SkipNext, "Nächste Folge", modifier = Modifier.fillMaxWidth(), onClick = onNextEpisode)
            }
        }
    }

    @Composable
    private fun CleanSourceCard(rank: Int, source: StreamingSource, actionHint: String = "", onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "srcCard")
        Column(
            modifier = Modifier
                .width(250.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(15.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color(0xFF26334D), RoundedCornerShape(15.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(16.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("#$rank • ${source.category}", color = if (focused) Color(0xFFFFE4E6) else Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Icon(if (source.isDirectStream) Icons.Default.PlayArrow else Icons.Default.Language, null, tint = Color.White, modifier = Modifier.size(17.dp))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(source.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(modifier = Modifier.height(4.dp))
            Text(actionHint.ifBlank { source.url.substringAfter("://") }, color = if (focused) Color.White else Color(0xFF94A3B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    @Composable
    private fun CleanHistoryCard(source: StreamingSource, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "histCard")
        Column(
            modifier = Modifier
                .width(210.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF121826))
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF243047), RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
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
                .border(if (focused) 2.dp else if (selected) 1.dp else 0.dp, if (focused) Color.White else if (selected) Color(0xFFE50914) else Color.Transparent, RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(tab.icon, tab.label, tint = if (focused || selected) Color.White else Color(0xFF94A3B8), modifier = Modifier.size(21.dp))
            Spacer(modifier = Modifier.height(3.dp))
            Text(tab.label, color = if (focused || selected) Color.White else Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }

    @Composable
    private fun BottomNavItem(tab: NavTab, selected: Boolean, onClick: () -> Unit) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) Color(0xFF1E293B) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(tab.icon, tab.label, tint = if (selected) Color(0xFFE50914) else Color(0xFF94A3B8), modifier = Modifier.size(20.dp))
            Text(tab.label, color = if (selected) Color.White else Color(0xFF94A3B8), fontSize = 10.sp)
        }
    }

    @Composable
    private fun FocusButton(icon: ImageVector, label: String, accent: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(11.dp))
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onClick)
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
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
                .clickable(onClick = onClick)
                .padding(7.dp)
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}
