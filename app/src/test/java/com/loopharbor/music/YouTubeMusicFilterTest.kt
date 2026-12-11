package com.loopharbor.music

import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.data.remote.YouTubeMapper
import com.loopharbor.music.data.remote.YouTubeMusicFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeMusicFilterTest {

    @Test
    fun filtersExplicitShortsAndUltraShortClipsWhileKeepingOfficialShortSongs() {
        val explicitShort = YouTubeVideo(
            videoId = "s1",
            title = "Preet Re #Shorts",
            channelTitle = "Random Clips",
            thumbnailUrl = null,
            durationSeconds = 55,
        )
        val ultraShort = YouTubeVideo(
            videoId = "s2",
            title = "Quick Teaser",
            channelTitle = "Fan Channel",
            thumbnailUrl = null,
            durationSeconds = 25,
        )
        val officialShortSong = YouTubeVideo(
            videoId = "m1",
            title = "Harbor Interlude (Official Audio)",
            channelTitle = "Artist - Topic",
            thumbnailUrl = null,
            durationSeconds = 50,
        )
        val fullSong = YouTubeVideo(
            videoId = "m2",
            title = "Preet Re (Full Song)",
            channelTitle = "Zee Music Company",
            thumbnailUrl = null,
            durationSeconds = 210,
        )

        val filtered = YouTubeMusicFilter.filterAndRank(
            listOf(explicitShort, ultraShort, officialShortSong, fullSong)
        )

        assertFalse(filtered.any { it.videoId == "s1" })
        assertFalse(filtered.any { it.videoId == "s2" })
        assertTrue(filtered.any { it.videoId == "m1" })
        assertTrue(filtered.any { it.videoId == "m2" })
        assertEquals("m1", filtered.first().videoId)
    }

    @Test
    fun parsesIso8601DurationsAndQuotaReason() {
        assertEquals(225, YouTubeMapper.parseIso8601DurationSeconds("PT3M45S"))
        assertEquals(45, YouTubeMapper.parseIso8601DurationSeconds("PT45S"))
        assertEquals(3661, YouTubeMapper.parseIso8601DurationSeconds("PT1H1M1S"))

        val errJson = """
            {
              "error": {
                "code": 403,
                "message": "The request cannot be completed because you have exceeded your quota.",
                "errors": [{ "reason": "quotaExceeded" }]
              }
            }
        """.trimIndent()
        val (reason, msg) = YouTubeMapper.extractErrorReasonAndMessage(errJson)
        assertEquals("quotaExceeded", reason)
        assertTrue(msg!!.contains("quota"))
    }
}
