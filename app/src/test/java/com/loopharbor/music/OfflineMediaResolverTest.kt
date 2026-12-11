package com.loopharbor.music

import com.loopharbor.music.data.model.DownloadStatus
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState
import com.loopharbor.music.data.model.TrackSource
import com.loopharbor.music.download.CompletedDownloadRecord
import com.loopharbor.music.download.OfflineMediaResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineMediaResolverTest {

    private val jamendoTrack = Track(
        id = "jamendo:12345",
        externalId = "12345",
        source = TrackSource.JAMENDO,
        title = "Ocean Drift",
        artist = "Harbor Band",
        genre = "Ambient",
        durationMs = 200_000L,
        artworkResId = R.drawable.cover_floating_cities,
        artworkUrl = "https://example.com/cover.jpg",
        audioUrl = "https://stream.jamendo.com/track/12345/stream.mp3",
        downloadUrl = "https://download.jamendo.com/track/12345/dl.mp3",
        downloadAllowed = true,
        sourceName = "Jamendo",
        licenseName = "CC BY 3.0",
        licenseUrl = "https://creativecommons.org/licenses/by/3.0/",
        attributionText = "Ocean Drift by Harbor Band",
    )

    @Test
    fun completedDownloadResolvesToDownloadUriAndCacheKeyEvenWhenUrlsDiffer() {
        val state = TrackDownloadState(
            trackId = jamendoTrack.id,
            status = DownloadStatus.COMPLETED,
            progressPercent = 100f,
        )
        val record = CompletedDownloadRecord(
            downloadId = jamendoTrack.id,
            downloadUri = jamendoTrack.downloadUrl!!,
            cacheKey = jamendoTrack.id,
        )

        val resolved = OfflineMediaResolver.resolve(jamendoTrack, state, record)

        assertTrue(resolved.isOffline)
        assertEquals(jamendoTrack.downloadUrl, resolved.uri)
        assertEquals(jamendoTrack.id, resolved.cacheKey)
    }

    @Test
    fun partialOrFailedDownloadNeverResolvesAsOffline() {
        val downloading = TrackDownloadState(
            trackId = jamendoTrack.id,
            status = DownloadStatus.DOWNLOADING,
            progressPercent = 65f,
        )
        val failed = TrackDownloadState(
            trackId = jamendoTrack.id,
            status = DownloadStatus.FAILED,
            progressPercent = 40f,
        )
        val record = CompletedDownloadRecord(
            downloadId = jamendoTrack.id,
            downloadUri = jamendoTrack.downloadUrl!!,
            cacheKey = jamendoTrack.id,
        )

        val resDownloading = OfflineMediaResolver.resolve(jamendoTrack, downloading, record)
        val resFailed = OfflineMediaResolver.resolve(jamendoTrack, failed, record)

        assertFalse(resDownloading.isOffline)
        assertEquals(jamendoTrack.audioUrl, resDownloading.uri)
        assertNull(resDownloading.cacheKey)

        assertFalse(resFailed.isOffline)
        assertEquals(jamendoTrack.audioUrl, resFailed.uri)
        assertNull(resFailed.cacheKey)
    }
}
