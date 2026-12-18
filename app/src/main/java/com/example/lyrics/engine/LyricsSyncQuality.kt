package com.example.lyrics.engine

import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics

/**
 * How well a lyrics file can be followed, which decides how the lyrics page animates it.
 */
enum class LyricsSyncMode {
    /** Real per-word timings: the full Apple Fluid / Karaoke word animation. */
    WORD,

    /** Only line timings (or word timings that cannot be trusted): smooth line-by-line Static animation. */
    LINE,

    /** No usable timing at all: plain, still text with no animation. */
    NONE
}

/**
 * Pure Kotlin so it is unit-testable off-device.
 *
 * The provider flags ([SyncedLyrics.isTimeSynced], [SyncedLyrics.realWordSync]) say what the file CLAIMS. Real files lie:
 * placeholder stamps on every line, a block of lines sharing one stamp, word timings that are all identical.
 * These checks look at the timings themselves, so a file that cannot really be followed is never animated as if it could.
 */
object LyricsSyncQuality {

    fun modeOf(lyrics: SyncedLyrics): LyricsSyncMode {
        val sung = lyrics.lines.filter { it.kind != "break" && it.text.isNotBlank() }
        if (sung.isEmpty() || !lyrics.isTimeSynced || !lineTimingUsable(sung)) return LyricsSyncMode.NONE
        return if (lyrics.realWordSync && wordTimingUsable(sung)) LyricsSyncMode.WORD else LyricsSyncMode.LINE
    }

    /** Line starts must be spread out in time (not all stamped on the same instant) and cover a believable span. */
    internal fun lineTimingUsable(sung: List<SyncedLine>): Boolean {
        if (sung.size < 3) return sung.map { (it.t * 20f).toInt() }.distinct().size == sung.size
        // 50 ms buckets; translation pairs legitimately share a stamp, so up to ~55% duplicates are tolerated
        val distinct = sung.map { (it.t * 20f).toInt() }.distinct().size
        if (distinct * 100 < sung.size * 45) return false
        return sung.last().t - sung.first().t >= 3f
    }

    /** At least a third of the lines carry several words, and most of those have sane, ordered word timings. */
    internal fun wordTimingUsable(sung: List<SyncedLine>): Boolean {
        val multi = sung.filter { it.words.size > 1 }
        if (multi.isEmpty() || multi.size * 100 < sung.size * 35) return false
        val valid = multi.count { wordsOrdered(it) }
        return valid * 100 >= multi.size * 70
    }

    private fun wordsOrdered(line: SyncedLine): Boolean {
        val w = line.words
        if (w.first().t < line.t - 1f || w.last().e > line.e + 2f) return false
        if (w.last().t - w.first().t < 0.1f) return false          // every word on the same instant = fake timings
        for (i in w.indices) {
            if (w[i].e < w[i].t) return false
            if (i > 0 && w[i].t < w[i - 1].t - 0.02f) return false
        }
        return true
    }
}

/** The same lyrics with the per-word timings removed, for the Static (line-by-line) animation. */
fun SyncedLyrics.asLineLevel(): SyncedLyrics =
    copy(lines = lines.map { it.asLineLevel() }, hasWordSync = false, realWordSync = false)

fun SyncedLine.asLineLevel(): SyncedLine =
    copy(words = emptyList(), bg = bg?.map { it.asLineLevel() }, wordsEstimated = false)
