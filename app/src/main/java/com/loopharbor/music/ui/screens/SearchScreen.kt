package com.loopharbor.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.loopharbor.music.R
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState
import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.playback.PlaybackUiState
import com.loopharbor.music.ui.components.TrackRow
import com.loopharbor.music.ui.viewmodel.OnlineSearchStatus
import com.loopharbor.music.ui.viewmodel.SearchMode
import com.loopharbor.music.ui.viewmodel.SearchUiState

@Composable
fun SearchScreen(
    uiState: SearchUiState,
    playbackState: PlaybackUiState,
    downloadStates: Map<String, TrackDownloadState>,
    onModeChange: (SearchMode) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearQuery: () -> Unit,
    onRetryOnline: () -> Unit,
    onLoadMoreOnline: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayYouTubeVideo: (YouTubeVideo, List<YouTubeVideo>) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRetryDownload: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
) {
    val focusManager = LocalFocusManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Text(
            text = when (uiState.mode) {
                SearchMode.ONLINE -> "Search Jamendo"
                SearchMode.YOUTUBE -> "Search YouTube"
                SearchMode.DEMO -> "Search Demo Catalog"
            },
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.mode == SearchMode.ONLINE,
                onClick = { onModeChange(SearchMode.ONLINE) },
                label = { Text("Jamendo") },
            )
            FilterChip(
                selected = uiState.mode == SearchMode.YOUTUBE,
                onClick = { onModeChange(SearchMode.YOUTUBE) },
                label = { Text("YouTube") },
            )
            FilterChip(
                selected = uiState.mode == SearchMode.DEMO,
                onClick = { onModeChange(SearchMode.DEMO) },
                label = { Text("Demo catalog") },
            )
        }

        OutlinedTextField(
            value = uiState.query,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    when (uiState.mode) {
                        SearchMode.ONLINE -> "Search Jamendo by song or artist"
                        SearchMode.YOUTUBE -> "Search YouTube Music (3+ chars)"
                        SearchMode.DEMO -> "Track title, artist, or genre"
                    }
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                )
            },
            trailingIcon = {
                if (uiState.query.isNotEmpty()) {
                    IconButton(
                        onClick = onClearQuery,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                        )
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    onSubmitSearch()
                }
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        when (uiState.mode) {
            SearchMode.DEMO -> {
                if (uiState.demoResults.isEmpty()) {
                    SearchStateMessage(
                        icon = Icons.Rounded.SearchOff,
                        title = "No matching demo tracks",
                        body = "Try searching for Acoustic, Jazz, Ambient, Electronic, or Kevin MacLeod.",
                        actionLabel = "Clear search",
                        onAction = onClearQuery,
                    )
                } else {
                    TrackResultsList(
                        tracks = uiState.demoResults,
                        playbackState = playbackState,
                        downloadStates = downloadStates,
                        hasMore = false,
                        isLoadingMore = false,
                        onLoadMore = {},
                        onPlayTrack = onPlayTrack,
                        onAddToPlaylist = onAddToPlaylist,
                        onDownloadTrack = onDownloadTrack,
                        onRetryDownload = onRetryDownload,
                        onRemoveDownload = onRemoveDownload,
                    )
                }
            }

            SearchMode.ONLINE -> {
                when (val status = uiState.onlineStatus) {
                    OnlineSearchStatus.NotConfigured -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.Settings,
                            title = "Jamendo search not configured",
                            body = "Add your Jamendo client ID in jamendo.properties or JAMENDO_CLIENT_ID to search online tracks, or switch to the built-in Demo catalog.",
                            actionLabel = "Use Demo catalog",
                            onAction = { onModeChange(SearchMode.DEMO) },
                        )
                    }
                    OnlineSearchStatus.Idle -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.Search,
                            title = "Search Jamendo",
                            body = "Type a song title or artist name to search openly licensed tracks available in the Jamendo catalog.",
                            actionLabel = null,
                            onAction = {},
                        )
                    }
                    OnlineSearchStatus.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    OnlineSearchStatus.NoConnection -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.CloudOff,
                            title = "No internet connection",
                            body = "Check your connection and retry, or switch to Demo catalog / Downloads.",
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    is OnlineSearchStatus.Error -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Unable to search Jamendo",
                            body = status.message,
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    OnlineSearchStatus.QuotaExceeded -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Rate limit reached",
                            body = "Please try again shortly.",
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    OnlineSearchStatus.Empty -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.SearchOff,
                            title = "No Jamendo tracks found",
                            body = "No tracks in the Jamendo catalog matched \"${uiState.query.trim()}\".",
                            actionLabel = "Clear search",
                            onAction = onClearQuery,
                        )
                    }
                    OnlineSearchStatus.Success -> {
                        TrackResultsList(
                            tracks = uiState.onlineResults,
                            playbackState = playbackState,
                            downloadStates = downloadStates,
                            hasMore = uiState.hasMoreOnline,
                            isLoadingMore = uiState.isLoadingMore,
                            onLoadMore = onLoadMoreOnline,
                            onPlayTrack = onPlayTrack,
                            onAddToPlaylist = onAddToPlaylist,
                            onDownloadTrack = onDownloadTrack,
                            onRetryDownload = onRetryDownload,
                            onRemoveDownload = onRemoveDownload,
                        )
                    }
                }
            }

            SearchMode.YOUTUBE -> {
                when (val status = uiState.youtubeStatus) {
                    OnlineSearchStatus.NotConfigured -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.Settings,
                            title = "YouTube search not configured",
                            body = "Add YOUTUBE_API_KEY in youtube.properties or as an environment variable to search YouTube videos. Jamendo and Demo catalog remain available.",
                            actionLabel = "Use Demo catalog",
                            onAction = { onModeChange(SearchMode.DEMO) },
                        )
                    }
                    OnlineSearchStatus.QuotaExceeded -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "YouTube search quota reached",
                            body = "Daily YouTube Data API quota has been exceeded. Try Jamendo or Demo catalog, or retry later.",
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    OnlineSearchStatus.Idle -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.Search,
                            title = "Search YouTube Music",
                            body = "Type at least 3 characters to search embeddable Music videos automatically (or press Search).",
                            actionLabel = null,
                            onAction = {},
                        )
                    }
                    OnlineSearchStatus.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    OnlineSearchStatus.NoConnection -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.CloudOff,
                            title = "No internet connection",
                            body = "Check your internet connection and tap Retry.",
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    is OnlineSearchStatus.Error -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.ErrorOutline,
                            title = "Unable to search YouTube",
                            body = status.message,
                            actionLabel = "Retry",
                            onAction = onRetryOnline,
                        )
                    }
                    OnlineSearchStatus.Empty -> {
                        SearchStateMessage(
                            icon = Icons.Rounded.SearchOff,
                            title = "No embeddable videos found",
                            body = "No embeddable YouTube videos matched \"${uiState.query.trim()}\".",
                            actionLabel = "Clear search",
                            onAction = onClearQuery,
                        )
                    }
                    OnlineSearchStatus.Success -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(uiState.youtubeResults, key = { it.videoId }) { video ->
                                YouTubeVideoRow(
                                    video = video,
                                    onClick = { onPlayYouTubeVideo(video, uiState.youtubeResults) },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeVideoRow(
    video: YouTubeVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = "${video.title} thumbnail",
            placeholder = painterResource(id = R.drawable.cover_harbor_pulse),
            error = painterResource(id = R.drawable.cover_harbor_pulse),
            fallback = painterResource(id = R.drawable.cover_harbor_pulse),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(88.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = video.channelTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.PlayCircleOutline,
            contentDescription = "Watch ${video.title}",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun TrackResultsList(
    tracks: List<Track>,
    playbackState: PlaybackUiState,
    downloadStates: Map<String, TrackDownloadState>,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRetryDownload: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(tracks, key = { it.id }) { track ->
            TrackRow(
                track = track,
                isCurrentTrack = playbackState.currentTrack?.id == track.id,
                downloadState = downloadStates[track.id],
                onPlay = { onPlayTrack(track, tracks) },
                onAddToPlaylist = { onAddToPlaylist(track) },
                onDownload = { onDownloadTrack(track) },
                onRetryDownload = { onRetryDownload(track) },
                onRemoveDownload = { onRemoveDownload(track) },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (hasMore) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoadingMore) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        OutlinedButton(onClick = onLoadMore) {
                            Text("Load more")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchStateMessage(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
