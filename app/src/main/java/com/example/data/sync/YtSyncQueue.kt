package com.example.data.sync

import android.content.Context
import com.example.account.YouTubeAccountSession
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Crash-safe write: temp file, fsync, atomic rename. Throws instead of falling back to a torn in-place write. */
internal fun File.writeAtomic(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
    // Android/Linux replace the target atomically. Windows (unit tests) refuses to rename over an existing file,
    // so on failure remove the old copy and retry; the fully written, synced tmp file is still intact meanwhile.
    if (!tmp.renameTo(this)) {
        if (exists()) delete()
        if (!tmp.renameTo(this)) { tmp.delete(); throw IOException("Could not replace $name") }
    }
}

/**
 * Hearts and listens made while "Sync with YouTube" is on. They are written to disk first and sent from here, so a
 * dropped connection, a kill or a restart never loses one. Each entry belongs to the account that was signed in when
 * it was made and is only ever sent to that account.
 *
 * shortcut: a listen is a plain ping with no timestamp, so one delivered late counts as "now" in YouTube history.
 * Delivery while the app is closed is not attempted; the queue is flushed at the next launch.
 */
object YtSyncQueue {
    @Serializable
    data class Op(
        val kind: String, // "like" | "listen"
        val videoId: String,
        val liked: Boolean = true,
        val account: String = "", // "" = made before the account was identified; bound on the next flush
        val at: Long,
        val tries: Int = 0
    )

    @Serializable private data class State(val ops: List<Op> = emptyList())

    data class Status(val pending: Int = 0, val error: String? = null)

    enum class Failure { RETRY, AUTH, PERMANENT }

    private const val MAX_TRIES = 5
    private const val MAX_LISTENS = 500
    private const val MAX_AGE_MS = 30L * 24 * 3600 * 1000

    private val json = Json { ignoreUnknownKeys = true }
    private val fileLock = Mutex()
    private val flushLock = Mutex()
    private val nudges = Channel<Unit>(Channel.CONFLATED)
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Pure: [new] joins [ops]. A heart replaces the older heart for that song and account; old entries and excess listens fall off. */
    fun coalesce(ops: List<Op>, new: Op, now: Long): List<Op> {
        val kept = ops.filter {
            now - it.at < MAX_AGE_MS && !(new.kind == "like" && it.kind == "like" && it.videoId == new.videoId && it.account == new.account)
        } + new
        val listens = kept.filter { it.kind == "listen" }
        val drop = (listens.size - MAX_LISTENS).coerceAtLeast(0)
        return if (drop == 0) kept else kept - listens.take(drop).toSet()
    }

    fun classify(e: Throwable): Failure {
        val http = YouTube.httpStatus(e)
        return when {
            http == 401 || http == 403 -> Failure.AUTH
            http == 408 || http == 429 || (http != null && http >= 500) -> Failure.RETRY
            http != null -> Failure.PERMANENT
            e is IOException -> Failure.RETRY
            else -> Failure.PERMANENT // e.g. "No history tracking URL": counted, dropped after MAX_TRIES
        }
    }

    /** True for failures that just mean "offline or YouTube is busy": nothing worth telling the user. */
    fun isTransient(e: Throwable) = classify(e) == Failure.RETRY

    private fun file(app: Context) = File(app.applicationContext.filesDir, "yt_sync_queue.json")

    private fun read(app: Context): List<Op> {
        val f = file(app)
        if (!f.exists()) return emptyList()
        return try {
            json.decodeFromString<State>(f.readText()).ops
        } catch (e: Exception) {
            f.renameTo(File(f.parentFile, f.name + ".corrupt")) // keep it for inspection, never block new entries
            emptyList()
        }
    }

    private fun write(app: Context, ops: List<Op>) {
        file(app).writeAtomic(json.encodeToString(State(ops)))
        _status.update { it.copy(pending = ops.size) }
    }

    private suspend fun edit(app: Context, change: (List<Op>) -> List<Op>) = withContext(Dispatchers.IO) {
        fileLock.withLock { write(app, change(read(app))) }
    }

    suspend fun enqueueLike(app: Context, videoId: String, liked: Boolean) = enqueue(app, Op("like", videoId, liked, account = accountKey(app).orEmpty(), at = System.currentTimeMillis()))

    suspend fun enqueueListen(app: Context, videoId: String) = enqueue(app, Op("listen", videoId, account = accountKey(app).orEmpty(), at = System.currentTimeMillis()))

    private suspend fun enqueue(app: Context, op: Op) {
        if (!YtLibrarySync.isYouTubeId(op.videoId)) return
        edit(app) { coalesce(it, op, op.at) }
        wake()
    }

    /** Nudges the delivery loop (new entry, network back). */
    fun wake() { nudges.trySend(Unit) }

    /** Songs with a heart change not yet delivered: a pull must not undo them. */
    suspend fun pendingLikes(app: Context): Set<String> = withContext(Dispatchers.IO) {
        fileLock.withLock { read(app) }.filter { it.kind == "like" }.map { it.videoId }.toSet()
    }

    /** Called before sign-out so entries made while the account was still unidentified stay with it. */
    suspend fun stampUnknown(app: Context, account: String) = edit(app) { ops -> ops.map { if (it.account.isEmpty()) it.copy(account = account) else it } }

    private fun accountKey(app: Context): String? = YouTubeAccountSession.get(app).accountKey

    /** Sends this account's entries in order. Returns true when none are left waiting for a retry. */
    suspend fun flush(app: Context): Boolean = flushLock.withLock {
        withContext(Dispatchers.IO) {
            val key = accountKey(app)
            if (!YouTubeAccountSession.get(app).state.value.signedIn) return@withContext true
            if (key == null) {
                _status.update { it.copy(error = "Couldn't identify your YouTube account yet") }
                return@withContext false
            }
            val mine = fileLock.withLock {
                val ops = read(app).map { if (it.account.isEmpty() && key != null) it.copy(account = key) else it }
                write(app, ops)
                ops.filter { it.account == key.orEmpty() }
            }
            var error: String? = null
            var blocked = false
            val sent = mutableSetOf<Op>()
            val failed = mutableMapOf<Op, Op?>() // original -> bumped copy, or null once it has used up its tries
            try {
                for (op in mine) {
                    val r = if (op.kind == "like") YouTube.likeVideo(op.videoId, op.liked) else YouTube.markListened(op.videoId)
                    val e = r.exceptionOrNull()
                    if (e == null) { sent += op; continue }
                    if (e is CancellationException) throw e
                    when (classify(e)) {
                        Failure.RETRY -> { blocked = true; break }
                        Failure.AUTH -> { blocked = true; error = "YouTube rejected the session. Sign in again to sync."; break }
                        Failure.PERMANENT -> {
                            failed[op] = if (op.tries + 1 >= MAX_TRIES) null else op.copy(tries = op.tries + 1)
                            if (failed[op] == null) error = "Some changes could not be sent to YouTube and were dropped"
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    fileLock.withLock {
                        val rest = read(app).mapNotNull { o ->
                            when {
                                o in sent -> null
                                o in failed -> failed[o]
                                else -> o
                            }
                        }
                        write(app, rest)
                    }
                }
            }
            _status.update { it.copy(error = error) }
            !blocked
        }
    }

    /** Delivery loop: flush now, then on every nudge, or after a growing pause while something is still waiting. */
    suspend fun run(app: Context) {
        var pause = 30_000L
        while (true) {
            if (flush(app)) { pause = 30_000L; nudges.receive() }
            else { withTimeoutOrNull(pause) { nudges.receive() }; pause = (pause * 2).coerceAtMost(900_000L) }
        }
    }
}
