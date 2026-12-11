package com.loopharbor.music

import com.loopharbor.music.data.local.LocalAudioImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalAudioImporterTest {

    @Test
    fun supportsMp3AndM4aByExtensionOrMimeType() {
        assertEquals("mp3", LocalAudioImporter.resolveSupportedExtension("song.MP3", null))
        assertEquals("m4a", LocalAudioImporter.resolveSupportedExtension("voice_note.m4a", null))
        assertEquals("mp3", LocalAudioImporter.resolveSupportedExtension("document_123", "audio/mpeg"))
        assertEquals("m4a", LocalAudioImporter.resolveSupportedExtension("document_456", "audio/mp4"))
        assertEquals("m4a", LocalAudioImporter.resolveSupportedExtension("document_789", "audio/x-m4a"))
    }

    @Test
    fun rejectsUnsupportedAudioFormats() {
        assertNull(LocalAudioImporter.resolveSupportedExtension("video.mp4", "video/mp4"))
        assertNull(LocalAudioImporter.resolveSupportedExtension("notes.txt", "text/plain"))
    }
}
