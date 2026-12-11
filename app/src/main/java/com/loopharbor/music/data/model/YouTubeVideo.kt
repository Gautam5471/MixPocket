package com.loopharbor.music.data.model

data class YouTubeVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String?,
    val durationSeconds: Int? = null,
    val description: String = "",
)
