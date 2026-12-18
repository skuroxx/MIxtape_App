package com.example.playback.dsd

/** Big/little-endian field readers shared by the DSD header parsers. */
internal object AudioHeaderInspector {
    fun leU16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    fun leU32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFFL) or
            ((b[o + 1].toLong() and 0xFFL) shl 8) or
            ((b[o + 2].toLong() and 0xFFL) shl 16) or
            ((b[o + 3].toLong() and 0xFFL) shl 24)

    fun leU64(b: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 7 downTo 0) {
            r = (r shl 8) or (b[o + i].toLong() and 0xFFL)
        }
        return r
    }

    fun beU16(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    fun beU32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFFL) shl 24) or
            ((b[o + 1].toLong() and 0xFFL) shl 16) or
            ((b[o + 2].toLong() and 0xFFL) shl 8) or
            (b[o + 3].toLong() and 0xFFL)

    fun beU64(b: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 0..7) {
            r = (r shl 8) or (b[o + i].toLong() and 0xFFL)
        }
        return r
    }

    /** AIFF COMM sample rate: big-endian IEEE 754 80-bit extended (explicit integer bit). */
    fun decodeIeeeExtended80(b: ByteArray, o: Int): Double {
        val exp = beU16(b, o) and 0x7FFF
        val mant = beU64(b, o + 2).toULong().toDouble()
        return if (exp == 0 && mant == 0.0) 0.0 else Math.scalb(mant, exp - 16383 - 63)
    }
}
