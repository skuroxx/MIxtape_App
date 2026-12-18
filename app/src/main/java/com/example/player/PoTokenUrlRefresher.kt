package com.example.player

import okhttp3.Interceptor
import okhttp3.Response

/** Hook set by InnerTubeMusicApi: returns the URL with a freshly minted `pot=`, or null if unavailable. */
object PoTokenUrlRefresher {
    @Volatile var refresh: ((String) -> String?)? = null
}

/**
 * On HTTP 403 from googlevideo for a URL that carries `pot=`: invalidate the session, mint a fresh token,
 * swap it into the URL and retry exactly once. Never logs URLs or tokens.
 */
class PoTokenRetryInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 403) return response
        val url = request.url.toString()
        if (!url.contains("googlevideo.com") || !url.contains("pot=")) return response
        // Chunked reads swap the URL in place (ChunkedRangeDataSource); don't retry twice.
        if (ChunkedReads.isChunked(url)) return response
        val refreshed = runCatching { PoTokenUrlRefresher.refresh?.invoke(url) }.getOrNull() ?: return response
        response.close()
        return chain.proceed(request.newBuilder().url(refreshed).build())
    }
}
