package com.loopharbor.music.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

const val GUEST_OWNER_ID = "guest"

@Entity(
    tableName = "playlists",
    indices = [
        Index("ownerId"),
        Index(value = ["ownerId", "syncId"], unique = true),
    ],
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ownerId: String = GUEST_OWNER_ID,
    val syncId: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId")],
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val trackId: String,
    val position: Int,
)

@Entity(
    tableName = "listening_events",
    indices = [
        Index("playedAt"),
        Index("trackId"),
        Index("ownerId"),
        Index(value = ["ownerId", "syncId"], unique = true),
    ],
)
data class ListeningEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ownerId: String = GUEST_OWNER_ID,
    val syncId: String = UUID.randomUUID().toString(),
    val trackId: String,
    val genre: String,
    val playedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "download_ownership",
    primaryKeys = ["ownerId", "trackId"],
)
data class DownloadOwnershipEntity(
    val ownerId: String,
    val trackId: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "imported_tracks",
    indices = [Index("ownerId")],
)
data class ImportedTrackEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val filePath: String,
    val mimeType: String,
    val artworkResId: Int,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "cached_tracks")
data class CachedTrackEntity(
    @PrimaryKey val id: String,
    val externalId: String?,
    val title: String,
    val artist: String,
    val genre: String,
    val durationMs: Long,
    val artworkResId: Int,
    val artworkUrl: String?,
    val audioUrl: String,
    val downloadUrl: String?,
    val downloadAllowed: Boolean,
    val sourceName: String,
    val licenseName: String,
    val licenseUrl: String,
    val attributionText: String,
    val updatedAt: Long = System.currentTimeMillis(),
)
