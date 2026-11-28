package com.gamut.spot

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.gamut.core.database.DownloadEntity
import com.gamut.core.database.DownloadIndex
import com.gamut.core.model.Track
import com.gamut.core.network.isValidYoutubeVideoId
import com.gamut.feature.library.LOCAL_ISRC_PREFIX
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun linkedYoutubeVideoId(input: String): String? {
    val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return null
    if (uri.scheme !in listOf("http", "https") || uri.userInfo != null || uri.port != -1) return null
    val path = uri.path.orEmpty().trim('/').split('/')
    val id = when (uri.host?.lowercase()) {
        "youtu.be" -> path.singleOrNull()
        "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when {
            path == listOf("watch") -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            path.size == 2 && path[0] in listOf("shorts", "live", "embed") -> path[1]
            else -> null
        }
        else -> null
    }
    return id?.takeIf(::isValidYoutubeVideoId)
}

class SpotAudioImport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloads: DownloadIndex,
) {
    suspend fun mp3(uri: Uri): Track = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val directory = File(context.filesDir, "downloads").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val file = File(directory, "import-$id.mp3")
        var saved = false
        try {
            val source = resolver.openInputStream(uri) ?: error("Could not open the selected file.")
            source.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val length = input.read(buffer)
                        if (length < 0) break
                        output.write(buffer, 0, length)
                    }
                }
            }
            val reader = MediaMetadataRetriever()
            val track = try {
                reader.setDataSource(file.absolutePath)
                val type = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                require(type in listOf("audio/mpeg", "audio/mp3") && duration > 0) { "Choose a valid MP3 file." }
                Track(
                    isrc = "${LOCAL_ISRC_PREFIX}mp3-$id",
                    title = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                        ?: name?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Imported MP3",
                    artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                    album = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    durationMs = duration,
                )
            } finally {
                reader.release()
            }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                downloads.saveWithTrack(track, DownloadEntity(track.isrc, file.absolutePath, System.currentTimeMillis(), file.length()))
                saved = true
            }
            track
        } finally {
            if (!saved) file.delete()
        }
    }
}
