package com.example.data.music.potoken

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.security.Redactor
import com.example.security.SafeLog
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** Runs the BotGuard VM and returns a session poToken bound to `visitorData`, or null. */
interface BotGuardVm {
    suspend fun mintSessionPoToken(
        challenge: BotGuardChallenge,
        interpreterJs: String,
        visitorData: String
    ): String?
}

/**
 * Off-screen WebView BotGuard runner (modelled after LastWave's po_token.html flow).
 *
 * Always executes on [Dispatchers.Main] with the application context. Cleanup
 * (stopLoading + removeJavascriptInterface + destroy) is guaranteed in `finally`.
 * Callers must serialize invocations (the generator's single-flight mutex does).
 */
class WebViewBotGuardVm(
    context: Context,
    private val httpClient: HttpClient,
    private val timeoutMs: Long = TIMEOUT_MS
) : BotGuardVm {

    private val appContext: Context = context.applicationContext

    private class Bridge {
        @Volatile var pending: CompletableDeferred<String> = CompletableDeferred()
        fun next(): CompletableDeferred<String> = CompletableDeferred<String>().also { pending = it }

        @JavascriptInterface fun onTokenGenerated(token: String) { pending.complete(token) }
        @JavascriptInterface fun onError(message: String) {
            pending.completeExceptionally(IllegalStateException(message.take(200)))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun mintSessionPoToken(
        challenge: BotGuardChallenge,
        interpreterJs: String,
        visitorData: String
    ): String? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            withTimeout(timeoutMs) {
                val bridge = Bridge()
                val loaded = CompletableDeferred<Unit>()
                val view = WebView(appContext).also { webView = it }
                view.settings.javaScriptEnabled = true
                view.settings.allowFileAccess = true
                view.settings.allowContentAccess = false
                view.addJavascriptInterface(bridge, BRIDGE_NAME)
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView?, url: String?) { loaded.complete(Unit) }
                }
                view.loadUrl(PAGE_URL)
                loaded.await()

                // 1) run the VM, get the BotGuard response
                val first = bridge.next()
                view.evaluateJavascript(
                    "window.runBotGuard(${q(interpreterJs)},${q(challenge.program)},${q(challenge.globalName)});", null
                )
                val botguardResponse = first.await()

                // 2) exchange it for an integrity token
                val integrityToken = generateIntegrityToken(botguardResponse) ?: return@withTimeout null

                // 3) mint the session poToken bound to the visitorData
                val second = bridge.next()
                view.evaluateJavascript("window.mintPoToken(${q(integrityToken)},${q(visitorData)});", null)
                second.await().takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "BotGuard WebView failed: ${Redactor.throwable(e)}")
            null
        } finally {
            webView?.let { v ->
                runCatching { v.stopLoading() }
                runCatching { v.removeJavascriptInterface(BRIDGE_NAME) }
                runCatching { v.destroy() }
            }
        }
    }

    private suspend fun generateIntegrityToken(botguardResponse: String): String? = withContext(Dispatchers.IO) {
        val body = JSONArray().put(REQUEST_KEY).put(botguardResponse).toString()
        val text = httpClient.post(GENERATE_IT_URL) {
            header("Content-Type", "application/json+protobuf")
            header("x-goog-api-key", GOOG_API_KEY)
            header("x-user-agent", "grpc-web-javascript/0.1")
            setBody(body)
        }.bodyAsText()
        runCatching { JSONArray(text).optString(0).takeIf { it.isNotBlank() } }.getOrNull()
    }

    private fun q(s: String): String = JSONObject.quote(s)

    companion object {
        private const val TAG = "WebViewBotGuardVm"
        const val TIMEOUT_MS = 12_000L
        const val PAGE_URL = "file:///android_asset/po_token.html"
        private const val BRIDGE_NAME = "AndroidBridge"
        private const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
        private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val GOOG_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
    }
}
