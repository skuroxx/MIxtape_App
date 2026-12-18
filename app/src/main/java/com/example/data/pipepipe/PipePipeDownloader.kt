package com.example.data.pipepipe

import com.example.net.NetworkResilience
import dev.maxrave.pipepipe.extractor.downloader.CancellableCall
import dev.maxrave.pipepipe.extractor.downloader.Downloader
import dev.maxrave.pipepipe.extractor.downloader.Request
import dev.maxrave.pipepipe.extractor.downloader.Response
import dev.maxrave.pipepipe.extractor.exceptions.ReCaptchaException
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale

/**
 * OkHttp-backed [Downloader] for PipePipeExtractor. Ported from SimpMusic's `NewPipeDownloaderImpl`
 * (core/service/kotlinYtmusicScraper): same 429 -> ReCaptchaException mapping, same multi-value header
 * handling, same default desktop-web User-Agent. The only difference is the HTTP client, which is Mixtape's
 * shared [NetworkResilience] stack (DNS fallback + retries) instead of SimpMusic's `applyAppNetwork()`.
 */
internal class PipePipeDownloader(
    // Short on purpose: ModuleManager gives a whole module 25 s, and PipePipe may make several requests.
    private val client: OkHttpClient = NetworkResilience.apiClient(callTimeoutSec = 12)
) : Downloader() {

    // The extraction in progress on THIS thread (PipePipe's blocking StreamInfo.getInfo issues its calls from the caller's
    // thread), so its calls can be aborted when the coroutine that started it is cancelled. Null = not cancellable.
    private val currentScope = ThreadLocal<PipePipeCallScope?>()

    /** Runs [block] with every call it makes registered in [scope]. */
    fun <T> withScope(scope: PipePipeCallScope?, block: () -> T): T {
        val previous = currentScope.get()
        currentScope.set(scope)
        try {
            return block()
        } finally {
            currentScope.set(previous)
        }
    }

    private fun clientFor(request: Request): OkHttpClient =
        if (request.followRedirects()) client else client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val scope = currentScope.get()
        val call = clientFor(request).newCall(buildOkHttpRequest(request))
        scope?.register(call)
        try {
            call.execute().use { response ->
                if (response.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                return response.toPipePipeResponse()
            }
        } finally {
            scope?.unregister(call)
        }
    }

    @Throws(IOException::class, ReCaptchaException::class)
    override fun executeAsync(request: Request, callback: AsyncCallback?): CancellableCall {
        val scope = currentScope.get()
        val call = clientFor(request).newCall(buildOkHttpRequest(request))
        val cancellable = CancellableCall(call)
        scope?.register(call)
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                scope?.unregister(call)
                cancellable.setFinished()
                callback?.onError(e)
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    try {
                        if (it.code == 429) {
                            callback?.onError(ReCaptchaException("reCaptcha Challenge requested", request.url()))
                            return
                        }
                        callback?.onSuccess(it.toPipePipeResponse())
                    } catch (e: Exception) {
                        callback?.onError(e)
                    } finally {
                        scope?.unregister(call)
                        cancellable.setFinished()
                    }
                }
            }
        })
        return cancellable
    }

    private fun okhttp3.Response.toPipePipeResponse(): Response {
        val rawBytes = body?.bytes() ?: ByteArray(0)
        return Response(code, message, headers.toMultimap(), rawBytes.toString(Charsets.UTF_8), rawBytes, request.url.toString())
    }

    private fun buildOkHttpRequest(request: Request): okhttp3.Request {
        val builder = okhttp3.Request.Builder()
            .method(request.httpMethod(), requestBodyBytes(request.httpMethod(), request.dataToSend())?.toRequestBody())
            .url(request.url())
            .addHeader("User-Agent", USER_AGENT_WEB)
        request.headers().forEach { (name, values) ->
            if (values.size > 1) {
                builder.removeHeader(name)
                values.forEach { builder.addHeader(name, it) }
            } else if (values.size == 1) {
                builder.header(name, values[0])
            }
        }
        return builder.build()
    }

    private companion object {
        // Same value as YouTubeClient.USER_AGENT_WEB (private there), which SimpMusic's downloader also sends.
        const val USER_AGENT_WEB =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/74.0.3729.157 Safari/537.36"
    }
}

/**
 * Body bytes to send for [method], or null for "no body". OkHttp throws IllegalArgumentException for a POST/PUT/PATCH
 * without a body and for a GET/HEAD with one, while PipePipe's `Request.post(url, @Nullable data)` allows a null body.
 */
internal fun requestBodyBytes(method: String, data: ByteArray?): ByteArray? =
    when (method.uppercase(Locale.ROOT)) {
        "GET", "HEAD" -> null
        "POST", "PUT", "PATCH", "PROPPATCH", "REPORT" -> data ?: ByteArray(0)
        else -> data
    }
