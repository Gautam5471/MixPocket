package com.loopharbor.music

import com.loopharbor.music.data.catalog.CatalogRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRepositoryTest {

    @Test
    fun catalogMeetsSizeGenreAndMetadataRequirements() {
        val tracks = CatalogRepository.getAllTracks()
        assertTrue("Expected 8-12 tracks, got ${tracks.size}", tracks.size in 8..12)
        assertTrue("Expected at least 3 genres", CatalogRepository.getGenres().size >= 3)
        assertEquals("Track IDs must be unique", tracks.size, tracks.map { it.id }.distinct().size)

        tracks.forEach { track ->
            assertTrue(track.audioUrl.startsWith("https://"))
            assertTrue(track.title.isNotBlank())
            assertTrue(track.artist.isNotBlank())
            assertTrue(track.licenseName.isNotBlank())
            assertTrue(track.sourceName.isNotBlank())
            assertTrue(track.durationMs > 0L)
        }
    }

    @Test
    fun searchFiltersByTitleArtistAndGenre() {
        assertTrue(CatalogRepository.searchTracks("carefree").any { it.id == "carefree" })
        assertTrue(CatalogRepository.searchTracks("Schuerger").any { it.id == "harbor_pulse" })
        assertEquals(3, CatalogRepository.searchTracks("Jazz").count { it.genre == "Jazz" })
        assertTrue(CatalogRepository.searchTracks("nonexistent_xyz").isEmpty())
    }
}
