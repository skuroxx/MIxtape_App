package com.example.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the profile section shows about the signed-in YouTube / Google account. */
data class YouTubeAccountState(
    val signedIn: Boolean = false,
    val name: String? = null,
    val email: String? = null,
    val handle: String? = null
)

/**
 * "Sign in with Google / YouTube". The sign-in itself happens on Google's own page inside a WebView
 * ([com.example.ui.screens.YouTubeLoginDialog]); Mixtape never sees the password, it only receives the YouTube
 * Music session cookie afterwards. The cookie is encrypted with an Android Keystore AES-GCM key, the prefs file is
 * excluded from backups, and the value is never logged.
 */
class YouTubeAccountSession private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(YouTubeAccountState())
    val state: StateFlow<YouTubeAccountState> = _state.asStateFlow()

    @Volatile private var cookie: String? = null

    /** Stable id of the signed-in account for per-account sync data; null until its e-mail / handle / name is known. */
    val accountKey: String? get() = _state.value.takeIf { it.signedIn }?.let { it.email ?: it.handle ?: it.name }

    init {
        val blob = prefs.getString(KEY, null)?.let(Vault::decrypt)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val saved = blob?.optString("cookie")?.takeIf { hasSapisid(it) }
        if (saved != null) {
            cookie = saved
            YouTube.cookie = saved
            _state.value = YouTubeAccountState(
                signedIn = true,
                name = blob.optString("name").ifBlank { null },
                email = blob.optString("email").ifBlank { null },
                handle = blob.optString("handle").ifBlank { null }
            )
            refreshAccountInfo()
        }
    }

    /** Stores the cookie handed over by the login page. Returns false when it is not a signed-in session. */
    fun signIn(rawCookie: String): Boolean {
        val value = rawCookie.trim()
        if (!hasSapisid(value)) return false
        cookie = value
        YouTube.cookie = value
        _state.value = YouTubeAccountState(signedIn = true)
        persist()
        refreshAccountInfo()
        return true
    }

    fun signOut() {
        accountKey?.let { key -> scope.launch { com.example.data.sync.YtSyncQueue.stampUnknown(appContext, key) } }
        cookie = null
        YouTube.cookie = null
        prefs.edit().remove(KEY).apply()
        _state.value = YouTubeAccountState()
    }

    /** Reads the account name / e-mail / handle. A failure keeps the session: the cookie may still be fine. */
    fun refreshAccountInfo() {
        if (cookie == null) return
        scope.launch {
            YouTube.accountInfo().onSuccess { info ->
                if (cookie == null) return@onSuccess
                _state.value = YouTubeAccountState(true, info.name, info.email, info.channelHandle)
                persist()
            }
        }
    }

    private fun persist() {
        val c = cookie ?: return
        val s = _state.value
        val json = JSONObject()
            .put("cookie", c)
            .put("name", s.name.orEmpty())
            .put("email", s.email.orEmpty())
            .put("handle", s.handle.orEmpty())
            .toString()
        runCatching { prefs.edit().putString(KEY, Vault.encrypt(json)).apply() }
    }

    private object Vault {
        private const val ALIAS = "mixtape_yt_account_key"
        private const val TRANSFORM = "AES/GCM/NoPadding"

        private fun key(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return gen.generateKey()
        }

        fun encrypt(plain: String): String {
            val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
            return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }

        fun decrypt(encoded: String): String? = runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val c = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            }
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val FILE = "youtube_account_session"
        private const val KEY = "account_enc"

        /** A signed-in YouTube session always carries the SAPISID cookie. */
        internal fun hasSapisid(cookie: String): Boolean =
            cookie.split(';').any { it.trim().startsWith("SAPISID=") && it.substringAfter('=').isNotBlank() }

        @Volatile private var instance: YouTubeAccountSession? = null

        fun get(context: Context): YouTubeAccountSession =
            instance ?: synchronized(this) {
                instance ?: YouTubeAccountSession(context.applicationContext).also { instance = it }
            }
    }
}
