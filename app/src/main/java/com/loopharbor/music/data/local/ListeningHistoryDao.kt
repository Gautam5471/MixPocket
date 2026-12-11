package com.loopharbor.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ListeningHistoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: ListeningEventEntity): Long

    @Query("SELECT * FROM listening_events WHERE ownerId = :ownerId ORDER BY playedAt DESC")
    fun observeAllEvents(ownerId: String): Flow<List<ListeningEventEntity>>

    @Query("SELECT * FROM listening_events WHERE ownerId = :ownerId ORDER BY playedAt DESC")
    suspend fun getEventsForOwnerOnce(ownerId: String): List<ListeningEventEntity>

    @Query("SELECT COUNT(*) FROM listening_events WHERE ownerId = :ownerId")
    suspend fun countEvents(ownerId: String): Int

    @Query(
        """
        SELECT trackId
        FROM listening_events
        WHERE ownerId = :ownerId
        GROUP BY trackId
        ORDER BY MAX(playedAt) DESC
        LIMIT :limit
        """
    )
    fun observeRecentTrackIds(ownerId: String, limit: Int): Flow<List<String>>
}
