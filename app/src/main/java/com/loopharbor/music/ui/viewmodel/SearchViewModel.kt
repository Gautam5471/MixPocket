package com.loopharbor.music.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.data.remote.JamendoApiClient
import com.loopharbor.music.data.remote.JamendoSearchResult
import com.loopharbor.music.data.remote.YouTubeApiClient
import com.loopharbor.music.data.remote.YouTubeSearchResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class SearchMode {
    ONLINE,
    YOUTUBE,
    DEMO,
}

sealed interface OnlineSearchStatus {
    data object Idle : OnlineSearchStatus
    data object NotConfigured : OnlineSearchStatus
    data object Loading : OnlineSearchStatus
    data object Success : OnlineSearchStatus
    data object Empty : OnlineSearchStatus
    data object NoConnection : OnlineSearchStatus
    data object QuotaExceeded : OnlineSearchStatus
    data class Error(val message: String) : OnlineSearchStatus
}

data class SearchUiState(
    val mode: SearchMode = SearchMode.DEMO,
    val isJamendoConfigured: Boolean = false,
    val isYouTubeConfigured: Boolean = false,
    val query: String = "",
    val demoResults: List<Track> = CatalogRepository.getAllTracks(),
    val onlineResults: List<Track> = emptyList(),
    val onlineStatus: OnlineSearchStatus = OnlineSearchStatus.Idle,
    val hasMoreOnline: Boolean = false,
    val isLoadingMore: Boolean = false,
    val youtubeResults: List<YouTubeVideo> = emptyList(),
    val youtubeStatus: OnlineSearchStatus = OnlineSearchStatus.Idle,
)

