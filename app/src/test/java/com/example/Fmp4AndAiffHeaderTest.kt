package com.example

import com.example.download.Fmp4IndexBuilder
import com.example.playback.dsd.AudioHeaderInspector
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

class Fmp4AndAiffHeaderTest {
    @Test fun extended80_decodes_44100() {
        val b = byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)
        assertEquals(44100.0, AudioHeaderInspector.decodeIeeeExtended80(b, 0), 0.0)
    }

    private fun box(type: String, body: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()

    @Test fun fmp4_total_samples_from_trun_default_duration() {
        val mdhd = ByteBuffer.allocate(24).putInt(0).putInt(0).putInt(0).putInt(44100).putInt(0).putInt(0).array()
        val tfhd = ByteBuffer.allocate(16).putInt(0x08).putInt(1).putInt(1024).putInt(0).array().copyOf(12)
        val trun = ByteBuffer.allocate(8).putInt(0).putInt(10).array() // 10 samples, tfhd default 1024
        val moov = box("moov", box("trak", box("mdia", box("mdhd", mdhd))))
        val moof = box("moof", box("traf", box("tfhd", tfhd) + box("trun", trun)))
        val f = File.createTempFile("tmp_fmp4", ".m4a").apply { deleteOnExit() }
        f.writeBytes(ByteArrayOutputStream().apply { write(moov); write(moof) }.toByteArray())
        assertEquals(10240L, Fmp4IndexBuilder.totalSamples(f, 44100))
    }
}
