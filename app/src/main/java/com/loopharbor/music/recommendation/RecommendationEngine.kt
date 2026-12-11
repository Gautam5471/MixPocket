package com.loopharbor.music.recommendation

import com.loopharbor.music.data.local.ListeningEventEntity
import com.loopharbor.music.data.model.Track

data class RecommendationResult(
    val tracks: List<Track>,
    val reason: String,
    val isColdStart: Boolean,
)

object RecommendationEngine {

    private const val RECENT_WINDOW_SIZE = 25

    /**
     * Generates an explainable, deterministic recommendation list.
     *
     * - Cold start (no history): interleaves tracks round-robin across genres so the top picks
     *   cover every genre in the catalog.
     * - Personalized: ranks genres by recency-weighted listening events, favors tracks played
     *   less often within top genres, and uses catalog order as a stable tie-break.
     */
    fun recommend(
        catalog: List<Track>,
        events: List<ListeningEventEntity>,
        limit: Int = 6,
    ): RecommendationResult {
        if (catalog.isEmpty()) {
            return RecommendationResult(
                tracks = emptyList(),
                reason = "No tracks available",
                isColdStart = true,
            )
        }

        if (events.isEmpty()) {
            val coldStartMix = buildColdStartMix(catalog).take(limit)
            val genreCount = coldStartMix.map { it.genre }.distinct().size
            return RecommendationResult(
                tracks = coldStartMix,
                reason = "Curated mix across $genreCount genres",
                isColdStart = true,
            )
        }

        val sortedEvents = events.sortedByDescending { it.playedAt }
        val recentEvents = sortedEvents.take(RECENT_WINDOW_SIZE)

        val genreScores = mutableMapOf<String, Double>()
        recentEvents.forEachIndexed { index, event ->
            if (event.genre.isNotBlank()) {
                val recencyWeight = 1.0 / (1.0 + index * 0.25)
                genreScores[event.genre] = (genreScores[event.genre] ?: 0.0) + recencyWeight
            }
        }

        val playCounts = mutableMapOf<String, Int>()
        sortedEvents.forEach { event ->
            playCounts[event.trackId] = (playCounts[event.trackId] ?: 0) + 1
        }

        val catalogIndex = catalog.mapIndexed { idx, track -> track.id to idx }.toMap()

        val ranked = catalog.sortedWith(
            compareByDescending<Track> { genreScores[it.genre] ?: 0.0 }
                .thenBy { playCounts[it.id] ?: 0 }
                .thenBy { catalogIndex[it.id] ?: Int.MAX_VALUE }
        ).take(limit)

        val topGenres = genreScores.entries
            .sortedByDescending { it.value }
            .take(2)
            .map { it.key }

        val reason = when (topGenres.size) {
            0 -> "Curated for you"
            1 -> "Inspired by your recent ${topGenres[0]} listens"
            else -> "Inspired by your ${topGenres[0]} & ${topGenres[1]} listens"
        }

        return RecommendationResult(
            tracks = ranked,
            reason = reason,
            isColdStart = false,
        )
    }

    private fun buildColdStartMix(catalog: List<Track>): List<Track> {
        val buckets = catalog.groupBy { it.genre }.values.map { it.toMutableList() }
        val mixed = mutableListOf<Track>()
        while (buckets.any { it.isNotEmpty() }) {
            for (bucket in buckets) {
                if (bucket.isNotEmpty()) {
                    mixed.add(bucket.removeAt(0))
                }
            }
        }
        return mixed
    }
}
