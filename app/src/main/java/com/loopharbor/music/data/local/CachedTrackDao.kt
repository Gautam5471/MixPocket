package com.loopharbor.music.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackSource
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedTrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: CachedTrackEntity)

    @Query("SELECT * FROM cached_tracks")
    fun observeAll(): Flow<List<CachedTrackEntity>>

    @Query("SELECT * FROM cached_tracks WHERE id = :trackId LIMIT 1")
    suspend fun getById(trackId: String): CachedTrackEntity?
}

fun Track.toCachedEntity(): CachedTrackEntity = CachedTrackEntity(
    id = id,
    externalId = externalId,
    title = title,
    artist = artist,
    genre = genre,
    durationMs = durationMs,
    artworkResId = artworkResId,
    artworkUrl = artworkUrl,
    audioUrl = audioUrl,
    downloadUrl = downloadUrl,
    downloadAllowed = downloadAllowed,
    sourceName = sourceName,
    licenseName = licenseName,
    licenseUrl = licenseUrl,
    attributionText = attributionText,
)

fun CachedTrackEntity.toDomain(): Track = Track(
    id = id,
    title = title,
    artist = artist,
    genre = genre,
    durationMs = durationMs,
    artworkResId = artworkResId,
    audioUrl = audioUrl,
    sourceName = sourceName,
    licenseName = licenseName,
    licenseUrl = licenseUrl,
    attributionText = attributionText,
    source = TrackSource.JAMENDO,
    externalId = externalId,
    artworkUrl = artworkUrl,
    downloadUrl = downloadUrl,
    downloadAllowed = downloadAllowed,
)
