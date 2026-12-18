package com.example.download

import java.io.File
import java.io.RandomAccessFile

/** Sums fMP4 fragment sample durations (trun/tfhd, trex fallback) into total samples at [sampleRate]. */
internal object Fmp4IndexBuilder {
    private val CONTAINERS = setOf("moov", "trak", "mdia", "mvex", "moof", "traf")

    private class State {
        var timescale = 0L
        var trexDuration = 0L
        var fragDuration = 0L
        var ticks = 0L
    }

    fun totalSamples(file: File, sampleRate: Long): Long = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val s = State()
            walk(raf, 0L, raf.length(), s)
            if (s.timescale > 0) s.ticks * sampleRate / s.timescale else 0L
        }
    }.getOrDefault(0L)

    private fun walk(raf: RandomAccessFile, start: Long, end: Long, s: State) {
        var pos = start
        val h = ByteArray(16)
        while (pos + 8 <= end) {
            raf.seek(pos)
            raf.readFully(h, 0, 8)
            var size = u32(h, 0)
            val type = String(h, 4, 4, Charsets.US_ASCII)
            var hdr = 8L
            if (size == 1L) {
                raf.readFully(h, 8, 8)
                size = (u32(h, 8) shl 32) or u32(h, 12)
                hdr = 16L
            } else if (size == 0L) size = end - pos
            if (size < hdr) return
            val body = pos + hdr
            val bodyEnd = minOf(pos + size, end)
            if (type in CONTAINERS) {
                if (type == "traf") s.fragDuration = s.trexDuration
                walk(raf, body, bodyEnd, s)
            } else if (type in setOf("mdhd", "trex", "tfhd", "trun")) {
                val b = ByteArray((bodyEnd - body).toInt())
                raf.seek(body)
                raf.readFully(b)
                leaf(type, b, s)
            }
            pos += size
        }
    }

    private fun leaf(type: String, b: ByteArray, s: State) {
        val flags = u32(b, 0).toInt() and 0xFFFFFF
        when (type) {
            "mdhd" -> s.timescale = u32(b, if (b[0].toInt() == 1) 20 else 12)
            "trex" -> s.trexDuration = u32(b, 12)
            "tfhd" -> {
                var o = 8
                if (flags and 1 != 0) o += 8
                if (flags and 2 != 0) o += 4
                if (flags and 8 != 0) s.fragDuration = u32(b, o)
            }
            "trun" -> {
                val count = u32(b, 4)
                var o = 8
                if (flags and 1 != 0) o += 4
                if (flags and 4 != 0) o += 4
                if (flags and 0x100 == 0) {
                    s.ticks += count * s.fragDuration
                } else {
                    val stride = 4 + (if (flags and 0x200 != 0) 4 else 0) +
                        (if (flags and 0x400 != 0) 4 else 0) + (if (flags and 0x800 != 0) 4 else 0)
                    for (i in 0 until count.toInt()) s.ticks += u32(b, o + i * stride)
                }
            }
        }
    }

    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
}
