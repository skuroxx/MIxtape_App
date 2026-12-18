package com.example.lyrics.engine

import com.example.lyrics.model.SyncedWord

/**
 * Which syllables belong to one sung word. Shared by the engine (so a whole word moves as one unit) and the
 * renderer (so a word never wraps in the middle), exactly like the web's `_fillWords`.
 *
 * A syllable glues to the previous one when it has `sp = false`, unless either side is a script written without
 * spaces (CJK, Thai, Khmer) where every glyph may wrap on its own.
 */
object WordGroups {

    /** Scripts written without spaces: never glued into one unbreakable group. */
    fun isNoSpaceScript(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3040..0x30FF ||
            c in 0x3400..0x9FFF ||
            c in 0xAC00..0xD7AF ||
            c in 0x0E00..0x0EFF ||
            c in 0x1780..0x17FF
    }

    fun glued(prev: SyncedWord?, w: SyncedWord): Boolean =
        prev != null && !w.sp &&
            prev.text.isNotEmpty() && w.text.isNotEmpty() &&
            !isNoSpaceScript(prev.text.last()) && !isNoSpaceScript(w.text.first())

    /** Indices of [words] grouped into sung words, in order. */
    fun groups(words: List<SyncedWord>): List<List<Int>> {
        val out = ArrayList<MutableList<Int>>()
        words.forEachIndexed { i, w ->
            val prev = if (i > 0) words[i - 1] else null
            if (!glued(prev, w) || out.isEmpty()) out.add(mutableListOf(i)) else out.last().add(i)
        }
        return out
    }
}
