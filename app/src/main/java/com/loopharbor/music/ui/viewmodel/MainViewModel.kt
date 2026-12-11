package com.loopharbor.music.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.DownloadOwnershipEntity
import com.loopharbor.music.data.local.PlaylistSummaryRow
import com.loopharbor.music.data.local.toCachedEntity
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState
import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.data.remote.YouTubeSearchResult
import com.loopharbor.music.data.remote.YouTubeUpNextEngine
import com.loopharbor.music.data.repository.AddTrackResult
import com.loopharbor.music.data.repository.PlaylistMutationResult
import com.loopharbor.music.download.DownloadTracker
import com.loopharbor.music.playback.PlaybackUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YouTubeQueueState(
    val searchQueue: List<YouTubeVideo> = emptyList(),
    val searchIndex: Int = -1,
    val playHistory: List<YouTubeVideo> = emptyList(),
    val historyIndex: Int = -1,
    val autoplaySimilar: Boolean = true,
    val similarSuggestions: List<YouTubeVideo> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
) {
    val currentVideo: YouTubeVideo? get() = playHistory.getOrNull(historyIndex)

    val upNextList: List<YouTubeVideo>
        get() {
            val current = currentVideo ?: return emptyList()
            return if (autoplaySimilar) {
                if (similarSuggestions.isNotEmpty()) {
                    YouTubeUpNextEngine.filterDifferentSongs(current, similarSuggestions, playHistory)
                } else {
                    val start = (searchIndex + 1).coerceAtLeast(0)
                    val remaining = if (start < searchQueue.size) {
                        searchQueue.subList(start, searchQueue.size)
                    } else {
                        emptyList()
                    }
                    YouTubeUpNextEngine.filterDifferentSongs(current, remaining, playHistory)
                }
            } else {
                val start = (searchIndex + 1).coerceAtLeast(0)
                if (start < searchQueue.size) {
                    searchQueue.subList(start, searchQueue.size).filter { it.videoId != current.videoId }
                } else {
                    emptyList()
                }
            }
        }

    val hasPrevious: Boolean get() = historyIndex > 0 || (!autoplaySimilar && searchIndex > 0)
    val hasNext: Boolean get() = historyIndex < playHistory.lastIndex || upNextList.isNotEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LoopHarborApplication
    private val accountManager = app.accountManager
    private val playbackController = app.playbackController
    private val playlistRepository = app.playlistRepository
    private val ownershipDao = app.database.downloadOwnershipDao()
    private val youTubeApiClient = app.youTubeApiClient
    private val ytPrefs = app.getSharedPreferences(YT_PREFS_NAME, Context.MODE_PRIVATE)

    val accountState = accountManager.accountState
    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState

    val downloadStates: StateFlow<Map<String, TrackDownloadState>> =
        accountManager.currentOwnerId
            .flatMapLatest { ownerId ->
                combine(
                    ownershipDao.observeOwnedTrackIds(ownerId),
                    DownloadTracker.downloadStates,
                ) { ownedIds, rawStates ->
                    val ownedSet = ownedIds.toSet()
                    rawStates.filterKeys { it in ownedSet }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val playlists: StateFlow<List<PlaylistSummaryRow>> =
        accountManager.currentOwnerId
            .flatMapLatest { ownerId -> playlistRepository.observePlaylists(ownerId) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _youtubeQueueState = MutableStateFlow(
        YouTubeQueueState(
            autoplaySimilar = ytPrefs.getBoolean(KEY_AUTOPLAY_SIMILAR, true),
        )
    )
    val youtubeQueueState: StateFlow<YouTubeQueueState> = _youtubeQueueState.asStateFlow()

    private val suggestionCache = mutableMapOf<String, List<YouTubeVideo>>()
    private var suggestionsJob: Job? = null

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun playTrack(track: Track, queue: List<Track> = CatalogRepository.getAllTracks()) {
        playbackController.playTrack(track, queue)
    }

    fun playPlaylist(tracks: List<Track>) {
        val first = tracks.firstOrNull() ?: return
        playbackController.playTrack(first, tracks)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun pauseAudioPlayback() {
        playbackController.pauseIfPlaying()
    }

    fun startYouTubeQueue(video: YouTubeVideo, displayedQueue: List<YouTubeVideo>) {
        playbackController.pauseIfPlaying()
        val snapshot = if (displayedQueue.any { it.videoId == video.videoId }) {
            displayedQueue.toList()
        } else {
            listOf(video)
        }
        val idx = snapshot.indexOfFirst { it.videoId == video.videoId }.coerceAtLeast(0)
        val autoplay = ytPrefs.getBoolean(KEY_AUTOPLAY_SIMILAR, true)
        _youtubeQueueState.value = YouTubeQueueState(
            searchQueue = snapshot,
            searchIndex = idx,
            playHistory = listOf(video),
            historyIndex = 0,
            autoplaySimilar = autoplay,
            similarSuggestions = emptyList(),
            isLoadingSuggestions = autoplay,
        )
        if (autoplay) {
            loadSuggestionsFor(video)
        }
    }

    fun setAutoplaySimilar(enabled: Boolean) {
        ytPrefs.edit().putBoolean(KEY_AUTOPLAY_SIMILAR, enabled).apply()
        _youtubeQueueState.update { it.copy(autoplaySimilar = enabled) }
        val current = _youtubeQueueState.value.currentVideo
        if (enabled && current != null && _youtubeQueueState.value.similarSuggestions.isEmpty()) {
            loadSuggestionsFor(current)
        }
    }

    fun playYouTubeSuggestion(video: YouTubeVideo) {
        val state = _youtubeQueueState.value
        val trimmedHistory = state.playHistory.take(state.historyIndex + 1) + video
        val newSearchIdx = state.searchQueue.indexOfFirst { it.videoId == video.videoId }
            .let { if (it >= 0) it else state.searchIndex }
        _youtubeQueueState.update {
            it.copy(
                playHistory = trimmedHistory,
                historyIndex = trimmedHistory.lastIndex,
                searchIndex = newSearchIdx,
                similarSuggestions = emptyList(),
                isLoadingSuggestions = it.autoplaySimilar,
            )
        }
        if (state.autoplaySimilar) {
            loadSuggestionsFor(video)
        }
    }

    fun youtubePrevious() {
        val state = _youtubeQueueState.value
        if (state.historyIndex > 0) {
            val prevIdx = state.historyIndex - 1
            val prevVideo = state.playHistory[prevIdx]
            val newSearchIdx = state.searchQueue.indexOfFirst { it.videoId == prevVideo.videoId }
                .let { if (it >= 0) it else state.searchIndex }
            _youtubeQueueState.update {
                it.copy(
                    historyIndex = prevIdx,
                    searchIndex = newSearchIdx,
                    similarSuggestions = emptyList(),
                    isLoadingSuggestions = it.autoplaySimilar,
                )
            }
            if (state.autoplaySimilar) {
                loadSuggestionsFor(prevVideo)
            }
        } else if (!state.autoplaySimilar && state.searchIndex > 0) {
            val prevSearchIdx = state.searchIndex - 1
            val prevVideo = state.searchQueue[prevSearchIdx]
            val newHistory = listOf(prevVideo) + state.playHistory
            _youtubeQueueState.update {
                it.copy(
                    playHistory = newHistory,
                    historyIndex = 0,
                    searchIndex = prevSearchIdx,
                )
            }
        }
    }

    fun youtubeNext() {
        advanceYouTubeNext()
    }

    fun onYouTubeVideoEnded(expectedVideoId: String) {
        val state = _youtubeQueueState.value
        if (state.currentVideo?.videoId != expectedVideoId) return
        if (!state.hasNext) return
        advanceYouTubeNext()
    }

    private fun advanceYouTubeNext() {
        val state = _youtubeQueueState.value
        if (state.historyIndex < state.playHistory.lastIndex) {
            val nextIdx = state.historyIndex + 1
            val nextVideo = state.playHistory[nextIdx]
            val newSearchIdx = state.searchQueue.indexOfFirst { it.videoId == nextVideo.videoId }
                .let { if (it >= 0) it else state.searchIndex }
            _youtubeQueueState.update {
                it.copy(
                    historyIndex = nextIdx,
                    searchIndex = newSearchIdx,
                    similarSuggestions = emptyList(),
                    isLoadingSuggestions = it.autoplaySimilar,
                )
            }
            if (state.autoplaySimilar) {
                loadSuggestionsFor(nextVideo)
            }
            return
        }

        val nextVideo = state.upNextList.firstOrNull() ?: return
        val newHistory = state.playHistory + nextVideo
        val newSearchIdx = state.searchQueue.indexOfFirst { it.videoId == nextVideo.videoId }
            .let { if (it >= 0) it else state.searchIndex }
        _youtubeQueueState.update {
            it.copy(
                playHistory = newHistory,
                historyIndex = newHistory.lastIndex,
                searchIndex = newSearchIdx,
                similarSuggestions = emptyList(),
                isLoadingSuggestions = it.autoplaySimilar,
            )
        }
        if (state.autoplaySimilar) {
            loadSuggestionsFor(nextVideo)
        }
    }

    private fun loadSuggestionsFor(video: YouTubeVideo) {
        suggestionsJob?.cancel()
        val playedHistory = _youtubeQueueState.value.playHistory

        suggestionCache[video.videoId]?.let { cached ->
            val filtered = YouTubeUpNextEngine.filterDifferentSongs(video, cached, playedHistory)
            _youtubeQueueState.update {
                if (it.currentVideo?.videoId == video.videoId) {
                    it.copy(similarSuggestions = filtered, isLoadingSuggestions = false)
                } else {
                    it
                }
            }
            return
        }

        suggestionsJob = viewModelScope.launch {
            _youtubeQueueState.update { it.copy(isLoadingSuggestions = true) }
            val currentState = _youtubeQueueState.value
            val localCandidates = YouTubeUpNextEngine.rankSuggestions(
                currentVideo = video,
                candidates = currentState.searchQueue,
                recentlyPlayedVideos = playedHistory,
            )

            val ctx = YouTubeUpNextEngine.extractContext(video)
            val strongLocalMatches = localCandidates.count {
                YouTubeUpNextEngine.similarityScore(ctx, it) >= 4
            }

            val allCandidates = localCandidates.toMutableList()
            if (strongLocalMatches < 4 && youTubeApiClient.isConfigured) {
                val queries = YouTubeUpNextEngine.buildRecommendationQueries(video)
                for (q in queries) {
                    when (val res = youTubeApiClient.searchVideos(q, maxResults = 15)) {
                        is YouTubeSearchResult.Success -> {
                            allCandidates.addAll(res.videos)
                        }
                        else -> Unit
                    }
                    val currentRanked = YouTubeUpNextEngine.rankSuggestions(
                        currentVideo = video,
                        candidates = allCandidates,
                        recentlyPlayedVideos = playedHistory,
                    )
                    if (currentRanked.size >= 6) break
                }
            }

            val finalRanked = YouTubeUpNextEngine.rankSuggestions(
                currentVideo = video,
                candidates = allCandidates,
                recentlyPlayedVideos = playedHistory,
                limit = 8,
            )
            suggestionCache[video.videoId] = finalRanked

            _youtubeQueueState.update {
                if (it.currentVideo?.videoId == video.videoId) {
                    it.copy(similarSuggestions = finalRanked, isLoadingSuggestions = false)
                } else {
                    it
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun skipNext() {
        playbackController.skipNext()
    }

    fun skipPrevious() {
        playbackController.skipPrevious()
    }

    fun clearPlaybackError() {
        playbackController.clearError()
    }

    fun downloadTrack(track: Track) {
        if (!track.canDownload) {
            _messages.tryEmit("\"${track.title}\" is streaming only.")
            return
        }
        val ownerId = accountManager.currentOwnerId.value
        viewModelScope.launch(Dispatchers.IO) {
            if (track.isJamendo) {
                app.database.cachedTrackDao().upsert(track.toCachedEntity())
            }
            ownershipDao.addOwnership(DownloadOwnershipEntity(ownerId = ownerId, trackId = track.id))
            val started = DownloadTracker.enqueueDownload(app, track)
            if (started) {
                _messages.emit("Downloading \"${track.title}\" for offline playback.")
            } else if (DownloadTracker.isDownloaded(track.id)) {
                _messages.emit("\"${track.title}\" is now available in your Downloads.")
            } else {
                _messages.emit("\"${track.title}\" is already in progress.")
            }
        }
    }

    fun retryDownload(track: Track) {
        if (!track.canDownload) {
            _messages.tryEmit("\"${track.title}\" is streaming only.")
            return
        }
        val ownerId = accountManager.currentOwnerId.value
        viewModelScope.launch(Dispatchers.IO) {
            ownershipDao.addOwnership(DownloadOwnershipEntity(ownerId = ownerId, trackId = track.id))
            DownloadTracker.retryDownload(app, track)
            _messages.emit("Retrying download for \"${track.title}\".")
        }
    }

    fun removeOrCancelDownload(track: Track) {
        val ownerId = accountManager.currentOwnerId.value
        viewModelScope.launch(Dispatchers.IO) {
            ownershipDao.removeOwnership(ownerId, track.id)
            val remainingOwners = ownershipDao.countOwnersForTrack(track.id)
            if (remainingOwners == 0) {
                DownloadTracker.removeOrCancelDownload(app, track.id)
            }
            _messages.emit("Removed offline copy of \"${track.title}\".")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: Track) {
        viewModelScope.launch {
            when (playlistRepository.addTrack(playlistId, track)) {
                AddTrackResult.Added -> _messages.emit("Added \"${track.title}\" to \"$playlistName\".")
                AddTrackResult.AlreadyExists -> _messages.emit("\"${track.title}\" is already in \"$playlistName\".")
            }
        }
    }

    fun createPlaylistAndAddTrack(rawName: String, track: Track) {
        val ownerId = accountManager.currentOwnerId.value
        viewModelScope.launch {
            when (val result = playlistRepository.createPlaylist(ownerId, rawName)) {
                PlaylistMutationResult.BlankName -> {
                    _messages.emit("Playlist name cannot be blank.")
                }
                is PlaylistMutationResult.Success -> {
                    playlistRepository.addTrack(result.playlistId, track)
                    _messages.emit("Created \"${rawName.trim()}\" and added \"${track.title}\".")
                }
            }
        }
    }

    fun importGuestData() {
        viewModelScope.launch {
            val count = accountManager.importGuestDataToCurrentAccount()
            _messages.emit(
                if (count > 0) "Imported guest playlists and history into your account."
                else "Imported guest listening history into your account."
            )
        }
    }

    fun skipGuestImport() {
        accountManager.skipGuestImport()
    }

    companion object {
        private const val YT_PREFS_NAME = "mixpocket_youtube_prefs"
        private const val KEY_AUTOPLAY_SIMILAR = "autoplay_similar_songs"
    }
}
