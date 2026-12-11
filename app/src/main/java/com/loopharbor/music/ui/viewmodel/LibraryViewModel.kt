package com.loopharbor.music.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loopharbor.music.LoopHarborApplication
import com.loopharbor.music.data.local.LocalAudioImporter
import com.loopharbor.music.data.local.PlaylistSummaryRow
import com.loopharbor.music.data.local.toDomain
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.repository.PlaylistDetail
import com.loopharbor.music.data.repository.PlaylistMutationResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LoopHarborApplication
    private val playlistRepository = app.playlistRepository
    private val importedTrackDao = app.database.importedTrackDao()

    val playlists: StateFlow<List<PlaylistSummaryRow>> = app.accountManager.currentOwnerId
        .flatMapLatest { ownerId -> playlistRepository.observePlaylists(ownerId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importedTracks: StateFlow<List<Track>> = app.accountManager.currentOwnerId
        .flatMapLatest { ownerId ->
            importedTrackDao.observeByOwner(ownerId).map { rows -> rows.map { it.toDomain() } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun observePlaylistDetail(playlistId: Long): Flow<PlaylistDetail?> =
        app.accountManager.currentOwnerId.flatMapLatest { ownerId ->
            playlistRepository.observePlaylistDetail(playlistId, ownerId)
        }

    fun createPlaylist(rawName: String, onCreated: (Long) -> Unit = {}) {
        val ownerId = app.accountManager.currentOwnerId.value
        viewModelScope.launch {
            when (val res = playlistRepository.createPlaylist(ownerId, rawName)) {
                PlaylistMutationResult.BlankName -> _messages.emit("Playlist name cannot be blank.")
                is PlaylistMutationResult.Success -> {
                    _messages.emit("Created playlist \"${rawName.trim()}\".")
                    onCreated(res.playlistId)
                }
            }
        }
    }

    fun renamePlaylist(playlistId: Long, rawName: String) {
        viewModelScope.launch {
            when (playlistRepository.renamePlaylist(playlistId, rawName)) {
                PlaylistMutationResult.BlankName -> _messages.emit("Playlist name cannot be blank.")
                is PlaylistMutationResult.Success -> _messages.emit("Renamed playlist to \"${rawName.trim()}\".")
            }
        }
    }

    fun deletePlaylist(playlistId: Long, name: String) {
        viewModelScope.launch {
            playlistRepository.deletePlaylist(playlistId)
            _messages.emit("Deleted playlist \"$name\".")
        }
    }

    fun removeTrack(playlistId: Long, trackId: String, trackTitle: String) {
        viewModelScope.launch {
            playlistRepository.removeTrack(playlistId, trackId)
            _messages.emit("Removed \"$trackTitle\" from playlist.")
        }
    }

    fun moveTrackUp(playlistId: Long, index: Int) {
        if (index <= 0) return
        viewModelScope.launch {
            playlistRepository.moveTrack(playlistId, index, index - 1)
        }
    }

    fun moveTrackDown(playlistId: Long, index: Int, totalCount: Int) {
        if (index >= totalCount - 1) return
        viewModelScope.launch {
            playlistRepository.moveTrack(playlistId, index, index + 1)
        }
    }

    fun importAudio(uri: Uri) {
        val ownerId = app.accountManager.currentOwnerId.value
        viewModelScope.launch {
            LocalAudioImporter.importFromUri(app, ownerId, uri)
                .onSuccess { entity ->
                    importedTrackDao.insert(entity)
                    _messages.emit("Imported \"${entity.title}\" for offline playback.")
                }
                .onFailure { err ->
                    _messages.emit(err.message ?: "Unable to import audio file.")
                }
        }
    }

    fun deleteImportedTrack(track: Track) {
        viewModelScope.launch {
            val entity = importedTrackDao.getById(track.id)
            importedTrackDao.deleteById(track.id)
            if (entity != null) {
                LocalAudioImporter.deleteFile(entity.filePath)
            }
            _messages.emit("Removed imported track \"${track.title}\".")
        }
    }
}
