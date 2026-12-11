package com.loopharbor.music.data.catalog

import com.loopharbor.music.R
import com.loopharbor.music.data.model.Track

object CatalogRepository {
    private const val CC_BY_4_URL = "https://creativecommons.org/licenses/by/4.0/"
    private const val INCOMPETECH_SOURCE = "Incompetech (incompetech.com)"
    private const val SOUNDHELIX_SOURCE = "SoundHelix (soundhelix.com)"

    val tracks: List<Track> = listOf(
        Track(
            id = "carefree",
            title = "Carefree",
            artist = "Kevin MacLeod",
            genre = "Acoustic",
            durationMs = 205_000L,
            artworkResId = R.drawable.cover_carefree,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Carefree.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Carefree\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "life_of_riley",
            title = "Life of Riley",
            artist = "Kevin MacLeod",
            genre = "Acoustic",
            durationMs = 235_000L,
            artworkResId = R.drawable.cover_life_of_riley,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Life%20of%20Riley.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Life of Riley\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "lobby_time",
            title = "Lobby Time",
            artist = "Kevin MacLeod",
            genre = "Jazz",
            durationMs = 193_000L,
            artworkResId = R.drawable.cover_lobby_time,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Lobby%20Time.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Lobby Time\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "backed_vibes",
            title = "Backed Vibes Clean",
            artist = "Kevin MacLeod",
            genre = "Jazz",
            durationMs = 228_000L,
            artworkResId = R.drawable.cover_backed_vibes,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Backed%20Vibes%20Clean.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Backed Vibes Clean\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "fretless",
            title = "Fretless",
            artist = "Kevin MacLeod",
            genre = "Jazz",
            durationMs = 336_000L,
            artworkResId = R.drawable.cover_fretless,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Fretless.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Fretless\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "floating_cities",
            title = "Floating Cities",
            artist = "Kevin MacLeod",
            genre = "Ambient",
            durationMs = 184_000L,
            artworkResId = R.drawable.cover_floating_cities,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Floating%20Cities.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Floating Cities\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "deliberate_thought",
            title = "Deliberate Thought",
            artist = "Kevin MacLeod",
            genre = "Ambient",
            durationMs = 177_000L,
            artworkResId = R.drawable.cover_deliberate_thought,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Deliberate%20Thought.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Deliberate Thought\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "impact_moderato",
            title = "Impact Moderato",
            artist = "Kevin MacLeod",
            genre = "Ambient",
            durationMs = 76_000L,
            artworkResId = R.drawable.cover_impact_moderato,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Impact%20Moderato.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Impact Moderato\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "space_jazz",
            title = "Space Jazz",
            artist = "Kevin MacLeod",
            genre = "Electronic",
            durationMs = 370_000L,
            artworkResId = R.drawable.cover_space_jazz,
            audioUrl = "https://incompetech.com/music/royalty-free/mp3-royaltyfree/Space%20Jazz.mp3",
            sourceName = INCOMPETECH_SOURCE,
            licenseName = "CC BY 4.0",
            licenseUrl = CC_BY_4_URL,
            attributionText = "\"Space Jazz\" Kevin MacLeod (incompetech.com) — Licensed under Creative Commons: By Attribution 4.0 License",
        ),
        Track(
            id = "harbor_pulse",
            title = "Harbor Pulse (Song 1)",
            artist = "Thomas Schuerger",
            genre = "Electronic",
            durationMs = 373_000L,
            artworkResId = R.drawable.cover_harbor_pulse,
            audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
            sourceName = SOUNDHELIX_SOURCE,
            licenseName = "Free Demo Audio",
            licenseUrl = "https://www.soundhelix.com/audio-examples",
            attributionText = "\"SoundHelix Song 1\" by Thomas Schuerger (soundhelix.com) — Free algorithmic demo audio",
        ),
    )

    private val byId: Map<String, Track> = tracks.associateBy { it.id }

    fun getAllTracks(): List<Track> = tracks

    fun getTrackById(id: String): Track? = byId[id]

    fun getGenres(): List<String> = tracks.map { it.genre }.distinct()

    fun searchTracks(query: String): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return tracks
        return tracks.filter { track ->
            track.title.contains(trimmed, ignoreCase = true) ||
                track.artist.contains(trimmed, ignoreCase = true) ||
                track.genre.contains(trimmed, ignoreCase = true)
        }
    }
}
