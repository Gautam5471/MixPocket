package com.loopharbor.music.data.remote

import com.loopharbor.music.R
import com.loopharbor.music.data.model.Track
import com.loopharbor.music.data.model.TrackSource
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

data class JamendoPage(
    val tracks: List<Track>,
    val totalCount: Int,
    val offset: Int,
    val hasMore: Boolean,
)

object JamendoMapper {

    const val ID_PREFIX = "jamendo:"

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

    fun toPrefixedId(rawJamendoId: String): String = "$ID_PREFIX$rawJamendoId"

    fun extractRawId(prefixedId: String): String? =
        if (prefixedId.startsWith(ID_PREFIX)) prefixedId.removePrefix(ID_PREFIX) else null

    fun parseTracksResponse(jsonBody: String, offset: Int): JamendoPage {
        val root = JSONObject(jsonBody)
        val headers = root.optJSONObject("headers")
        if (headers != null) {
            val code = headers.optInt("code", 0)
            if (code != 0) {
                val msg = headers.optString("error_message", "Jamendo API error ($code)")
                throw IllegalStateException(msg.ifBlank { "Jamendo API error ($code)" })
            }
        }

        val fullCount = headers?.optInt("results_fullcount", 0) ?: 0
        val results = root.optJSONArray("results")
        val tracks = mutableListOf<Track>()

        if (results != null) {
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                mapTrack(obj)?.let { tracks.add(it) }
            }
        }

        val nextOffset = offset + tracks.size
        val hasMore = tracks.isNotEmpty() && (fullCount == 0 || nextOffset < fullCount)
        return JamendoPage(
            tracks = tracks,
            totalCount = fullCount,
            offset = offset,
            hasMore = hasMore,
        )
    }

    fun mapTrack(obj: JSONObject): Track? {
        val rawId = obj.optString("id", "").trim()
        val title = obj.optString("name", "").trim()
        val artist = obj.optString("artist_name", "").trim().ifEmpty { "Unknown Artist" }
        val streamUrl = obj.optString("audio", "").trim()

        if (rawId.isEmpty() || title.isEmpty() || streamUrl.isEmpty()) {
            return null
        }

        val durationSec = obj.optLong("duration", 0L).coerceAtLeast(0L)
        val imageUrl = obj.optString("image", "").trim().ifEmpty { null }
        val rawDownloadUrl = obj.optString("audiodownload", "").trim()
        val downloadAllowedFlag = obj.optBoolean("audiodownload_allowed", false)
        val canDownload = downloadAllowedFlag &&
            (rawDownloadUrl.startsWith("https://") || rawDownloadUrl.startsWith("http://"))

        val licenseUrl = obj.optString("license_ccurl", "").trim()
            .ifEmpty { "https://www.jamendo.com/legal/licenses" }
        val licenseName = formatLicenseLabel(licenseUrl)

        val genre = extractGenre(obj)
        val fallbackCover = fallbackCovers[abs(rawId.hashCode()) % fallbackCovers.size]

        return Track(
            id = toPrefixedId(rawId),
            externalId = rawId,
            source = TrackSource.JAMENDO,
            title = title,
            artist = artist,
            genre = genre,
            durationMs = durationSec * 1000L,
            artworkResId = fallbackCover,
            artworkUrl = imageUrl,
            audioUrl = streamUrl,
            downloadUrl = if (canDownload) rawDownloadUrl else null,
            downloadAllowed = canDownload,
            sourceName = "Jamendo",
            licenseName = licenseName,
            licenseUrl = licenseUrl,
            attributionText = "\"$title\" by $artist via Jamendo ($licenseName)",
        )
    }

    private fun extractGenre(obj: JSONObject): String {
        val musicInfo = obj.optJSONObject("musicinfo") ?: return ""
        val tags = musicInfo.optJSONObject("tags") ?: return ""
        val genres = tags.optJSONArray("genres") ?: return ""
        if (genres.length() == 0) return ""
        val raw = genres.optString(0, "").trim()
        if (raw.isEmpty()) return ""
        return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }

    private fun formatLicenseLabel(licenseUrl: String): String {
        val lower = licenseUrl.lowercase(Locale.US)
        if ("creativecommons.org/licenses/" in lower) {
            val parts = lower.substringAfter("creativecommons.org/licenses/").split("/")
                .filter { it.isNotBlank() }
            val code = parts.getOrNull(0)?.uppercase(Locale.US)
            val version = parts.getOrNull(1)
            if (code != null) {
                return if (version != null) "CC $code $version" else "CC $code"
            }
        }
        return "Creative Commons"
    }
}
