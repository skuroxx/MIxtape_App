package com.example.lyrics.model

import androidx.compose.runtime.Immutable

/**
 * A single word/syllable within a synced lyric line.
 *
 * @param t  Start time in seconds
 * @param e  End time in seconds
 * @param text  The displayed text
 * @param sp  Whether this is the start of a new word group (true) or a continuation syllable (false)
 */
@Immutable
data class SyncedWord(
    val t: Float,
    val e: Float,
    val text: String,
    val sp: Boolean = true
)

/**
 * A synced lyric line, optionally containing word-level timings, background vocals, and agent info.
 */
@Immutable
data class SyncedLine(
    val t: Float,
    val e: Float,
    val text: String,
    val words: List<SyncedWord> = emptyList(),
    val bg: List<SyncedLine>? = null,
    val agent: Int = 0,
    val kind: String? = null, // "break" for instrumental breaks
    /** True when [words] were guessed by the normalizer from a line-level timestamp (never real word timings). */
    val wordsEstimated: Boolean = false
)

/**
 * Complete synced lyrics data for a track.
 */
@Immutable
data class SyncedLyrics(
    val lines: List<SyncedLine>,
    val source: String = "InnerTubeX",
    val hasDuet: Boolean = false,
    val hasWordSync: Boolean = false,
    /** True only when the provider supplied real per-word timings (not estimated by the normalizer). */
    val realWordSync: Boolean = false,
    /** False for plain, untimed text whose line timings are only evenly spread guesses. */
    val isTimeSynced: Boolean = true
) {
    companion object {
        val EMPTY = SyncedLyrics(emptyList())
    }
}
