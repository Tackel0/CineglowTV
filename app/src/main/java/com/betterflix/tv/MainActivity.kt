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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var app: BetterFlixApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as BetterFlixApp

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
                BetterFlixHomeScreen()
            }
        }
    }

    private fun openSource(source: StreamingSource) {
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
            BrowserActivity.start(this, source.url, source.name)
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

    private enum class HomeModal { NONE, QR, DIRECT_URL, SETTINGS }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun BetterFlixHomeScreen() {
        val continueWatching by app.repository.continueWatching.collectAsState()
        val sources by app.repository.sources.collectAsState()
        val recent by app.repository.recentHistory.collectAsState()
        val settings by app.repository.settings.collectAsState()
        val serverUrl by app.companionServer.serverUrl.collectAsState()
        val uBlockStatus by app.geckoManager.uBlockStatus.collectAsState()

        var activeModal by remember { mutableStateOf(HomeModal.NONE) }
        val primaryFocus = remember { FocusRequester() }

        BackHandler(enabled = activeModal != HomeModal.NONE) {
            activeModal = HomeModal.NONE
        }

        LaunchedEffect(activeModal) {
            if (activeModal == HomeModal.NONE) {
                runCatching { primaryFocus.requestFocus() }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E1424), Color(0xFF080B12))
                    )
                )
        ) {
            val isCompactWidth = maxWidth < 720.dp
            val hPad = if (isCompactWidth) 18.dp else 40.dp

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = hPad, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Header (responsive for both Fire TV & Portrait/Landscape Tablets)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "BETTER",
                                        color = Color(0xFFE50914),
                                        fontSize = if (isCompactWidth) 26.sp else 32.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.5.sp
                                    )
                                    Text(
                                        text = "FLIX",
                                        color = Color.White,
                                        fontSize = if (isCompactWidth) 26.sp else 32.sp,
                                        fontWeight = FontWeight.Light,
                                        letterSpacing = 1.5.sp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    BadgePill("TV & Tablet • 4K", Color(0xFF1E293B))
                                }
                                Text(
                                    text = "GeckoView + Media3 4K/Atmos • Handy-Sync: ${serverUrl.ifBlank { "WLAN prüfen" }}",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BadgePill("🔊 ${LanguageOptions.labelFor(settings.preferredAudioLang)}", Color(0xFF1E293B))
                            BadgePill("💬 ${LanguageOptions.labelFor(settings.preferredSubtitleLang)}", Color(0xFF1E293B))
                            BadgePill(
                                text = if (settings.dolbyAtmosPassthrough) "Dolby Atmos: AN" else "Atmos: AUS",
                                bg = if (settings.dolbyAtmosPassthrough) Color(0xFF7F1D1D) else Color(0xFF1E293B)
                            )
                            BadgePill(
                                text = if (settings.adblockEnabled) "🛡️ Adblock AN" else "Adblock AUS",
                                bg = if (settings.adblockEnabled) Color(0xFF14532D) else Color(0xFF1E293B)
                            )
                        }
                    }
                }

                // Quick Actions Bar (wraps cleanly on Portrait Tablets, single row on Fire TV)
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvActionButton(
                            icon = Icons.Default.QrCode2,
                            label = "Per QR vom Handy hinzufügen",
                            accent = true,
                            modifier = if (continueWatching.isEmpty()) Modifier.focusRequester(primaryFocus) else Modifier,
                            onClick = {
                                app.companionServer.refreshAddress()
                                activeModal = HomeModal.QR
                            }
                        )
                        TvActionButton(
                            icon = Icons.Default.Language,
                            label = "URL direkt öffnen",
                            onClick = { activeModal = HomeModal.DIRECT_URL }
                        )
                        TvActionButton(
                            icon = Icons.Default.Settings,
                            label = "Einstellungen (Atmos / Sprache / uBlock)",
                            onClick = { activeModal = HomeModal.SETTINGS }
                        )
                    }
                }

                // CONTINUE WATCHING (always prominently at the top of the home screen!)
                item {
                    Column {
                        Text(
                            text = "▶ Weiter schauen (Zuletzt geschaute Serien & Filme)",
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
                                    text = "Sobald du einen Film oder eine Serie im 4K/Atmos Player startest, erscheint er hier automatisch mit Fortschrittsbalken & „Nächste Folge“-Button.",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(continueWatching, key = { _, item -> item.id }) { idx, item ->
                                    ContinueWatchingCard(
                                        item = item,
                                        primaryFocus = if (idx == 0) primaryFocus else null,
                                        onResume = { resumeWatchProgress(item) },
                                        onNextEpisode = { openNextEpisode(item) },
                                        onRemove = { app.repository.removeWatchProgress(item.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Saved Sources Section (Priority Ordered)
                item {
                    Column {
                        Text(
                            text = "Meine Streaming-Quellen (nach Priorität)",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        if (sources.isEmpty()) {
                            Text(
                                text = "Noch keine Quellen vorhanden — scanne oben den QR-Code mit deinem Handy!",
                                color = Color(0xFF94A3B8),
                                fontSize = 14.sp
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(sources, key = { _, item -> item.id }) { index, src ->
                                    SourceTileCard(
                                        rank = index + 1,
                                        source = src,
                                        onOpen = { openSource(src) },
                                        onMoveUp = { app.repository.moveSourcePriority(src.id, -1) },
                                        onMoveDown = { app.repository.moveSourcePriority(src.id, 1) },
                                        onDelete = { app.repository.removeSource(src.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Recent Browser History Section
                if (recent.isNotEmpty()) {
                    item {
                        Column {
                            Text(
                                text = "Zuletzt besuchte Seiten & Streams",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(recent) { item ->
                                    CompactHistoryCard(
                                        source = item,
                                        onClick = { openSource(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Modals
            when (activeModal) {
                HomeModal.QR -> QrCompanionModal(
                    url = serverUrl,
                    isCompact = isCompactWidth,
                    onClose = { activeModal = HomeModal.NONE }
                )
                HomeModal.DIRECT_URL -> DirectUrlModal(
                    isCompact = isCompactWidth,
                    onOpen = { url, direct ->
                        activeModal = HomeModal.NONE
                        val normalized = BetterFlixRepository.normalizeUrl(url)
                        if (direct || BetterFlixRepository.looksLikeDirectStream(normalized)) {
                            PlayerActivity.start(this@MainActivity, normalized, "Direkt-Stream")
                        } else {
                            BrowserActivity.start(this@MainActivity, normalized)
                        }
                    },
                    onClose = { activeModal = HomeModal.NONE }
                )
                HomeModal.SETTINGS -> SettingsModal(
                    settings = settings,
                    uBlockStatus = uBlockStatus,
                    isCompact = isCompactWidth,
                    onUpdate = { transform ->
                        app.repository.updateSettings(transform)
                        app.geckoManager.syncConfigToExtension()
                    },
                    onInstallUBlock = { app.geckoManager.installUBlockOrigin() },
                    onClose = { activeModal = HomeModal.NONE }
                )
                HomeModal.NONE -> {}
            }
        }
    }

    @Composable
    private fun ContinueWatchingCard(
        item: WatchProgress,
        primaryFocus: FocusRequester?,
        onResume: () -> Unit,
        onNextEpisode: () -> Unit,
        onRemove: () -> Unit
    ) {
        var resumeFocused by remember { mutableStateOf(false) }
        val cardScale by animateFloatAsState(if (resumeFocused) 1.04f else 1f, label = "cwScale")

        Column(
            modifier = Modifier
                .width(320.dp)
                .graphicsLayer { scaleX = cardScale; scaleY = cardScale }
                .clip(RoundedCornerShape(16.dp))
                .background(if (resumeFocused) Color(0xFF1D2638) else Color(0xFF121826))
                .border(
                    width = if (resumeFocused) 2.5.dp else 1.dp,
                    color = if (resumeFocused) Color(0xFFE50914) else Color(0xFF2B3852),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (primaryFocus != null) Modifier.focusRequester(primaryFocus) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .onFocusChanged { resumeFocused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onResume)
                    .padding(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tag = if (item.episodeTag.isNotBlank()) item.episodeTag else "Film / Video"
                    BadgePill(tag, Color(0xFFE50914))
                    val remainText = if (item.remainingMinutes > 0) "${item.remainingMinutes} min übrig" else "Bereit"
                    Text(remainText, color = Color(0xFFCBD5E1), fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
                    text = item.title,
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Netflix-style red progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF2A364F))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(item.progressFraction.coerceAtLeast(0.04f))
                            .height(6.dp)
                            .background(Color(0xFFE50914))
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactActionPill(
                    icon = Icons.Default.PlayArrow,
                    label = "Weiter",
                    accent = true,
                    onClick = onResume
                )
                if (item.hasNextEpisodeAction) {
                    CompactActionPill(
                        icon = Icons.Default.SkipNext,
                        label = "Nächste Folge",
                        accent = false,
                        onClick = onNextEpisode
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                MiniIconBtn(Icons.Default.Delete, "Entfernen", onRemove)
            }
        }
    }

    @Composable
    private fun SourceTileCard(
        rank: Int,
        source: StreamingSource,
        onOpen: () -> Unit,
        onMoveUp: () -> Unit,
        onMoveDown: () -> Unit,
        onDelete: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "sourceScale")

        Column(
            modifier = Modifier
                .width(270.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(16.dp))
                .background(if (focused) Color(0xFF1F2937) else Color(0xFF121826))
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color(0xFFE50914) else Color(0xFF243047),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onOpen)
                    .padding(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BadgePill(
                        text = "#$rank • ${source.category}",
                        bg = if (source.isDirectStream) Color(0xFF991B1B) else Color(0xFF1E3A5F)
                    )
                    Icon(
                        imageVector = if (source.isDirectStream) Icons.Default.PlayArrow else Icons.Default.Language,
                        contentDescription = null,
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = source.name,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = source.url,
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniIconBtn(Icons.Default.ArrowUpward, "Hoch", onMoveUp)
                MiniIconBtn(Icons.Default.ArrowDownward, "Runter", onMoveDown)
                Spacer(modifier = Modifier.weight(1f))
                MiniIconBtn(Icons.Default.Delete, "Löschen", onDelete)
            }
        }
    }

    @Composable
    private fun CompactHistoryCard(source: StreamingSource, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "histScale")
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
            Text(
                text = source.name,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = source.url,
                color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    @Composable
    private fun QrCompanionModal(url: String, isCompact: Boolean, onClose: () -> Unit) {
        val closeFocus = remember { FocusRequester() }
        val qrBitmap = remember(url) {
            if (url.isNotBlank()) QrCodeGenerator.generate(url, 420) else null
        }

        LaunchedEffect(Unit) {
            runCatching { closeFocus.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xDD000000))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = Color(0xFF121826),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth(if (isCompact) 0.92f else 0.75f)
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(22.dp))
                    .clickable(enabled = false) {}
            ) {
                if (isCompact) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .size(190.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(8.dp)
                            ) {
                                Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
                            }
                        }
                        QrCompanionTextBlock(url = url, closeFocus = closeFocus, onClose = onClose)
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(28.dp),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .size(240.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(10.dp)
                            ) {
                                Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            QrCompanionTextBlock(url = url, closeFocus = closeFocus, onClose = onClose)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun QrCompanionTextBlock(url: String, closeFocus: FocusRequester, onClose: () -> Unit) {
        Text(
            text = "📱 Quellen per Handy hinzufügen",
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "1. Handy & TV/Tablet im selben WLAN verbinden.\n" +
                "2. QR-Code mit der Handy-Kamera scannen.\n" +
                "3. Streaming-Websites, direkte 4K/Atmos-Links oder Untertitel (.srt/.vtt) hinzufügen — erscheint sofort!",
            color = Color(0xFFCBD5E1),
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0F1C))
                .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = url.ifBlank { "Kein WLAN erkannt" },
                color = Color(0xFF38BDF8),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        TvActionButton(
            icon = Icons.Default.Close,
            label = "Schließen",
            accent = true,
            modifier = Modifier.focusRequester(closeFocus),
            onClick = onClose
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun DirectUrlModal(isCompact: Boolean, onOpen: (String, Boolean) -> Unit, onClose: () -> Unit) {
        var urlInput by remember { mutableStateOf("https://") }
        val fieldFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xDD000000))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = Color(0xFF121826),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth(if (isCompact) 0.92f else 0.65f)
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(18.dp))
                    .clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text("🌐 URL direkt öffnen", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldFocus),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFFE50914),
                            unfocusedBorderColor = Color(0xFF475569)
                        )
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvActionButton(
                            icon = Icons.Default.Language,
                            label = "Im Browser öffnen",
                            accent = true,
                            onClick = { onOpen(urlInput, false) }
                        )
                        TvActionButton(
                            icon = Icons.Default.PlayArrow,
                            label = "Im 4K/Atmos Player",
                            onClick = { onOpen(urlInput, true) }
                        )
                        TvActionButton(
                            icon = Icons.Default.Close,
                            label = "Abbrechen",
                            onClick = onClose
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingsModal(
        settings: AppSettings,
        uBlockStatus: String,
        isCompact: Boolean,
        onUpdate: ((AppSettings) -> AppSettings) -> Unit,
        onInstallUBlock: () -> Unit,
        onClose: () -> Unit
    ) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xDD000000))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = Color(0xFF121826),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth(if (isCompact) 0.94f else 0.78f)
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(20.dp))
                    .clickable(enabled = false) {}
            ) {
                LazyColumn(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("⚙️ BetterFlix Einstellungen", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            TvActionButton(
                                icon = Icons.Default.Close,
                                label = "Fertig",
                                accent = true,
                                modifier = Modifier.focusRequester(firstFocus),
                                onClick = onClose
                            )
                        }
                    }

                    item {
                        SettingRow(
                            title = "Bevorzugte Audio-Sprache (1. Wahl)",
                            value = LanguageOptions.labelFor(settings.preferredAudioLang),
                            onClick = {
                                val list = LanguageOptions.audioLanguages.map { it.first }
                                val next = list[(list.indexOf(settings.preferredAudioLang) + 1) % list.size]
                                onUpdate { it.copy(preferredAudioLang = next) }
                            }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Fallback Audio-Sprache (2. Wahl)",
                            value = LanguageOptions.labelFor(settings.secondaryAudioLang),
                            onClick = {
                                val list = LanguageOptions.audioLanguages.map { it.first }
                                val next = list[(list.indexOf(settings.secondaryAudioLang) + 1) % list.size]
                                onUpdate { it.copy(secondaryAudioLang = next) }
                            }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Bevorzugte Untertitel-Sprache",
                            value = LanguageOptions.labelFor(settings.preferredSubtitleLang),
                            onClick = {
                                val list = LanguageOptions.subtitleLanguages.map { it.first }
                                val next = list[(list.indexOf(settings.preferredSubtitleLang) + 1) % list.size]
                                onUpdate { it.copy(preferredSubtitleLang = next) }
                            }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Maximale Video-Auflösung",
                            value = settings.maxQuality.label,
                            onClick = {
                                val list = VideoQualityPreference.entries
                                val next = list[(list.indexOf(settings.maxQuality) + 1) % list.size]
                                onUpdate { it.copy(maxQuality = next) }
                            }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Dolby Atmos / Surround HDMI-Passthrough",
                            value = if (settings.dolbyAtmosPassthrough) "AN (E-AC-3 JOC / AC3 / DTS)" else "AUS",
                            onClick = { onUpdate { it.copy(dolbyAtmosPassthrough = !it.dolbyAtmosPassthrough) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "⏭ Nächste Folge automatisch abspielen (10s Countdown)",
                            value = if (settings.autoPlayNextEpisode) "AN" else "AUS (nur anzeigen)",
                            onClick = { onUpdate { it.copy(autoPlayNextEpisode = !it.autoPlayNextEpisode) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Eingebauter Werbe- & Tracker-Blocker (Shield)",
                            value = if (settings.adblockEnabled) "AN" else "AUS",
                            onClick = { onUpdate { it.copy(adblockEnabled = !it.adblockEnabled) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Popups & neue Werbe-Tabs blockieren",
                            value = if (settings.blockPopups) "AN (Streng)" else "AUS",
                            onClick = { onUpdate { it.copy(blockPopups = !it.blockPopups) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Erkannte Video-Streams automatisch im 4K-Player öffnen",
                            value = if (settings.autoLaunchNativePlayer) "AN (Automatisch)" else "AUS (Badge anzeigen)",
                            onClick = { onUpdate { it.copy(autoLaunchNativePlayer = !it.autoLaunchNativePlayer) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "Desktop-Browser-Modus (empfohlen für volle Player)",
                            value = if (settings.desktopUserAgent) "AN (Desktop Firefox)" else "AUS (Mobil)",
                            onClick = { onUpdate { it.copy(desktopUserAgent = !it.desktopUserAgent) } }
                        )
                    }
                    item {
                        SettingRow(
                            title = "🛡️ uBlock Origin (offizielles Firefox-Addon in GeckoView)",
                            value = when {
                                uBlockStatus.isNotBlank() -> uBlockStatus
                                settings.uBlockInstalled -> "Installiert • Erneut prüfen"
                                else -> "Jetzt mit 1 Klick installieren"
                            },
                            onClick = onInstallUBlock
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingRow(title: String, value: String, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "setScale")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF1E293B))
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
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(end = 12.dp)
            )
            Text(
                text = value,
                color = if (focused) Color.White else Color(0xFF38BDF8),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    @Composable
    private fun CompactActionPill(
        icon: ImageVector,
        label: String,
        accent: Boolean,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "pillScale")
        val bg = when {
            focused -> Color(0xFFE50914)
            accent -> Color(0xFF991B1B)
            else -> Color(0xFF1E293B)
        }
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(9.dp))
                .background(bg)
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(9.dp))
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun TvActionButton(
        icon: ImageVector,
        label: String,
        accent: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "btnScale")
        val bg = when {
            focused -> Color(0xFFE50914)
            accent -> Color(0xFF991B1B)
            else -> Color(0xFF1E293B)
        }
        Row(
            modifier = modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color(0xFF334155),
                    shape = RoundedCornerShape(12.dp)
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun MiniIconBtn(icon: ImageVector, desc: String, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.1f else 1f, label = "miniScale")
        Box(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(8.dp))
                .background(if (focused) Color(0xFFE50914) else Color(0xFF1E293B))
                .border(1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(8.dp))
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }

    @Composable
    private fun BadgePill(text: String, bg: Color) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
