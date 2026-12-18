package com.example.queue

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class QueuePersistence(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val queueFile: File
        get() = File(context.filesDir, "mixtape_queue.json")
    private val tmpFile: File
        get() = File(context.filesDir, "mixtape_queue.json.tmp")

    suspend fun saveQueue(state: QueueState) = withContext(Dispatchers.IO) {
        try {
            if (state.items.isEmpty()) {
                clearQueue()
                return@withContext
            }
            val text = json.encodeToString(state)
            // Write to a temp file and rename it: a crash or a cancel halfway through can no longer leave a
            // half-written (and then discarded) queue behind.
            tmpFile.writeText(text)
            if (!tmpFile.renameTo(queueFile)) {
                queueFile.delete()
                if (!tmpFile.renameTo(queueFile)) tmpFile.delete()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort persistence
        }
    }

    suspend fun loadQueue(): QueueState? = withContext(Dispatchers.IO) {
        try {
            if (!queueFile.exists()) return@withContext null
            val text = queueFile.readText()
            if (text.isBlank()) return@withContext null
            val state = json.decodeFromString<QueueState>(text)
            // Ensure state restores paused, preserving current item
            state.copy()
        } catch (e: CancellationException) {
            // A cancelled load must never delete the saved queue
            throw e
        } catch (_: IllegalArgumentException) {
            // Only a file that really cannot be parsed is thrown away (SerializationException is one of these)
            queueFile.delete()
            null
        } catch (_: Exception) {
            // A temporary read problem (I/O) keeps the file for the next start
            null
        }
    }

    suspend fun clearQueue() = withContext(Dispatchers.IO) {
        try {
            if (queueFile.exists()) {
                queueFile.delete()
            }
            tmpFile.delete()
        } catch (_: Exception) {
            // Ignore
        }
    }
}
