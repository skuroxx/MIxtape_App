package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true" +
        "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"

/**
 * Full-screen Google sign-in. The password is typed on Google's own page; once YouTube Music has loaded signed-in,
 * the session cookie is handed to [onSignedIn] and the page is closed.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginDialog(onDismiss: () -> Unit, onSignedIn: (cookie: String) -> Unit) {
    var webRef by remember { mutableStateOf<WebView?>(null) }
    val delivered = remember { booleanArrayOf(false) }
    // Page events and the poll can both see the same sign-in: hand the cookie over once.
    val deliver: (String) -> Unit = { c ->
        if (!delivered[0]) {
            delivered[0] = true
            onSignedIn(c)
        }
    }
    // The sign-in cookie can land after the last page-load callback (music.youtube.com is a single-page app), so keep
    // checking while the page is open instead of relying on one event.
    LaunchedEffect(webRef) {
        val w = webRef ?: return@LaunchedEffect
        while (true) {
            delay(1_000L)
            if (w.url?.startsWith("https://music.youtube.com") == true) {
                CookieManager.getInstance().flush()
                val c = CookieManager.getInstance().getCookie("https://music.youtube.com").orEmpty()
                if (c.split(';').any { it.trim().startsWith("SAPISID=") }) deliver(c)
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close") }
                    Text("Sign in to YouTube Music", style = MaterialTheme.typography.titleMedium)
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            // Google refuses sign-in inside an embedded browser that announces itself as one ("; wv")
                            settings.userAgentString = settings.userAgentString.replace("; wv", "")
                            val cookies = CookieManager.getInstance()
                            cookies.setAcceptCookie(true)
                            cookies.setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase()
                                    return scheme != "https" && request?.url?.toString() != "about:blank"
                                }
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) = Unit
                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    if (url?.startsWith("https://music.youtube.com") != true) return
                                    val c = cookies.getCookie("https://music.youtube.com").orEmpty()
                                    if (c.split(';').any { it.trim().startsWith("SAPISID=") }) deliver(c)
                                }
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (url?.startsWith("https://music.youtube.com") != true) return
                                    val c = cookies.getCookie("https://music.youtube.com").orEmpty()
                                    if (c.split(';').any { it.trim().startsWith("SAPISID=") }) deliver(c)
                                }
                            }
                            loadUrl(LOGIN_URL)
                            webRef = this
                        }
                    },
                    onRelease = { webRef = null; it.stopLoading(); it.destroy() }
                )
            }
        }
    }
}
