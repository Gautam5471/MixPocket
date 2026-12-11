package com.loopharbor.music

import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.playback.ListeningSessionTracker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningSessionTrackerTest {

    private val longTrack = CatalogRepository.getTrackById("carefree")!! // 205s

    @Test
    fun countsOnceAfterFifteenSecondsOfContinuousPlayback() {
        val tracker = ListeningSessionTracker()
        tracker.onTrackChanged(longTrack.id, 0L)

        var qualifiedCount = 0
        for (sec in 1..20) {
            if (tracker.onPlaybackTick(longTrack, sec * 1_000L, isPlaying = true)) {
                qualifiedCount++
            }
        }

        assertTrue("Expected exactly 1 qualifying listen, got $qualifiedCount", qualifiedCount == 1)
    }

    @Test
    fun seekingForwardDoesNotCountAsListeningTime() {
        val tracker = ListeningSessionTracker()
        tracker.onTrackChanged(longTrack.id, 0L)

        // Play 2 seconds, then seek forward to 120 seconds
        assertFalse(tracker.onPlaybackTick(longTrack, 1_000L, isPlaying = true))
        assertFalse(tracker.onPlaybackTick(longTrack, 2_000L, isPlaying = true))

        tracker.onSeek(120_000L)
        assertFalse(tracker.onPlaybackTick(longTrack, 120_000L, isPlaying = true))
        assertFalse(tracker.onPlaybackTick(longTrack, 121_000L, isPlaying = true))

        // Must still listen 12 more real seconds (13s more total after 2s) to reach 15s
        var qualified = false
        for (sec in 122..135) {
            if (tracker.onPlaybackTick(longTrack, sec * 1_000L, isPlaying = true)) {
                qualified = true
            }
        }
        assertTrue(qualified)
    }

    @Test
    fun shortTrackUsesHalfDurationThreshold() {
        val shortTrack = longTrack.copy(id = "short_clip", durationMs = 10_000L)
        val tracker = ListeningSessionTracker()
        tracker.onTrackChanged(shortTrack.id, 0L)

        for (sec in 1..4) {
            assertFalse(tracker.onPlaybackTick(shortTrack, sec * 1_000L, isPlaying = true))
        }
        assertTrue(tracker.onPlaybackTick(shortTrack, 5_000L, isPlaying = true))
    }
}
