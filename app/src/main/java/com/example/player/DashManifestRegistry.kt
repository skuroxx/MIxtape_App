package com.example.player

import java.util.Collections
import java.util.LinkedHashMap

/**
 * Thread-safe bounded in-memory registry for synthesized MPEG-DASH MPD XML descriptors.
 * Allows Media3's DashMediaSource to play synthetic byte-range DASH descriptors via
 * `pulse-dash://<id>` URIs without writing temporary files to disk.
 */
object DashManifestRegistry {

    const val SCHEME: String = "pulse-dash"
    private const val MAX_ENTRIES = 24

    private val lock = Any()
    private val manifests: MutableMap<String, ByteArray> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ByteArray>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
                return size > MAX_ENTRIES
            }
        }
    )

    fun register(key: String, mpdXml: String): String {
        val uri = "$SCHEME://$key"
        synchronized(lock) {
            manifests[uri] = mpdXml.toByteArray(Charsets.UTF_8)
        }
        return uri
    }

    fun getBytes(uri: String): ByteArray? {
        synchronized(lock) {
            return manifests[uri]
        }
    }

    fun clear() {
        synchronized(lock) {
            manifests.clear()
        }
    }
}
