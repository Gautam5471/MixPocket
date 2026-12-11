package com.loopharbor.music.data.remote

import android.net.Uri
import com.loopharbor.music.BuildConfig
import com.loopharbor.music.data.model.YouTubeVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

sealed interface YouTubeSearchResult {
    data class Success(val videos: List<YouTubeVideo>) : YouTubeSearchResult
    data object NotConfigured : YouTubeSearchResult
    data object NoConnection : YouTubeSearchResult
    data object QuotaExceeded : YouTubeSearchResult
    data class ApiError(val message: String) : YouTubeSearchResult
}

class YouTubeApiClient(
    private val apiKey: String = BuildConfig.YOUTUBE_API_KEY,
    private val appIdentityProvider: () -> AndroidAppIdentity? = { null },
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    private val memoryCache = object : LinkedHashMap<String, List<YouTubeVideo>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<YouTubeVideo>>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    suspend fun searchVideos(
        query: String,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): YouTubeSearchResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext YouTubeSearchResult.NotConfigured

        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext YouTubeSearchResult.Success(emptyList())
        }

        val cacheKey = trimmed.lowercase(Locale.US)
        synchronized(memoryCache) {
            memoryCache[cacheKey]?.let { cached ->
                return@withContext YouTubeSearchResult.Success(cached)
            }
        }

        val searchUrl = Uri.parse(SEARCH_URL).buildUpon()
            .appendQueryParameter("part", "snippet")
            .appendQueryParameter("type", "video")
            .appendQueryParameter("videoEmbeddable", "true")
            .appendQueryParameter("videoCategoryId", MUSIC_CATEGORY_ID)
            .appendQueryParameter("maxResults", maxResults.toString())
            .appendQueryParameter("q", trimmed)
            .appendQueryParameter("key", apiKey)
            .build()
            .toString()

        val rawSearch = executeGet(searchUrl)
        if (rawSearch is HttpOutcome.Failure) {
            return@withContext rawSearch.result
        }

        val initialVideos = runCatching {
            YouTubeMapper.parseSearchResponse((rawSearch as HttpOutcome.Success).body)
        }.getOrElse { err ->
            return@withContext YouTubeSearchResult.ApiError(err.message ?: "Unable to parse YouTube results.")
        }

        val enriched = enrichWithDurations(initialVideos)
        val filtered = YouTubeMusicFilter.filterAndRank(enriched)

        synchronized(memoryCache) {
            memoryCache[cacheKey] = filtered
        }
        YouTubeSearchResult.Success(filtered)
    }

    private fun enrichWithDurations(videos: List<YouTubeVideo>): List<YouTubeVideo> {
        if (videos.isEmpty()) return videos
        val ids = videos.joinToString(",") { it.videoId }
        val videosUrl = Uri.parse(VIDEOS_URL).buildUpon()
            .appendQueryParameter("part", "contentDetails")
            .appendQueryParameter("id", ids)
            .appendQueryParameter("key", apiKey)
            .build()
            .toString()

        val outcome = executeGet(videosUrl)
        if (outcome !is HttpOutcome.Success) return videos

        val durations = runCatching {
            YouTubeMapper.parseVideoDurations(outcome.body)
        }.getOrDefault(emptyMap())

        return videos.map { video ->
            video.copy(durationSeconds = durations[video.videoId])
        }
    }

    private sealed interface HttpOutcome {
        data class Success(val body: String) : HttpOutcome
        data class Failure(val result: YouTubeSearchResult) : HttpOutcome
    }

    private fun executeGet(urlString: String): HttpOutcome {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "MixPocket/1.0")
                appIdentityProvider()?.let { identity ->
                    if (identity.packageName.isNotBlank() && identity.signingCertSha1.isNotBlank()) {
                        setRequestProperty("X-Android-Package", identity.packageName)
                        setRequestProperty("X-Android-Cert", identity.signingCertSha1)
                    }
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val (reason, msg) = YouTubeMapper.extractErrorReasonAndMessage(body)
                val failure = if (reason == "quotaExceeded" || reason == "dailyLimitExceeded") {
                    YouTubeSearchResult.QuotaExceeded
                } else {
                    YouTubeSearchResult.ApiError(msg ?: "YouTube returned HTTP $code")
                }
                HttpOutcome.Failure(failure)
            } else {
                HttpOutcome.Success(body)
            }
        } catch (_: IOException) {
            HttpOutcome.Failure(YouTubeSearchResult.NoConnection)
        } catch (e: Exception) {
            HttpOutcome.Failure(YouTubeSearchResult.ApiError(e.message ?: "Unable to search YouTube."))
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val SEARCH_URL = "https://www.googleapis.com/youtube/v3/search"
        private const val VIDEOS_URL = "https://www.googleapis.com/youtube/v3/videos"
        private const val MUSIC_CATEGORY_ID = "10"
        private const val MAX_CACHE_ENTRIES = 20
        const val DEFAULT_MAX_RESULTS = 20
    }
}
