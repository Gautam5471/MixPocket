package com.loopharbor.music.data.model

import androidx.annotation.DrawableRes

enum class TrackSource {
    DEMO,
    JAMENDO,
    LOCAL,
}

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val genre: String,
    val durationMs: Long,
    @DrawableRes val artworkResId: Int,
    val audioUrl: String,
    val sourceName: String,
    val licenseName: String,
    val licenseUrl: String,
    val attributionText: String,
    val source: TrackSource = TrackSource.DEMO,
    val externalId: String? = null,
    val artworkUrl: String? = null,
    val downloadUrl: String? = null,
    val downloadAllowed: Boolean = true,
) {
    val isJamendo: Boolean get() = source == TrackSource.JAMENDO
    val isLocal: Boolean get() = source == TrackSource.LOCAL
    val canDownload: Boolean
        get() = source != TrackSource.LOCAL && downloadAllowed && !effectiveDownloadUrl.isNullOrBlank()
    val effectiveDownloadUrl: String?
        get() = if (source == TrackSource.DEMO) audioUrl else downloadUrl?.takeIf { it.isNotBlank() }
}

enum class DownloadStatus {
    NOT_DOWNLOADED,
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
}

data class TrackDownloadState(
    val trackId: String,
    val status: DownloadStatus = DownloadStatus.NOT_DOWNLOADED,
    val progressPercent: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val errorMessage: String? = null,
)
