package com.example

import android.content.Context
import java.io.File

/**
 * Playback lifecycle lines (service, memory trim, restore) mirrored to disk so they survive process death. Crash, ANR and
 * exit-reason capture now lives in [com.example.diagnostics.Diagnostics]; this file only keeps the playback journal.
 */
object PlaybackEventLog {
    private const val MAX_BYTES = 64 * 1024

    /** Appends one line to `diagnostics/playback-events.txt`; the file is cut to its newest half past 64 KB. */
    @Synchronized
    fun append(context: Context, line: String) {
        val file = File(context.filesDir, "diagnostics/playback-events.txt").also { it.parentFile?.mkdirs() }
        if (file.length() > MAX_BYTES) file.writeText(file.readText().takeLast(MAX_BYTES / 2))
        file.appendText(line + "\n")
    }
}
