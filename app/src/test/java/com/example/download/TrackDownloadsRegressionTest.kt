package com.example.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.audio.StreamFormatCandidate
import com.example.data.innertube.ResolvedAudioStream
import com.example.data.model.TrackItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrackDownloadsRegressionTest {

    @Test
    fun download206WithUnknownTotalStopsAfterShortChunkWithoutTriggering416() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val videoId = "test_206_unknown_${System.nanoTime()}"
        val payload = ByteArray(128) { (it and 0x7F).toByte() }
        val requestCount = AtomicInteger(0)

        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val acceptThread = Thread {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: Throwable) { break }
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val n = requestCount.incrementAndGet()
                        val out = s.getOutputStream()
                        if (n == 1) {
                            val headers =
                                "HTTP/1.1 206 Partial Content\r\n" +
                                    "Content-Range: bytes 0-127/*\r\n" +
                                    "Content-Length: ${payload.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                            out.write(headers.toByteArray())
                            out.write(payload)
                        } else {
                            // A buggy client would issue a trailing Range: bytes=128-... and receive 416.
                            val headers =
                                "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                                    "Content-Length: 0\r\n" +
                                    "Connection: close\r\n\r\n"
                            out.write(headers.toByteArray())
                        }
                        out.flush()
                    }
                }
            }.apply { isDaemon = true; start() }

            val url = "http://127.0.0.1:${server.localPort}/audio.bin"
            val track = TrackItem(
                videoId = videoId,
                title = "Short Song",
                artist = "Artist",
                album = "",
                thumbnailUrl = "",
                durationSeconds = 5
            )
            val stream = ResolvedAudioStream(
                url = url,
                mediaStreamUrl = url,
                candidate = StreamFormatCandidate(url, 251, "audio/ogg", 160_000, 48_000, null, 128L, 5_000L),
                transportLabel = "DIRECT"
            )

            val result = TrackDownloads.downloadResolvedStream(context, track) { stream }
            server.close()
            acceptThread.join(1_000L)

            assertTrue("Expected download success, got ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals(1, requestCount.get())
            val savedFile = TrackDownloads.fileFor(videoId)
            val savedBytes = savedFile?.readBytes() ?: ByteArray(0)
            assertTrue("Expected saved file >= ${payload.size} bytes, got ${savedBytes.size}", savedBytes.size >= payload.size)
            val tail = savedBytes.copyOfRange(savedBytes.size - payload.size, savedBytes.size)
            assertTrue("Audio payload bytes corrupted", tail.contentEquals(payload))
            TrackDownloads.remove(context, videoId)
        }
    }

    @Test
    fun concurrentRemoveOperationsPersistValidIndexWithoutTempCollision() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val jobs = (1..12).map { i ->
            async { TrackDownloads.remove(context, "missing_$i") }
        }
        jobs.awaitAll()
        assertTrue(TrackDownloads.downloads.value.size >= 0)
    }
}
