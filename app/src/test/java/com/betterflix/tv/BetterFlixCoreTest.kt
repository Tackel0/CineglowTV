package com.betterflix.tv

import com.betterflix.tv.browser.GeckoRuntimeManager
import com.betterflix.tv.data.BetterFlixRepository
import com.betterflix.tv.data.DetectedStream
import com.betterflix.tv.data.EpisodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BetterFlixCoreTest {

    @Test
    fun normalizeUrl_addsHttpsScheme() {
        assertEquals("https://example.com", BetterFlixRepository.normalizeUrl("example.com"))
        assertEquals("http://192.168.1.5:8080", BetterFlixRepository.normalizeUrl("http://192.168.1.5:8080"))
    }

    @Test
    fun looksLikeDirectStream_detectsHlsDashMp4Mkv() {
        assertTrue(BetterFlixRepository.looksLikeDirectStream("https://cdn.test/master.m3u8?token=abc"))
        assertTrue(BetterFlixRepository.looksLikeDirectStream("https://cdn.test/manifest.mpd"))
        assertTrue(BetterFlixRepository.looksLikeDirectStream("https://cdn.test/movie.mkv"))
        assertFalse(BetterFlixRepository.looksLikeDirectStream("https://studio.blender.org/films/"))
    }

    @Test
    fun streamRanking_prefers4kMasterHlsOverGenericMp4() {
        val master4k = DetectedStream(url = "https://cdn.test/2160p/master.m3u8", mimeType = "application/x-mpegURL")
        val plainMp4 = DetectedStream(url = "https://cdn.test/clip.mp4", mimeType = "video/mp4")
        assertTrue(GeckoRuntimeManager.scoreStream(master4k) > GeckoRuntimeManager.scoreStream(plainMp4))
    }

    @Test
    fun episodeParser_detectsSeasonEpisodeAndNextLabel() {
        val info1 = EpisodeParser.parse("Dark S02E04 - Die Reisenden")
        assertNotNull(info1)
        assertEquals(2, info1!!.season)
        assertEquals(4, info1.episode)
        assertEquals("S02E05", info1.nextEpisodeLabel)

        val info2 = EpisodeParser.parse("Meine Serie Staffel 1 Folge 9")
        assertNotNull(info2)
        assertEquals(1, info2!!.season)
        assertEquals(9, info2.episode)
        assertEquals("S01E10", info2.nextEpisodeLabel)
    }

    @Test
    fun episodeParser_predictsNextUrlWithPadding() {
        assertEquals(
            "https://site.test/show/S01E04/watch",
            EpisodeParser.predictNextUrl("https://site.test/show/S01E03/watch")
        )
        assertEquals(
            "https://site.test/series/episode-10",
            EpisodeParser.predictNextUrl("https://site.test/series/episode-9")
        )
    }
}
