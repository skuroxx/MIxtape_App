package com.example.data.music.potoken

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** BotGuard challenge returned by `/youtubei/v1/att/get`. */
data class BotGuardChallenge(
    val program: String,
    val interpreterUrl: String?,
    val interpreterJs: String?,
    val globalName: String,
    val visitorData: String
)

/** Pure-Kotlin parser for the `att/get` response (no android.* / org.json, so plain JUnit can run it). */
object ChallengeParser {
    private const val WRAPPED_URL = "privateDoNotAccessOrElseTrustedResourceUrlWrappedValue"
    private const val WRAPPED_SCRIPT = "privateDoNotAccessOrElseSafeScriptWrappedValue"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(responseJson: String, fallbackVisitorData: String = ""): BotGuardChallenge? = runCatching {
        val root = json.parseToJsonElement(responseJson).jsonObject
        val bg = root["bgChallenge"]?.jsonObject ?: return null
        val program = bg.str("program") ?: return null
        val url = bg["interpreterUrl"]?.jsonObject?.str(WRAPPED_URL)?.let(::normalizeUrl)
        val inline = bg["interpreterJavascript"]?.jsonObject?.str(WRAPPED_SCRIPT)
        if (url == null && inline == null) return null
        val global = bg.str("globalName") ?: "trayride"
        val visitor = root["responseContext"]?.jsonObject?.str("visitorData") ?: fallbackVisitorData
        BotGuardChallenge(program, url, inline, global, visitor)
    }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonElement)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun normalizeUrl(raw: String): String = if (raw.startsWith("//")) "https:$raw" else raw
}
