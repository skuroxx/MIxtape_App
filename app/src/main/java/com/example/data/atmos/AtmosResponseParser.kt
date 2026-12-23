package com.example.data.atmos

import org.json.JSONObject
import java.util.Locale

/**
 * Reads `GET /stream/{id}?quality=atmos&atmos=auto` and decides whether the answer is a genuine Dolby Atmos stream.
 *
 * With `atmos=auto` the addon may answer with a normal (stereo / lossless) stream when no Atmos version exists, so a
 * reply is trusted as Atmos only when EVERY one of these holds:
 *   codec == eac3-joc, audioMode == DOLBY_ATMOS, quality == Dolby Atmos, format == dash (and manifest == dash when present),
 *   container == mp4 (when present), encrypted != true, and url is an https URL.
 * Anything else is [AtmosParseResult.NotAtmos] and the normal pipeline plays the track instead. Pure function: no I/O.
 */
object AtmosResponseParser {

    const val CODEC = "eac3-joc"
    const val AUDIO_MODE = "DOLBY_ATMOS"
    const val QUALITY = "Dolby Atmos"
    private const val DEFAULT_SAMPLE_RATE_HZ = 48_000

    fun parse(body: String): AtmosParseResult {
        val json = try {
            JSONObject(body)
        } catch (e: Exception) {
            return AtmosParseResult.Invalid("not a JSON object")
        }

        val url = json.optString("url").trim()
        if (url.isEmpty()) return AtmosParseResult.NotAtmos("no stream url")
        if (!url.startsWith("https://", ignoreCase = true)) return AtmosParseResult.NotAtmos("stream url is not https")

        if (!json.optString("codec").equals(CODEC, ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("codec is '${json.optString("codec")}', not $CODEC")
        }
        if (!json.optString("audioMode").equals(AUDIO_MODE, ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("audioMode is '${json.optString("audioMode")}', not $AUDIO_MODE")
        }
        if (!json.optString("quality").trim().equals(QUALITY, ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("quality is '${json.optString("quality")}', not $QUALITY")
        }
        if (!json.optString("format").equals("dash", ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("format is '${json.optString("format")}', not dash")
        }
        // "manifest" repeats the format in the documented reply; when it is there it must agree.
        if (json.has("manifest") && !json.optString("manifest").equals("dash", ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("manifest is '${json.optString("manifest")}', not dash")
        }
        if (json.has("container") && !json.optString("container").equals("mp4", ignoreCase = true)) {
            return AtmosParseResult.NotAtmos("container is '${json.optString("container")}', not mp4")
        }
        // The player has no licence path for this addon: an encrypted stream could only fail.
        if (json.optBoolean("encrypted", false)) return AtmosParseResult.NotAtmos("stream is encrypted")

        val rate = json.optInt("sampleRate", DEFAULT_SAMPLE_RATE_HZ).takeIf { it in 8_000..192_000 } ?: DEFAULT_SAMPLE_RATE_HZ
        // The documented reply carries no bitrate; 0 = unknown (shown as unknown, never guessed).
        val bitrate = json.optInt("bitrate", 0).coerceAtLeast(0)
        return AtmosParseResult.Genuine(
            AtmosStreamInfo(
                manifestUrl = url,
                sampleRateHz = rate,
                bitrateBps = bitrate,
                container = json.optString("container", "mp4").lowercase(Locale.ROOT)
            )
        )
    }
}

/**
 * Second line of defence: the JSON can claim Atmos while the manifest behind it is something else. The MPD must
 * declare an E-AC-3 ("ec-3") audio codec. JOC signalling (the object-audio extension) is reported but not required:
 * not every packager writes it and the Atmos objects ride inside the E-AC-3 bitstream either way.
 */
object AtmosManifestCheck {
    data class Verdict(val ok: Boolean, val jocSignalled: Boolean, val reason: String? = null)

    private val EC3_CODEC = Regex("""codecs\s*=\s*["'][^"']*\bec-3\b""", RegexOption.IGNORE_CASE)
    private val JOC_SIGNAL = Regex("""EC3_ExtensionType|["']JOC["']""", RegexOption.IGNORE_CASE)

    fun check(mpdText: String): Verdict {
        if (!mpdText.contains("<MPD", ignoreCase = true)) return Verdict(false, false, "not a DASH manifest")
        if (!EC3_CODEC.containsMatchIn(mpdText)) return Verdict(false, false, "manifest has no ec-3 audio")
        return Verdict(true, JOC_SIGNAL.containsMatchIn(mpdText))
    }
}
