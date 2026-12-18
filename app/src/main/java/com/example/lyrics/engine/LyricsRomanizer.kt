package com.example.lyrics.engine

import android.icu.text.Transliterator
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import java.util.Collections

/**
 * Settings > Lyrics > Romanization: shows Hindi, Japanese, Korean, Chinese, Cyrillic, Arabic... lyrics in Latin letters.
 * Uses the platform's ICU transliterator on API 29+ (no network, no extra library); text that is already Latin or on
 * older Android releases without platform ICU Transliterator is left unchanged.
 */
object LyricsRomanizer {
    private const val MAX_CACHE_ENTRIES = 1024

    private val cache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    @RequiresApi(Build.VERSION_CODES.Q)
    private object Api29 {
        val transliterator: Transliterator? by lazy {
            runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull()
        }

        fun available(): Boolean = transliterator != null

        fun transliterate(text: String): String {
            val t = transliterator ?: return text
            return runCatching { t.transliterate(text) }.getOrDefault(text)
        }
    }

    fun romanize(text: String): String {
        if (text.isBlank() || text.all { it.code < 0x250 }) return text
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return text
        if (!Api29.available()) return text
        cache[text]?.let { return it }
        val result = Api29.transliterate(text)
        cache[text] = result
        return result
    }

    fun apply(lyrics: SyncedLyrics): SyncedLyrics {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !Api29.available()) return lyrics
        fun word(w: SyncedWord) = w.copy(text = romanize(w.text))
        fun line(l: SyncedLine): SyncedLine = l.copy(
            text = romanize(l.text),
            words = l.words.map(::word),
            bg = l.bg?.map(::line)
        )
        return lyrics.copy(lines = lyrics.lines.map(::line))
    }
}
