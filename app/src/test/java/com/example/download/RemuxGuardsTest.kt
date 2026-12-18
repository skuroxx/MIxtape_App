package com.example.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RemuxGuardsTest {
    private fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray {
        val size = 8 + payload.size
        return byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()) +
            type.toByteArray(Charsets.US_ASCII) + payload
    }

    @Test
    fun flagsProtectedMp4AndPassesClear() {
        val protectedFile = File.createTempFile("prot", ".m4a").apply { writeBytes(box("moov", box("senc"))) }
        val clearFile = File.createTempFile("clear", ".m4a").apply { writeBytes(box("moov", box("trak"))) }
        assertTrue(Mp4EncryptionScanner.isEncrypted(protectedFile))
        assertFalse(Mp4EncryptionScanner.isEncrypted(clearFile))
    }

    @Test
    fun remuxRejectsMissingInput() {
        assertFalse(WebmOpusRemuxer.remux(File("/nonexistent.webm"), File("/tmp/x.opus")))
    }
}
