package com.loopharbor.music

import com.loopharbor.music.data.remote.YouTubeMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeMapperTest {

    @Test
    fun parsesVideosDecodesEntitiesAndPicksBestThumbnail() {
        val json = """
            {
              "items": [
                {
                  "id": { "videoId": "dQw4w9WgXcQ" },
                  "snippet": {
                    "title": "Acoustic &amp; Jazz &#39;Live&#39;",
                    "channelTitle": "Harbor &quot;Sessions&quot;",
                    "thumbnails": {
                      "default": { "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/default.jpg" },
                      "high": { "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg" }
                    }
                  }
                },
                {
                  "id": { "videoId": "abc123" },
                  "snippet": {
                    "title": "No Thumb Track",
                    "channelTitle": "Indie Channel"
                  }
                }
              ]
            }
        """.trimIndent()

        val videos = YouTubeMapper.parseSearchResponse(json)
        assertEquals(2, videos.size)

        assertEquals("dQw4w9WgXcQ", videos[0].videoId)
        assertEquals("Acoustic & Jazz 'Live'", videos[0].title)
        assertEquals("Harbor \"Sessions\"", videos[0].channelTitle)
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", videos[0].thumbnailUrl)

        assertEquals("abc123", videos[1].videoId)
        assertNull(videos[1].thumbnailUrl)
    }

    @Test(expected = IllegalStateException::class)
    fun throwsOnYouTubeApiErrorPayload() {
        val json = """
            {
              "error": {
                "code": 403,
                "message": "The request cannot be completed because you have exceeded your quota."
              }
            }
        """.trimIndent()

        YouTubeMapper.parseSearchResponse(json)
    }
}
