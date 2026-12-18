package com.example.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI

private val SimpSpotifyGreen = Color(0xFF40D96A)
private val CanvasLoginBg = Color(0xFF090B0E)

/**
 * Recreates SimpMusic's `SpotifyLoginScreen` experience cleanly in Compose:
 * - Translucent Haze TopAppBar with back navigation + Developer Mode (`</>` -> `DevLogInBottomSheet`)
 * - Embedded Spotify WebView (`accounts.spotify.com` -> `open.spotify.com` / `/status` capture)
 * - Real Loading progress bar, Network Error retry card, and Success session confirmation
 * - Emerald Green Cookie Inspector FAB (`#40D96A`) -> `DevCookieLogInBottomSheet`
 */
class SpotifyLoginActivity : ComponentActivity() {

    private var web: WebView? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Password & cookie protection: exclude screen from screenshots and recents thumbnails.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            SpotifyLoginScreenContent(
                onAttachWebView = { web = it },
                onCheckSession = ::checkForSession,
                onSaveManualCookie = { raw ->
                    val ok = CanvasServices.session(this).save(raw)
                    if (ok) completeSuccess()
                    ok
                },
                onReadLiveCookies = ::readLiveSpotifyCookies,
                onBackPressed = {
                    val w = web
                    if (w != null && w.canGoBack()) w.goBack() else finish()
                }
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    private fun readLiveSpotifyCookies(): List<Pair<String, String>> {
        val cm = CookieManager.getInstance()
        val combined = listOfNotNull(
            cm.getCookie("https://open.spotify.com"),
            cm.getCookie("https://accounts.spotify.com")
        ).joinToString("; ")
        return parseCookieHeaderPairs(combined)
    }

    private fun checkForSession(url: String?, onConnected: () -> Unit): Boolean {
        if (done || url == null) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host != "spotify.com" && !host.endsWith(".spotify.com")) return false
        val path = uri.path.orEmpty()
        val isSpotifyStatusUrl = host == "accounts.spotify.com" &&
            Regex("^/(?:[^/]+/)?status/?$").matches(path)
        val cm = CookieManager.getInstance()
        val openHeader = cm.getCookie("https://open.spotify.com")
        val accountsHeader = cm.getCookie("https://accounts.spotify.com")
        // Only an actual `sp_dc=` cookie means the person signed in. Saving "any long cookie" used to report
        // "Spotify connected" on the sign-in page itself (its device-id cookie looked like a session value).
        val saved = listOfNotNull(openHeader, accountsHeader).any { header ->
            val spDc = SpDcCookie.fromCookieHeader(header)
            spDc != null && CanvasServices.session(this).save(spDc)
        }
        if (!saved) {
            // Even on `/status`, Spotify sometimes requires one hop to open.spotify.com or cookie flush.
            if (isSpotifyStatusUrl) cm.flush()
            return false
        }
        onConnected()
        completeSuccess()
        return true
    }

    private fun completeSuccess() {
        if (done) return
        done = true
        wipeWebView()
        Toast.makeText(this, "Spotify connected", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK)
        finish()
    }

    private fun wipeWebView() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        web?.clearCache(true)
        web?.clearHistory()
    }

    override fun onDestroy() {
        web?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
        super.onDestroy()
    }

    companion object {
        internal const val LOGIN_URL =
            "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
    }
}

