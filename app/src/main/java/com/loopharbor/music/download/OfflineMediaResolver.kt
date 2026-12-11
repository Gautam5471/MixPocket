package com.loopharbor.music.download

import com.loopharbor.music.data.model.DownloadStatus
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState

data class ResolvedPlaybackMedia(
    val uri: String,
    val cacheKey: String?,
    val isOffline: Boolean,
)

data class CompletedDownloadRecord(
    val downloadId: String,
    val downloadUri: String,
    val cacheKey: String?,
)

/**
 * Resolves the playback URI and cache key for a track, preferring a verified
 * completed download (even when its download URL differs from the stream URL).
 */
object OfflineMediaResolver {
    fun resolve(
        track: Track,
        downloadState: TrackDownloadState?,
        completedRecord: CompletedDownloadRecord?,
    ): ResolvedPlaybackMedia {
        val isCompleted = downloadState?.status == DownloadStatus.COMPLETED && completedRecord != null
        return if (isCompleted) {
            ResolvedPlaybackMedia(
                uri = completedRecord!!.downloadUri,
                cacheKey = completedRecord.cacheKey,
                isOffline = true,
            )
        } else {
            ResolvedPlaybackMedia(
                uri = track.audioUrl,
                cacheKey = null,
                isOffline = false,
            )
        }
    }
}
