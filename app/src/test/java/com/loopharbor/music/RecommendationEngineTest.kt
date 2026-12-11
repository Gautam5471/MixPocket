package com.loopharbor.music

import com.loopharbor.music.data.catalog.CatalogRepository
import com.loopharbor.music.data.local.ListeningEventEntity
import com.loopharbor.music.recommendation.RecommendationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    private val catalog = CatalogRepository.getAllTracks()

    @Test
    fun coldStart_returnsMultiGenreMix() {
        val result = RecommendationEngine.recommend(
            catalog = catalog,
            events = emptyList(),
            limit = 6,
        )

        assertTrue(result.isColdStart)
        assertEquals(6, result.tracks.size)
        val distinctGenres = result.tracks.map { it.genre }.distinct()
        assertTrue("Expected at least 3 genres in cold-start mix, got $distinctGenres", distinctGenres.size >= 3)
    }

    @Test
    fun listeningToOneGenre_promotesThatGenreToTop() {
        val electronicTracks = catalog.filter { it.genre == "Electronic" }
        val target = electronicTracks.first()
        val events = listOf(
            ListeningEventEntity(trackId = target.id, genre = target.genre, playedAt = 1_000L),
            ListeningEventEntity(trackId = target.id, genre = target.genre, playedAt = 2_000L),
        )

        val result = RecommendationEngine.recommend(
            catalog = catalog,
            events = events,
            limit = 6,
        )

        assertFalse(result.isColdStart)
        val topTwoGenres = result.tracks.take(electronicTracks.size).map { it.genre }
        assertTrue(topTwoGenres.all { it == "Electronic" })
    }

    @Test
    fun withinTopGenre_lessPlayedTrackRanksHigher() {
        val jazzTracks = catalog.filter { it.genre == "Jazz" }
        assertTrue(jazzTracks.size >= 2)
        val playedTrack = jazzTracks[0]
        val unplayedJazz = jazzTracks[1]

        val events = listOf(
            ListeningEventEntity(trackId = playedTrack.id, genre = "Jazz", playedAt = 5_000L),
        )

        val result = RecommendationEngine.recommend(
            catalog = catalog,
            events = events,
            limit = 6,
        )

        val unplayedIndex = result.tracks.indexOfFirst { it.id == unplayedJazz.id }
        val playedIndex = result.tracks.indexOfFirst { it.id == playedTrack.id }
        assertTrue("Unplayed track in top genre should rank ahead of already-played track", unplayedIndex < playedIndex)
    }

    @Test
    fun recencyWeighting_favorsRecentGenreOverOlderSingleListen() {
        val events = listOf(
            ListeningEventEntity(trackId = "carefree", genre = "Acoustic", playedAt = 1_000L),
            ListeningEventEntity(trackId = "floating_cities", genre = "Ambient", playedAt = 10_000L),
        )

        val result = RecommendationEngine.recommend(
            catalog = catalog,
            events = events,
            limit = 6,
        )

        assertEquals("Ambient", result.tracks.first().genre)
    }
}
