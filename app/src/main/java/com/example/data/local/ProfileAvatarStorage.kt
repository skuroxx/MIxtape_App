package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Stores a user-picked (and cropped/scaled) profile picture in app-private storage so the avatar
 * survives app restarts and reboots without needing persistent storage permissions.
 */
object ProfileAvatarStorage {
    private const val PREFIX = "profile_avatar_"

    suspend fun saveFromUri(context: Context, sourceUri: Uri): String? =
        saveAvatarFile(context) { dest ->
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
                true
            } ?: false
        }

    suspend fun saveCroppedBitmap(context: Context, bitmap: Bitmap): String? =
        saveAvatarFile(context) { dest ->
            dest.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            }
        }

    private suspend fun saveAvatarFile(
        context: Context,
        writer: (File) -> Boolean
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = context.applicationContext.filesDir
            val dest = File(dir, "${PREFIX}${System.currentTimeMillis()}.jpg")
            if (!writer(dest)) {
                dest.delete()
                return@runCatching null
            }
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(PREFIX) && f.name != dest.name) {
                    f.delete()
                }
            }
            Uri.fromFile(dest).toString()
        }.getOrNull()
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        runCatching {
            context.applicationContext.filesDir.listFiles()?.forEach { f ->
                if (f.name.startsWith(PREFIX)) f.delete()
            }
        }
    }
}
