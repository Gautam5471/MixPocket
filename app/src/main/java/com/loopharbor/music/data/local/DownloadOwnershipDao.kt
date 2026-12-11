package com.loopharbor.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadOwnershipDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addOwnership(entry: DownloadOwnershipEntity)

    @Query("DELETE FROM download_ownership WHERE ownerId = :ownerId AND trackId = :trackId")
    suspend fun removeOwnership(ownerId: String, trackId: String)

    @Query("SELECT trackId FROM download_ownership WHERE ownerId = :ownerId")
    fun observeOwnedTrackIds(ownerId: String): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM download_ownership WHERE trackId = :trackId")
    suspend fun countOwnersForTrack(trackId: String): Int

    @Query("SELECT COUNT(*) FROM download_ownership")
    suspend fun totalOwnershipCount(): Int
}
