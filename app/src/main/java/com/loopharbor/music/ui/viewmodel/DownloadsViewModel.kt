package com.loopharbor.music.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.toDomain
import com.loopharbor.music.data.model.DownloadStatus
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState
import com.loopharbor.music.download.DownloadTracker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class DownloadItem(
    val track: Track,
    val state: TrackDownloadState,
)

data class DownloadsUiState(
    val active: List<DownloadItem> = emptyList(),
    val failed: List<DownloadItem> = emptyList(),
    val completed: List<DownloadItem> = emptyList(),
) {
    val isEmpty: Boolean get() = active.isEmpty() && failed.isEmpty() && completed.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LoopHarborApplication
    private val cachedTrackDao = app.database.cachedTrackDao()
    private val ownershipDao = app.database.downloadOwnershipDao()

    val uiState: StateFlow<DownloadsUiState> = app.accountManager.currentOwnerId
        .flatMapLatest { ownerId ->
            combine(
                ownershipDao.observeOwnedTrackIds(ownerId),
                DownloadTracker.downloadStates,
                cachedTrackDao.observeAll(),
            ) { ownedIds, stateMap, cachedRows ->
                val ownedSet = ownedIds.toSet()
                val cachedById = cachedRows.associateBy({ it.id }, { it.toDomain() })
                val items = stateMap.entries.mapNotNull { (trackId, state) ->
                    if (trackId !in ownedSet || state.status == DownloadStatus.NOT_DOWNLOADED) {
                        return@mapNotNull null
                    }
                    val track = CatalogRepository.getTrackById(trackId) ?: cachedById[trackId]
                        ?: return@mapNotNull null
                    DownloadItem(track, state)
                }
                DownloadsUiState(
                    active = items.filter {
                        it.state.status == DownloadStatus.QUEUED || it.state.status == DownloadStatus.DOWNLOADING
                    },
                    failed = items.filter { it.state.status == DownloadStatus.FAILED },
                    completed = items.filter { it.state.status == DownloadStatus.COMPLETED },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())
}
