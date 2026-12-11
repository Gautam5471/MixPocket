package com.loopharbor.music.data.remote

import com.loopharbor.music.data.model.YouTubeVideo
import java.util.Locale

/**
 * Filters known Shorts/reel-style videos and prioritizes official artist or music-label uploads.
 *
 * Note: YouTube Data API v3 does not expose a dedicated boolean flag for all Shorts.
 * This filter excludes videos with explicit #Shorts / #Reels / /shorts/ metadata and uses
 * duration as a supporting signal (excluding <= 35s clips, or <= 60s clips that lack
 * music-upload signals) so legitimate short songs are not blindly discarded.
 */
object YouTubeMusicFilter {

    private val EXPLICIT_SHORT_MARKERS = listOf(
        "#shorts",
        "#short",
        "#reels",
        "#reel",
        "#ytshorts",
        "youtube.com/shorts",
    )

    private val OFFICIAL_CHANNEL_SUFFIXES = listOf(
        " - topic",
        "vevo",
        "music",
        "records",
        "official",
    )

    private val SONG_TITLE_HINTS = listOf(
        "official",
        "audio",
        "lyric",
        "lyrics",
        "music video",
        "full song",
        "video song",
    )

    fun filterAndRank(videos: List<YouTubeVideo>): List<YouTubeVideo> {
        return videos
            .filterNot { isLikelyShortOrReel(it) }
            .sortedByDescending { officialMusicScore(it) }
    }

    fun isLikelyShortOrReel(video: YouTubeVideo): Boolean {
        val combined = "${video.title} ${video.description}".lowercase(Locale.US)
        if (EXPLICIT_SHORT_MARKERS.any { it in combined }) {
            return true
        }
        val duration = video.durationSeconds ?: return false
        if (duration in 1..35) {
            return true
        }
        if (duration in 36..60 && officialMusicScore(video) == 0) {
            return true
        }
        return false
    }

    fun officialMusicScore(video: YouTubeVideo): Int {
        var score = 0
        val channelLower = video.channelTitle.lowercase(Locale.US)
        val titleLower = video.title.lowercase(Locale.US)
        if (OFFICIAL_CHANNEL_SUFFIXES.any { channelLower.endsWith(it) || it in channelLower }) {
            score += 2
        }
        if (SONG_TITLE_HINTS.any { it in titleLower }) {
            score += 1
        }
        return score
    }
}
