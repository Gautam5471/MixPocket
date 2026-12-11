package com.loopharbor.music.data.local

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.loopharbor.music.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

object LocalAudioImporter {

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

    fun resolveSupportedExtension(displayName: String?, mimeType: String?): String? {
        val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.US)
        if (ext == "mp3" || ext == "m4a") return ext
        return when (mimeType?.lowercase(Locale.US)) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac" -> "m4a"
            else -> null
        }
    }

    suspend fun importFromUri(
        context: Context,
        ownerId: String,
        uri: Uri,
    ): Result<ImportedTrackEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)
            val displayName = queryDisplayName(context, uri)
            val ext = resolveSupportedExtension(displayName, mimeType)
                ?: throw IllegalArgumentException("Unsupported audio format. Please select an MP3 or M4A file.")

            val uuid = UUID.randomUUID().toString()
            val dir = File(context.filesDir, "imported_audio").apply { mkdirs() }
            val destFile = File(dir, "$uuid.$ext")

            resolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Unable to read selected audio file.")

            if (!destFile.exists() || destFile.length() == 0L) {
                destFile.delete()
                throw IllegalStateException("Selected audio file is empty.")
            }

            val retriever = MediaMetadataRetriever()
            var metaTitle: String? = null
            var metaArtist: String? = null
            var durationMs = 0L
            try {
                retriever.setDataSource(destFile.absolutePath)
                metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?: 0L
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            val fallbackTitle = displayName
                ?.substringBeforeLast('.')
                ?.trim()
                ?.ifEmpty { null }
                ?: "Imported Audio"

            val trackId = "local:$uuid"
            ImportedTrackEntity(
                id = trackId,
                ownerId = ownerId,
                title = metaTitle?.ifEmpty { null } ?: fallbackTitle,
                artist = metaArtist?.ifEmpty { null } ?: "Local Audio",
                durationMs = durationMs,
                filePath = destFile.absolutePath,
                mimeType = if (ext == "mp3") "audio/mpeg" else "audio/mp4",
                artworkResId = fallbackCovers[abs(trackId.hashCode()) % fallbackCovers.size],
            )
        }
    }

    fun deleteFile(filePath: String) {
        runCatching { File(filePath).delete() }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }
}
