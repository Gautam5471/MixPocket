package com.loopharbor.music.data.remote

import android.net.Uri
import com.loopharbor.music.BuildConfig
import com.loopharbor.music.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface JamendoSearchResult {
    data class Success(val page: JamendoPage) : JamendoSearchResult
    data object NotConfigured : JamendoSearchResult
    data object NoConnection : JamendoSearchResult
    data class ApiError(val message: String) : JamendoSearchResult
}

class JamendoApiClient(
    private val clientId: String = BuildConfig.JAMENDO_CLIENT_ID,
) {
    val isConfigured: Boolean
        get() = clientId.isNotBlank()

    suspend fun searchTracks(
        query: String,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
    ): JamendoSearchResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext JamendoSearchResult.NotConfigured

        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext JamendoSearchResult.Success(
                JamendoPage(tracks = emptyList(), totalCount = 0, offset = 0, hasMore = false)
            )
        }

        val url = Uri.parse(BASE_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("format", "json")
            .appendQueryParameter("search", trimmed)
            .appendQueryParameter("limit", limit.toString())
            .appendQueryParameter("offset", offset.toString())
            .appendQueryParameter("audioformat", "mp32")
            .appendQueryParameter("audiodlformat", "mp32")
            .appendQueryParameter("imagesize", "300")
            .appendQueryParameter("include", "musicinfo")
            .build()
            .toString()

        executeGet(url, offset)
    }

    suspend fun fetchTrackById(rawJamendoId: String): Track? = withContext(Dispatchers.IO) {
        if (!isConfigured || rawJamendoId.isBlank()) return@withContext null

        val url = Uri.parse(BASE_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("format", "json")
            .appendQueryParameter("id", rawJamendoId)
            .appendQueryParameter("audioformat", "mp32")
            .appendQueryParameter("audiodlformat", "mp32")
            .appendQueryParameter("imagesize", "300")
            .appendQueryParameter("include", "musicinfo")
            .build()
            .toString()

        when (val res = executeGet(url, offset = 0)) {
            is JamendoSearchResult.Success -> res.page.tracks.firstOrNull()
            else -> null
        }
    }

    private fun executeGet(urlString: String, offset: Int): JamendoSearchResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "MixPocket/1.0")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                return JamendoSearchResult.ApiError("Jamendo returned HTTP $code")
            }

            val page = JamendoMapper.parseTracksResponse(body, offset)
            JamendoSearchResult.Success(page)
        } catch (_: IOException) {
            JamendoSearchResult.NoConnection
        } catch (e: Exception) {
            JamendoSearchResult.ApiError(e.message ?: "Unable to load Jamendo results.")
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val BASE_URL = "https://api.jamendo.com/v3.0/tracks/"
        const val PAGE_SIZE = 20
    }
}
