package com.example.audio.autoeq

import android.content.Context
import com.example.net.NetworkResilience
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches AutoEq's catalogue and profiles straight from the project's GitHub repository, so they are always the
 * latest published results.
 *
 *  - The catalogue (`results/INDEX.md`, ~850 KB) is downloaded once, kept in the app cache for a week and used as a
 *    fallback whenever GitHub cannot be reached.
 *  - A profile (`ParametricEQ.txt`, ~1 KB) is fetched when chosen; the chosen profile is then stored in the app's
 *    settings, so it keeps working offline.
 *
 * Everything is restricted to https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/ (also after
 * redirects) and size-capped, because the content is untrusted text from the network.
 */
object AutoEqRepository {
    private const val INDEX_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val INDEX_MAX_BYTES = 8L shl 20
    private const val PROFILE_MAX_BYTES = 64L shl 10
    private const val MEASUREMENT_MAX_BYTES = 512L shl 10
    private const val ALLOWED_HOST = "raw.githubusercontent.com"

    private val lock = Mutex()
    @Volatile private var memory: AutoEqIndex? = null

    private val client: OkHttpClient by lazy {
        NetworkResilience.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** The catalogue: memory, else a fresh disk copy, else the network (with a stale disk copy as the last resort). */
    suspend fun index(context: Context, forceRefresh: Boolean = false): AutoEqIndex = lock.withLock {
        withContext(Dispatchers.IO) {
            memory?.takeIf { !forceRefresh }?.let { return@withContext it }
            val file = File(File(context.cacheDir, "autoeq").apply { mkdirs() }, "INDEX.md")
            val fresh = file.isFile && System.currentTimeMillis() - file.lastModified() < INDEX_TTL_MS
            if (!forceRefresh && fresh) {
                parseCached(file)?.let { memory = it; return@withContext it }
            }
            try {
                val text = download(AutoEqIndex.INDEX_URL, INDEX_MAX_BYTES)
                val parsed = AutoEqIndex.parse(text)
                if (parsed.size() == 0) throw IOException("the AutoEq list was empty")
                writeAtomically(file, text)
                memory = parsed
                parsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val stale = if (file.isFile) parseCached(file) else null
                if (stale != null) { memory = stale; stale } else throw e
            }
        }
    }

    /** Downloads and parses one entry's `ParametricEQ.txt`. */
    suspend fun fetchProfile(entry: AutoEqIndex.Entry): AutoEqParser.Result = withContext(Dispatchers.IO) {
        AutoEqParser.parse(download(entry.profileUrl(), PROFILE_MAX_BYTES), entry.label())
    }

    /**
     * The measurement (headphone response + target) behind a catalogue entry, for the response graph. Cached on disk;
     * null if it cannot be loaded (the graph then simply shows the applied filters on their own).
     */
    suspend fun fetchMeasurement(context: Context, path: String): AutoEqCsv.Measurement? = withContext(Dispatchers.IO) {
        val url = AutoEqIndex.measurementUrl(path) ?: return@withContext null
        val dir = File(File(context.cacheDir, "autoeq"), "csv").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val file = File(dir, "$key.csv")
        if (file.isFile) {
            runCatching { AutoEqCsv.parse(file.readText(Charsets.UTF_8)) }.getOrNull()?.let { return@withContext it }
        }
        try {
            val text = download(url, MEASUREMENT_MAX_BYTES)
            val parsed = AutoEqCsv.parse(text)
            if (parsed != null) writeAtomically(file, text)
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun parseCached(file: File): AutoEqIndex? =
        runCatching { AutoEqIndex.parse(file.readText(Charsets.UTF_8)) }.getOrNull()?.takeIf { it.size() > 0 }

    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun download(url: String, maxBytes: Long): String {
        require(url.startsWith(AutoEqIndex.RESULTS_BASE)) { "unexpected AutoEq URL" }
        val request = Request.Builder().url(url).header("User-Agent", "Mixtape-AutoEq").build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            if (resp.request.url.host != ALLOWED_HOST) throw IOException("redirected away from GitHub")
            val body = resp.body ?: throw IOException("empty response")
            if (body.contentLength() > maxBytes) throw IOException("response too large")
            val source = body.source()
            source.request(maxBytes + 1)
            if (source.buffer.size > maxBytes) throw IOException("response too large")
            return source.readUtf8()
        }
    }
}
