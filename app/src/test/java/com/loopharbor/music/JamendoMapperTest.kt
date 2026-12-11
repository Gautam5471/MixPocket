package com.loopharbor.music

import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.model.TrackSource
import com.loopharbor.music.data.remote.JamendoMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JamendoMapperTest {

    @Test
    fun mapsDownloadableTrackAndExtractsGenreAndLicense() {
        val json = """
            {
              "headers": { "status": "success", "code": 0, "results_fullcount": 42 },
              "results": [
                {
                  "id": "1884523",
                  "name": "Harbor Lights",
                  "artist_name": "Indie Waves",
                  "duration": 215,
                  "image": "https://usercontent.jamendo.com?type=album&id=1&width=300",
                  "audio": "https://prod-1.storage.jamendo.com/?trackid=1884523&format=mp32",
                  "audiodownload": "https://prod-1.storage.jamendo.com/download/track/1884523/mp32/",
                  "audiodownload_allowed": true,
                  "license_ccurl": "http://creativecommons.org/licenses/by-nc-sa/3.0/",
                  "musicinfo": {
                    "tags": {
                      "genres": ["ambient", "electronic"]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val page = JamendoMapper.parseTracksResponse(json, offset = 0)
        assertEquals(1, page.tracks.size)
        assertTrue(page.hasMore)

        val track = page.tracks.first()
        assertEquals("jamendo:1884523", track.id)
        assertEquals("1884523", track.externalId)
        assertEquals(TrackSource.JAMENDO, track.source)
        assertEquals("Harbor Lights", track.title)
        assertEquals("Indie Waves", track.artist)
        assertEquals(215_000L, track.durationMs)
        assertEquals("Ambient", track.genre)
        assertEquals("CC BY-NC-SA 3.0", track.licenseName)
        assertTrue(track.canDownload)
        assertEquals(
            "https://prod-1.storage.jamendo.com/download/track/1884523/mp32/",
            track.effectiveDownloadUrl,
        )
        assertFalse(CatalogRepository.getAllTracks().any { it.id == track.id })
    }

    @Test
    fun streamOnlyTrackDisablesDownloadEvenIfUrlPresent() {
        val json = """
            {
              "headers": { "status": "success", "code": 0, "results_fullcount": 1 },
              "results": [
                {
                  "id": "999001",
                  "name": "Stream Only Song",
                  "artist_name": "Studio Artist",
                  "duration": 180,
                  "image": "",
                  "audio": "https://prod-1.storage.jamendo.com/?trackid=999001&format=mp32",
                  "audiodownload": "https://prod-1.storage.jamendo.com/download/track/999001/mp32/",
                  "audiodownload_allowed": false,
                  "license_ccurl": "http://creativecommons.org/licenses/by-nc-nd/3.0/"
                }
              ]
            }
        """.trimIndent()

        val page = JamendoMapper.parseTracksResponse(json, offset = 0)
        val track = page.tracks.single()

        assertFalse(page.hasMore)
        assertFalse(track.downloadAllowed)
        assertFalse(track.canDownload)
        assertNull(track.downloadUrl)
        assertNull(track.effectiveDownloadUrl)
        assertEquals("", track.genre)
        assertNull(track.artworkUrl)
    }

    @Test
    fun downloadAllowedWithoutValidUrlIsNotDownloadable() {
        val json = """
            {
              "headers": { "status": "success", "code": 0, "results_fullcount": 1 },
              "results": [
                {
                  "id": "999002",
                  "name": "Missing DL Url",
                  "artist_name": "Artist",
                  "duration": 120,
                  "audio": "https://prod-1.storage.jamendo.com/?trackid=999002&format=mp32",
                  "audiodownload": "",
                  "audiodownload_allowed": true
                }
              ]
            }
        """.trimIndent()

        val track = JamendoMapper.parseTracksResponse(json, offset = 0).tracks.single()
        assertFalse(track.canDownload)
    }

    @Test(expected = IllegalStateException::class)
    fun apiErrorHeaderThrowsIllegalStateException() {
        val json = """
            {
              "headers": {
                "status": "failed",
                "code": 5,
                "error_message": "Invalid client_id"
              },
              "results": []
            }
        """.trimIndent()

        JamendoMapper.parseTracksResponse(json, offset = 0)
    }
}