class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LoopHarborApplication
    private val jamendoClient: JamendoApiClient = app.jamendoApiClient
    private val youTubeClient: YouTubeApiClient = app.youTubeApiClient

    private val initialMode = if (jamendoClient.isConfigured) SearchMode.ONLINE else SearchMode.DEMO
    private val initialOnlineStatus =
        if (jamendoClient.isConfigured) OnlineSearchStatus.Idle else OnlineSearchStatus.NotConfigured
    private val initialYouTubeStatus =
        if (youTubeClient.isConfigured) OnlineSearchStatus.Idle else OnlineSearchStatus.NotConfigured

    private val _uiState = MutableStateFlow(
        SearchUiState(
            mode = initialMode,
            isJamendoConfigured = jamendoClient.isConfigured,
            isYouTubeConfigured = youTubeClient.isConfigured,
            onlineStatus = initialOnlineStatus,
            youtubeStatus = initialYouTubeStatus,
        )
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var youtubeJob: Job? = null
    private var lastYouTubeQueryKey: String? = null

    fun setMode(mode: SearchMode) {
        if (_uiState.value.mode == mode) return
        searchJob?.cancel()
        loadMoreJob?.cancel()
        youtubeJob?.cancel()
        _uiState.update { it.copy(mode = mode, isLoadingMore = false) }
        when (mode) {
            SearchMode.ONLINE -> {
                val query = _uiState.value.query
                if (!jamendoClient.isConfigured) {
                    _uiState.update { it.copy(onlineStatus = OnlineSearchStatus.NotConfigured) }
                } else if (query.trim().isNotEmpty()) {
                    triggerOnlineSearch(query, debounce = false)
                } else {
                    _uiState.update {
                        it.copy(
                            onlineResults = emptyList(),
                            onlineStatus = OnlineSearchStatus.Idle,
                            hasMoreOnline = false,
                        )
                    }
                }
            }
            SearchMode.YOUTUBE -> {
                val trimmed = _uiState.value.query.trim()
                if (!youTubeClient.isConfigured) {
                    _uiState.update { it.copy(youtubeStatus = OnlineSearchStatus.NotConfigured) }
                } else if (trimmed.length >= YOUTUBE_MIN_CHARS) {
                    triggerYouTubeSearch(trimmed, debounce = false)
                } else {
                    _uiState.update {
                        it.copy(
                            youtubeResults = emptyList(),
                            youtubeStatus = OnlineSearchStatus.Idle,
                        )
                    }
                }
            }
            SearchMode.DEMO -> Unit
        }
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update {
            it.copy(
                query = newQuery,
                demoResults = CatalogRepository.searchTracks(newQuery),
            )
        }
        val trimmed = newQuery.trim()
        when (_uiState.value.mode) {
            SearchMode.ONLINE -> {
                if (trimmed.isEmpty()) {
                    searchJob?.cancel()
                    loadMoreJob?.cancel()
                    _uiState.update {
                        it.copy(
                            onlineResults = emptyList(),
                            hasMoreOnline = false,
                            isLoadingMore = false,
                            onlineStatus = if (jamendoClient.isConfigured) {
                                OnlineSearchStatus.Idle
                            } else {
                                OnlineSearchStatus.NotConfigured
                            },
                        )
                    }
                } else {
                    triggerOnlineSearch(trimmed, debounce = true)
                }
            }
            SearchMode.YOUTUBE -> {
                if (trimmed.isEmpty() || trimmed.length < YOUTUBE_MIN_CHARS) {
                    youtubeJob?.cancel()
                    if (trimmed.isEmpty()) {
                        lastYouTubeQueryKey = null
                    }
                    _uiState.update {
                        it.copy(
                            youtubeResults = emptyList(),
                            youtubeStatus = if (youTubeClient.isConfigured) {
                                OnlineSearchStatus.Idle
                            } else {
                                OnlineSearchStatus.NotConfigured
                            },
                        )
                    }
                } else {
                    triggerYouTubeSearch(trimmed, debounce = true)
                }
            }
            SearchMode.DEMO -> Unit
        }
    }

    fun onSubmitSearch() {
        val state = _uiState.value
        val query = state.query.trim()
        if (query.isEmpty()) return
        when (state.mode) {
            SearchMode.ONLINE -> triggerOnlineSearch(query, debounce = false)
            SearchMode.YOUTUBE -> triggerYouTubeSearch(query, debounce = false, force = true)
            SearchMode.DEMO -> Unit
        }
    }

    fun clearQuery() {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        youtubeJob?.cancel()
        lastYouTubeQueryKey = null
        _uiState.update {
            it.copy(
                query = "",
                demoResults = CatalogRepository.getAllTracks(),
                onlineResults = emptyList(),
                hasMoreOnline = false,
                isLoadingMore = false,
                onlineStatus = if (jamendoClient.isConfigured) {
                    OnlineSearchStatus.Idle
                } else {
                    OnlineSearchStatus.NotConfigured
                },
                youtubeResults = emptyList(),
                youtubeStatus = if (youTubeClient.isConfigured) {
                    OnlineSearchStatus.Idle
                } else {
                    OnlineSearchStatus.NotConfigured
                },
            )
        }
    }

    fun retryOnlineSearch() {
        val q = _uiState.value.query.trim()
        if (q.isEmpty()) return
        when (_uiState.value.mode) {
            SearchMode.ONLINE -> triggerOnlineSearch(q, debounce = false)
            SearchMode.YOUTUBE -> triggerYouTubeSearch(q, debounce = false, force = true)
            SearchMode.DEMO -> Unit
        }
    }

    fun loadMoreOnline() {
        val state = _uiState.value
        if (state.mode != SearchMode.ONLINE || !state.hasMoreOnline || state.isLoadingMore) return
        val query = state.query.trim()
        if (query.isEmpty()) return

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            when (val res = jamendoClient.searchTracks(query, offset = state.onlineResults.size)) {
                is JamendoSearchResult.Success -> {
                    _uiState.update { current ->
                        val merged = (current.onlineResults + res.page.tracks).distinctBy { it.id }
                        current.copy(
                            onlineResults = merged,
                            hasMoreOnline = res.page.hasMore,
                            isLoadingMore = false,
                        )
                    }
                }
                else -> {
                    _uiState.update { it.copy(isLoadingMore = false) }
                }
            }
        }
    }

    private fun triggerYouTubeSearch(query: String, debounce: Boolean, force: Boolean = false) {
        if (!youTubeClient.isConfigured) {
            _uiState.update { it.copy(youtubeStatus = OnlineSearchStatus.NotConfigured) }
            return
        }
        val queryKey = query.trim().lowercase(Locale.US)
        if (!force && queryKey == lastYouTubeQueryKey &&
            _uiState.value.youtubeStatus is OnlineSearchStatus.Success
        ) {
            return
        }

        youtubeJob?.cancel()
        youtubeJob = viewModelScope.launch {
            if (debounce) {
                delay(YOUTUBE_DEBOUNCE_MS)
            }
            _uiState.update { it.copy(youtubeStatus = OnlineSearchStatus.Loading) }
            when (val result = youTubeClient.searchVideos(query)) {
                is YouTubeSearchResult.Success -> {
                    lastYouTubeQueryKey = queryKey
                    _uiState.update {
                        it.copy(
                            youtubeResults = result.videos,
                            youtubeStatus = if (result.videos.isEmpty()) {
                                OnlineSearchStatus.Empty
                            } else {
                                OnlineSearchStatus.Success
                            },
                        )
                    }
                }
                YouTubeSearchResult.NotConfigured -> {
                    _uiState.update { it.copy(youtubeStatus = OnlineSearchStatus.NotConfigured) }
                }
                YouTubeSearchResult.NoConnection -> {
                    _uiState.update {
                        it.copy(
                            youtubeResults = emptyList(),
                            youtubeStatus = OnlineSearchStatus.NoConnection,
                        )
                    }
                }
                YouTubeSearchResult.QuotaExceeded -> {
                    _uiState.update {
                        it.copy(
                            youtubeResults = emptyList(),
                            youtubeStatus = OnlineSearchStatus.QuotaExceeded,
                        )
                    }
                }
                is YouTubeSearchResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            youtubeResults = emptyList(),
                            youtubeStatus = OnlineSearchStatus.Error(result.message),
                        )
                    }
                }
            }
        }
    }

    private fun triggerOnlineSearch(query: String, debounce: Boolean) {
        searchJob?.cancel()
        loadMoreJob?.cancel()
        if (!jamendoClient.isConfigured) {
            _uiState.update { it.copy(onlineStatus = OnlineSearchStatus.NotConfigured) }
            return
        }
        searchJob = viewModelScope.launch {
            if (debounce) {
                delay(350L)
            }
            _uiState.update {
                it.copy(
                    onlineStatus = OnlineSearchStatus.Loading,
                    hasMoreOnline = false,
                    isLoadingMore = false,
                )
            }
            when (val result = jamendoClient.searchTracks(query, offset = 0)) {
                is JamendoSearchResult.Success -> {
                    _uiState.update {
                        it.copy(
                            onlineResults = result.page.tracks,
                            hasMoreOnline = result.page.hasMore,
                            onlineStatus = if (result.page.tracks.isEmpty()) {
                                OnlineSearchStatus.Empty
                            } else {
                                OnlineSearchStatus.Success
                            },
                        )
                    }
                }
                JamendoSearchResult.NotConfigured -> {
                    _uiState.update { it.copy(onlineStatus = OnlineSearchStatus.NotConfigured) }
                }
                JamendoSearchResult.NoConnection -> {
                    _uiState.update {
                        it.copy(
                            onlineResults = emptyList(),
                            onlineStatus = OnlineSearchStatus.NoConnection,
                        )
                    }
                }
                is JamendoSearchResult.ApiError -> {
                    _uiState.update {
                        it.copy(
                            onlineResults = emptyList(),
                            onlineStatus = OnlineSearchStatus.Error(result.message),
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val YOUTUBE_MIN_CHARS = 3
        private const val YOUTUBE_DEBOUNCE_MS = 600L
    }
}
