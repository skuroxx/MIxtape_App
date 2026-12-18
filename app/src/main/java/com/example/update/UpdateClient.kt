package com.example.update

import com.example.BuildConfig
import com.example.net.NetworkResilience
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Fetches stable GitHub releases and downloads verified APK assets off the main thread. */
interface UpdateClient {
    suspend fun fetchLatestStableRelease(): UpdateRelease?
    suspend fun fetchExpectedSha256(release: UpdateRelease): String?
    suspend fun downloadApk(
        release: UpdateRelease,
        destination: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    )
}

class GitHubUpdateClient(
    private val repoSlug: String = BuildConfig.GITHUB_UPDATE_REPO,
    private val http: OkHttpClient = NetworkResilience.apiClient(callTimeoutSec = 25),
    private val installedVersion: String? = BuildConfig.VERSION_NAME
) : UpdateClient {

    override suspend fun fetchLatestStableRelease(): UpdateRelease? = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$repoSlug/releases?per_page=10"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Mixtape-Android/${BuildConfig.VERSION_NAME}")
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IOException("GitHub release check failed (HTTP ${res.code})")
            }
            val body = res.body?.string().orEmpty()
            parseLatestStableRelease(body, installedVersion = installedVersion)
        }
    }

    override suspend fun fetchExpectedSha256(release: UpdateRelease): String? = withContext(Dispatchers.IO) {
        val shaUrl = release.sha256Url?.takeIf { it.startsWith("https://") } ?: return@withContext release.expectedSha256
        val req = Request.Builder()
            .url(shaUrl)
            .header("User-Agent", "Mixtape-Android/${BuildConfig.VERSION_NAME}")
            .build()
        runCatching {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val text = res.body?.string().orEmpty()
                UpdateVerifier.parseSha256Sums(text, release.apkName)
            }
        }.getOrNull() ?: release.expectedSha256
    }

    override suspend fun downloadApk(
        release: UpdateRelease,
        destination: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        require(release.apkUrl.startsWith("https://")) { "Update download must use HTTPS" }
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, "${destination.name}.part")
        if (temp.exists()) temp.delete()

        val req = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "Mixtape-Android/${BuildConfig.VERSION_NAME}")
            .build()
        try {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw IOException("APK download failed (HTTP ${res.code})")
                val body = res.body ?: throw IOException("Empty download response")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            if (destination.exists()) destination.delete()
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
    }

    companion object {
        /**
         * Parses GitHub `/releases` JSON array and selects the highest stable release (ignoring drafts,
         * `prerelease=true`, and any tag with a pre-release suffix like `-beta.1`) that includes an `.apk` asset.
         * When [installedVersion] is provided and multiple intermediate stable releases are newer than it,
         * combines their patch notes so users see all features and fixes before downloading.
         */
        fun parseLatestStableRelease(jsonText: String, installedVersion: String? = null): UpdateRelease? {
            if (jsonText.isBlank()) return null
            val arr = JSONArray(jsonText)
            val stableReleases = mutableListOf<Pair<SemVer, UpdateRelease>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val release = parseSingleRelease(obj) ?: continue
                val ver = SemVer.parse(release.versionName) ?: continue
                if (!ver.isStable) continue
                stableReleases += ver to release
            }
            if (stableReleases.isEmpty()) return null
            val sorted = stableReleases.sortedByDescending { it.first }
            val latest = sorted.first().second
            val installedVer = installedVersion?.let(SemVer::parse) ?: return latest
            val newerChain = sorted
                .filter { (ver, _) -> ver > installedVer }
                .map { it.second }
                .filter { it.releaseNotes.isNotBlank() }
            if (newerChain.size <= 1) return latest
            val combinedNotes = newerChain.joinToString("\n\n") { release ->
                release.releaseNotes
            }
            return latest.copy(releaseNotes = combinedNotes)
        }

        private fun parseSingleRelease(obj: JSONObject): UpdateRelease? {
            if (obj.optBoolean("draft", false)) return null
            if (obj.optBoolean("prerelease", false)) return null
            val tag = obj.optString("tag_name").trim()
            val semVer = SemVer.parse(tag) ?: return null
            if (!semVer.isStable) return null

            val assets = obj.optJSONArray("assets") ?: return null
            var apkName: String? = null
            var apkUrl: String? = null
            var apkSize = 0L
            var shaUrl: String? = null

            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name").trim()
                val dlUrl = asset.optString("browser_download_url").trim()
                if (!dlUrl.startsWith("https://")) continue
                if (name.endsWith(".apk", ignoreCase = true) && apkUrl == null) {
                    apkName = name
                    apkUrl = dlUrl
                    apkSize = asset.optLong("size", 0L)
                } else if (name.equals("SHA256SUMS.txt", ignoreCase = true) || name.endsWith(".sha256", ignoreCase = true)) {
                    shaUrl = dlUrl
                }
            }
            if (apkName == null || apkUrl == null) return null

            return UpdateRelease(
                tagName = tag,
                versionName = semVer.normalized(),
                releaseNotes = obj.optString("body").trim(),
                apkName = apkName,
                apkUrl = apkUrl,
                apkSizeBytes = apkSize,
                sha256Url = shaUrl,
                htmlUrl = obj.optString("html_url").trim(),
                publishedAt = obj.optString("published_at").trim()
            )
        }
    }
}
