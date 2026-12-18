package com.example.update

import android.content.Context
import com.example.BuildConfig
import com.example.diagnostics.AppVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Single shared source of truth for Mixtape stable update checks, download/verification,
 * in-app popup suppression, and background notification triggering.
 *
 * Strictly isolated from [com.example.player.MusicPlaybackService], audio focus, queue, and DSP.
 */
class UpdateManager internal constructor(
    private val currentVersion: String,
    private val updatesDir: File,
    private val client: UpdateClient,
    private val prefs: UpdatePreferences,
    private val notifier: UpdateNotifier,
    private val verifierInspector: UpdateVerifier.Inspector,
    private val installer: UpdateInstaller,
    private val isAppVisible: () -> Boolean = { AppVisibility.isVisible },
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scheduler: (Boolean) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val checkMutex = Mutex()
    private val dismissedInSession = mutableSetOf<String>()
    private var downloadJob: Job? = null

    private val _snapshot = MutableStateFlow(
        UpdateUiSnapshot(
            currentVersion = currentVersion,
            latestKnownVersion = prefs.latestKnownVersion,
            autoCheckEnabled = prefs.autoCheckEnabled,
            lastCheckedAtMs = prefs.lastCheckedAtMs,
            state = UpdateState.Idle,
            popupRelease = null
        )
    )
    val snapshot: StateFlow<UpdateUiSnapshot> = _snapshot.asStateFlow()

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.autoCheckEnabled = enabled
        _snapshot.update { it.copy(autoCheckEnabled = enabled) }
        scheduler(enabled)
    }

    /** Dismisses the in-app popup for [versionName] so it is never re-shown in this session or after dismissal. */
    fun dismissPopup(versionName: String? = _snapshot.value.popupRelease?.versionName) {
        if (!versionName.isNullOrBlank()) {
            dismissedInSession += versionName
            prefs.dismissedPopupVersion = versionName
        }
        _snapshot.update { it.copy(popupRelease = null) }
    }

    /** Explicitly opens the update dialog from Settings or a tapped update notification. */
    fun presentAvailablePopup() {
        val currentState = _snapshot.value.state
        val release = when (currentState) {
            is UpdateState.UpdateAvailable -> currentState.release
            is UpdateState.Downloading -> currentState.release
            is UpdateState.Verifying -> currentState.release
            is UpdateState.ReadyToInstall -> currentState.release
            is UpdateState.InstallPermissionRequired -> currentState.release
            is UpdateState.Error -> currentState.release
            else -> null
        } ?: return
        _snapshot.update { it.copy(popupRelease = release) }
    }

    /** Launches an asynchronous update check without blocking the caller or duplicating in-flight checks. */
    fun checkForUpdatesAsync(manual: Boolean): Job = scope.launch {
        checkForUpdates(manual = manual)
    }

    suspend fun checkForUpdates(manual: Boolean) {
        if (!manual && !prefs.autoCheckEnabled) return
        val curState = _snapshot.value.state
        if (!manual && (curState is UpdateState.Downloading || curState is UpdateState.Verifying ||
                curState is UpdateState.ReadyToInstall || curState is UpdateState.InstallPermissionRequired)
        ) {
            return
        }
        if (!manual && prefs.lastCheckedAtMs > 0L && (nowMs() - prefs.lastCheckedAtMs) < LAUNCH_THROTTLE_MS) {
            return
        }

        if (!checkMutex.tryLock()) return
        try {
            _snapshot.update { it.copy(state = UpdateState.Checking) }
            val release = client.fetchLatestStableRelease()
            val checkedAt = nowMs()
            prefs.lastCheckedAtMs = checkedAt

            if (release != null && SemVer.isNewerStable(release.versionName, currentVersion)) {
                prefs.latestKnownVersion = release.versionName
                val visible = isAppVisible()
                val shouldShowPopup = visible &&
                    release.versionName !in dismissedInSession &&
                    prefs.dismissedPopupVersion != release.versionName
                if (!visible) {
                    notifier.notifyIfNeeded(release, currentVersion)
                }
                _snapshot.update {
                    it.copy(
                        latestKnownVersion = release.versionName,
                        lastCheckedAtMs = checkedAt,
                        state = UpdateState.UpdateAvailable(release, currentVersion),
                        popupRelease = if (shouldShowPopup) release else it.popupRelease
                    )
                }
            } else {
                val known = release?.versionName ?: currentVersion
                prefs.latestKnownVersion = known
                _snapshot.update {
                    it.copy(
                        latestKnownVersion = known,
                        lastCheckedAtMs = checkedAt,
                        state = UpdateState.UpToDate(currentVersion, checkedAt),
                        popupRelease = null
                    )
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            _snapshot.update {
                it.copy(state = UpdateState.Error(e.message ?: "Unable to check for updates.", null))
            }
        } finally {
            checkMutex.unlock()
        }
    }

    fun startDownload(release: UpdateRelease) {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            downloadAndVerify(release)
        }
    }

    fun cancelDownload() {
        val job = downloadJob
        downloadJob = null
        job?.cancel()
        val cur = _snapshot.value.state
        val release = when (cur) {
            is UpdateState.Downloading -> cur.release
            is UpdateState.Verifying -> cur.release
            else -> null
        }
        if (release != null) {
            _snapshot.update { it.copy(state = UpdateState.UpdateAvailable(release, currentVersion)) }
        }
    }

    internal suspend fun downloadAndVerify(release: UpdateRelease) {
        val targetFile = File(updatesDir, sanitizeApkFilename(release.apkName))
        try {
            _snapshot.update {
                it.copy(
                    state = UpdateState.Downloading(release, 0L, release.apkSizeBytes),
                    popupRelease = release
                )
            }
            val expectedSha = client.fetchExpectedSha256(release)
            client.downloadApk(release, targetFile) { downloaded, total ->
                _snapshot.update {
                    it.copy(state = UpdateState.Downloading(release, downloaded, total))
                }
            }
            _snapshot.update { it.copy(state = UpdateState.Verifying(release)) }
            when (val res = UpdateVerifier.verify(targetFile, release.apkSizeBytes, expectedSha, verifierInspector)) {
                is UpdateVerifier.Result.Verified -> {
                    val nextState = if (installer.canRequestPackageInstalls()) {
                        UpdateState.ReadyToInstall(release, targetFile, res.sha256Hex)
                    } else {
                        UpdateState.InstallPermissionRequired(release, targetFile, res.sha256Hex)
                    }
                    _snapshot.update { it.copy(state = nextState, popupRelease = release) }
                }
                is UpdateVerifier.Result.Rejected -> {
                    targetFile.delete()
                    _snapshot.update {
                        it.copy(state = UpdateState.Error("Update verification failed: ${res.reason}", release))
                    }
                }
            }
        } catch (c: CancellationException) {
            targetFile.delete()
            _snapshot.update { it.copy(state = UpdateState.UpdateAvailable(release, currentVersion)) }
            throw c
        } catch (e: Exception) {
            targetFile.delete()
            _snapshot.update {
                it.copy(state = UpdateState.Error(e.message ?: "Download failed.", release))
            }
        }
    }

    fun installVerifiedUpdate(): Boolean {
        val st = _snapshot.value.state
        return when (st) {
            is UpdateState.ReadyToInstall -> {
                if (!installer.canRequestPackageInstalls()) {
                    _snapshot.update {
                        it.copy(state = UpdateState.InstallPermissionRequired(st.release, st.apkFile, st.sha256Hex))
                    }
                    installer.openInstallPermissionSettings()
                    false
                } else {
                    installer.launchSystemInstaller(st.apkFile)
                }
            }
            is UpdateState.InstallPermissionRequired -> {
                if (installer.canRequestPackageInstalls()) {
                    _snapshot.update {
                        it.copy(state = UpdateState.ReadyToInstall(st.release, st.apkFile, st.sha256Hex))
                    }
                    installer.launchSystemInstaller(st.apkFile)
                } else {
                    installer.openInstallPermissionSettings()
                    false
                }
            }
            else -> false
        }
    }

    fun refreshInstallPermission() {
        val st = _snapshot.value.state
        if (st is UpdateState.InstallPermissionRequired && installer.canRequestPackageInstalls()) {
            _snapshot.update {
                it.copy(state = UpdateState.ReadyToInstall(st.release, st.apkFile, st.sha256Hex))
            }
        }
    }

    private fun sanitizeApkFilename(raw: String): String {
        val cleaned = raw.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "$cleaned.apk"
    }

    companion object {
        const val LAUNCH_THROTTLE_MS = 6 * 60 * 60_000L

        @Volatile private var instance: UpdateManager? = null

        fun get(context: Context): UpdateManager = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(appContext: Context): UpdateManager {
            val prefs = SharedPrefsUpdatePreferences(appContext)
            return UpdateManager(
                currentVersion = BuildConfig.VERSION_NAME,
                updatesDir = File(appContext.cacheDir, "updates"),
                client = GitHubUpdateClient(),
                prefs = prefs,
                notifier = UpdateNotificationManager(appContext, prefs),
                verifierInspector = UpdateVerifier.defaultInspector(appContext),
                installer = AndroidUpdateInstaller(appContext),
                scheduler = { enabled ->
                    if (enabled) UpdateWorker.schedulePeriodic(appContext)
                    else UpdateWorker.cancelPeriodic(appContext)
                }
            )
        }
    }
}
