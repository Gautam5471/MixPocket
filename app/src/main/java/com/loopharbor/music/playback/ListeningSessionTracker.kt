package com.loopharbor.music.playback

import com.loopharbor.music.data.model.Track

/**
 * Tracks continuous forward playback within a single track session.
 * A listening event qualifies once per session when the user listens for at least
 * 15 seconds or half the track duration, whichever is shorter.
 * Seeking forward does not add to accumulated listening time.
 */
class ListeningSessionTracker {
    private var activeTrackId: String? = null
    private var accumulatedMs: Long = 0L
    private var lastPositionMs: Long = 0L
    private var recordedForSession: Boolean = false

    fun onTrackChanged(trackId: String?, initialPositionMs: Long) {
        activeTrackId = trackId
        accumulatedMs = 0L
        lastPositionMs = initialPositionMs.coerceAtLeast(0L)
        recordedForSession = false
    }

    fun onSeek(newPositionMs: Long) {
        lastPositionMs = newPositionMs.coerceAtLeast(0L)
    }

    /**
     * Advances listening time if normal forward playback occurred.
     * Returns true exactly once per session when the qualifying threshold is reached.
     */
    fun onPlaybackTick(track: Track, currentPositionMs: Long, isPlaying: Boolean): Boolean {
        if (activeTrackId != track.id) {
            onTrackChanged(track.id, currentPositionMs)
            return false
        }
        if (recordedForSession || !isPlaying) {
            lastPositionMs = currentPositionMs.coerceAtLeast(0L)
            return false
        }

        val clampedPos = currentPositionMs.coerceAtLeast(0L)
        val delta = clampedPos - lastPositionMs
        lastPositionMs = clampedPos

        // Only count normal continuous playback ticks (ignore seeks/jumps > 1.5s)
        if (delta in 1L..1_500L) {
            accumulatedMs += delta
        }

        val thresholdMs = qualifyingThresholdMs(track.durationMs)
        if (accumulatedMs >= thresholdMs) {
            recordedForSession = true
            return true
        }
        return false
    }

    companion object {
        fun qualifyingThresholdMs(durationMs: Long): Long {
            val halfDuration = (durationMs / 2L).coerceAtLeast(1_000L)
            return minOf(15_000L, halfDuration)
        }
    }
}