/** Pure helper: splits a semicolon cookie string into distinct key/value pairs in stable order. */
internal fun parseCookieHeaderPairs(rawHeader: String): List<Pair<String, String>> {
    if (rawHeader.isBlank()) return emptyList()
    val seen = LinkedHashMap<String, String>()
    rawHeader.split(';').forEach { segment ->
        val idx = segment.indexOf('=')
        if (idx > 0) {
            val k = segment.substring(0, idx).trim()
            val v = segment.substring(idx + 1).trim()
            if (k.isNotEmpty() && !seen.containsKey(k)) {
                seen[k] = v
            }
        }
    }
    return seen.entries.map { it.key to it.value }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpotifyLoginScreenContent(
    onAttachWebView: (WebView?) -> Unit,
    onCheckSession: (url: String?, onConnected: () -> Unit) -> Boolean,
    onSaveManualCookie: (String) -> Boolean,
    onReadLiveCookies: () -> List<Pair<String, String>>,
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isConnected by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var showDevSheet by remember { mutableStateOf(false) }
    var showCookieSheet by remember { mutableStateOf(false) }
    var inspectedCookies by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    BackHandler(onBack = onBackPressed)

    DisposableEffect(Unit) {
        onDispose { onAttachWebView(null) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLoginBg)
    ) {
        // Embedded Spotify authentication WebView
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp)
                .navigationBarsPadding(),
            factory = { ctx ->
                val cookies = CookieManager.getInstance()
                cookies.setAcceptCookie(true)
                WebView(ctx).apply {
                    cookies.setAcceptThirdPartyCookies(this, true)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.parseColor("#090B0E"))
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        userAgentString = userAgentString.replace("; wv", "")
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportMultipleWindows(false)
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        // Cached scripts and styles make Spotify's heavy sign-in page open fast; wipeWebView() clears them afterwards.
                        cacheMode = WebSettings.LOAD_DEFAULT
                        setSupportZoom(false)
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean = request.url.scheme != "https"

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            isLoading = true
                            loadError = null
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            isLoading = false
                            onCheckSession(url) { isConnected = true }
                        }

                        override fun doUpdateVisitedHistory(
                            view: WebView,
                            url: String?,
                            isReload: Boolean
                        ) {
                            onCheckSession(url) { isConnected = true }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            if (request.isForMainFrame) {
                                isLoading = false
                                loadError = error.description?.toString()?.ifBlank { null }
                                    ?: "Unable to load Spotify sign-in page."
                            }
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            // Only recompose on visible steps; every 1% tick made the page stutter while it loaded.
                            if (newProgress >= 100 || newProgress - progress >= 10) progress = newProgress
                            if (newProgress >= 100) isLoading = false
                        }
                    }
                    cookies.removeAllCookies {
                        cookies.flush()
                        loadUrl(SpotifyLoginActivity.LOGIN_URL)
                    }
                    webViewRef = this
                    onAttachWebView(this)
                }
            }
        )

        // SimpMusic SpotifyLoginScreen top Canvas glow + Haze blurred TopAppBar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0B110E),
                            Color(0xFF090B0E)
                        )
                    )
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackPressed) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = "Log in to Spotify",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isConnected -> "Connected • Canvas & Lyrics unlocked"
                            loadError != null -> "Connection interrupted"
                            isLoading -> "Loading Spotify authentication…"
                            else -> "Canvas Experience • Encrypted local sp_dc"
                        },
                        color = if (isConnected) SimpSpotifyGreen else Color.White.copy(alpha = 0.68f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // SimpMusic `LogoDev` action button -> opens DevLogInBottomSheet
                IconButton(onClick = { showDevSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = "Enter sp_dc cookie",
                        tint = SimpSpotifyGreen
                    )
                }
            }
            AnimatedVisibility(visible = isLoading) {
                LinearProgressIndicator(
                    progress = { (progress / 100f).coerceIn(0.05f, 1f) },
                    color = SimpSpotifyGreen,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }
        }

        // Network / WebView Error State with quick Retry + Paste sp_dc fallback
        AnimatedVisibility(
            visible = loadError != null,
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xF215191F),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = SimpSpotifyGreen,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "Couldn't load Spotify Sign-In",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = loadError.orEmpty(),
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                loadError = null
                                isLoading = true
                                webViewRef?.loadUrl(SpotifyLoginActivity.LOGIN_URL)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SimpSpotifyGreen,
                                contentColor = Color.Black
                            ),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Retry", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { showDevSheet = true },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text("Paste sp_dc", color = Color.White)
                        }
                    }
                }
            }
        }

        // Success overlay banner
        AnimatedVisibility(
            visible = isConnected,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 74.dp, start = 20.dp, end = 20.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = SimpSpotifyGreen,
                shadowElevation = 12.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Spotify session connected",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // SimpMusic `SpotifyLoginScreen` emerald Cookie Inspector FAB at BottomStart (#40D96A)
        FloatingActionButton(
            onClick = {
                inspectedCookies = onReadLiveCookies()
                showCookieSheet = true
            },
            containerColor = SimpSpotifyGreen,
            contentColor = Color.Black,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Cookie,
                contentDescription = "Inspect Spotify Cookies"
            )
        }
    }

    // SimpMusic `DevLogInBottomSheet`: paste or inspect sp_dc manually
    if (showDevSheet) {
        var spDcInput by remember { mutableStateOf("") }
        var manualError by remember { mutableStateOf<String?>(null) }
        ModalBottomSheet(
            onDismissRequest = { showDevSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF14181F),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Developer Mode • Spotify sp_dc",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Paste either the raw sp_dc cookie value or a full cookie header from open.spotify.com.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
                OutlinedTextField(
                    value = spDcInput,
                    onValueChange = {
                        spDcInput = it
                        manualError = null
                    },
                    label = { Text("sp_dc cookie") },
                    placeholder = { Text("AQ...") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isNotBlank()) {
                                    spDcInput = text
                                    manualError = null
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.ContentPaste, "Paste", tint = SimpSpotifyGreen)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SimpSpotifyGreen,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = SimpSpotifyGreen,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (manualError != null) {
                    Text(
                        text = manualError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showDevSheet = false }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.72f))
                    }
                    Button(
                        onClick = {
                            if (onSaveManualCookie(spDcInput)) {
                                isConnected = true
                                showDevSheet = false
                            } else {
                                manualError = "Invalid sp_dc cookie format (must be at least 40 valid characters)."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SimpSpotifyGreen,
                            contentColor = Color.Black
                        ),
                        shape = CircleShape
                    ) {
                        Text("Connect Spotify", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // SimpMusic `DevCookieLogInBottomSheet`: live WebView cookie inspector + instant connect if sp_dc found
    if (showCookieSheet) {
        val spDcFound = inspectedCookies.firstOrNull { it.first == "sp_dc" }?.second
        ModalBottomSheet(
            onDismissRequest = { showCookieSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF14181F),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cookie Inspector",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (inspectedCookies.isEmpty()) "No cookies captured yet"
                            else "${inspectedCookies.size} session cookies visible",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                    }
                    if (!spDcFound.isNullOrBlank()) {
                        Button(
                            onClick = {
                                if (onSaveManualCookie(spDcFound)) {
                                    isConnected = true
                                    showCookieSheet = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SimpSpotifyGreen,
                                contentColor = Color.Black
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("Use sp_dc", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                if (inspectedCookies.isEmpty()) {
                    Text(
                        text = "Sign in inside the Spotify page above — once Spotify issues cookies, they appear here automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.68f),
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(inspectedCookies, key = { it.first }, contentType = { "SpotifyLoginActivity_702" }) { (key, value) ->
                            val isSpDc = key == "sp_dc"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSpDc) SimpSpotifyGreen.copy(alpha = 0.14f)
                                        else Color.White.copy(alpha = 0.05f)
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = key,
                                        color = if (isSpDc) SimpSpotifyGreen else Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Text(
                                        text = if (isSpDc) "${value.take(12)}••••••••${value.takeLast(6)}" else value,
                                        color = Color.White.copy(alpha = 0.66f),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(value))
                                        Toast.makeText(context, "Copied $key", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy cookie",
                                        tint = Color.White.copy(alpha = 0.80f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** `launcher.launch(Unit)` opens SimpMusic-style Spotify sign-in; result is true when a session was saved. */
class SpotifyLoginContract : ActivityResultContract<Unit, Boolean>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(context, SpotifyLoginActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
        resultCode == android.app.Activity.RESULT_OK
}
