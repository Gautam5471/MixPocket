package com.loopharbor.music.account

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.loopharbor.music.R
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.CachedTrackDao
import com.loopharbor.music.data.local.CachedTrackEntity
import com.loopharbor.music.data.local.ListeningEventEntity
import com.loopharbor.music.data.local.ListeningHistoryDao
import com.loopharbor.music.data.local.PlaylistDao
import com.loopharbor.music.data.local.PlaylistEntity
import com.loopharbor.music.data.local.toCachedEntity
import com.loopharbor.music.data.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.abs

class FirestoreSyncManager(
    private val firestoreProvider: () -> FirebaseFirestore?,
    private val playlistDao: PlaylistDao,
    private val listeningHistoryDao: ListeningHistoryDao,
    private val cachedTrackDao: CachedTrackDao,
    private val scope: CoroutineScope,
) {
    private var playlistsListener: ListenerRegistration? = null
    private var historyListener: ListenerRegistration? = null
    private var attachedUid: String? = null

    private val fallbackCovers = listOf(
        R.drawable.cover_carefree,
        R.drawable.cover_life_of_riley,
        R.drawable.cover_lobby_time,
        R.drawable.cover_backed_vibes,
        R.drawable.cover_fretless,
        R.drawable.cover_floating_cities,
        R.drawable.cover_deliberate_thought,
        R.drawable.cover_impact_moderato,
        R.drawable.cover_space_jazz,
        R.drawable.cover_harbor_pulse,
    )

    suspend fun ensureUserProfile(uid: String, displayName: String): Boolean {
        val db = firestoreProvider() ?: return false
        return try {
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            val now = System.currentTimeMillis()
            if (!snap.exists()) {
                val payload = mapOf(
                    "displayName" to displayName.ifBlank { "MixPocket Listener" },
                    "createdAt" to now,
                    "updatedAt" to now,
                )
                docRef.set(payload, SetOptions.merge()).await()
            } else if (displayName.isNotBlank() && snap.getString("displayName").isNullOrBlank()) {
                docRef.set(
                    mapOf("displayName" to displayName, "updatedAt" to now),
                    SetOptions.merge(),
                ).await()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun pushPlaylist(uid: String, playlist: PlaylistEntity, tracks: List<Track>) {
        val db = firestoreProvider() ?: return
        try {
            val playlistRef = db.collection("users").document(uid)
                .collection("playlists").document(playlist.syncId)
            val now = System.currentTimeMillis()
            playlistRef.set(
                mapOf(
                    "syncId" to playlist.syncId,
                    "name" to playlist.name,
                    "createdAt" to playlist.createdAt,
                    "updatedAt" to now,
                ),
                SetOptions.merge(),
            ).await()

            val tracksCol = playlistRef.collection("tracks")
            val existingDocs = tracksCol.get().await().documents
            val desiredIds = tracks.map { it.id }.toSet()
            for (doc in existingDocs) {
                if (doc.id !in desiredIds) {
                    doc.reference.delete().await()
                }
            }

            tracks.forEachIndexed { index, track ->
                val data = mutableMapOf<String, Any>(
                    "trackId" to track.id,
                    "position" to index,
                    "title" to track.title,
                    "artist" to track.artist,
                    "genre" to track.genre,
                    "durationMs" to track.durationMs,
                    "audioUrl" to track.audioUrl,
                    "downloadAllowed" to track.downloadAllowed,
                    "sourceName" to track.sourceName,
                    "licenseName" to track.licenseName,
                    "licenseUrl" to track.licenseUrl,
                    "attributionText" to track.attributionText,
                    "isJamendo" to track.isJamendo,
                )
                track.externalId?.let { data["externalId"] = it }
                track.artworkUrl?.let { data["artworkUrl"] = it }
                track.downloadUrl?.let { data["downloadUrl"] = it }
                tracksCol.document(track.id).set(data, SetOptions.merge()).await()
            }
        } catch (_: Exception) {
            // Local Room state remains source of truth offline; next sync reconciles.
        }
    }

    suspend fun deletePlaylist(uid: String, syncId: String) {
        val db = firestoreProvider() ?: return
        try {
            val playlistRef = db.collection("users").document(uid)
                .collection("playlists").document(syncId)
            val trackDocs = playlistRef.collection("tracks").get().await().documents
            for (doc in trackDocs) {
                doc.reference.delete().await()
            }
            playlistRef.delete().await()
        } catch (_: Exception) {
        }
    }

    suspend fun pushListeningEvent(uid: String, event: ListeningEventEntity) {
        val db = firestoreProvider() ?: return
        try {
            db.collection("users").document(uid)
                .collection("listening_events").document(event.syncId)
                .set(
                    mapOf(
                        "syncId" to event.syncId,
                        "trackId" to event.trackId,
                        "genre" to event.genre,
                        "playedAt" to event.playedAt,
                    ),
                    SetOptions.merge(),
                ).await()
        } catch (_: Exception) {
        }
    }

    suspend fun pushPreference(uid: String, preferredSearchMode: String) {
        val db = firestoreProvider() ?: return
        try {
            db.collection("users").document(uid)
                .collection("preferences").document("default")
                .set(
                    mapOf(
                        "preferredSearchMode" to preferredSearchMode,
                        "updatedAt" to System.currentTimeMillis(),
                    ),
                    SetOptions.merge(),
                ).await()
        } catch (_: Exception) {
        }
    }

    fun attachListeners(uid: String, onError: (String?) -> Unit) {
        if (attachedUid == uid && playlistsListener != null) return
        detach()
        val db = firestoreProvider() ?: return
        attachedUid = uid

        val userRef = db.collection("users").document(uid)
        playlistsListener = userRef.collection("playlists")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                scope.launch(Dispatchers.IO) {
                    for (doc in snapshot.documents) {
                        val syncId = doc.getString("syncId") ?: doc.id
                        val name = doc.getString("name") ?: continue
                        val createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis()
                        val trackSnaps = runCatching {
                            doc.reference.collection("tracks").get().await().documents
                        }.getOrDefault(emptyList())

                        val refs = mutableListOf<Pair<String, Int>>()
                        for (tDoc in trackSnaps) {
                            val trackId = tDoc.getString("trackId") ?: tDoc.id
                            val pos = (tDoc.getLong("position") ?: 0L).toInt()
                            refs.add(trackId to pos)

                            if (CatalogRepository.getTrackById(trackId) == null) {
                                val title = tDoc.getString("title") ?: continue
                                val artist = tDoc.getString("artist") ?: "Unknown Artist"
                                val audioUrl = tDoc.getString("audioUrl") ?: continue
                                val fallbackCover = fallbackCovers[abs(trackId.hashCode()) % fallbackCovers.size]
                                cachedTrackDao.upsert(
                                    CachedTrackEntity(
                                        id = trackId,
                                        externalId = tDoc.getString("externalId"),
                                        title = title,
                                        artist = artist,
                                        genre = tDoc.getString("genre") ?: "",
                                        durationMs = tDoc.getLong("durationMs") ?: 0L,
                                        artworkResId = fallbackCover,
                                        artworkUrl = tDoc.getString("artworkUrl"),
                                        audioUrl = audioUrl,
                                        downloadUrl = tDoc.getString("downloadUrl"),
                                        downloadAllowed = tDoc.getBoolean("downloadAllowed") ?: false,
                                        sourceName = tDoc.getString("sourceName") ?: "Jamendo",
                                        licenseName = tDoc.getString("licenseName") ?: "Creative Commons",
                                        licenseUrl = tDoc.getString("licenseUrl") ?: "https://www.jamendo.com/legal/licenses",
                                        attributionText = tDoc.getString("attributionText") ?: "$title by $artist",
                                    )
                                )
                            }
                        }

                        playlistDao.upsertSyncedPlaylist(
                            ownerId = uid,
                            syncId = syncId,
                            name = name,
                            createdAt = createdAt,
                            trackRefs = refs,
                        )
                    }
                    onError(null)
                }
            }

        historyListener = userRef.collection("listening_events")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                scope.launch(Dispatchers.IO) {
                    for (doc in snapshot.documents) {
                        val syncId = doc.getString("syncId") ?: doc.id
                        val trackId = doc.getString("trackId") ?: continue
                        val genre = doc.getString("genre") ?: ""
                        val playedAt = doc.getLong("playedAt") ?: continue
                        listeningHistoryDao.insertEvent(
                            ListeningEventEntity(
                                ownerId = uid,
                                syncId = syncId,
                                trackId = trackId,
                                genre = genre,
                                playedAt = playedAt,
                            )
                        )
                    }
                }
            }
    }

    fun detach() {
        playlistsListener?.remove()
        playlistsListener = null
        historyListener?.remove()
        historyListener = null
        attachedUid = null
    }
}
