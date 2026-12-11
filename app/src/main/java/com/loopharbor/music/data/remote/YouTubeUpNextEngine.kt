package com.loopharbor.music.data.remote

import com.loopharbor.music.data.model.YouTubeVideo
import java.util.Locale

data class SongContext(
    val songTitle: String,
    val filmOrAlbum: String?,
    val artists: List<String>,
    val languageHints: List<String>,
)

object YouTubeUpNextEngine {

    private val NOISE_PARENS_REGEX = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
    private val VERSION_AND_NOISE_WORDS = setOf(
        "official",
        "video",
        "audio",
        "lyrical",
        "lyrics",
        "lyric",
        "song",
        "full",
        "cover",
        "female",
        "male",
        "version",
        "remix",
        "mix",
        "dandiya",
        "slowed",
        "reverb",
        "lofi",
        "lo",
        "fi",
        "unplugged",
        "reprise",
        "mashup",
        "8d",
        "hd",
        "4k",
        "status",
        "ringtone",
        "teaser",
        "promo",
        "jukebox",
        "from",
        "ft",
        "feat",
    )
    private val GENERIC_SEGMENTS = setOf(
        "official",
        "official video",
        "official audio",
        "official music video",
        "lyrical",
        "lyrics",
        "full song",
        "full video",
        "video song",
        "audio",
        "hd",
        "4k",
        "jukebox",
    )
    private val GENERIC_CHANNELS = setOf(
        "zee music company",
        "t-series",
        "sony music india",
        "saregama music",
        "tips official",
        "yrf",
        "polo music official",
        "youtube",
    )
    private val COMPILATION_TITLE_MARKERS = listOf(
        "full album",
        "jukebox",
        "audio jukebox",
        "video jukebox",
        "full movie audio",
        "nonstop",
        "non-stop",
        "non stop",
        "megamix",
        "mega mix",
        "compilation",
        "all songs",
        "back to back",
        "songs collection",
        "playlist",
    )

    private val SECONDARY_COMPILATION_HINTS = listOf(
        "album",
        "songs",
        "tracks",
        "collection",
        "mix",
        "00:00",
    )

    private val LANGUAGE_KEYWORDS = listOf(
        "hindi",
        "punjabi",
        "bollywood",
        "romantic",
        "lofi",
        "sufi",
        "indie",
        "acoustic",
        "tamil",
        "telugu",
    )

    fun extractContext(video: YouTubeVideo): SongContext {
        val rawSegments = video.title.split("|", "—", "–")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val firstSeg = rawSegments.firstOrNull().orEmpty()
        val dashParts = firstSeg.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }

        var filmOrAlbum: String? = null
        val artistCandidates = mutableListOf<String>()

        val rawSongTitle = when {
            dashParts.size >= 2 -> {
                val leftNorm = normalizeTitleKey(dashParts[0])
                val rightNorm = normalizeTitleKey(dashParts[1])
                val rightLower = dashParts[1].lowercase(Locale.US)
                when {
                    rightLower.startsWith("from ") ||
                        VERSION_AND_NOISE_WORDS.any { w -> w in rightLower.split(" ") } -> {
                        if (rightLower.startsWith("from ")) {
                            filmOrAlbum = dashParts[1].removePrefix("From ").removePrefix("from ")
                                .replace(NOISE_PARENS_REGEX, "")
                                .replace("\"", "")
                                .trim()
                        }
                        dashParts[0]
                    }
                    // If right part looks like a year/occasion or artist name while left is shorter/song
                    rightNorm.isEmpty() -> dashParts[0]
                    leftNorm.isEmpty() -> dashParts[1]
                    else -> dashParts[1]
                }
            }
            else -> firstSeg
        }

        if (dashParts.size >= 2 && rawSongTitle == dashParts[1]) {
            artistCandidates.add(dashParts[0])
        }

        val channelClean = video.channelTitle
            .removeSuffix(" - Topic")
            .trim()
        if (channelClean.isNotEmpty() && channelClean.lowercase(Locale.US) !in GENERIC_CHANNELS) {
            artistCandidates.add(channelClean)
        }

        for (seg in rawSegments.drop(1)) {
            val cleaned = seg.replace(NOISE_PARENS_REGEX, "").trim()
            val lower = cleaned.lowercase(Locale.US)
            if (cleaned.isEmpty() || lower in GENERIC_SEGMENTS) continue

            if (lower.startsWith("from ")) {
                filmOrAlbum = cleaned.removePrefix("From ").removePrefix("from ")
                    .replace("\"", "")
                    .trim()
                continue
            }

            if (filmOrAlbum == null &&
                !cleaned.contains(",") &&
                cleaned.split(" ").size in 1..4 &&
                !lower.contains("feat") &&
                !lower.contains("ft.")
            ) {
                filmOrAlbum = cleaned.replace("\"", "").trim()
            } else {
                cleaned.split(",", "&", "feat.", "ft.")
                    .map { it.trim() }
                    .filter { it.length >= 3 && it.lowercase(Locale.US) !in GENERIC_SEGMENTS }
                    .forEach { artistCandidates.add(it) }
            }
        }

        val combinedLower = "${video.title} ${video.description}".lowercase(Locale.US)
        val langHints = LANGUAGE_KEYWORDS.filter { it in combinedLower }

