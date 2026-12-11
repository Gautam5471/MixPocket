package com.loopharbor.music.data.repository

import com.loopharbor.music.account.FirestoreSyncManager
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.CachedTrackDao
import com.loopharbor.music.data.local.GUEST_OWNER_ID
import com.loopharbor.music.data.local.ImportedTrackDao
import com.loopharbor.music.data.local.ListeningEventEntity
import com.loopharbor.music.data.local.ListeningHistoryDao
import com.loopharbor.music.data.local.toCachedEntity
import com.loopharbor.music.data.local.toDomain
import com.loopharbor.music.data.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class HistoryRepository(
    private val listeningHistoryDao: ListeningHistoryDao,
    private val cachedTrackDao: CachedTrackDao,
    private val importedTrackDao: ImportedTrackDao? = null,
    private val syncManager: FirestoreSyncManager? = null,
) {
    fun observeAllEvents(ownerId: String): Flow<List<ListeningEventEntity>> =
        listeningHistoryDao.observeAllEvents(ownerId)

    fun observeRecentTracks(ownerId: String, limit: Int = 6): Flow<List<Track>> {
        val importedFlow = importedTrackDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())
        return combine(
            listeningHistoryDao.observeRecentTrackIds(ownerId, limit),
            cachedTrackDao.observeAll(),
            importedFlow,
        ) { ids, cachedRows, importedRows ->
            val cachedById = cachedRows.associateBy({ it.id }, { it.toDomain() })
            val importedById = importedRows.associateBy({ it.id }, { it.toDomain() })
            ids.mapNotNull { id ->
                CatalogRepository.getTrackById(id) ?: cachedById[id] ?: importedById[id]
            }
        }
    }

    suspend fun recordQualifyingListen(
        ownerId: String,
        track: Track,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        if (track.isJamendo) {
            cachedTrackDao.upsert(track.toCachedEntity())
        }
        val event = ListeningEventEntity(
            ownerId = ownerId,
            trackId = track.id,
            genre = track.genre,
            playedAt = timestampMs,
        )
        listeningHistoryDao.insertEvent(event)
        if (ownerId != GUEST_OWNER_ID) {
            syncManager?.pushListeningEvent(ownerId, event)
        }
    }
}
