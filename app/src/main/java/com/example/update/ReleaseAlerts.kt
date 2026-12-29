package com.example.update

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.model.BrowseItemType
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Once a week, looks at the artists played most and notifies about releases that were not on their pages before.
 * The first look at an artist only remembers what is there, so old albums are never announced.
 */
class ReleaseAlertsWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        check()
        Result.success()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        SafeLog.w("ReleaseAlerts", "check failed", t)
        Result.retry()
    }

    private suspend fun check() {
        val context = applicationContext
        val prefs = ReleaseAlerts.prefs(context)
        if (!ReleaseAlerts.isEnabled(context) || com.example.net.OfflineMode.enabled) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_notified", 0L) < 7 * DAY_MS - DAY_MS / 4) return
        val repository = com.example.player.PulseServices.repository(context as Application)

        val artists = repository.observeListensSince(now - 60 * DAY_MS).first()
            .groupBy { it.artist.split(",", " \u2022 ", " feat").first().removeSuffix(" - Topic").trim() }
            .filter { it.key.isNotBlank() && it.value.size >= 5 }
            .entries.sortedByDescending { it.value.size }
            .take(8)
            .map { it.key }

        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val years = if (calendar.get(Calendar.MONTH) == Calendar.JANUARY) listOf("$year", "${year - 1}") else listOf("$year")
        val fresh = mutableListOf<String>()
        val remember = mutableMapOf<String, Set<String>>()
        for (artist in artists) {
            // exact name only: a near match would announce some other artist's music
            val page = repository.searchArtists(artist).getOrNull().orEmpty()
                .firstOrNull { it.type == BrowseItemType.ARTIST && it.title.trim().equals(artist, ignoreCase = true) }
                ?: continue
            val releases = repository.fetchCollectionDetail(page.id, BrowseItemType.ARTIST).getOrNull()
                ?.relatedShelves.orEmpty()
                .filter { it.title.contains("single", ignoreCase = true) || it.title.contains("album", ignoreCase = true) }
                .flatMap { it.items }
                .filter { it.type == BrowseItemType.ALBUM }
            if (releases.isEmpty()) continue
            val key = "seen_" + artist.lowercase()
            val seen = prefs.getStringSet(key, null)
            if (seen != null) {
                releases.filter { card -> card.id !in seen && years.any { it in card.subtitle } }
                    .forEach { fresh.add("$artist \u2013 ${it.title}") }
            }
            remember[key] = seen.orEmpty() + releases.map { it.id }
        }
        // releases are only marked as seen once they have really been shown
        if (fresh.isNotEmpty() && !notify(context, fresh)) return
        val edit = prefs.edit()
        remember.forEach { (key, ids) -> edit.putStringSet(key, ids) }
        if (fresh.isNotEmpty()) edit.putLong("last_notified", now)
        edit.apply()
    }

    private fun notify(context: Context, releases: List<String>): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "New releases", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val text = releases.take(6).joinToString("\n")
        manager.notify(
            7410,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_mixtape_mark_white)
                .setContentTitle("New from artists you play")
                .setContentText(releases.first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
        return true
    }

    private companion object {
        const val CHANNEL = "new_releases"
        const val DAY_MS = 86_400_000L
    }
}

object ReleaseAlerts {
    private const val WORK = "mixtape_release_alerts"

    internal fun prefs(context: Context) = context.getSharedPreferences("release_alerts", Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean("enabled", true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("enabled", on).apply()
        if (on) schedule(context) else runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK) }
    }

    fun schedule(context: Context) {
        if (!isEnabled(context)) return
        val request = PeriodicWorkRequestBuilder<ReleaseAlertsWorker>(7L, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()
            )
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
