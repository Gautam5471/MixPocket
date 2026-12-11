package com.loopharbor.music.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import com.loopharbor.music.data.model.DownloadStatus
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackDownloadState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
object DownloadTracker {
    @Volatile
    private var databaseProvider: DatabaseProvider? = null

    @Volatile
    private var downloadCache: Cache? = null

    @Volatile
    private var downloadManager: DownloadManager? = null

    private val _downloadStates = MutableStateFlow<Map<String, TrackDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, TrackDownloadState>> = _downloadStates.asStateFlow()

    private fun getDatabaseProvider(context: Context): DatabaseProvider {
        return databaseProvider ?: synchronized(this) {
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext)
                .also { databaseProvider = it }
        }
    }

    fun getDownloadCache(context: Context): Cache {
        return downloadCache ?: synchronized(this) {
            downloadCache ?: run {
                val downloadDirectory = File(context.applicationContext.filesDir, "loopharbor_downloads")
                SimpleCache(
                    downloadDirectory,
                    NoOpCacheEvictor(),
                    getDatabaseProvider(context),
                ).also { downloadCache = it }
            }
        }
    }

    private fun buildHttpDataSourceFactory(): DefaultHttpDataSource.Factory {
        return DefaultHttpDataSource.Factory()
            .setUserAgent("LoopHarbor/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
    }

    fun buildPlaybackDataSourceFactory(context: Context): DataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(getDownloadCache(context))
            .setUpstreamDataSourceFactory(buildHttpDataSourceFactory())
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun getDownloadManager(context: Context): DownloadManager {
        return downloadManager ?: synchronized(this) {
            downloadManager ?: DownloadManager(
                context.applicationContext,
                getDatabaseProvider(context),
                getDownloadCache(context),
                buildHttpDataSourceFactory(),
                Executors.newFixedThreadPool(2),
            ).apply {
                maxParallelDownloads = 2
                addListener(object : DownloadManager.Listener {
                    override fun onInitialized(downloadManager: DownloadManager) {
                        syncAllDownloads(downloadManager)
                    }

                    override fun onDownloadChanged(
                        downloadManager: DownloadManager,
                        download: Download,
                        finalException: Exception?,
                    ) {
                        syncAllDownloads(downloadManager)
                    }

                    override fun onDownloadRemoved(
                        downloadManager: DownloadManager,
                        download: Download,
                    ) {
                        syncAllDownloads(downloadManager)
                    }
                })
                syncAllDownloads(this)
            }.also { downloadManager = it }
        }
    }

    private fun syncAllDownloads(manager: DownloadManager) {
        val updated = mutableMapOf<String, TrackDownloadState>()
        val cursor = manager.downloadIndex.getDownloads()
        cursor.use {
            while (it.moveToNext()) {
                val download = it.download
                updated[download.request.id] = download.toTrackDownloadState()
            }
        }
        for (active in manager.currentDownloads) {
            updated[active.request.id] = active.toTrackDownloadState()
        }
        _downloadStates.value = updated
    }

    fun refreshProgress(context: Context) {
        val manager = getDownloadManager(context)
        if (manager.currentDownloads.isNotEmpty()) {
            syncAllDownloads(manager)
        }
    }

    fun isDownloaded(trackId: String): Boolean {
        return _downloadStates.value[trackId]?.status == DownloadStatus.COMPLETED
    }

    fun resolvePlaybackMedia(context: Context, track: Track): ResolvedPlaybackMedia {
        val state = _downloadStates.value[track.id]
        val download = runCatching {
            getDownloadManager(context).downloadIndex.getDownload(track.id)
        }.getOrNull()
        val completedRecord = if (download?.state == Download.STATE_COMPLETED) {
            CompletedDownloadRecord(
                downloadId = download.request.id,
                downloadUri = download.request.uri.toString(),
                cacheKey = download.request.customCacheKey,
            )
        } else {
            null
        }
        return OfflineMediaResolver.resolve(track, state, completedRecord)
    }

    fun enqueueDownload(context: Context, track: Track): Boolean {
        if (!track.canDownload) return false
        val downloadUrl = track.effectiveDownloadUrl ?: return false
        val current = _downloadStates.value[track.id]?.status
        if (current == DownloadStatus.COMPLETED ||
            current == DownloadStatus.DOWNLOADING ||
            current == DownloadStatus.QUEUED
        ) {
            return false
        }
        val request = DownloadRequest.Builder(track.id, Uri.parse(downloadUrl))
            .setCustomCacheKey(track.id)
            .build()
        DownloadService.sendAddDownload(
            context.applicationContext,
            LoopHarborDownloadService::class.java,
            request,
            /* foreground = */ true,
        )
        return true
    }

    fun retryDownload(context: Context, track: Track): Boolean {
        if (!track.canDownload) return false
        val downloadUrl = track.effectiveDownloadUrl ?: return false
        val request = DownloadRequest.Builder(track.id, Uri.parse(downloadUrl))
            .setCustomCacheKey(track.id)
            .build()
        DownloadService.sendAddDownload(
            context.applicationContext,
            LoopHarborDownloadService::class.java,
            request,
            /* foreground = */ true,
        )
        return true
    }

    fun removeOrCancelDownload(context: Context, trackId: String) {
        DownloadService.sendRemoveDownload(
            context.applicationContext,
            LoopHarborDownloadService::class.java,
            trackId,
            /* foreground = */ false,
        )
    }

    private fun Download.toTrackDownloadState(): TrackDownloadState {
        val status = when (state) {
            Download.STATE_COMPLETED -> DownloadStatus.COMPLETED
            Download.STATE_DOWNLOADING -> DownloadStatus.DOWNLOADING
            Download.STATE_QUEUED, Download.STATE_RESTARTING -> DownloadStatus.QUEUED
            Download.STATE_FAILED -> DownloadStatus.FAILED
            Download.STATE_STOPPED -> if (failureReason != Download.FAILURE_REASON_NONE) {
                DownloadStatus.FAILED
            } else {
                DownloadStatus.QUEUED
            }
            Download.STATE_REMOVING -> DownloadStatus.NOT_DOWNLOADED
            else -> DownloadStatus.NOT_DOWNLOADED
        }
        val percent = percentDownloaded.takeIf { it >= 0f } ?: 0f
        val error = if (status == DownloadStatus.FAILED) {
            "Download interrupted. Check connection and retry."
        } else {
            null
        }
        return TrackDownloadState(
            trackId = request.id,
            status = status,
            progressPercent = percent.coerceIn(0f, 100f),
            bytesDownloaded = bytesDownloaded,
            totalBytes = contentLength,
            errorMessage = error,
        )
    }
}
