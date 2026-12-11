package com.loopharbor.music.data.remote

import com.loopharbor.music.data.model.YouTubeVideo
import org.json.JSONObject
import java.util.Locale

object YouTubeMapper {

    private val ISO_DURATION_REGEX = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$")

    fun parseSearchResponse(jsonBody: String): List<YouTubeVideo> {
        val root = JSONObject(jsonBody)
        throwIfApiError(root)

        val items = root.optJSONArray("items") ?: return emptyList()
        val videos = mutableListOf<YouTubeVideo>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val idObj = item.optJSONObject("id") ?: continue
            val videoId = idObj.optString("videoId", "").trim()
            val snippet = item.optJSONObject("snippet") ?: continue
            val rawTitle = snippet.optString("title", "").trim()
            if (videoId.isEmpty() || rawTitle.isEmpty()) continue

            val rawChannel = snippet.optString("channelTitle", "").trim().ifEmpty { "YouTube" }
            val rawDesc = snippet.optString("description", "").trim()
            val thumbs = snippet.optJSONObject("thumbnails")
            val thumbUrl = thumbs?.optJSONObject("high")?.optString("url", "")?.trim()?.ifEmpty { null }
                ?: thumbs?.optJSONObject("medium")?.optString("url", "")?.trim()?.ifEmpty { null }
                ?: thumbs?.optJSONObject("default")?.optString("url", "")?.trim()?.ifEmpty { null }

            videos.add(
                YouTubeVideo(
                    videoId = videoId,
                    title = decodeHtmlEntities(rawTitle),
                    channelTitle = decodeHtmlEntities(rawChannel),
                    thumbnailUrl = thumbUrl,
                    description = decodeHtmlEntities(rawDesc),
                )
            )
        }
        return videos
    }

    fun parseVideoDurations(jsonBody: String): Map<String, Int> {
        val root = JSONObject(jsonBody)
        throwIfApiError(root)
        val items = root.optJSONArray("items") ?: return emptyMap()
        val map = mutableMapOf<String, Int>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.optString("id", "").trim()
            val iso = item.optJSONObject("contentDetails")?.optString("duration", "")?.trim().orEmpty()
            val sec = parseIso8601DurationSeconds(iso)
            if (id.isNotEmpty() && sec != null) {
                map[id] = sec
            }
        }
        return map
    }

    fun parseIso8601DurationSeconds(iso: String): Int? {
        val match = ISO_DURATION_REGEX.matchEntire(iso.trim().uppercase(Locale.US)) ?: return null
        val hours = match.groupValues[1].toIntOrNull() ?: 0
        val minutes = match.groupValues[2].toIntOrNull() ?: 0
        val seconds = match.groupValues[3].toIntOrNull() ?: 0
        return hours * 3600 + minutes * 60 + seconds
    }

    fun extractErrorReasonAndMessage(jsonBody: String): Pair<String?, String?> {
        return runCatching {
            val errorObj = JSONObject(jsonBody).optJSONObject("error") ?: return null to null
            val message = errorObj.optString("message", "").trim().ifEmpty { null }
            val reason = errorObj.optJSONArray("errors")
                ?.optJSONObject(0)
                ?.optString("reason", "")
                ?.trim()
                ?.ifEmpty { null }
            reason to message
        }.getOrDefault(null to null)
    }

    private fun throwIfApiError(root: JSONObject) {
        val errorObj = root.optJSONObject("error") ?: return
        val message = errorObj.optString("message", "YouTube API error")
        throw IllegalStateException(message.ifBlank { "YouTube API error" })
    }

    internal fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