        return SongContext(
            songTitle = normalizeTitleKey(rawSongTitle),
            filmOrAlbum = filmOrAlbum?.takeIf { it.length >= 2 },
            artists = artistCandidates.distinctBy { it.lowercase(Locale.US) }.take(4),
            languageHints = langHints,
        )
    }

    /**
     * Returns all normalized candidate title keys from the first segment's dash parts
     * (e.g. "Preet Re - Sakshi Holkar" -> {"preet re", "sakshi holkar"}) so a cover/remix
     * formatted as "Song - Singer" or "Singer - Song" is caught as the same song.
     */
    fun extractIdentityKeys(video: YouTubeVideo): Set<String> {
        val firstSeg = video.title.split("|", "—", "–")
            .firstOrNull()
            ?.trim()
            .orEmpty()
        val parts = firstSeg.split(" - ")
            .map { normalizeTitleKey(it) }
            .filter { it.isNotEmpty() }
        val keys = mutableSetOf<String>()
        keys.addAll(parts)
        val primary = extractContext(video).songTitle
        if (primary.isNotEmpty()) keys.add(primary)
        return keys
    }

    fun isSameSong(a: YouTubeVideo, b: YouTubeVideo): Boolean {
        if (a.videoId == b.videoId) return true
        val keysA = extractIdentityKeys(a)
        val keysB = extractIdentityKeys(b)
        return keysA.any { it in keysB }
    }

    fun isCompilationOrAlbum(video: YouTubeVideo): Boolean {
        val rawTitleLower = video.title.lowercase(Locale.US)
        if (COMPILATION_TITLE_MARKERS.any { it in rawTitleLower }) {
            return true
        }
        val duration = video.durationSeconds ?: return false
        if (duration >= 900) {
            val hay = "$rawTitleLower ${video.description.lowercase(Locale.US)}"
            if (SECONDARY_COMPILATION_HINTS.any { it in hay }) {
                return true
            }
        }
        return false
    }

    fun buildRecommendationQueries(video: YouTubeVideo): List<String> {
        val ctx = extractContext(video)
        val queries = mutableListOf<String>()

        ctx.filmOrAlbum?.let { film ->
            queries.add("$film songs")
        }
        val leadArtist = ctx.artists.firstOrNull()
        if (leadArtist != null) {
            val lang = ctx.languageHints.firstOrNull { it == "hindi" || it == "punjabi" || it == "romantic" }
            if (lang != null) {
                queries.add("$leadArtist $lang songs")
            } else {
                queries.add("$leadArtist songs")
            }
        } else if (ctx.filmOrAlbum != null) {
            queries.add("latest Hindi romantic songs")
        }
        if (queries.isEmpty()) {
            val base = ctx.songTitle.ifBlank { video.title }
            queries.add("$base similar songs")
        }
        return queries.distinct().take(2)
    }

    fun filterDifferentSongs(
        currentVideo: YouTubeVideo,
        candidates: List<YouTubeVideo>,
        recentlyPlayedVideos: List<YouTubeVideo>,
    ): List<YouTubeVideo> {
        val blockedIds = recentlyPlayedVideos.map { it.videoId }.toMutableSet().apply {
            add(currentVideo.videoId)
        }
        val seenTitleKeys = mutableSetOf<String>()
        seenTitleKeys.addAll(extractIdentityKeys(currentVideo))
        recentlyPlayedVideos.forEach { seenTitleKeys.addAll(extractIdentityKeys(it)) }

        val result = mutableListOf<YouTubeVideo>()
        val seenIds = mutableSetOf<String>()
        for (candidate in candidates) {
            if (!seenIds.add(candidate.videoId)) continue
            if (candidate.videoId in blockedIds) continue
            if (YouTubeMusicFilter.isLikelyShortOrReel(candidate)) continue
            if (isCompilationOrAlbum(candidate)) continue

            val candKeys = extractIdentityKeys(candidate)
            if (candKeys.any { it in seenTitleKeys }) continue

            val primaryKey = extractContext(candidate).songTitle
            if (primaryKey.isNotEmpty()) {
                seenTitleKeys.add(primaryKey)
            }
            result.add(candidate)
        }
        return result
    }

    fun rankSuggestions(
        currentVideo: YouTubeVideo,
        candidates: List<YouTubeVideo>,
        recentlyPlayedVideos: List<YouTubeVideo>,
        limit: Int = 8,
    ): List<YouTubeVideo> {
        val ctx = extractContext(currentVideo)
        val filtered = filterDifferentSongs(currentVideo, candidates, recentlyPlayedVideos)
        return filtered
            .sortedByDescending { similarityScore(ctx, it) }
            .take(limit)
    }

    fun similarityScore(ctx: SongContext, candidate: YouTubeVideo): Int {
        var score = YouTubeMusicFilter.officialMusicScore(candidate)
        val hay = "${candidate.title} ${candidate.channelTitle} ${candidate.description}".lowercase(Locale.US)

        ctx.filmOrAlbum?.let { film ->
            if (film.lowercase(Locale.US) in hay) {
                score += 6
            }
        }

        for (artist in ctx.artists) {
            val aLower = artist.lowercase(Locale.US)
            if (aLower.length >= 3 && aLower in hay) {
                score += 4
            }
        }

        for (hint in ctx.languageHints) {
            if (hint in hay) {
                score += 2
            }
        }

        return score
    }

    fun normalizeTitleKey(raw: String): String {
        val stripped = raw
            .replace(NOISE_PARENS_REGEX, " ")
            .lowercase(Locale.US)
        val tokens = NON_ALNUM_REGEX.split(stripped)
            .filter { it.isNotBlank() && it !in VERSION_AND_NOISE_WORDS }
        return tokens.take(6).joinToString(" ")
    }
}
