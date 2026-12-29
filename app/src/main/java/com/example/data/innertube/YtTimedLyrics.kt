package com.example.data.innertube

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** YouTube Music only sends line timings to its mobile client, so this one lyrics request identifies as it. */
internal object YtTimedLyrics {
    private val http by lazy { com.example.net.NetworkResilience.newBuilder().build() }

    /** LRC text, or null when the song has no timed lyrics or the request fails. Blocking: call off the main thread. */
    fun fetch(browseId: String): String? = runCatching {
        val client = JSONObject().put("clientName", "ANDROID_MUSIC").put("clientVersion", "7.21.50").put("hl", "en")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("browseId", browseId)
        val request = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { reply ->
            val lines = find(JSONObject(reply.body!!.string())) ?: return null
            (0 until lines.length()).joinToString("\n") { i ->
                val line = lines.getJSONObject(i)
                val ms = line.getJSONObject("cueRange").getString("startTimeMilliseconds").toLong()
                "[%02d:%02d.%02d]%s".format(java.util.Locale.US, ms / 60000, ms / 1000 % 60, ms % 1000 / 10, line.optString("lyricLine"))
            }.ifBlank { null }
        }
    }.getOrNull()

    private fun find(node: Any?): JSONArray? {
        if (node is JSONObject) {
            node.optJSONArray("timedLyricsData")?.let { return it }
            for (key in node.keys()) find(node.opt(key))?.let { return it }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) find(node.opt(i))?.let { return it }
        }
        return null
    }
}
