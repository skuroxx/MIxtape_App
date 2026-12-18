package com.example.lyrics.engine

import com.example.lyrics.model.SyncedLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Settings > Lyrics > Translations: translates the lyrics into the phone's language and the player shows each
 * translated line under the original. Uses Google Translate's keyless web endpoint; results are cached per song, and
 * a failure (offline, rate limit, odd response) simply means no translation line is shown.
 */
object LyricsTranslator {
    private val cache = ConcurrentHashMap<String, List<String>>()
    private val client: OkHttpClient by lazy {
        com.example.net.NetworkResilience.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** One translated string per entry of `lyrics.lines` ("" for breaks / untranslatable lines), or null. */
    suspend fun translate(cacheKey: String, lyrics: SyncedLyrics, targetLang: String): List<String>? {
        val key = "$cacheKey|$targetLang"
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val texts = lyrics.lines.map { if (it.kind == "break") "" else it.text.trim() }
                val sendIdx = texts.indices.filter { texts[it].isNotBlank() }
                if (sendIdx.isEmpty()) return@runCatching null
                val out = MutableList(texts.size) { "" }
                // chunks keep each request small; lines are joined with \n and the answer is split back the same way
                for (chunk in sendIdx.chunked(45)) {
                    val joined = chunk.joinToString("\n") { texts[it].replace('\n', ' ') }
                    val translated = requestTranslation(joined, targetLang) ?: return@runCatching null
                    val parts = translated.split('\n')
                    if (parts.size != chunk.size) return@runCatching null
                    chunk.forEachIndexed { n, lineIdx ->
                        val tr = parts[n].trim()
                        // identical to the original = already in the target language, nothing to show
                        out[lineIdx] = if (tr.equals(texts[lineIdx], ignoreCase = true)) "" else tr
                    }
                }
                if (out.all { it.isBlank() }) null else out.toList().also { cache[key] = it }
            }.getOrNull()
        }
    }

    private fun requestTranslation(text: String, targetLang: String): String? {
        val body = FormBody.Builder().add("q", text).build()
        val request = Request.Builder()
            .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .post(body)
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string() ?: return null
            val segments = JSONArray(raw).optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until segments.length()) {
                sb.append(segments.optJSONArray(i)?.optString(0).orEmpty())
            }
            return sb.toString()
        }
    }
}
