package com.loopharbor.music

import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.data.remote.YouTubeUpNextEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUpNextEngineTest {

    private val currentPreetRe = YouTubeVideo(
        videoId = "v1",
        title = "Preet Re | Dhadak 2 | Siddhant Chaturvedi & Triptii Dimri | Darshan R, Jonita G | Lyrical",
        channelTitle = "Zee Music Company",
        thumbnailUrl = null,
        durationSeconds = 200,
    )

    @Test
    fun excludesAllAlternateVersionsAndKeepsDifferentSongsSharingWords() {
        val lyricsCopy = YouTubeVideo(
            videoId = "v2",
            title = "Preet Re - From \"Dhadak 2\" (Lyrics)",
            channelTitle = "Polo Music Official",
            thumbnailUrl = null,
            durationSeconds = 196,
        )
        val coverCopy = YouTubeVideo(
            videoId = "v2b",
            title = "Preet Re - Sakshi Holkar | Dhadak 2 | Rochak Kohli",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 205,
        )
        val remixCopy = YouTubeVideo(
            videoId = "v2c",
            title = "Preet Re Remix | Darshan Raval x Jonita Gandhi | Dhadak 2",
            channelTitle = "DJ Saquib",
            thumbnailUrl = null,
            durationSeconds = 190,
        )
        val slowedReverbCopy = YouTubeVideo(
            videoId = "v2d",
            title = "Preet Re (Slowed + Reverb) | Dhadak 2",
            channelTitle = "Lofi Vibes",
            thumbnailUrl = null,
            durationSeconds = 230,
        )
        val otherDhadak2Song = YouTubeVideo(
            videoId = "v3",
            title = "Bas Ek Dhadak | Dhadak 2 | Shreya Ghoshal, Jubin Nautiyal",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 220,
        )
        val otherDhadak2Duplicate = YouTubeVideo(
            videoId = "v3b",
            title = "Bas Ek Dhadak (Official Audio) | Dhadak 2",
            channelTitle = "Lyrics Hub",
            thumbnailUrl = null,
            durationSeconds = 220,
        )
        val differentSongWithPreet = YouTubeVideo(
            videoId = "v4",
            title = "Tere Sang Laagi Jo Preet Re",
            channelTitle = "Darshan Raval - Topic",
            thumbnailUrl = null,
            durationSeconds = 210,
        )
        val unrelatedSong = YouTubeVideo(
            videoId = "v5",
            title = "Random EDM Beat",
            channelTitle = "Club Mix",
            thumbnailUrl = null,
            durationSeconds = 180,
        )
        val recentlyPlayed = YouTubeVideo(
            videoId = "v6",
            title = "Duniya Alag | Dhadak 2",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 190,
        )

        val ranked = YouTubeUpNextEngine.rankSuggestions(
            currentVideo = currentPreetRe,
            candidates = listOf(
                unrelatedSong,
                lyricsCopy,
                coverCopy,
                remixCopy,
                slowedReverbCopy,
                differentSongWithPreet,
                otherDhadak2Song,
                otherDhadak2Duplicate,
                recentlyPlayed,
            ),
            recentlyPlayedVideos = listOf(recentlyPlayed),
        )

        assertFalse(ranked.any { it.videoId in setOf("v1", "v2", "v2b", "v2c", "v2d", "v6") })
        assertTrue(ranked.any { it.videoId == "v4" })
        assertEquals(1, ranked.count { it.videoId in setOf("v3", "v3b") })
        assertEquals("v3", ranked.first().videoId)
    }

    @Test
    fun rejectsFullAlbumsJukeboxesAndCompilationsWhileAcceptingIndividualSongs() {
        val fullAlbum = YouTubeVideo(
            videoId = "alb1",
            title = "Dhadak 2 - Full Album | Siddhant Chaturvedi & Triptii Dimri",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 1410,
        )
        val jukebox = YouTubeVideo(
            videoId = "alb2",
            title = "Dhadak - Video Jukebox | Ishaan & Janhvi",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 980,
        )
        val nonstopMix = YouTubeVideo(
            videoId = "alb3",
            title = "Nonstop Bollywood Romantic Songs Mix",
            channelTitle = "Music Mix",
            thumbnailUrl = null,
            durationSeconds = 1800,
        )
        val yeKaisaIshq = YouTubeVideo(
            videoId = "song1",
            title = "Ye Kaisa Ishq | Dhadak 2 | Siddhant Chaturvedi & Triptii Dimri | Rochak Kohli",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 215,
        )
        val longSingleSong = YouTubeVideo(
            videoId = "song2",
            title = "Raga Yaman (Classical Instrumental)",
            channelTitle = "Classical Artist - Topic",
            thumbnailUrl = null,
            durationSeconds = 540, // 9 min legitimate single track
        )

        val ranked = YouTubeUpNextEngine.rankSuggestions(
            currentVideo = currentPreetRe,
            candidates = listOf(fullAlbum, jukebox, nonstopMix, longSingleSong, yeKaisaIshq),
            recentlyPlayedVideos = emptyList(),
        )

        assertFalse(ranked.any { it.videoId in setOf("alb1", "alb2", "alb3") })
        assertEquals("song1", ranked.first().videoId)
        assertTrue(ranked.any { it.videoId == "song2" })
    }

    @Test
    fun buildsFilmAndArtistQueries() {
        val queries = YouTubeUpNextEngine.buildRecommendationQueries(currentPreetRe)
        assertTrue(queries.any { it.contains("Dhadak 2", ignoreCase = true) })
    }
}
