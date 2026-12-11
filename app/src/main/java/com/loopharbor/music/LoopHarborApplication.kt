package com.loopharbor.music

import android.app.Application
import com.loopharbor.music.account.AccountManager
import com.loopharbor.music.data.local.DownloadOwnershipEntity
import com.loopharbor.music.data.local.GUEST_OWNER_ID
import com.loopharbor.music.data.local.LoopHarborDatabase
import com.loopharbor.music.data.model.DownloadStatus
import com.loopharbor.music.data.remote.AndroidSigningCertHelper
import com.loopharbor.music.data.remote.JamendoApiClient
import com.loopharbor.music.data.remote.YouTubeApiClient
import com.loopharbor.music.data.repository.HistoryRepository
import com.loopharbor.music.data.repository.PlaylistRepository
import com.loopharbor.music.download.DownloadTracker
import com.loopharbor.music.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LoopHarborApplication : Application() {

    lateinit var database: LoopHarborDatabase
        private set
    lateinit var jamendoApiClient: JamendoApiClient
        private set
    lateinit var youTubeApiClient: YouTubeApiClient
        private set
    lateinit var accountManager: AccountManager
        private set
    lateinit var playlistRepository: PlaylistRepository
        private set
    lateinit var historyRepository: HistoryRepository
        private set
    lateinit var playbackController: PlaybackController
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        database = LoopHarborDatabase.getInstance(this)
        jamendoApiClient = JamendoApiClient()
        val cachedIdentity by lazy { AndroidSigningCertHelper.getAppIdentity(this) }
        youTubeApiClient = YouTubeApiClient(
            appIdentityProvider = { cachedIdentity },
        )

        accountManager = AccountManager(
            context = this,
            playlistDao = database.playlistDao(),
            listeningHistoryDao = database.listeningHistoryDao(),
            cachedTrackDao = database.cachedTrackDao(),
            onBeforeAccountSwitch = {
                if (::playbackController.isInitialized) {
                    playbackController.stopAndClearQueue()
                }
            },
        )

        playlistRepository = PlaylistRepository(
            playlistDao = database.playlistDao(),
            cachedTrackDao = database.cachedTrackDao(),
            importedTrackDao = database.importedTrackDao(),
            syncManager = accountManager.syncManager,
        )
        historyRepository = HistoryRepository(
            listeningHistoryDao = database.listeningHistoryDao(),
            cachedTrackDao = database.cachedTrackDao(),
            importedTrackDao = database.importedTrackDao(),
            syncManager = accountManager.syncManager,
        )

        DownloadTracker.getDownloadManager(this)
        seedLegacyGuestDownloads()

        playbackController = PlaybackController(
            context = this,
            historyRepository = historyRepository,
            cachedTrackDao = database.cachedTrackDao(),
            jamendoApiClient = jamendoApiClient,
            ownerIdProvider = { accountManager.currentOwnerId.value },
        )
    }

    private fun seedLegacyGuestDownloads() {
        appScope.launch {
            val ownershipDao = database.downloadOwnershipDao()
            if (ownershipDao.totalOwnershipCount() == 0) {
                DownloadTracker.downloadStates.value.forEach { (trackId, state) ->
                    if (state.status != DownloadStatus.NOT_DOWNLOADED) {
                        ownershipDao.addOwnership(
                            DownloadOwnershipEntity(
                                ownerId = GUEST_OWNER_ID,
                                trackId = trackId,
                            )
                        )
                    }
                }
            }
        }
    }
}
