package com.loopharbor.music.data.repository

import com.loopharbor.music.account.FirestoreSyncManager
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.CachedTrackDao
import com.loopharbor.music.data.local.GUEST_OWNER_ID
import com.loopharbor.music.data.local.ImportedTrackDao
import com.loopharbor.music.data.local.PlaylistDao
import com.loopharbor.music.data.local.PlaylistEntity
import com.loopharbor.music.data.local.PlaylistSummaryRow
import com.loopharbor.music.data.local.toCachedEntity
import com.loopharbor.music.data.local.toDomain
import com.loopharbor.music.data.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class PlaylistDetail(
    val id: Long,
    val name: String,
    val tracks: List<Track>,
)

sealed interface PlaylistMutationResult {
    data class Success(val playlistId: Long) : PlaylistMutationResult
    data object BlankName : PlaylistMutationResult
}

sealed interface AddTrackResult {
    data object Added : AddTrackResult
    data object AlreadyExists : AddTrackResult
}

class PlaylistRepository(
    private val playlistDao: PlaylistDao,
    private val cachedTrackDao: CachedTrackDao,
    private val importedTrackDao: ImportedTrackDao? = null,
    private val syncManager: FirestoreSyncManager? = null,
) {
    fun observePlaylists(ownerId: String): Flow<List<PlaylistSummaryRow>> =
        playlistDao.observePlaylistSummaries(ownerId)

    fun observePlaylistDetail(playlistId: Long, ownerId: String): Flow<PlaylistDetail?> {
        val importedFlow = importedTrackDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())
        return combine(
            playlistDao.observePlaylist(playlistId, ownerId),
            playlistDao.observePlaylistTrackRefs(playlistId),
            cachedTrackDao.observeAll(),
            importedFlow,
        ) { entity, refs, cachedRows, importedRows ->
            val cachedById = cachedRows.associateBy({ it.id }, { it.toDomain() })
            val importedById = importedRows.associateBy({ it.id }, { it.toDomain() })
            entity?.let {
                PlaylistDetail(
                    id = it.id,
                    name = it.name,
                    tracks = refs.mapNotNull { ref ->
                        CatalogRepository.getTrackById(ref.trackId)
                            ?: cachedById[ref.trackId]
                            ?: importedById[ref.trackId]
                    },
                )
            }
        }
    }

    suspend fun createPlaylist(ownerId: String, rawName: String): PlaylistMutationResult {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return PlaylistMutationResult.BlankName
        val entity = PlaylistEntity(ownerId = ownerId, name = trimmed)
        val id = playlistDao.insertPlaylist(entity)
        if (ownerId != GUEST_OWNER_ID) {
            syncManager?.pushPlaylist(ownerId, entity.copy(id = id), emptyList())
        }
        return PlaylistMutationResult.Success(id)
    }

    suspend fun renamePlaylist(playlistId: Long, rawName: String): PlaylistMutationResult {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return PlaylistMutationResult.BlankName
        playlistDao.renamePlaylist(playlistId, trimmed)
        pushPlaylistSnapshot(playlistId)
        return PlaylistMutationResult.Success(playlistId)
    }

    suspend fun deletePlaylist(playlistId: Long) {
        val existing = playlistDao.getPlaylistByIdOnce(playlistId)
        playlistDao.deletePlaylist(playlistId)
        if (existing != null && existing.ownerId != GUEST_OWNER_ID) {
            syncManager?.deletePlaylist(existing.ownerId, existing.syncId)
        }
    }

    suspend fun addTrack(playlistId: Long, track: Track): AddTrackResult {
        if (track.isJamendo) {
            cachedTrackDao.upsert(track.toCachedEntity())
        }
        val added = playlistDao.addTrackIfAbsent(playlistId, track.id)
        if (added) {
            pushPlaylistSnapshot(playlistId)
        }
        return if (added) AddTrackResult.Added else AddTrackResult.AlreadyExists
    }

    suspend fun removeTrack(playlistId: Long, trackId: String) {
        playlistDao.removeTrackAndReindex(playlistId, trackId)
        pushPlaylistSnapshot(playlistId)
    }

    suspend fun moveTrack(playlistId: Long, fromIndex: Int, toIndex: Int) {
        playlistDao.swapTrackPositions(playlistId, fromIndex, toIndex)
        pushPlaylistSnapshot(playlistId)
    }

    private suspend fun pushPlaylistSnapshot(playlistId: Long) {
        val playlist = playlistDao.getPlaylistByIdOnce(playlistId) ?: return
        if (playlist.ownerId == GUEST_OWNER_ID) return
        val refs = playlistDao.getPlaylistTrackRefsOnce(playlistId)
        val tracks = refs.mapNotNull { ref ->
            CatalogRepository.getTrackById(ref.trackId)
                ?: cachedTrackDao.getById(ref.trackId)?.toDomain()
        }
        syncManager?.pushPlaylist(playlist.ownerId, playlist, tracks)
    }
}
