package com.loopharbor.music.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.recommendation.RecommendationEngine
import com.loopharbor.music.recommendation.RecommendationResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val recommendations: RecommendationResult = RecommendationEngine.recommend(
        catalog = CatalogRepository.getAllTracks(),
        events = emptyList(),
    ),
    val recentlyPlayed: List<Track> = emptyList(),
    val catalogTracks: List<Track> = CatalogRepository.getAllTracks(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LoopHarborApplication
    private val historyRepository = app.historyRepository
    private val allTracks = CatalogRepository.getAllTracks()

    val uiState: StateFlow<HomeUiState> = app.accountManager.currentOwnerId
        .flatMapLatest { ownerId ->
            combine(
                historyRepository.observeAllEvents(ownerId),
                historyRepository.observeRecentTracks(ownerId, limit = 6),
            ) { events, recentTracks ->
                HomeUiState(
                    recommendations = RecommendationEngine.recommend(allTracks, events, limit = 6),
                    recentlyPlayed = recentTracks,
                    catalogTracks = allTracks,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
