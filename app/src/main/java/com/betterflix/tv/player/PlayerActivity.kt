package com.betterflix.tv.player

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SettingsInputHdmi
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.betterflix.tv.BetterFlixApp
import com.betterflix.tv.browser.BrowserActivity
import com.betterflix.tv.data.AppSettings
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.EpisodeParser
import com.betterflix.tv.data.LanguageOptions
import com.betterflix.tv.data.PlayerResizeMode
import com.betterflix.tv.data.SubtitleTheme
import com.betterflix.tv.ui.theme.BetterFlixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var app: BetterFlixApp
    private lateinit var playerView: PlayerView
    private var exoPlayer: ExoPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private lateinit var trackSelector: DefaultTrackSelector

    private var streamTitle: String = "CineglowTV Player"
    private var currentStreamUrl: String = ""
    private var currentMimeType: String = ""
    private var sourcePageUrl: String = ""
    private var requestHeaders: Map<String, String> = emptyMap()
    private var subtitleUrls: List<String> = emptyList()
    private var altStreamUrls: List<String> = emptyList()
    private var altStreamLabels: List<String> = emptyList()
    private var altStreamMimes: List<String> = emptyList()
    private var pendingResumeMs: Long = 0L
    private var resolvedNextEpisodeUrl: String? = null
    private var resolvedNextEpisodeTitle: String? = null
    private var resolvedNextEpisodeIsPage: Boolean = false

    private enum class ActivePanel { NONE, AUDIO, SUBTITLE, QUALITY, SOURCES }

    private data class TrackOption(
        val label: String,
        val detail: String,
        val group: TrackGroup?,
        val trackIndex: Int,
        val isSelected: Boolean,
        val isOffOption: Boolean = false
    )

    private val isPlaying = MutableStateFlow(true)
    private val isBuffering = MutableStateFlow(true)
    private val positionMs = MutableStateFlow(0L)
    private val durationMs = MutableStateFlow(0L)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val hudVisible = MutableStateFlow(true)
    private val screenLocked = MutableStateFlow(false)
    private val activePanel = MutableStateFlow(ActivePanel.NONE)
    private val techBadges = MutableStateFlow<List<String>>(emptyList())
    private val audioOptions = MutableStateFlow<List<TrackOption>>(emptyList())
    private val subtitleOptions = MutableStateFlow<List<TrackOption>>(emptyList())
    private val qualityOptions = MutableStateFlow<List<TrackOption>>(emptyList())
    private val passthroughEnabled = MutableStateFlow(true)
    private val resizeModeState = MutableStateFlow(PlayerResizeMode.FIT)
    private val playbackSpeedState = MutableStateFlow(1.0f)
    private val audioBoostDbState = MutableStateFlow(0)
    private val showNextEpisodeCard = MutableStateFlow(false)
    private val nextEpisodeDismissed = MutableStateFlow(false)
    private val nextEpisodeLabelState = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        app = application as BetterFlixApp
        val settings = app.repository.settings.value

        streamTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "CineglowTV Player" }
        currentStreamUrl = intent.getStringExtra(EXTRA_STREAM_URL).orEmpty()
        currentMimeType = intent.getStringExtra(EXTRA_MIME_TYPE).orEmpty()
        sourcePageUrl = intent.getStringExtra(EXTRA_SOURCE_PAGE_URL).orEmpty()
        subtitleUrls = intent.getStringArrayListExtra(EXTRA_SUBTITLE_URLS) ?: emptyList()
        altStreamUrls = intent.getStringArrayListExtra(EXTRA_ALT_URLS) ?: emptyList()
        altStreamLabels = intent.getStringArrayListExtra(EXTRA_ALT_LABELS) ?: emptyList()
        altStreamMimes = intent.getStringArrayListExtra(EXTRA_ALT_MIMES) ?: emptyList()
        pendingResumeMs = intent.getLongExtra(EXTRA_RESUME_MS, 0L)

        val headerKeys = intent.getStringArrayListExtra(EXTRA_HEADER_KEYS) ?: emptyList()
        val headerVals = intent.getStringArrayListExtra(EXTRA_HEADER_VALS) ?: emptyList()
        val map = mutableMapOf<String, String>()
        for (i in headerKeys.indices) {
            if (i < headerVals.size) map[headerKeys[i]] = headerVals[i]
        }
        requestHeaders = map
        passthroughEnabled.value = settings.dolbyAtmosPassthrough
        resizeModeState.value = settings.resizeMode
        audioBoostDbState.value = settings.audioBoostDb

        resolveNextEpisode(
            explicitUrl = intent.getStringExtra(EXTRA_NEXT_EP_URL),
            explicitTitle = intent.getStringExtra(EXTRA_NEXT_EP_TITLE)
        )

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            useController = false
            keepScreenOn = true
            isFocusable = false
        }
        applyResizeMode(resizeModeState.value)
        configureSubtitleViewStyle(settings)

        val overlay = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                BetterFlixTheme {
                    PlayerOsdOverlay()
                }
            }
        }

        root.addView(playerView)
        root.addView(overlay)
        setContentView(root)

        initPlayer(currentStreamUrl, currentMimeType, pendingResumeMs)
        app.repository.recordVisit(streamTitle, currentStreamUrl, isDirectStream = true)
    }

    private fun applyResizeMode(mode: PlayerResizeMode) {
        playerView.resizeMode = when (mode) {
            PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
    }

    private fun cycleResizeMode() {
        val list = PlayerResizeMode.entries
        val next = list[(list.indexOf(resizeModeState.value) + 1) % list.size]
        resizeModeState.value = next
        applyResizeMode(next)
        app.repository.updateSettings { it.copy(resizeMode = next) }
    }

    private fun cyclePlaybackSpeed() {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - playbackSpeedState.value) < 0.05f }
        val next = speeds[(idx + 1) % speeds.size]
        playbackSpeedState.value = next
        exoPlayer?.playbackParameters = PlaybackParameters(next)
    }

    private fun cycleAudioBoost() {
        val levels = listOf(0, 5, 10, 15)
        val next = levels[(levels.indexOf(audioBoostDbState.value) + 1) % levels.size]
        audioBoostDbState.value = next
        app.repository.updateSettings { it.copy(audioBoostDb = next) }
        applyAudioBoost(exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET, next)
    }

    private fun applyAudioBoost(audioSessionId: Int, boostDb: Int) {
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            if (boostDb > 0 && audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(boostDb * 100) // millibels: 10 dB = 1000 mB
                    enabled = true
                }
            }
        }
    }

    private fun resolveNextEpisode(explicitUrl: String?, explicitTitle: String?) {
        val parsed = EpisodeParser.parse(streamTitle, sourcePageUrl.ifBlank { currentStreamUrl })
        val predicted = explicitUrl?.takeIf { it.isNotBlank() }
            ?: EpisodeParser.predictNextUrl(sourcePageUrl)?.takeIf { it != sourcePageUrl }
            ?: EpisodeParser.predictNextUrl(currentStreamUrl)?.takeIf { it != currentStreamUrl }

        resolvedNextEpisodeUrl = predicted ?: sourcePageUrl.takeIf { it.isNotBlank() && parsed != null }
        resolvedNextEpisodeIsPage = when {
            !resolvedNextEpisodeUrl.isNullOrBlank() -> !BetterFlixRepository.looksLikeDirectStream(resolvedNextEpisodeUrl!!)
            else -> false
        }
        resolvedNextEpisodeTitle = explicitTitle?.takeIf { it.isNotBlank() }
            ?: parsed?.let { "${it.seriesTitle} ${it.nextEpisodeLabel}" }
            ?: if (!resolvedNextEpisodeUrl.isNullOrBlank()) "Nächste Folge" else null
        nextEpisodeLabelState.value = if (!resolvedNextEpisodeUrl.isNullOrBlank()) resolvedNextEpisodeTitle else null
    }

    private fun launchNextEpisode() {
        val targetUrl = resolvedNextEpisodeUrl ?: return
        val targetTitle = resolvedNextEpisodeTitle ?: "Nächste Folge"
        saveCurrentProgress()
        showNextEpisodeCard.value = false
        nextEpisodeDismissed.value = false

        if (!resolvedNextEpisodeIsPage && BetterFlixRepository.looksLikeDirectStream(targetUrl)) {
            streamTitle = targetTitle
            currentStreamUrl = targetUrl
            currentMimeType = ""
            pendingResumeMs = 0L
            resolveNextEpisode(null, null)
            initPlayer(targetUrl, "", 0L)
        } else {
            BrowserActivity.start(this, targetUrl, targetTitle)
            finish()
        }
    }

    private fun configureSubtitleViewStyle(settings: AppSettings) {
        val (fg, bg) = when (settings.subtitleTheme) {
            SubtitleTheme.CLASSIC_WHITE -> android.graphics.Color.WHITE to android.graphics.Color.argb(145, 0, 0, 0)
            SubtitleTheme.CINEMA_YELLOW -> android.graphics.Color.parseColor("#FDE047") to android.graphics.Color.argb(145, 0, 0, 0)
            SubtitleTheme.HIGH_CONTRAST -> android.graphics.Color.WHITE to android.graphics.Color.argb(230, 0, 0, 0)
        }
        playerView.subtitleView?.apply {
            setStyle(
                CaptionStyleCompat(
                    fg,
                    bg,
                    android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                    android.graphics.Color.BLACK,
                    null
                )
            )
            setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * settings.subtitleScale)
            setFractionalTextSize(0.0533f * settings.subtitleScale)
        }
    }

    private fun initPlayer(url: String, mimeHint: String = "", startPositionMs: Long = 0L) {
        releasePlayer()
        errorMessage.value = null
        isBuffering.value = true
        showNextEpisodeCard.value = false
        nextEpisodeDismissed.value = false

        val settings = app.repository.settings.value
        val selector = DefaultTrackSelector(this)
        trackSelector = selector
        selector.parameters = buildTrackSelectorParams(selector, settings)

        val defaultHeaders = mutableMapOf<String, String>()
        defaultHeaders.putAll(requestHeaders)
        if (!defaultHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            defaultHeaders["User-Agent"] =
                "Mozilla/5.0 (X11; Linux x86_64; rv:136.0) Gecko/20100101 Firefox/136.0"
        }

        // In-memory CookieJar + Header Interceptor preserves Referer/Origin/Cookie across CDN redirects!
        val cookieStore = ConcurrentHashMap<String, List<Cookie>>()
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    if (cookies.isNotEmpty()) cookieStore[url.host] = cookies
                }
                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    cookieStore[url.host] ?: emptyList()
            })
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                defaultHeaders.forEach { (k, v) ->
                    if (v.isNotBlank() && chain.request().header(k) == null) {
                        reqBuilder.header(k, v)
                    }
                }
                chain.proceed(reqBuilder.build())
            }
            .build()

        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setDefaultRequestProperties(defaultHeaders)

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering.value = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs.value = player.duration.coerceAtLeast(0L)
                    updateTechBadges(player)
                    applyAudioBoost(player.audioSessionId, audioBoostDbState.value)
                } else if (playbackState == Player.STATE_ENDED) {
                    saveCurrentProgress()
                    if (!resolvedNextEpisodeUrl.isNullOrBlank()) {
                        showNextEpisodeCard.value = true
                    } else {
                        hudVisible.value = true
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying.value = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTrackLists(tracks)
                updateTechBadges(player)
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering.value = false
                errorMessage.value = "Wiedergabefehler: ${error.errorCodeName} (${error.message ?: "Stream nicht erreichbar"})"
                hudVisible.value = true
            }
        })

        // Explicitly bind MIME type so extensionless HLS/DASH URLs play cleanly!
        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(url))
        resolveExplicitMimeType(url, mimeHint)?.let { mediaItemBuilder.setMimeType(it) }

        val subtitleConfigs = subtitleUrls.mapIndexed { index, subUrl ->
            val mime = when {
                subUrl.lowercase().contains(".srt") -> MimeTypes.APPLICATION_SUBRIP
                subUrl.lowercase().contains(".ass") || subUrl.lowercase().contains(".ssa") -> MimeTypes.TEXT_SSA
                else -> MimeTypes.TEXT_VTT
            }
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                .setMimeType(mime)
                .setLabel("Externer Untertitel ${index + 1}")
                .setLanguage(settings.preferredSubtitleLang.takeIf { it != "off" } ?: "und")
                .build()
        }
        if (subtitleConfigs.isNotEmpty()) {
            mediaItemBuilder.setSubtitleConfigurations(subtitleConfigs)
        }

        playerView.player = player
        exoPlayer = player
        player.setMediaItem(mediaItemBuilder.build())
        player.playbackParameters = PlaybackParameters(playbackSpeedState.value)
        if (startPositionMs > 3_000L) {
            player.seekTo(startPositionMs)
        }
        player.prepare()
        player.playWhenReady = true
    }

    private fun saveCurrentProgress() {
        val player = exoPlayer ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        if (currentStreamUrl.isBlank()) return
        app.repository.savePlaybackProgress(
            title = streamTitle,
            streamUrl = currentStreamUrl,
            sourcePageUrl = sourcePageUrl,
            mimeType = currentMimeType,
            headers = requestHeaders,
            subtitleUrls = subtitleUrls,
            positionMs = pos,
            durationMs = dur,
            explicitNextUrl = resolvedNextEpisodeUrl,
            explicitNextTitle = resolvedNextEpisodeTitle,
            explicitNextIsPage = resolvedNextEpisodeIsPage
        )
    }

    private fun buildTrackSelectorParams(
        selector: DefaultTrackSelector,
        settings: AppSettings
    ): DefaultTrackSelector.Parameters {
        val builder = selector.buildUponParameters()
            .setMaxVideoSize(settings.maxQuality.maxWidth, settings.maxQuality.maxHeight)
            .setExceedVideoConstraintsIfNecessary(true)
            .setAllowVideoMixedMimeTypeAdaptiveness(true)
            .setAllowAudioMixedMimeTypeAdaptiveness(true)
            .setAllowAudioMixedChannelCountAdaptiveness(true)
            .setExceedAudioConstraintsIfNecessary(true)
            .setExceedRendererCapabilitiesIfNecessary(settings.dolbyAtmosPassthrough)

        val audioChain = listOf(settings.preferredAudioLang, settings.secondaryAudioLang)
            .filter { it.isNotBlank() && it != "und" }
            .distinct()
        if (audioChain.isNotEmpty()) {
            builder.setPreferredAudioLanguages(*audioChain.toTypedArray())
        }

        if (settings.preferredSubtitleLang == "off") {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setPreferredTextLanguages(settings.preferredSubtitleLang)
            if (settings.forcedSubtitlesOnly) {
                builder.setPreferredTextRoleFlags(C.ROLE_FLAG_CAPTION)
            }
        }

        return builder.build()
    }

    private fun refreshTrackLists(tracks: Tracks) {
        val audioList = mutableListOf<TrackOption>()
        val subList = mutableListOf<TrackOption>()
        val videoList = mutableListOf<TrackOption>()

        val textDisabled = trackSelector.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        subList.add(
            TrackOption(
                label = "Untertitel Aus",
                detail = "Keine Untertitel anzeigen",
                group = null,
                trackIndex = -1,
                isSelected = textDisabled,
                isOffOption = true
            )
        )

        videoList.add(
            TrackOption(
                label = "Auto (Beste Qualität / 4K)",
                detail = "Wählt automatisch die höchste verfügbare Auflösung",
                group = null,
                trackIndex = -1,
                isSelected = trackSelector.parameters.overrides.values.none { it.type == C.TRACK_TYPE_VIDEO },
                isOffOption = true
            )
        )

        for (group in tracks.groups) {
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val lang = formatLang(fmt.language)
                        val codec = formatAudioCodec(fmt)
                        val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val label = listOfNotNull(fmt.label, lang).firstOrNull { it.isNotBlank() } ?: "Audio ${audioList.size + 1}"
                        audioList.add(
                            TrackOption(
                                label = label,
                                detail = listOf(codec, ch, formatBitrate(fmt.bitrate)).filter { it.isNotBlank() }.joinToString(" • "),
                                group = group.mediaTrackGroup,
                                trackIndex = i,
                                isSelected = group.isTrackSelected(i)
                            )
                        )
                    }
                }

                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val lang = formatLang(fmt.language)
                        val forced = if ((fmt.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) " (Forced)" else ""
                        val label = (fmt.label?.takeIf { it.isNotBlank() } ?: lang.ifBlank { "Untertitel ${subList.size}" }) + forced
                        subList.add(
                            TrackOption(
                                label = label,
                                detail = fmt.sampleMimeType.orEmpty(),
                                group = group.mediaTrackGroup,
                                trackIndex = i,
                                isSelected = !textDisabled && group.isTrackSelected(i)
                            )
                        )
                    }
                }

                C.TRACK_TYPE_VIDEO -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        if (fmt.height <= 0) continue
                        val resTag = if (fmt.height >= 2160) "4K UHD (${fmt.height}p)" else "${fmt.height}p"
                        val fps = if (fmt.frameRate > 0f) "${fmt.frameRate.toInt()} fps" else ""
                        videoList.add(
                            TrackOption(
                                label = resTag,
                                detail = listOf("${fmt.width}×${fmt.height}", fps, formatBitrate(fmt.bitrate))
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                group = group.mediaTrackGroup,
                                trackIndex = i,
                                isSelected = group.isTrackSelected(i) &&
                                    trackSelector.parameters.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }
                            )
                        )
                    }
                }
            }
        }

        audioOptions.value = audioList
        subtitleOptions.value = subList
        qualityOptions.value = videoList.sortedByDescending {
            if (it.isOffOption) Int.MAX_VALUE else it.group?.getFormat(it.trackIndex)?.height ?: 0
        }
    }

    private fun updateTechBadges(player: ExoPlayer) {
        val badges = mutableListOf<String>()
        val vFmt = player.videoFormat
        if (vFmt != null) {
            when {
                vFmt.height >= 2160 -> badges.add("4K UHD")
                vFmt.height >= 1440 -> badges.add("1440p QHD")
                vFmt.height >= 1080 -> badges.add("1080p FHD")
                vFmt.height > 0 -> badges.add("${vFmt.height}p")
            }
            if (vFmt.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) {
                badges.add("Dolby Vision")
            } else if (vFmt.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084) {
                badges.add("HDR10")
            } else if (vFmt.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG) {
                badges.add("HLG HDR")
            }
        }
        val aFmt = player.audioFormat
        if (aFmt != null) {
            val codecLabel = formatAudioCodec(aFmt)
            if (codecLabel.isNotBlank()) badges.add(codecLabel)
            if (aFmt.channelCount >= 6) badges.add("5.1/Surround")
            else if (aFmt.channelCount == 2) badges.add("Stereo")
        }
        if (passthroughEnabled.value) badges.add("HDMI Passthrough")
        techBadges.value = badges
    }

    private fun selectAudioTrack(opt: TrackOption) {
        val group = opt.group ?: return
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group, opt.trackIndex))
            .build()
        trackSelector.parameters = params
        activePanel.value = ActivePanel.NONE
    }

    private fun selectSubtitleTrack(opt: TrackOption) {
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (opt.isOffOption || opt.group == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
        }
        trackSelector.parameters = builder.build()
        activePanel.value = ActivePanel.NONE
    }

    private fun selectQualityTrack(opt: TrackOption) {
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (!opt.isOffOption && opt.group != null) {
            builder.addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
        }
        trackSelector.parameters = builder.build()
        activePanel.value = ActivePanel.NONE
    }

    private fun togglePassthrough() {
        val next = !passthroughEnabled.value
        passthroughEnabled.value = next
        app.repository.updateSettings { it.copy(dolbyAtmosPassthrough = next) }
        val pos = exoPlayer?.currentPosition ?: 0L
        initPlayer(currentStreamUrl, currentMimeType, pos)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (screenLocked.value) {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MENU) {
                    screenLocked.value = false
                    hudVisible.value = true
                }
                return true
            }
            val panel = activePanel.value
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        panel != ActivePanel.NONE -> { activePanel.value = ActivePanel.NONE; return true }
                        showNextEpisodeCard.value -> { showNextEpisodeCard.value = false; nextEpisodeDismissed.value = true; return true }
                        hudVisible.value -> { hudVisible.value = false; return true }
                        else -> { saveCurrentProgress(); finish(); return true }
                    }
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                    hudVisible.value = !hudVisible.value
                    if (!hudVisible.value) activePanel.value = ActivePanel.NONE
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
                    hudVisible.value = true
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (!resolvedNextEpisodeUrl.isNullOrBlank()) { launchNextEpisode(); return true }
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(15_000L); hudVisible.value = true; return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-15_000L); hudVisible.value = true; return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!hudVisible.value && !showNextEpisodeCard.value) { seekBy(-15_000L); hudVisible.value = true; return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!hudVisible.value && !showNextEpisodeCard.value) { seekBy(15_000L); hudVisible.value = true; return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (!hudVisible.value && !showNextEpisodeCard.value) {
                    exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
                    hudVisible.value = true
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (!hudVisible.value && !showNextEpisodeCard.value) {
                    hudVisible.value = true
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        positionMs.value = target
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun PlayerOsdOverlay() {
        val playing by isPlaying.collectAsState()
        val buffering by isBuffering.collectAsState()
        val pos by positionMs.collectAsState()
        val dur by durationMs.collectAsState()
        val err by errorMessage.collectAsState()
        val showHud by hudVisible.collectAsState()
        val locked by screenLocked.collectAsState()
        val panel by activePanel.collectAsState()
        val badges by techBadges.collectAsState()
        val audios by audioOptions.collectAsState()
        val subs by subtitleOptions.collectAsState()
        val qualities by qualityOptions.collectAsState()
        val atmosOn by passthroughEnabled.collectAsState()
        val resizeMode by resizeModeState.collectAsState()
        val speed by playbackSpeedState.collectAsState()
        val boostDb by audioBoostDbState.collectAsState()
        val nextCardVisible by showNextEpisodeCard.collectAsState()
        val nextDismissed by nextEpisodeDismissed.collectAsState()
        val nextLabel by nextEpisodeLabelState.collectAsState()
        val settings by app.repository.settings.collectAsState()

        LaunchedEffect(Unit) {
            var tick = 0
            while (true) {
                exoPlayer?.let { p ->
                    val currentPos = p.currentPosition.coerceAtLeast(0L)
                    val currentDur = p.duration.coerceAtLeast(0L)
                    positionMs.value = currentPos
                    if (currentDur > 0L) durationMs.value = currentDur
                    if (tick % 10 == 0 && currentPos > 2_000L) saveCurrentProgress()
                    if (!nextDismissed && !resolvedNextEpisodeUrl.isNullOrBlank() && currentDur > 90_000L && (currentDur - currentPos) in 1L..45_000L) {
                        showNextEpisodeCard.value = true
                    }
                }
                tick++
                delay(500)
            }
        }

        LaunchedEffect(showHud, playing, panel) {
            if (showHud && playing && panel == ActivePanel.NONE) {
                delay(6500)
                hudVisible.value = false
            }
        }

        if (locked) {
            Box(modifier = Modifier.fillMaxSize()) {
                PlayerControlButton(
                    icon = Icons.Default.LockOpen,
                    label = "Entsperren",
                    accent = true,
                    modifier = Modifier.align(Alignment.TopEnd).padding(20.dp),
                    onClick = { screenLocked.value = false; hudVisible.value = true }
                )
            }
            return
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (panel != ActivePanel.NONE) activePanel.value = ActivePanel.NONE
                    else hudVisible.value = !hudVisible.value
                }
        ) {
            if (buffering && err == null) {
                CircularProgressIndicator(color = Color(0xFFE50914), modifier = Modifier.align(Alignment.Center))
            }

            if (err != null) {
                Surface(
                    color = Color(0xEC121826),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.align(Alignment.Center).padding(32.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(err!!, color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            text = "Manche Hoster-Links laufen ab oder benötigen eine andere Quelle.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PlayerControlButton(
                                icon = Icons.Default.PlayArrow,
                                label = "Erneut versuchen",
                                accent = true,
                                onClick = { initPlayer(currentStreamUrl, currentMimeType, pos) }
                            )
                            if (altStreamUrls.size > 1) {
                                PlayerControlButton(
                                    icon = Icons.Default.SwapHoriz,
                                    label = "Andere Quelle wählen",
                                    onClick = { activePanel.value = ActivePanel.SOURCES }
                                )
                            }
                            PlayerControlButton(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                label = "Zurück",
                                onClick = { finish() }
                            )
                        }
                    }
                }
            }

            if (showHud) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xDD000000), Color.Transparent)))
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        PlayerControlButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            label = "Zurück",
                            onClick = { saveCurrentProgress(); finish() }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = streamTitle,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        badges.forEach { badge ->
                            val hi = badge.contains("Atmos", true) || badge.contains("4K", true) || badge.contains("HDR", true) || badge.contains("Vision", true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (hi) Color(0xFFE50914) else Color(0xFF1E293B))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Bottom Cinema Controls Bar
                val playFocus = remember { FocusRequester() }
                LaunchedEffect(showHud, panel) {
                    if (showHud && panel == ActivePanel.NONE) runCatching { playFocus.requestFocus() }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0070A10))))
                        .clickable(enabled = false) {}
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                ) {
                    val progressFraction = if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(formatTime(pos), color = Color.White, fontSize = 13.sp)
                        Slider(
                            value = progressFraction,
                            onValueChange = { frac ->
                                if (dur > 0L) {
                                    val newPos = (frac * dur).toLong()
                                    exoPlayer?.seekTo(newPos)
                                    positionMs.value = newPos
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFFE50914),
                                activeTrackColor = Color(0xFFE50914),
                                inactiveTrackColor = Color(0xFF334155)
                            )
                        )
                        Text(formatTime(dur), color = Color(0xFF94A3B8), fontSize = 13.sp)
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Row 1: Primary Playback + CloudStream Intro Skip & Next Episode
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerControlButton(Icons.Default.FastRewind, "-15s") { seekBy(-15_000L) }
                        PlayerControlButton(
                            icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            label = if (playing) "Pause" else "Play",
                            accent = true,
                            modifier = Modifier.focusRequester(playFocus),
                            onClick = { exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() } }
                        )
                        PlayerControlButton(Icons.Default.FastForward, "+15s") { seekBy(15_000L) }
                        PlayerControlButton(Icons.Default.FastForward, "Intro +${settings.skipIntroSeconds}s") {
                            seekBy(settings.skipIntroSeconds * 1000L)
                        }
                        if (nextLabel != null) {
                            PlayerControlButton(Icons.Default.SkipNext, "Nächste Folge", accent = true) { launchNextEpisode() }
                        }
                        PlayerControlButton(Icons.Default.Audiotrack, "Audio (${audios.size})") { activePanel.value = ActivePanel.AUDIO }
                        PlayerControlButton(Icons.Default.ClosedCaption, "Untertitel (${(subs.size - 1).coerceAtLeast(0)})") { activePanel.value = ActivePanel.SUBTITLE }
                        PlayerControlButton(Icons.Default.HighQuality, "Qualität") { activePanel.value = ActivePanel.QUALITY }
                        PlayerControlButton(Icons.Default.AspectRatio, resizeMode.label.substringBefore(" ")) { cycleResizeMode() }
                        PlayerControlButton(Icons.Default.Speed, "${speed}x") { cyclePlaybackSpeed() }
                        PlayerControlButton(Icons.AutoMirrored.Filled.VolumeUp, if (boostDb > 0) "Boost +${boostDb}dB" else "Boost") { cycleAudioBoost() }
                        PlayerControlButton(Icons.Default.SettingsInputHdmi, if (atmosOn) "Atmos AN" else "Atmos AUS") { togglePassthrough() }
                        if (altStreamUrls.size > 1) {
                            PlayerControlButton(Icons.Default.SwapHoriz, "Quellen (${altStreamUrls.size})") { activePanel.value = ActivePanel.SOURCES }
                        }
                        PlayerControlButton(Icons.Default.Lock, "Sperren") { screenLocked.value = true; hudVisible.value = false }
                    }
                }
            }

            if (nextCardVisible && nextLabel != null && panel == ActivePanel.NONE) {
                NextEpisodeCountdownCard(
                    nextTitle = nextLabel!!,
                    autoPlay = settings.autoPlayNextEpisode,
                    onPlayNow = { launchNextEpisode() },
                    onDismiss = { showNextEpisodeCard.value = false; nextEpisodeDismissed.value = true },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = if (showHud) 150.dp else 32.dp)
                )
            }

            if (panel != ActivePanel.NONE) {
                TrackDrawerOverlay(panel = panel, audios = audios, subs = subs, qualities = qualities)
            }
        }
    }

    @Composable
    private fun NextEpisodeCountdownCard(
        nextTitle: String,
        autoPlay: Boolean,
        onPlayNow: () -> Unit,
        onDismiss: () -> Unit,
        modifier: Modifier = Modifier
    ) {
        var secondsLeft by remember { mutableIntStateOf(10) }
        val playNowFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { playNowFocus.requestFocus() }
            if (autoPlay) {
                while (secondsLeft > 0) { delay(1000); secondsLeft-- }
                onPlayNow()
            }
        }
        Surface(
            color = Color(0xF5121826),
            shape = RoundedCornerShape(16.dp),
            modifier = modifier.width(340.dp).border(2.dp, Color(0xFFE50914), RoundedCornerShape(16.dp)).clickable(enabled = false) {}
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (autoPlay) "⏭ Nächste Folge in ${secondsLeft}s" else "⏭ Nächste Folge bereit",
                    color = Color(0xFFE50914),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(nextTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlayerControlButton(Icons.Default.SkipNext, "Jetzt starten", accent = true, modifier = Modifier.focusRequester(playNowFocus), onClick = onPlayNow)
                    PlayerControlButton(Icons.Default.Close, "Abbrechen", onClick = onDismiss)
                }
            }
        }
    }

    @Composable
    private fun TrackDrawerOverlay(
        panel: ActivePanel,
        audios: List<TrackOption>,
        subs: List<TrackOption>,
        qualities: List<TrackOption>
    ) {
        val focusReq = remember { FocusRequester() }
        LaunchedEffect(panel) { runCatching { focusReq.requestFocus() } }

        Box(
            modifier = Modifier.fillMaxSize().background(Color(0x99000000)).clickable { activePanel.value = ActivePanel.NONE },
            contentAlignment = Alignment.CenterEnd
        ) {
            Surface(
                color = Color(0xF5101522),
                shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                modifier = Modifier.fillMaxWidth(0.55f).fillMaxSize().border(1.dp, Color(0xFF334155), RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)).clickable(enabled = false) {}
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    val title = when (panel) {
                        ActivePanel.AUDIO -> "🔊 Audio-Spur & Dolby Atmos"
                        ActivePanel.SUBTITLE -> "💬 Untertitel wählen"
                        ActivePanel.QUALITY -> "🎞️ Auflösung / Qualität"
                        ActivePanel.SOURCES -> "📡 Erkannte Stream-Quellen"
                        ActivePanel.NONE -> ""
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        PlayerControlButton(Icons.Default.Close, "Zu") { activePanel.value = ActivePanel.NONE }
                    }
                    Spacer(modifier = Modifier.height(14.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (panel == ActivePanel.SOURCES) {
                            items(altStreamUrls.indices.toList()) { idx ->
                                val url = altStreamUrls[idx]
                                val label = altStreamLabels.getOrElse(idx) { "Stream ${idx + 1}" }
                                val mime = altStreamMimes.getOrElse(idx) { "" }
                                TrackRowItem(
                                    label = label,
                                    detail = url,
                                    selected = url == currentStreamUrl,
                                    modifier = if (idx == 0) Modifier.focusRequester(focusReq) else Modifier,
                                    onClick = {
                                        val keepPos = exoPlayer?.currentPosition ?: 0L
                                        currentStreamUrl = url
                                        currentMimeType = mime
                                        activePanel.value = ActivePanel.NONE
                                        initPlayer(url, mime, keepPos)
                                    }
                                )
                            }
                        } else {
                            val list = when (panel) {
                                ActivePanel.AUDIO -> audios
                                ActivePanel.SUBTITLE -> subs
                                ActivePanel.QUALITY -> qualities
                                else -> emptyList()
                            }
                            items(list.indices.toList()) { idx ->
                                val item = list[idx]
                                TrackRowItem(
                                    label = item.label,
                                    detail = item.detail,
                                    selected = item.isSelected,
                                    modifier = if (idx == 0) Modifier.focusRequester(focusReq) else Modifier,
                                    onClick = {
                                        when (panel) {
                                            ActivePanel.AUDIO -> selectAudioTrack(item)
                                            ActivePanel.SUBTITLE -> selectSubtitleTrack(item)
                                            ActivePanel.QUALITY -> selectQualityTrack(item)
                                            else -> {}
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TrackRowItem(label: String, detail: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.03f else 1f, label = "trackScale")
        val bg = when {
            focused -> Color(0xFFE50914)
            selected -> Color(0xFF1E3A5F)
            else -> Color(0xFF1E293B)
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else if (selected) Color(0xFF38BDF8) else Color(0xFF334155), RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text((if (selected) "✓ " else "") + label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) {
                Text(detail, color = if (focused) Color(0xFFFFE4E6) else Color(0xFF94A3B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun PlayerControlButton(
        icon: ImageVector,
        label: String,
        accent: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        var focused by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "ctrlScale")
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
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color(0xFF334155), RoundedCornerShape(10.dp))
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(5.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    private fun releasePlayer() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        exoPlayer?.release()
        exoPlayer = null
    }

    override fun onPause() {
        saveCurrentProgress()
        exoPlayer?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        saveCurrentProgress()
        releasePlayer()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_STREAM_URL = "extra_stream_url"
        private const val EXTRA_MIME_TYPE = "extra_mime_type"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_SOURCE_PAGE_URL = "extra_source_page_url"
        private const val EXTRA_HEADER_KEYS = "extra_header_keys"
        private const val EXTRA_HEADER_VALS = "extra_header_vals"
        private const val EXTRA_SUBTITLE_URLS = "extra_subtitle_urls"
        private const val EXTRA_ALT_URLS = "extra_alt_urls"
        private const val EXTRA_ALT_LABELS = "extra_alt_labels"
        private const val EXTRA_ALT_MIMES = "extra_alt_mimes"
        private const val EXTRA_RESUME_MS = "extra_resume_ms"
        private const val EXTRA_NEXT_EP_URL = "extra_next_ep_url"
        private const val EXTRA_NEXT_EP_TITLE = "extra_next_ep_title"

        fun resolveExplicitMimeType(url: String, mimeHint: String): String? {
            val h = mimeHint.lowercase()
            val u = url.lowercase()
            return when {
                h.contains("mpegurl") || u.contains(".m3u8") || u.endsWith("/master.txt") -> MimeTypes.APPLICATION_M3U8
                h.contains("dash+xml") || u.contains(".mpd") -> MimeTypes.APPLICATION_MPD
                h.contains("matroska") || u.substringBefore('?').endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
                h.contains("webm") || u.substringBefore('?').endsWith(".webm") -> MimeTypes.VIDEO_WEBM
                h.contains("video/mp4") || u.substringBefore('?').endsWith(".mp4") -> MimeTypes.VIDEO_MP4
                else -> null
            }
        }

        fun start(
            context: Context,
            streamUrl: String,
            title: String = "CineglowTV Stream",
            sourcePageUrl: String = "",
            mimeType: String = "",
            headers: Map<String, String> = emptyMap(),
            subtitleUrls: List<String> = emptyList(),
            alternativeStreamUrls: List<String> = emptyList(),
            alternativeStreamLabels: List<String> = emptyList(),
            alternativeStreamMimes: List<String> = emptyList(),
            resumePositionMs: Long = 0L,
            nextEpisodeUrl: String? = null,
            nextEpisodeTitle: String? = null
        ) {
            val intent = Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_STREAM_URL, streamUrl)
                putExtra(EXTRA_MIME_TYPE, mimeType)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SOURCE_PAGE_URL, sourcePageUrl)
                putStringArrayListExtra(EXTRA_HEADER_KEYS, ArrayList(headers.keys))
                putStringArrayListExtra(EXTRA_HEADER_VALS, ArrayList(headers.values))
                putStringArrayListExtra(EXTRA_SUBTITLE_URLS, ArrayList(subtitleUrls))
                putStringArrayListExtra(EXTRA_ALT_URLS, ArrayList(alternativeStreamUrls))
                putStringArrayListExtra(EXTRA_ALT_LABELS, ArrayList(alternativeStreamLabels))
                putStringArrayListExtra(EXTRA_ALT_MIMES, ArrayList(alternativeStreamMimes))
                putExtra(EXTRA_RESUME_MS, resumePositionMs)
                if (!nextEpisodeUrl.isNullOrBlank()) putExtra(EXTRA_NEXT_EP_URL, nextEpisodeUrl)
                if (!nextEpisodeTitle.isNullOrBlank()) putExtra(EXTRA_NEXT_EP_TITLE, nextEpisodeTitle)
            }
            context.startActivity(intent)
        }

        private fun formatLang(code: String?): String {
            if (code.isNullOrBlank() || code == "und") return "Original"
            return LanguageOptions.labelFor(code)
        }

        private fun formatAudioCodec(fmt: Format): String = when (fmt.sampleMimeType) {
            MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Atmos"
            MimeTypes.AUDIO_E_AC3 -> "Dolby Digital+"
            MimeTypes.AUDIO_AC3 -> "Dolby Digital"
            MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_OPUS -> "Opus"
            else -> fmt.codecs?.uppercase()?.take(12) ?: ""
        }

        private fun formatBitrate(bps: Int): String =
            if (bps > 0) String.format(Locale.US, "%.1f Mbps", bps / 1_000_000f) else ""

        private fun formatTime(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
