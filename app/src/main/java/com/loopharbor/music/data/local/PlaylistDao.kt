package com.loopharbor.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistSummaryRow(
    val id: Long,
    val ownerId: String,
    val syncId: String,
    val name: String,
    val createdAt: Long,
    val trackCount: Int,
)

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.ownerId, p.syncId, p.name, p.createdAt, COUNT(pt.trackId) AS trackCount
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlistId
        WHERE p.ownerId = :ownerId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylistSummaries(ownerId: String): Flow<List<PlaylistSummaryRow>>

    @Query("SELECT * FROM playlists WHERE ownerId = :ownerId ORDER BY createdAt DESC")
    suspend fun getPlaylistsForOwnerOnce(ownerId: String): List<PlaylistEntity>

    @Query("SELECT COUNT(*) FROM playlists WHERE ownerId = :ownerId")
    suspend fun countPlaylists(ownerId: String): Int

    @Query("SELECT * FROM playlists WHERE id = :playlistId AND ownerId = :ownerId")
    fun observePlaylist(playlistId: Long, ownerId: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistByIdOnce(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE ownerId = :ownerId AND syncId = :syncId LIMIT 1")
    suspend fun getPlaylistBySyncId(ownerId: String, syncId: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    fun observePlaylistTrackRefs(playlistId: Long): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistTrackRefsOnce(playlistId: Long): List<PlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId)")
    suspend fun hasTrack(playlistId: Long, trackId: String): Boolean

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun deletePlaylistTrack(playlistId: Long, trackId: String)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updatePosition(playlistId: Long, trackId: String, position: Int)

    @Transaction
    suspend fun upsertSyncedPlaylist(
        ownerId: String,
        syncId: String,
        name: String,
        createdAt: Long,
        trackRefs: List<Pair<String, Int>>,
    ) {
        val existing = getPlaylistBySyncId(ownerId, syncId)
        val playlistId = if (existing != null) {
            renamePlaylist(existing.id, name)
            existing.id
        } else {
            insertPlaylist(
                PlaylistEntity(
                    ownerId = ownerId,
                    syncId = syncId,
                    name = name,
                    createdAt = createdAt,
                )
            )
        }
        if (playlistId > 0L) {
            clearPlaylistTracks(playlistId)
            trackRefs.sortedBy { it.second }.forEachIndexed { idx, (trackId, _) ->
                insertPlaylistTrack(PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = idx))
            }
        }
    }

    @Transaction
    suspend fun addTrackIfAbsent(playlistId: Long, trackId: String): Boolean {
        if (hasTrack(playlistId, trackId)) return false
        val nextPos = getMaxPosition(playlistId) + 1
        insertPlaylistTrack(PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = nextPos))
        return true
    }

    @Transaction
    suspend fun removeTrackAndReindex(playlistId: Long, trackId: String) {
        deletePlaylistTrack(playlistId, trackId)
        val remaining = getPlaylistTrackRefsOnce(playlistId)
        remaining.forEachIndexed { index, entry ->
            if (entry.position != index) {
                updatePosition(playlistId, entry.trackId, index)
            }
        }
    }

    @Transaction
    suspend fun swapTrackPositions(playlistId: Long, fromIndex: Int, toIndex: Int) {
        val entries = getPlaylistTrackRefsOnce(playlistId)
        if (fromIndex !in entries.indices || toIndex !in entries.indices || fromIndex == toIndex) return
        val first = entries[fromIndex]
        val second = entries[toIndex]
        updatePosition(playlistId, first.trackId, second.position)
        updatePosition(playlistId, second.trackId, first.position)
    }
}
