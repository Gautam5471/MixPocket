package com.loopharbor.music.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.CachedTrackDao
import com.loopharbor.music.data.local.toCachedEntity
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.remote.JamendoApiClient
import com.loopharbor.music.data.repository.HistoryRepository
import com.loopharbor.music.download.DownloadTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val errorMessage: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val historyRepository: HistoryRepository,
    private val cachedTrackDao: CachedTrackDao,
    private val jamendoApiClient: JamendoApiClient,
    private val ownerIdProvider: () -> String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionTracker = ListeningSessionTracker()

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var currentQueue: List<Track> = emptyList()
    private val retriedStaleTrackIds = mutableSetOf<String>()

    init {
        connectController()
        startPositionTicker()
    }

    private fun connectController() {
        val token = SessionToken(
            context,
            ComponentName(context, LoopHarborPlaybackService::class.java),
        )
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    syncFromPlayer(controller)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    private fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                val player = mediaController
                if (player != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it > 0L }
                        ?: _uiState.value.currentTrack?.durationMs
                        ?: 0L
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }

                    val currentTrack = _uiState.value.currentTrack
                    if (currentTrack != null) {
                        val qualified = sessionTracker.onPlaybackTick(
                            track = currentTrack,
                            currentPositionMs = pos,
                            isPlaying = player.isPlaying,
                        )
                        if (qualified) {
                            val ownerId = ownerIdProvider()
                            launch(Dispatchers.IO) {
                                historyRepository.recordQualifyingListen(ownerId, currentTrack)
                            }
                        }
                    }
                }
                DownloadTracker.refreshProgress(context)
                delay(250L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = mediaController ?: return
            val trackId = mediaItem?.mediaId
            sessionTracker.onTrackChanged(trackId, player.currentPosition)
            _uiState.update { it.copy(errorMessage = null) }
            syncFromPlayer(player)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                sessionTracker.onSeek(newPosition.positionMs)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val track = _uiState.value.currentTrack
            val externalId = track?.externalId
            if (track != null &&
                track.isJamendo &&
                !externalId.isNullOrBlank() &&
                !DownloadTracker.isDownloaded(track.id) &&
                retriedStaleTrackIds.add(track.id)
            ) {
                refreshAndRetryJamendoTrack(track, externalId)
                return
            }

            val message = if (track != null && !DownloadTracker.isDownloaded(track.id)) {
                "Unable to stream \"${track.title}\". Check your internet connection or play a downloaded track."
            } else {
                "Playback error: ${error.localizedMessage ?: "Unable to play this track."}"
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isPlaying = false,
                    errorMessage = message,
                )
            }
        }
    }

    private fun syncFromPlayer(player: Player) {
        val index = player.currentMediaItemIndex
        val mediaId = player.currentMediaItem?.mediaId
        val track = mediaId?.let { CatalogRepository.getTrackById(it) }
            ?: currentQueue.getOrNull(index)

        val queue = if (currentQueue.isNotEmpty()) {
            currentQueue
        } else {
            (0 until player.mediaItemCount).mapNotNull { i ->
                CatalogRepository.getTrackById(player.getMediaItemAt(i).mediaId)
            }.also { currentQueue = it }
        }

        val duration = player.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L
        _uiState.update { prev ->
            prev.copy(
                currentTrack = track,
                queue = queue,
                currentIndex = index,
                isPlaying = player.isPlaying,
                isLoading = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.hasPreviousMediaItem() || player.currentPosition > 3_000L,
            )
        }
    }

    fun playTrack(track: Track, queue: List<Track> = CatalogRepository.getAllTracks()) {
        val player = mediaController ?: return
        val effectiveQueue = if (queue.any { it.id == track.id }) queue else listOf(track)
        val startIndex = effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

        retriedStaleTrackIds.remove(track.id)
        if (track.isJamendo) {
            scope.launch(Dispatchers.IO) {
                cachedTrackDao.upsert(track.toCachedEntity())
            }
        }

        currentQueue = effectiveQueue
        val mediaItems = effectiveQueue.map { it.toMediaItem() }

        _uiState.update { it.copy(errorMessage = null, isLoading = true) }
        sessionTracker.onTrackChanged(track.id, 0L)
        player.setMediaItems(mediaItems, startIndex, 0L)
        player.prepare()
        player.play()
        syncFromPlayer(player)
    }

    private fun refreshAndRetryJamendoTrack(staleTrack: Track, rawJamendoId: String) {
        val player = mediaController ?: return
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        scope.launch {
            val refreshed = jamendoApiClient.fetchTrackById(rawJamendoId)
            if (refreshed == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = "Unable to stream \"${staleTrack.title}\". Check your internet connection or retry later.",
                    )
                }
                return@launch
            }
            launch(Dispatchers.IO) {
                cachedTrackDao.upsert(refreshed.toCachedEntity())
            }
            currentQueue = currentQueue.map { if (it.id == refreshed.id) refreshed else it }
            val currentIndex = player.currentMediaItemIndex
            val resumePos = player.currentPosition.coerceAtLeast(0L)
            if (currentIndex in 0 until player.mediaItemCount) {
                player.replaceMediaItem(currentIndex, refreshed.toMediaItem())
                player.seekTo(currentIndex, resumePos)
                player.prepare()
                player.play()
            }
        }
    }

    fun togglePlayPause() {
        val player = mediaController ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playerError != null) {
                player.prepare()
            }
            _uiState.update { it.copy(errorMessage = null) }
            player.play()
        }
    }

    fun pauseIfPlaying() {
        val player = mediaController ?: return
        if (player.isPlaying) {
            player.pause()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = mediaController ?: return
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(0L))
        sessionTracker.onSeek(clamped)
        player.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun skipNext() {
        val player = mediaController ?: return
        if (player.hasNextMediaItem()) {
            _uiState.update { it.copy(errorMessage = null) }
            player.seekToNextMediaItem()
            player.play()
        }
    }

    fun skipPrevious() {
        val player = mediaController ?: return
        _uiState.update { it.copy(errorMessage = null) }
        if (player.currentPosition > 3_000L || !player.hasPreviousMediaItem()) {
            sessionTracker.onSeek(0L)
            player.seekTo(0L)
        } else {
            player.seekToPreviousMediaItem()
        }
        player.play()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun stopAndClearQueue() {
        retriedStaleTrackIds.clear()
        currentQueue = emptyList()
        sessionTracker.onTrackChanged(null, 0L)
        mediaController?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
        _uiState.value = PlaybackUiState()
    }

    private fun Track.toMediaItem(): MediaItem {
        val resolved = DownloadTracker.resolvePlaybackMedia(context, this)
        val artworkUri = Uri.parse("android.resource://${context.packageName}/$artworkResId")
        val builder = MediaItem.Builder()
            .setMediaId(id)
            .setUri(resolved.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setGenre(genre)
                    .setArtworkUri(artworkUri)
                    .build()
            )
        if (resolved.cacheKey != null) {
            builder.setCustomCacheKey(resolved.cacheKey)
        }
        return builder.build()
    }
}
