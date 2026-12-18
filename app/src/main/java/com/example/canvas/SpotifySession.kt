package com.example.canvas

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class SpotifyAuthState {
    /** No cookie saved: "no-login mode" (Apple Music motion artwork). */
    LOGGED_OUT,
    /** Cookie saved and working (or not yet tried): Spotify Canvas first, Apple Music as fallback. */
    ACTIVE,
    /** Spotify refused the cookie / tokens recently: silently using Apple Music for a cool-down, then retried. */
    DEGRADED,
    /** Refused several times in a row: stop asking until a new cookie is pasted. Cookie is kept, never auto-deleted. */
    EXPIRED
}

/** What [SpotifyCanvasProvider] needs from the account layer. */
interface SpotifyCredentialGate {
    /** The cookie to use right now, or null when Spotify must not be asked (logged out, cooling down, expired). */
    fun cookie(): String?
    fun onRejected()
    fun onAccepted()
    /** True when no cookie is saved at all (as opposed to saved but cooling down / expired). Enables the guest attempt. */
    fun isLoggedOut(): Boolean = false
}

/**
 * Holds the `sp_dc` cookie. The value is encrypted with an Android Keystore AES-GCM key (the key never leaves the
 * secure hardware / TEE and is not backed up), the prefs file is excluded from backup, and the value is never logged.
 */
class SpotifySession(context: Context, private val now: () -> Long = System::currentTimeMillis) : SpotifyCredentialGate {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Volatile private var cached: String? = prefs.getString(KEY, null)?.let(Vault::decrypt)
    private val strikes = AtomicInteger(0)
    @Volatile private var coolDownUntil = 0L

    private val _state = MutableStateFlow(if (cached != null) SpotifyAuthState.ACTIVE else SpotifyAuthState.LOGGED_OUT)
    val state: StateFlow<SpotifyAuthState> = _state.asStateFlow()

    val isLoggedIn: Boolean get() = cached != null

    /** Validates and stores [raw]. Returns the "does not look like the usual AQ... value" hint via [lastSaveWasTypical]. */
    fun save(raw: String): Boolean {
        val value = SpDcCookie.normalize(raw) ?: return false
        val encrypted = runCatching { Vault.encrypt(value) }.getOrNull() ?: return false
        prefs.edit().putString(KEY, encrypted).apply()
        cached = value; strikes.set(0); coolDownUntil = 0L
        lastSaveWasTypical = SpDcCookie.looksTypical(value)
        _state.value = SpotifyAuthState.ACTIVE
        return true
    }

    @Volatile var lastSaveWasTypical: Boolean = true
        private set

    fun clear() {
        prefs.edit().remove(KEY).apply()
        cached = null; strikes.set(0); coolDownUntil = 0L
        _state.value = SpotifyAuthState.LOGGED_OUT
    }

    override fun isLoggedOut(): Boolean = cached == null

    override fun cookie(): String? {
        val c = cached ?: return null
        if (_state.value == SpotifyAuthState.EXPIRED) return null
        if (now() < coolDownUntil) return null
        return c
    }

    /** 401/403 (or an anonymous token) from Spotify: fall back to Apple Music quietly. Never throws, never shows UI. */
    override fun onRejected() {
        if (cached == null) return
        if (strikes.incrementAndGet() >= MAX_STRIKES) {
            _state.value = SpotifyAuthState.EXPIRED
        } else {
            coolDownUntil = now() + COOL_DOWN_MS
            _state.value = SpotifyAuthState.DEGRADED
        }
    }

    override fun onAccepted() {
        if (cached == null) return
        strikes.set(0); coolDownUntil = 0L
        if (_state.value != SpotifyAuthState.ACTIVE) _state.value = SpotifyAuthState.ACTIVE
    }

    private object Vault {
        private const val ALIAS = "mixtape_sp_dc_key"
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

        /** Null when the key is gone (reinstall / restore) or the data is damaged: treated as logged out. */
        fun decrypt(encoded: String): String? = runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val c = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            }
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    private companion object {
        const val FILE = "spotify_session"
        const val KEY = "sp_dc_enc"
        const val MAX_STRIKES = 3
        const val COOL_DOWN_MS = 15 * 60_000L
    }
}
