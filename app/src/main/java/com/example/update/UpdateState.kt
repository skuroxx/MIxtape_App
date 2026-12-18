package com.example.update

import java.io.File

/** Metadata for a downloadable stable GitHub release. */
data class UpdateRelease(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256Url: String? = null,
    val expectedSha256: String? = null,
    val htmlUrl: String = "",
    val publishedAt: String = ""
)

/** Shared update lifecycle state observed by Settings, the in-app popup, and background workers. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String, val checkedAtMs: Long) : UpdateState
    data class UpdateAvailable(val release: UpdateRelease, val currentVersion: String) : UpdateState
    data class Downloading(
        val release: UpdateRelease,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateState {
        val progressFraction: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val release: UpdateRelease) : UpdateState
    data class ReadyToInstall(
        val release: UpdateRelease,
        val apkFile: File,
        val sha256Hex: String
    ) : UpdateState
    data class InstallPermissionRequired(
        val release: UpdateRelease,
        val apkFile: File,
        val sha256Hex: String
    ) : UpdateState
    data class Error(val message: String, val release: UpdateRelease? = null) : UpdateState
}

/** Complete UI snapshot combining [UpdateState] with persistent Settings metadata and popup visibility. */
data class UpdateUiSnapshot(
    val currentVersion: String,
    val latestKnownVersion: String? = null,
    val channel: String = "Stable",
    val autoCheckEnabled: Boolean = true,
    val lastCheckedAtMs: Long = 0L,
    val state: UpdateState = UpdateState.Idle,
    val popupRelease: UpdateRelease? = null
)
