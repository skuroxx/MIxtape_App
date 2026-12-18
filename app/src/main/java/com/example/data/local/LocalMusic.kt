package com.example.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings > Library > "Include local audio files": songs stored on the phone, read from MediaStore. They become
 * ordinary tracks with a `local:<id>` id that the player opens straight from the content URI (no streaming).
 */
object LocalMusic {
    const val ID_PREFIX = "local:"
    /** A file opened from a file manager / "Open with Mixtape": the id carries the (encoded) content URI itself. */
    const val URI_PREFIX = "localuri:"
    const val PLAYLIST_ID = "local-songs"

    fun isLocal(videoId: String) = videoId.startsWith(ID_PREFIX) || videoId.startsWith(URI_PREFIX)

    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredPermission()) == PackageManager.PERMISSION_GRANTED

    /** content:// URI of a local track, or null for any other id. */
    fun uriFor(videoId: String): Uri? {
        if (videoId.startsWith(URI_PREFIX)) return runCatching { Uri.parse(Uri.decode(videoId.removePrefix(URI_PREFIX))) }.getOrNull()
        if (!videoId.startsWith(ID_PREFIX)) return null
        val id = videoId.removePrefix(ID_PREFIX).toLongOrNull() ?: return null
        return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    }

    /** Builds a track from a file handed to the app (ACTION_VIEW): name + tags + duration from the file itself. */
    suspend fun trackFromUri(context: Context, uri: Uri): TrackItem = withContext(Dispatchers.IO) {
        var name = uri.lastPathSegment ?: "Audio file"
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
            }
        }
        var title = name.substringBeforeLast('.')
        var artist = ""
        var album = ""
        var durationSec = 0
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { durationSec = (it / 1000L).toInt() }
            } finally {
                r.release()
            }
        }
        TrackItem(
            videoId = URI_PREFIX + Uri.encode(uri.toString()),
            title = title,
            artist = artist.ifBlank { "Unknown artist" },
            album = album,
            thumbnailUrl = "",
            durationSeconds = durationSec
        )
    }

    suspend fun scan(context: Context): List<TrackItem> = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext emptyList()
        val out = ArrayList<TrackItem>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION
            )
            // IS_MUSIC misses some lossless rips that were never tagged as "music": also take them by MIME type
            val lossless = "'audio/flac','audio/x-flac','audio/wav','audio/x-wav','audio/alac','audio/x-alac','audio/x-aiff','audio/aiff'"
            val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.MIME_TYPE} IN ($lossless)) " +
                "AND ${MediaStore.Audio.Media.DURATION} >= 30000"
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val artist = c.getString(iArtist).orEmpty().let { if (it == "<unknown>") "" else it }
                    out += TrackItem(
                        videoId = ID_PREFIX + c.getLong(iId),
                        title = c.getString(iTitle).orEmpty().ifBlank { "Unknown" },
                        artist = artist.ifBlank { "Unknown artist" },
                        album = c.getString(iAlbum).orEmpty(),
                        thumbnailUrl = "content://media/external/audio/albumart/${c.getLong(iAlbumId)}",
                        durationSeconds = (c.getLong(iDur) / 1000L).toInt()
                    )
                }
            }
        }
        out
    }
}
