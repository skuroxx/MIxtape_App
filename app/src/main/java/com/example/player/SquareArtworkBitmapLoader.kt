package com.example.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Artwork for the media notification, lock screen and Bluetooth / car displays.
 *
 * Media3's default loader hands over the image as it is. A 16:9 video thumbnail then shows squeezed or off-centre in
 * the square notification slot. This loader centre-crops every cover to a square (and caps it at 800 px), so the
 * notification, the lock screen and the app all show the same, properly aligned picture. Decoded covers are cached so
 * the notification does not re-download the picture each time it refreshes.
 */
@OptIn(UnstableApi::class)
class SquareArtworkBitmapLoader(context: Context) : BitmapLoader {

    private val appContext = context.applicationContext

    private val executor: ListeningExecutorService =
        MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2))
    // sized in bytes (an 800 px cover is ~2.5 MB), not entries, so the cache cannot grow past CACHE_BYTES
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val inflight = java.util.concurrent.ConcurrentHashMap<String, ListenableFuture<Bitmap>>()
    private val client: OkHttpClient = com.example.net.NetworkResilience.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    /** Drops every cached cover (memory pressure / service end). The notification just re-decodes the current one. */
    fun trim() = cache.evictAll()

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable<Bitmap> { square(decode(data)) })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val key = uri.toString()
        cache.get(key)?.let { cached ->
            return com.google.common.util.concurrent.Futures.immediateFuture(cached)
        }
        inflight[key]?.let { existing ->
            if (!existing.isCancelled) return existing
        }
        val future = executor.submit(Callable<Bitmap> {
            try {
                cache.get(key)?.let { return@Callable it }
                if (uri.scheme == "content" || uri.scheme == "file") {
                    // cover of a song stored on this device
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readNBytesCapped() }
                        ?: throw java.io.IOException("Cover not readable")
                    return@Callable square(decode(bytes)).also { cache.put(key, it) }
                }
                val request = Request.Builder()
                    .url(key)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                val bytes = client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("Artwork HTTP ${resp.code}")
                    val body = resp.body ?: throw java.io.IOException("Empty artwork")
                    if (body.contentLength() > MAX_SOURCE_BYTES) throw java.io.IOException("Artwork too large")
                    body.byteStream().readNBytesCapped()
                }
                square(decode(bytes)).also { cache.put(key, it) }
            } finally {
                inflight.remove(key)
            }
        })
        inflight[key] = future
        return future
    }

    private fun decode(data: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val minDim = minOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (minDim > 0 && (minDim / (sampleSize * 2)) >= MAX_SIDE) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            ?: throw java.io.IOException("Undecodable artwork")
    }

    /** Centre-crop to a square and cap the size. */
    private fun square(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val cropped = if (side == src.width && side == src.height) {
            src
        } else {
            Bitmap.createBitmap(src, x, y, side, side).also { src.recycle() }
        }
        val sized = if (side > MAX_SIDE) {
            Bitmap.createScaledBitmap(cropped, MAX_SIDE, MAX_SIDE, true).also {
                if (it !== cropped) cropped.recycle()
            }
        } else {
            cropped
        }
        return sized
    }

    /** Reads at most [MAX_SOURCE_BYTES]: a huge / endless cover must not be pulled into memory before it is downscaled. */
    private fun java.io.InputStream.readNBytesCapped(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_SOURCE_BYTES) throw java.io.IOException("Artwork too large")
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_SOURCE_BYTES = 12 * 1024 * 1024
        const val MAX_SIDE = 800
        const val CACHE_BYTES = 8 * 1024 * 1024
    }
}
