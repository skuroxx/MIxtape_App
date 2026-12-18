package com.example.diagnostics

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import com.example.security.Redactor
import java.io.File
import java.io.RandomAccessFile

/**
 * "Report a bug": builds a short, redacted log, puts it on the clipboard and opens the support bot on Telegram, so
 * the person only has to paste it into the chat.
 *
 * Nothing is sent by the app itself. Tokens, cookies and stream links are masked by [Redactor] before the text is
 * ever produced, and it is capped below Telegram's 4096-character message limit so it fits in ONE message.
 */
object BugReport {

    const val BOT_USERNAME = "MixtapeSupportBot"

    /** Opens the bot's chat; `start=bugreport` makes the first message a ready-made "Start". */
    private const val TELEGRAM_APP_URI = "tg://resolve?domain=$BOT_USERNAME&start=bugreport"
    private const val TELEGRAM_WEB_URL = "https://t.me/$BOT_USERNAME?start=bugreport"

    /** Telegram refuses messages over 4096 characters; keep some room for the person's own note. */
    internal const val MAX_CHARS = 3_800
    private const val ERROR_TAIL_CHARS = 1_400
    private const val LOGCAT_READ_BYTES = 96 * 1024L

    /** Blocking (reads files): call off the main thread. */
    fun buildLog(context: Context): String {
        val header = buildString {
            appendLine("Mixtape bug report")
            appendLine("App: ${com.example.BuildConfig.VERSION_NAME} (${com.example.BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Time: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date())}")
            appendLine()
            appendLine("What happened: (describe it here)")
            appendLine()
        }
        val errors = recentErrors(context)
        val diagnostics = runCatching { Diagnostics.report(context) }.getOrDefault("(diagnostics unavailable)")

        val sb = StringBuilder(header)
        if (errors.isNotBlank()) {
            sb.appendLine("--- recent warnings / errors ---")
            sb.appendLine(errors)
        }
        val room = MAX_CHARS - sb.length - 32
        if (room > 200) {
            sb.appendLine("--- diagnostics ---")
            sb.append(diagnostics.trim().take(room))
        }
        // redact once more over the final text: it is the only thing that leaves the app
        return Redactor.text(sb.toString()).take(MAX_CHARS)
    }

    /** The last warnings/errors of the newest logcat recording (this launch first), newest last. */
    private fun recentErrors(context: Context): String = runCatching {
        val file = LogcatRecorder.files(context).lastOrNull() ?: return@runCatching ""
        tail(file, LOGCAT_READ_BYTES)
            .lineSequence()
            .filter { LEVEL_WEF.containsMatchIn(it) }
            .map { it.trim().take(220) }
            .toList()
            .takeLast(14)
            .joinToString("\n")
            .takeLast(ERROR_TAIL_CHARS)
    }.getOrDefault("")

    private val LEVEL_WEF = Regex("""\s[WEF]\s+\S+\s*:""")

    private fun tail(file: File, bytes: Long): String = RandomAccessFile(file, "r").use { raf ->
        val start = (raf.length() - bytes).coerceAtLeast(0L)
        raf.seek(start)
        val buf = ByteArray((raf.length() - start).toInt())
        raf.readFully(buf)
        String(buf, Charsets.UTF_8).let { if (start > 0) it.substringAfter('\n', it) else it }
    }

    /** Puts [log] on the clipboard. Returns false when the system refuses. */
    fun copyToClipboard(context: Context, log: String): Boolean = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Mixtape bug report", log))
        true
    }.getOrDefault(false)

    /** Opens the Telegram app on the bot, or the browser when Telegram is not installed. Returns false if neither opens. */
    fun openTelegram(context: Context): Boolean {
        fun launch(uri: String): Boolean = try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        return launch(TELEGRAM_APP_URI) || launch(TELEGRAM_WEB_URL)
    }

    /**
     * The whole flow. Call from a coroutine: the log is built on [kotlinx.coroutines.Dispatchers.IO], the clipboard
     * and Telegram are touched on the calling (main) dispatcher.
     */
    suspend fun report(context: Context) {
        val log = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { buildLog(context) }
        val copied = copyToClipboard(context, log)
        val opened = openTelegram(context)
        val message = when {
            copied && opened -> "Log copied. Paste it into the chat with @$BOT_USERNAME"
            copied -> "Log copied, but Telegram could not be opened. Search for @$BOT_USERNAME"
            opened -> "Telegram opened, but the log could not be copied"
            else -> "Could not open Telegram. Search for @$BOT_USERNAME"
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private fun Context.findActivity(): android.app.Activity? {
        var c: Context? = this
        while (c is ContextWrapper) {
            if (c is android.app.Activity) return c
            c = c.baseContext
        }
        return null
    }
}
