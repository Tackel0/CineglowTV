package com.betterflix.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betterflix.tv.data.AddonEpisode
import com.betterflix.tv.data.AddonStreamOption
import com.betterflix.tv.data.AppSettings
import com.betterflix.tv.data.CatalogItem
import com.betterflix.tv.data.EpisodeParser
import com.betterflix.tv.data.InstalledAddon
import com.betterflix.tv.data.StreamingSource
import com.betterflix.tv.data.StremioAddonClient
import com.betterflix.tv.ui.components.RemotePosterImage
import kotlinx.coroutines.launch

/**
 * True CloudStream-style Series & Movie Detail Screen for Fire TV & Android Tablets:
 * - Full-bleed HD Backdrop + 2:3 Poster + Rating/Year/Synopsis
 * - Dedicated Season Tabs (Staffel 1, Staffel 2, ...)
 * - Wide Episode Cards with 16:9 Thumbnails & Overviews
 * - Clean "Quellen wählen" Modal showing all ranked 4K/Atmos/Language streams + Website fallback
 */
@Composable
fun CloudStreamDetailScreen(
    item: CatalogItem,
    addons: List<InstalledAddon>,
    webSources: List<StreamingSource>,
    settings: AppSettings,
    isInLibrary: Boolean,
    isCompact: Boolean,
    onBack: () -> Unit,
    onToggleLibrary: (CatalogItem) -> Boolean,
    onOpenExtensions: () -> Unit,
    onSearchOnWebsite: (StreamingSource, String) -> Unit,
    onPlayStream: (
        stream: AddonStreamOption,
        allStreams: List<AddonStreamOption>,
        playTitle: String,
        nextEpisodeTitle: String?
    ) -> Unit
) {
    var meta by remember(item) { mutableStateOf(item) }
    var allEpisodes by remember(item) { mutableStateOf<List<AddonEpisode>>(emptyList()) }
    var loadingMeta by remember(item) { mutableStateOf(true) }
    var selectedSeason by remember(item) { mutableIntStateOf(1) }
    var bookmarked by remember(item) { mutableStateOf(isInLibrary) }

    // CloudStream-style Source Picker Modal state
    var pickerVisible by remember { mutableStateOf(false) }
    var pickerTitle by remember { mutableStateOf("") }
    var pickerNextEpTitle by remember { mutableStateOf<String?>(null) }
    var pickerStreams by remember { mutableStateOf<List<AddonStreamOption>>(emptyList()) }
    var loadingStreams by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val primaryFocus = remember { FocusRequester() }
    val hPad = if (isCompact) 18.dp else 38.dp

    LaunchedEffect(item) {
        loadingMeta = true
        val (enriched, eps) = StremioAddonClient.fetchMetaAndEpisodes(item)
        meta = enriched
        allEpisodes = eps
        val seasons = eps.map { it.season }.distinct().sorted()
        selectedSeason = seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 1
        loadingMeta = false
        runCatching { primaryFocus.requestFocus() }
    }

    val seasons = remember(allEpisodes) {
        val distinct = allEpisodes.map { it.season }.distinct().sorted()
        // Put real seasons (1, 2, 3...) first, Season 0 (Specials) at the end
        distinct.filter { it > 0 } + distinct.filter { it == 0 }
    }
    val seasonEpisodes = remember(allEpisodes, selectedSeason) {
        allEpisodes.filter { it.season == selectedSeason }
    }

    fun openSourcePicker(mediaId: String, title: String, nextEpTitle: String?) {
        pickerTitle = title
        pickerNextEpTitle = nextEpTitle
        pickerStreams = emptyList()
        pickerVisible = true
        loadingStreams = true
        scope.launch {
            pickerStreams = StremioAddonClient.fetchStreams(
                addons = addons,
                type = meta.type,
                mediaId = mediaId,
                preferredLang = settings.preferredAudioLang
            )
            loadingStreams = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A10))
    ) {
        // Full-bleed blurred-feeling Cinema Backdrop at top
        if (meta.backdropUrl.isNotBlank() || meta.posterUrl.isNotBlank()) {
            RemotePosterImage(
                url = meta.backdropUrl.ifBlank { meta.posterUrl },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isCompact) 260.dp else 380.dp)
            )
        }
        // Dark cinema vignette over backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0x88070A10),
                            0.35f to Color(0xCC070A10),
                            0.60f to Color(0xFF070A10),
                            1.0f to Color(0xFF070A10)
                        )
                    )
                )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Back Button
            item {
                DetailButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "Zurück",
                    onClick = onBack
                )
            }

            // Hero Header: Poster + Title + Metadata + Play/Bookmark Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 14.dp else 26.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    RemotePosterImage(
                        url = meta.posterUrl,
                        modifier = Modifier
                            .width(if (isCompact) 115.dp else 175.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(14.dp))
                    )

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = meta.title,
                            color = Color.White,
                            fontSize = if (isCompact) 22.sp else 32.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            DetailBadge(if (meta.type == "series") "SERIE" else "FILM", Color(0xFFE50914))
                            if (meta.year.isNotBlank()) DetailBadge(meta.year, Color(0xFF1E293B))
                            if (meta.rating.isNotBlank()) DetailBadge("★ ${meta.rating}", Color(0xFF1E3A5F))
                            if (seasons.isNotEmpty()) {
                                val realSeasons = seasons.count { it > 0 }.coerceAtLeast(1)
                                DetailBadge("$realSeasons Staffel(n)", Color(0xFF1E293B))
                            }
                        }

                        if (meta.description.isNotBlank()) {
                            Text(
                                text = meta.description,
                                color = Color(0xFFCBD5E1),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                maxLines = if (isCompact) 4 else 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val firstEp = seasonEpisodes.firstOrNull()
                            DetailButton(
                                icon = Icons.Default.PlayArrow,
                                label = if (firstEp != null) {
                                    "Abspielen (${EpisodeParser.formatTag(firstEp.season, firstEp.episode)})"
                                } else {
                                    "Quellen & Abspielen"
                                },
                                accent = true,
                                modifier = Modifier.focusRequester(primaryFocus),
                                onClick = {
                                    if (firstEp != null) {
                                        val next = seasonEpisodes.getOrNull(1)
                                        openSourcePicker(
                                            mediaId = firstEp.id,
                                            title = "${meta.title} ${EpisodeParser.formatTag(firstEp.season, firstEp.episode)} — ${firstEp.title}",
                                            nextEpTitle = next?.let { "${meta.title} ${EpisodeParser.formatTag(it.season, it.episode)}" }
                                        )
                                    } else {
                                        openSourcePicker(meta.id, meta.title, null)
                                    }
                                }
                            )

                            DetailButton(
                                icon = if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                label = if (bookmarked) "Gemerkt ✓" else "Merken",
                                onClick = { bookmarked = onToggleLibrary(meta) }
                            )
                        }
                    }
                }
            }

            // Loading indicator for episodes
            if (loadingMeta) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = Color(0xFFE50914), modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text("Lade Staffeln & Episoden...", color = Color(0xFF94A3B8), fontSize = 14.sp)
                    }
                }
            }

            // CLOUDSTREAM SEASON TABS (Staffel 1, Staffel 2, ...)
            if (seasons.isNotEmpty()) {
                item {
                    Column {
                        Text("Staffeln", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(seasons) { sNum ->
                                val isSel = sNum == selectedSeason
                                SeasonTabChip(
                                    label = if (sNum == 0) "Specials" else "Staffel $sNum",
                                    count = allEpisodes.count { it.season == sNum },
                                    selected = isSel,
                                    onClick = { selectedSeason = sNum }
                                )
                            }
                        }
                    }
                }

                // EPISODES LIST FOR SELECTED SEASON
                item {
                    Text(
                        text = "${if (selectedSeason == 0) "Specials" else "Staffel $selectedSeason"} — ${seasonEpisodes.size} Folgen",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                items(seasonEpisodes.indices.toList()) { idx ->
                    val ep = seasonEpisodes[idx]
                    val nextEp = seasonEpisodes.getOrNull(idx + 1)
                    EpisodeRowCard(
                        episode = ep,
                        fallbackBackdrop = meta.backdropUrl.ifBlank { meta.posterUrl },
                        onClick = {
                            openSourcePicker(
                                mediaId = ep.id,
                                title = "${meta.title} ${EpisodeParser.formatTag(ep.season, ep.episode)} — ${ep.title}",
                                nextEpTitle = nextEp?.let { "${meta.title} ${EpisodeParser.formatTag(it.season, it.episode)}" }
                            )
                        }
                    )
                }
            }
        }

        // CLOUDSTREAM-STYLE "QUELLEN WÄHLEN" MODAL OVERLAY
        if (pickerVisible) {
            SourcesPickerModal(
                title = pickerTitle,
                streams = pickerStreams,
                loading = loadingStreams,
                webSources = webSources,
                seriesTitle = meta.title,
                onSelectStream = { st ->
                    pickerVisible = false
                    onPlayStream(st, pickerStreams, pickerTitle, pickerNextEpTitle)
                },
                onOpenExtensions = {
                    pickerVisible = false
                    onOpenExtensions()
                },
                onSearchWebsite = { src ->
                    pickerVisible = false
                    onSearchOnWebsite(src, meta.title)
                },
                onClose = { pickerVisible = false }
            )
        }
    }
}

