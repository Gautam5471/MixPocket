package com.loopharbor.music.data.local

import android.net.Uri
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackSource
import kotlinx.coroutines.flow.Flow
import java.io.File

@Dao
interface ImportedTrackDao {
    @Query("SELECT * FROM imported_tracks WHERE ownerId = :ownerId ORDER BY addedAt DESC")
    fun observeByOwner(ownerId: String): Flow<List<ImportedTrackEntity>>

    @Query("SELECT * FROM imported_tracks")
    fun observeAll(): Flow<List<ImportedTrackEntity>>

    @Query("SELECT * FROM imported_tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ImportedTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ImportedTrackEntity)

    @Query("DELETE FROM imported_tracks WHERE id = :id")
    suspend fun deleteById(id: String)
}

fun ImportedTrackEntity.toDomain(): Track = Track(
    id = id,
    title = title,
    artist = artist,
    genre = "Local",
    durationMs = durationMs,
    artworkResId = artworkResId,
    audioUrl = Uri.fromFile(File(filePath)).toString(),
    sourceName = "Local File",
    licenseName = "Personal Audio",
    licenseUrl = "",
    attributionText = "$title — Imported local audio ($mimeType)",
    source = TrackSource.LOCAL,
    downloadAllowed = false,
)
