package com.example.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.example.audio.AudioQualityProfile
import com.example.data.innertube.InnerTubeRepository
import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One finished download. The audio file is the original stream, saved as is (no re-encoding). */
data class DownloadedTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val fileName: String,
    val sizeBytes: Long
) {
    fun toTrackItem() = TrackItem(
        videoId = videoId,
        title = title,
        artist = artist,
        album = album,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds
    )
}

/**
 * Saves songs for offline listening. Files live in the app's own Music folder
 * (Android/data/<app>/files/Music/Mixtape), so no storage permission is needed, and they are removed with the app.
 * A downloaded song is always played from its file (see PulsePlayerController), with no network.
 */
object TrackDownloads {
    private const val INDEX_FILE = "downloads_index.json"
    private const val CHUNK = 1024L * 1024L

    private val _downloads = MutableStateFlow<Map<String, DownloadedTrack>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadedTrack>> = _downloads.asStateFlow()

    /** videoId -> progress 0..1 while downloading (-1f = size unknown yet). */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    @Volatile private var loaded = false
    private const val MIN_FREE_BYTES_MARGIN = 8L * 1024L * 1024L

    /** Atomically marks [videoId] as downloading; false if another download of it is already running. */
    private fun claim(videoId: String): Boolean {
        // one atomic compare-and-set loop: a plain read-then-write here could overwrite a concurrent progress update or a
        // removal from another download thread and leave a finished track stuck as "downloading"
        var claimed = false
        _progress.update { cur ->
            claimed = !cur.containsKey(videoId)
            if (claimed) cur + (videoId to -1f) else cur
        }
        return claimed
    }

    private val http by lazy {
        com.example.net.NetworkResilience.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun dir(context: Context): File {
        val base = context.applicationContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?: File(context.applicationContext.filesDir, "Music")
        return File(base, "Mixtape").also { it.mkdirs() }
    }

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        appContextOrNull = app
        val index = File(app.filesDir, INDEX_FILE)
        val map = LinkedHashMap<String, DownloadedTrack>()
        runCatching {
            if (index.exists()) {
                val arr = JSONArray(index.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val entry = DownloadedTrack(
                        videoId = o.getString("videoId"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        album = o.optString("album"),
                        thumbnailUrl = o.optString("thumbnailUrl"),
                        durationSeconds = o.optInt("durationSeconds"),
                        fileName = o.getString("fileName"),
                        sizeBytes = o.optLong("sizeBytes")
                    )
                    // forget entries whose file was deleted by hand
                    if (File(dir(app), entry.fileName).exists()) map[entry.videoId] = entry
                }
            }
        }
        _downloads.value = map
        // A download killed with the app (swipe away, crash, low memory) leaves its half-written ".part" file behind
        // and nothing ever removed it. Nothing is downloading yet at this point, so every ".part" is garbage.
        runCatching { dir(app).listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() } }
    }