@Composable
private fun SeasonTabChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, label = "seasonTab")
    val bg = when {
        focused -> Color(0xFFE50914)
        selected -> Color(0xFF991B1B)
        else -> Color(0xFF1A2234)
    }
    Row(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else if (selected) Color(0xFFE50914) else Color(0xFF334155), RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text("($count)", color = Color(0xFFE2E8F0), fontSize = 12.sp)
    }
}

@Composable
private fun EpisodeRowCard(
    episode: AddonEpisode,
    fallbackBackdrop: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "epRow")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color(0xFF1F2A3F) else Color(0xFF121826))
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color(0xFFE50914) else Color(0xFF243047),
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(176.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
        ) {
            RemotePosterImage(
                url = episode.thumbnailUrl.ifBlank { fallbackBackdrop },
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xDDE50914))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = EpisodeParser.formatTag(episode.season, episode.episode),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "${episode.episode}. ${episode.title}",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (episode.overview.isNotBlank()) {
                Text(
                    text = episode.overview,
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            tint = if (focused) Color(0xFFE50914) else Color.White,
            modifier = Modifier.size(30.dp)
        )
    }
}

@Composable
private fun SourcesPickerModal(
    title: String,
    streams: List<AddonStreamOption>,
    loading: Boolean,
    webSources: List<StreamingSource>,
    seriesTitle: String,
    onSelectStream: (AddonStreamOption) -> Unit,
    onOpenExtensions: () -> Unit,
    onSearchWebsite: (StreamingSource) -> Unit,
    onClose: () -> Unit
) {
    val closeFocus = remember { FocusRequester() }
    val firstStreamFocus = remember { FocusRequester() }
    LaunchedEffect(loading, streams.size) {
        if (!loading && streams.isNotEmpty()) {
            runCatching { firstStreamFocus.requestFocus() }
        } else {
            runCatching { closeFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9000000))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = Color(0xFF101624),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .border(1.5.dp, Color(0xFF334155), RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
        ) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quellen wählen (4K / Dolby Atmos)", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(title, color = Color(0xFF94A3B8), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DetailButton(Icons.Default.Close, "Schließen", modifier = Modifier.focusRequester(closeFocus), onClick = onClose)
                }

                if (loading) {
                    Row(
                        modifier = Modifier.padding(vertical = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFFE50914))
                        Text("Suche verfügbare Streams in deinen Addons...", color = Color.White, fontSize = 15.sp)
                    }
                } else if (streams.isNotEmpty()) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.height(310.dp)
                    ) {
                        items(streams.indices.toList()) { idx ->
                            val st = streams[idx]
                            var focused by remember { mutableStateOf(false) }
                            val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "srcPick")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { scaleX = scale; scaleY = scale }
                                    .then(if (idx == 0) Modifier.focusRequester(firstStreamFocus) else Modifier)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (focused) Color(0xFFE50914) else Color(0xFF1A2538))
                                    .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(12.dp))
                                    .onFocusChanged { focused = it.isFocused }
                                    .clickable { onSelectStream(st) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(st.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${st.qualityLabel} • ${st.addonName}", color = if (focused) Color(0xFFFFE4E6) else Color(0xFF38BDF8), fontSize = 12.sp)
                                }
                                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                } else {
                    // Clean, helpful empty state: add a Stremio HTTP Addon OR search on user's configured website
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Kein aktives Stream-Addon hat für diesen Titel einen Direkt-Stream geliefert.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 14.sp
                        )
                        DetailButton(
                            icon = Icons.Default.Extension,
                            label = "Stremio / HTTP-Addon über QR oder URL hinzufügen",
                            accent = true,
                            onClick = onOpenExtensions
                        )
                        if (webSources.isNotEmpty()) {
                            Text("Oder direkt auf einer deiner gespeicherten Websites nach „$seriesTitle“ suchen:", color = Color(0xFF94A3B8), fontSize = 13.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(webSources) { src ->
                                    DetailButton(Icons.Default.Language, src.name) { onSearchWebsite(src) }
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
private fun DetailBadge(text: String, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DetailButton(
    icon: ImageVector,
    label: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "detBtn")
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