    @Synchronized
    private fun persist(context: Context) {
        val arr = JSONArray()
        _downloads.value.values.forEach { d ->
            arr.put(JSONObject().apply {
                put("videoId", d.videoId); put("title", d.title); put("artist", d.artist)
                put("album", d.album); put("thumbnailUrl", d.thumbnailUrl)
                put("durationSeconds", d.durationSeconds); put("fileName", d.fileName); put("sizeBytes", d.sizeBytes)
            })
        }
        runCatching {
            val dir = context.applicationContext.filesDir
            val tmp = File.createTempFile("$INDEX_FILE.", ".tmp", dir)
            try {
                tmp.writeText(arr.toString())
                val dst = File(dir, INDEX_FILE)
                if (!tmp.renameTo(dst)) {
                    dst.delete()
                    if (!tmp.renameTo(dst)) tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
    }

    private fun requireFreeSpace(context: Context, bytesNeeded: Long) {
        if (bytesNeeded <= 0L || bytesNeeded == Long.MAX_VALUE) return
        if (dir(context).usableSpace < bytesNeeded + MIN_FREE_BYTES_MARGIN) {
            throw IOException("Not enough storage space to save this song")
        }
    }

    fun fileFor(videoId: String): File? {
        val entry = _downloads.value[videoId] ?: return null
        val ctx = appContextOrNull ?: return null
        return File(dir(ctx), entry.fileName).takeIf { it.exists() && it.length() > 0 }
    }

    @Volatile private var appContextOrNull: Context? = null

    fun isDownloaded(videoId: String) = _downloads.value.containsKey(videoId)

    fun remove(context: Context, videoId: String) {
        ensureLoaded(context)
        _downloads.value[videoId]?.let { File(dir(context), it.fileName).delete() }
        _downloads.update { it - videoId }
        persist(context)
    }

    /**
     * Rewrites the title, artist and album tags of a finished download in place and updates its library entry. Cover art is
     * re-embedded from the saved thumbnail. False (nothing changed) when the song is not downloaded or the file could not be
     * tagged. The optional export copy in the Settings folder is not rewritten.
     */
    suspend fun editTags(context: Context, videoId: String, title: String, artist: String, album: String): Boolean =
        withContext(Dispatchers.IO) {
            ensureLoaded(context)
            val app = context.applicationContext
            val entry = _downloads.value[videoId] ?: return@withContext false
            val t = title.trim()
            val a = artist.trim()
            val al = album.trim()
            if (t.isEmpty()) return@withContext false
            val file = File(dir(app), entry.fileName)
            if (!AudioTagWriter(http).embedMetadata(file, t, a, al.ifEmpty { null }, entry.thumbnailUrl.ifBlank { null })) {
                return@withContext false
            }
            _downloads.update { it + (videoId to entry.copy(title = t, artist = a, album = al, sizeBytes = file.length())) }
            persist(app)
            true
        }

    /** Lossless container swap (WebM Opus -> .opus, FLAC-in-MP4 -> .flac). Returns [src] untouched when it doesn't apply. */
    private fun remuxed(src: File): File {
        val (from, to) = when {
            src.name.endsWith(".webm.part") -> ".webm.part" to ".opus.part"
            src.name.endsWith(".m4a.part") && Mp4FlacRemuxer.isMp4Flac(src) -> ".m4a.part" to ".flac.part"
            else -> return src
        }
        val out = File(src.path.removeSuffix(from) + to)
        val ok = if (to == ".opus.part") WebmOpusRemuxer.remux(src, out) else Mp4FlacRemuxer.remux(src, out)
        return if (ok) out.also { src.delete() } else src
    }

    private const val SAF_PREFS = "download_saf"

    fun setSafTree(context: Context, treeUri: Uri?) {
        context.getSharedPreferences(SAF_PREFS, Context.MODE_PRIVATE).edit().putString("tree", treeUri?.toString()).apply()
    }

    fun safTree(context: Context): String? = context.getSharedPreferences(SAF_PREFS, Context.MODE_PRIVATE).getString("tree", null)

    /** Optional export copy into the folder picked in Settings; playback keeps using the private file. */
    private fun copyToSafTree(context: Context, file: File) = runCatching {
        val tree = SafTreeFiles.parseTreeUri(safTree(context)) ?: return@runCatching
        if (!SafTreeFiles.hasPersistedAccess(context, tree.toString())) return@runCatching
        val mime = when (file.extension) { "opus" -> "audio/ogg"; "flac" -> "audio/flac"; "webm" -> "audio/webm"; else -> "audio/mp4" }
        val uri = SafTreeFiles.createFile(context, tree, listOf("Mixtape"), file.name, mime) ?: return@runCatching
        SafTreeFiles.openWriteStream(context, uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /** Downloads [track]. Resolves a fresh stream with the quality chosen in Settings, then saves it in 1 MB ranges. */
    suspend fun download(context: Context, repository: InnerTubeRepository, track: TrackItem): Result<DownloadedTrack> =
        downloadResolvedStream(context, track) {
            val chosen = com.example.player.runCatchingCancellable {
                AudioQualityProfile.fromId(
                    com.example.data.local.PreferencesRepository(context.applicationContext).userSettings.first().downloadQuality
                )
            }.getOrDefault(AudioQualityProfile.HIGH)
            val metered = (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)
                ?.isActiveNetworkMetered == true
            val profile = if (chosen != AudioQualityProfile.AUTO) chosen
                else if (metered) AudioQualityProfile.BALANCED else AudioQualityProfile.HIGH
            repository.resolveAudioStream(
                videoId = track.videoId,
                profile = profile,
                forceRefresh = true,
                trackTitle = track.title,
                trackArtist = track.artist,
                trackDurationSec = track.durationSeconds,
                allowJioSaavn = true,
                preferJioSaavn = profile == AudioQualityProfile.HIGH
            ).getOrThrow()
        }

    internal suspend fun downloadResolvedStream(
        context: Context,
        track: TrackItem,
        resolveStream: suspend () -> com.example.data.innertube.ResolvedAudioStream
    ): Result<DownloadedTrack> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            appContextOrNull = app
            ensureLoaded(app)
            _downloads.value[track.videoId]?.let { return@withContext Result.success(it) }
            if (!claim(track.videoId)) return@withContext Result.failure(IOException("Already downloading"))
            var target: File? = null
            try {
                val stream = resolveStream()

                val url = stream.mediaStreamUrl
                val saveable = (stream.transportLabel == "DIRECT" || stream.transportLabel == "DASH") && url.startsWith("http")
                if (!saveable) throw IOException("This song's stream type can't be saved offline")

                val mime = stream.candidate.mimeType.lowercase()
                val ext = when {
                    mime.contains("webm") -> "webm"
                    mime.contains("mp4") || mime.contains("aac") -> "m4a"
                    else -> "audio"
                }
                val safeName = (track.artist.take(40) + " - " + track.title.take(60))
                    .replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim()
                val fileName = "$safeName [${track.videoId}].$ext"
                val tmp = File(dir(app), "$fileName.part").also { target = it }

                FileOutputStream(tmp).use { out ->
                    var offset = 0L
                    var total = -1L
                    while (total < 0 || offset < total) {
                        ensureActive() // cancellation is honoured between chunks
                        val end = offset + CHUNK - 1
                        val req = Request.Builder().url(url).apply {
                            stream.headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) header(k, v) }
                            header("Range", "bytes=$offset-$end")
                        }.build()
                        http.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
                            val body = resp.body ?: throw IOException("Empty response")
                            val range = resp.header("Content-Range")
                            if (resp.code == 200) {
                                // server ignored the range: it is sending the whole file
                                total = body.contentLength()
                                requireFreeSpace(app, total)
                                var written = 0L
                                body.byteStream().use { input ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n); written += n
                                        if (total > 0) _progress.update { it + (track.videoId to written.toFloat() / total) }
                                    }
                                }
                                offset = written; total = written
                            } else {
                                if (total < 0) {
                                    total = range?.substringAfter('/')?.toLongOrNull() ?: Long.MAX_VALUE
                                    requireFreeSpace(app, total)
                                }
                                val declaredLen = body.contentLength()
                                val maxChunkBytes = CHUNK * 4
                                if (declaredLen > maxChunkBytes) {
                                    throw IOException("Oversized chunk response ($declaredLen bytes)")
                                }
                                var chunkBytes = 0L
                                body.byteStream().use { input ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        chunkBytes += n
                                        if (chunkBytes > maxChunkBytes) {
                                            throw IOException("Oversized chunk response")
                                        }
                                        out.write(buf, 0, n)
                                    }
                                }
                                if (chunkBytes == 0L) throw IOException("Download stalled")
                                offset += chunkBytes
                                if (total != Long.MAX_VALUE) {
                                    _progress.update { it + (track.videoId to (offset.toFloat() / total).coerceIn(0f, 1f)) }
                                }
                                if (chunkBytes < CHUNK && (range == null || total == Long.MAX_VALUE)) total = offset
                            }
                        }
                    }
                    // Integrity: what is on disk must be exactly what was received, and what the server announced.
                    out.flush()
                    if (out.channel.size() != offset || (total != Long.MAX_VALUE && offset != total)) {
                        throw IOException("Download incomplete")
                    }
                }
                if (ext == "m4a" && Mp4EncryptionScanner.isEncrypted(tmp)) throw IOException("This stream is DRM-protected")
                val saved = remuxed(tmp).also { target = it }
                val savedName = saved.name.removeSuffix(".part")
                val finalFile = File(dir(app), savedName)
                if (finalFile.exists()) finalFile.delete()
                if (!saved.renameTo(finalFile)) throw IOException("Could not save the file")
                // Best-effort: embedMetadata leaves the audio untouched on any failure.
                AudioTagWriter(http).embedMetadata(finalFile, track.title, track.artist, track.album, track.thumbnailUrl)
                copyToSafTree(app, finalFile)

                val entry = DownloadedTrack(
                    videoId = track.videoId, title = track.title, artist = track.artist, album = track.album,
                    thumbnailUrl = track.thumbnailUrl, durationSeconds = track.durationSeconds,
                    fileName = savedName, sizeBytes = finalFile.length()
                )
                _downloads.update { it + (track.videoId to entry) }
                persist(app)
                Result.success(entry)
            } catch (t: Throwable) {
                target?.delete() // never leave a partial file that could be mistaken for a finished download
                if (t is kotlinx.coroutines.CancellationException) throw t // do not swallow cancellation
                Result.failure(t)
            } finally {
                _progress.update { it - track.videoId }
            }
        }
}
