package com.example.update

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.player.MusicPlaybackService
import com.example.ui.components.UpdateDialog
import com.example.ui.settings.UpdatesSettingsScreen
import com.example.ui.theme.PulseTubeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdateSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeUpdateClient(
        var releaseToReturn: UpdateRelease? = null,
        var shaToReturn: String? = null,
        var errorToThrow: Throwable? = null,
        var apkPayload: ByteArray = "fake-apk-bytes".toByteArray(),
        var slowDownloadDelayMs: Long = 0L
    ) : UpdateClient {
        var fetchCalls = 0
        override suspend fun fetchLatestStableRelease(): UpdateRelease? {
            fetchCalls++
            errorToThrow?.let { throw it }
            return releaseToReturn
        }

        override suspend fun fetchExpectedSha256(release: UpdateRelease): String? = shaToReturn ?: release.expectedSha256

        override suspend fun downloadApk(
            release: UpdateRelease,
            destination: File,
            onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
        ) {
            destination.parentFile?.mkdirs()
            if (slowDownloadDelayMs > 0L) {
                delay(slowDownloadDelayMs)
            }
            destination.writeBytes(apkPayload)
            onProgress(apkPayload.size.toLong(), apkPayload.size.toLong())
        }
    }

    private class FakeInstaller(
        var canInstall: Boolean = true
    ) : UpdateInstaller {
        val launchedFiles = mutableListOf<File>()
        var settingsOpened = 0
        override fun canRequestPackageInstalls(): Boolean = canInstall
        override fun openInstallPermissionSettings(): Boolean {
            settingsOpened++
            return true
        }
        override fun launchSystemInstaller(apkFile: File): Boolean {
            launchedFiles += apkFile
            return true
        }
    }

    private class FakeInspector(
        var archiveSummary: UpdateVerifier.ArchiveSummary? = UpdateVerifier.ArchiveSummary(
            packageName = "com.example",
            versionCode = 10,
            signingCertSha256 = setOf("aabbcc")
        ),
        override val installedPackageName: String = "com.example",
        override val installedVersionCode: Long = 5,
        override val installedCertSha256: Set<String> = setOf("aabbcc")
    ) : UpdateVerifier.Inspector {
        override fun inspectArchive(apkFile: File): UpdateVerifier.ArchiveSummary? = archiveSummary
    }

    private class RecordingNotifier(
        private val delegate: UpdateNotifier? = null
    ) : UpdateNotifier {
        val notifiedReleases = mutableListOf<UpdateRelease>()
        override fun notifyIfNeeded(release: UpdateRelease, currentVersion: String): Boolean {
            val posted = delegate?.notifyIfNeeded(release, currentVersion) ?: true
            if (posted) notifiedReleases += release
            return posted
        }
    }

    private fun sampleRelease(version: String = "1.1.0", sizeBytes: Long = 14L) = UpdateRelease(
        tagName = "v$version",
        versionName = version,
        releaseNotes = "Audio stability and DSP polish.",
        apkName = "Mixtape-$version-release.apk",
        apkUrl = "https://github.com/skuroxx/MIxtape_App/releases/download/v$version/Mixtape-beta($version)universal.apk",
        apkSizeBytes = sizeBytes,
        sha256Url = "https://github.com/skuroxx/MIxtape_App/releases/download/v$version/SHA256SUMS.txt"
    )

    @Test
    fun parseLatestStableRelease_ignoresBetaAndDraft_picksNewestStableWithShaUrl() {
        val json = """
            [
              {
                "tag_name": "v2.0.0-beta.1",
                "prerelease": true,
                "draft": false,
                "body": "Beta build",
                "assets": [
                  {"name": "Mixtape-2.0.0-beta.1.apk", "browser_download_url": "https://example.com/beta.apk", "size": 100}
                ]
              },
              {
                "tag_name": "v1.3.0",
                "prerelease": false,
                "draft": true,
                "body": "Draft build",
                "assets": [
                  {"name": "Mixtape-1.3.0.apk", "browser_download_url": "https://example.com/draft.apk", "size": 100}
                ]
              },
              {
                "tag_name": "v1.2.0",
                "prerelease": false,
                "draft": false,
                "body": "Stable notes",
                "html_url": "https://github.com/skuroxx/MIxtape_App/releases/tag/v1.2.0",
                "published_at": "2026-12-18T00:00:00Z",
                "assets": [
                  {"name": "Mixtape-1.2.0-release.apk", "browser_download_url": "https://example.com/Mixtape-1.2.0-release.apk", "size": 123456},
                  {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.com/SHA256SUMS.txt", "size": 128}
                ]
              }
            ]
        """.trimIndent()

        val parsed = GitHubUpdateClient.parseLatestStableRelease(json)
        assertNotNull(parsed)
        assertEquals("1.2.0", parsed!!.versionName)
        assertEquals("https://example.com/SHA256SUMS.txt", parsed.sha256Url)
        assertFalse(SemVer.isNewerStable("2.0.0-beta.1", "1.0.0"))
        assertTrue(SemVer.isNewerStable("1.2.0", "1.0.0"))
        assertFalse(SemVer.isNewerStable("1.0.0", "1.2.0"))
    }

    @Test
    fun updateAvailableWhileOpen_triggersInAppPopup_andDismissalPreventsRepeatDisplay() = runTest {
        val tempDir = Files.createTempDirectory("mixtape-upd-open").toFile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = InMemoryUpdatePreferences()
        val client = FakeUpdateClient(releaseToReturn = sampleRelease("1.1.0"))
        val notifier = RecordingNotifier()
        val manager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = prefs,
            notifier = notifier,
            verifierInspector = FakeInspector(),
            installer = FakeInstaller(),
            isAppVisible = { true },
            nowMs = { 10_000L },
            ioDispatcher = dispatcher
        )

        manager.checkForUpdates(manual = false)

        val snap1 = manager.snapshot.value
        assertTrue(snap1.state is UpdateState.UpdateAvailable)
        assertEquals("1.1.0", snap1.popupRelease?.versionName)
        assertTrue("Open app should use popup rather than background notification", notifier.notifiedReleases.isEmpty())

        manager.dismissPopup("1.1.0")
        assertNull(manager.snapshot.value.popupRelease)

        // Subsequent check (manual or later session) must not re-display dismissed popup
        manager.checkForUpdates(manual = true)
        assertNull(manager.snapshot.value.popupRelease)

        val nextSessionManager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = prefs,
            notifier = notifier,
            verifierInspector = FakeInspector(),
            installer = FakeInstaller(),
            isAppVisible = { true },
            nowMs = { 1_000_000_000L },
            ioDispatcher = dispatcher
        )
        nextSessionManager.checkForUpdates(manual = false)
        assertNull(nextSessionManager.snapshot.value.popupRelease)
        tempDir.deleteRecursively()
    }

    @Test
    fun backgroundUpdateAndNotifications_deduplicateSameVersion_ignoreBeta_handleDeniedPermission() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = Files.createTempDirectory("mixtape-upd-bg").toFile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = InMemoryUpdatePreferences()
        val postedNotifications = mutableListOf<Notification>()

        val realNotifier = UpdateNotificationManager(
            context = ctx,
            prefs = prefs,
            poster = { postedNotifications += it },
            permissionChecker = { true }
        )
        val client = FakeUpdateClient(releaseToReturn = sampleRelease("1.1.0"))
        val manager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = prefs,
            notifier = realNotifier,
            verifierInspector = FakeInspector(),
            installer = FakeInstaller(),
            isAppVisible = { false },
            nowMs = { 50_000L },
            ioDispatcher = dispatcher
        )

        manager.checkForUpdates(manual = false)
        assertEquals(1, postedNotifications.size)
        val notif = postedNotifications.first()
        assertEquals("Mixtape update available", notif.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Version 1.1.0 is ready to download.", notif.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Open Mixtape", "View Update"), notif.actions.map { it.title.toString() })
        val contentIntent = Shadows.shadowOf(notif.contentIntent).savedIntent
        assertEquals(UpdateNotificationManager.ACTION_OPEN_UPDATE, contentIntent.action)
        assertTrue(contentIntent.getBooleanExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE, false))

        // Same version must not produce duplicate notification
        manager.checkForUpdates(manual = true)
        assertEquals(1, postedNotifications.size)

        // Beta release must never notify
        val betaRelease = sampleRelease("1.2.0-beta.1")
        assertFalse(realNotifier.notifyIfNeeded(betaRelease, "1.0.0"))
        assertEquals(1, postedNotifications.size)

        // Newer stable version notifies once
        client.releaseToReturn = sampleRelease("1.2.0")
        manager.checkForUpdates(manual = true)
        assertEquals(2, postedNotifications.size)

        // Permission denied does not crash and keeps UpdateAvailable in state
        val deniedPrefs = InMemoryUpdatePreferences()
        val deniedNotifier = UpdateNotificationManager(
            context = ctx,
            prefs = deniedPrefs,
            poster = { error("poster must not run without permission") },
            permissionChecker = { false }
        )
        val deniedManager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = deniedPrefs,
            notifier = deniedNotifier,
            verifierInspector = FakeInspector(),
            installer = FakeInstaller(),
            isAppVisible = { false },
            nowMs = { 90_000L },
            ioDispatcher = dispatcher
        )
        deniedManager.checkForUpdates(manual = false)
        assertTrue(deniedManager.snapshot.value.state is UpdateState.UpdateAvailable)
        assertEquals("1.2.0", deniedManager.snapshot.value.latestKnownVersion)
        tempDir.deleteRecursively()
    }

    @Test
    fun automaticCheckRespectsThrottle_manualCheckBypassesThrottle() = runTest {
        val tempDir = Files.createTempDirectory("mixtape-upd-throttle").toFile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = InMemoryUpdatePreferences()
        var now = 1_000L
        val client = FakeUpdateClient(releaseToReturn = null)
        val manager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = prefs,
            notifier = RecordingNotifier(),
            verifierInspector = FakeInspector(),
            installer = FakeInstaller(),
            isAppVisible = { true },
            nowMs = { now },
            ioDispatcher = dispatcher
        )

        manager.checkForUpdates(manual = false)
        assertEquals(1, client.fetchCalls)
        assertTrue(manager.snapshot.value.state is UpdateState.UpToDate)

        // Within LAUNCH_THROTTLE_MS -> automatic skipped, manual executes
        now += 60_000L
        manager.checkForUpdates(manual = false)
        assertEquals(1, client.fetchCalls)

        manager.checkForUpdates(manual = true)
        assertEquals(2, client.fetchCalls)
        tempDir.deleteRecursively()
    }

    @Test
    fun downloadVerifyAndInstall_enforcesSha256SigningCertAndSystemInstallerOnly() = runTest {
        val tempDir = Files.createTempDirectory("mixtape-upd-verify").toFile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val payload = "verified-mixtape-binary".toByteArray()
        val tempProbe = File(tempDir, "probe.apk").apply { writeBytes(payload) }
        val expectedSha = UpdateVerifier.sha256Hex(tempProbe)
        tempProbe.delete()

        val release = sampleRelease("1.4.0", sizeBytes = payload.size.toLong())
        val client = FakeUpdateClient(
            releaseToReturn = release,
            shaToReturn = expectedSha,
            apkPayload = payload
        )
        val installer = FakeInstaller(canInstall = false)
        val inspector = FakeInspector()

        val manager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = InMemoryUpdatePreferences(),
            notifier = RecordingNotifier(),
            verifierInspector = inspector,
            installer = installer,
            isAppVisible = { true },
            ioDispatcher = dispatcher
        )

        manager.downloadAndVerify(release)
        assertTrue(manager.snapshot.value.state is UpdateState.InstallPermissionRequired)
        assertTrue("Must never auto-install silently", installer.launchedFiles.isEmpty())

        // Grant permission and refresh
        installer.canInstall = true
        manager.refreshInstallPermission()
        assertTrue(manager.snapshot.value.state is UpdateState.ReadyToInstall)
        assertTrue(manager.installVerifiedUpdate())
        assertEquals(1, installer.launchedFiles.size)

        // Tampered signing certificate must be rejected and file deleted
        val badCertInspector = FakeInspector(
            archiveSummary = UpdateVerifier.ArchiveSummary("com.example", 10, setOf("deadbeef"))
        )
        val rejectedManager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = client,
            prefs = InMemoryUpdatePreferences(),
            notifier = RecordingNotifier(),
            verifierInspector = badCertInspector,
            installer = installer,
            isAppVisible = { true },
            ioDispatcher = dispatcher
        )
        rejectedManager.downloadAndVerify(release)
        assertTrue(rejectedManager.snapshot.value.state is UpdateState.Error)
        val expectedTarget = File(tempDir, release.apkName)
        assertFalse(expectedTarget.exists())

        // Cancellation returns cleanly to UpdateAvailable
        val slowManager = UpdateManager(
            currentVersion = "1.0.0",
            updatesDir = tempDir,
            client = FakeUpdateClient(slowDownloadDelayMs = 10_000L, apkPayload = payload, shaToReturn = expectedSha),
            prefs = InMemoryUpdatePreferences(),
            notifier = RecordingNotifier(),
            verifierInspector = inspector,
            installer = installer,
            isAppVisible = { true },
            ioDispatcher = dispatcher
        )
        slowManager.startDownload(release)
        runCurrent()
        assertTrue(slowManager.snapshot.value.state is UpdateState.Downloading)
        slowManager.cancelDownload()
        advanceUntilIdle()
        assertTrue(slowManager.snapshot.value.state is UpdateState.UpdateAvailable)
        tempDir.deleteRecursively()
    }

    @Test
    fun notificationTapIntent_launchesMainActivityAndConsumesUpdateExtra_withoutDisruptingPlayback() {
        val serviceController = Robolectric.buildService(MusicPlaybackService::class.java).create()
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).apply {
            action = UpdateNotificationManager.ACTION_OPEN_UPDATE
            putExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE, true)
        }
        val activityController = Robolectric.buildActivity(MainActivity::class.java, intent).create().start().resume()
        assertNotNull(activityController.get())
        // handleUpdateIntent() consumes action and extra and increments openUpdateRequests for PulseTubeApp
        assertFalse(intent.hasExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE))
        assertNull(intent.action)

        // Verify notification tap did not tear down playback service
        assertNotNull(serviceController.get())
        activityController.pause().stop().destroy()
        serviceController.destroy()
    }

    @Test
    fun updatesSettingsScreenAndDialog_renderPatchNotesFeaturesFixesAndActionsAccurately() {
        val patchRelease = UpdateRelease(
            tagName = "v1.5.0",
            versionName = "1.5.0",
            releaseNotes = """
                ## Features
                - **Crossfade curve** editor in Sound EQ
                - feat: Native DSD256 dithering toggle
                ## Bug Fixes
                - Fixed occasional gapless handoff crackle on Bluetooth
            """.trimIndent(),
            apkName = "Mixtape-beta(1.5.0)universal.apk",
            apkUrl = "https://github.com/skuroxx/MIxtape_App/releases/download/v1.5.0/Mixtape-beta(1.5.0)universal.apk",
            apkSizeBytes = 4 * 1024 * 1024L,
            publishedAt = "2026-12-18T10:00:00Z"
        )
        var checkClicks = 0
        var installClicks = 0
        var dismissClicks = 0
        var downloadClicks = 0
        var showDialog by mutableStateOf(true)

        composeRule.setContent {
            PulseTubeTheme {
                UpdatesSettingsScreen(
                    snapshot = UpdateUiSnapshot(
                        currentVersion = "1.0.0",
                        latestKnownVersion = "1.5.0",
                        channel = "Stable",
                        autoCheckEnabled = true,
                        lastCheckedAtMs = 1_700_000_000_000L,
                        state = UpdateState.UpdateAvailable(patchRelease, "1.0.0")
                    ),
                    onCheckForUpdates = { checkClicks++ },
                    onToggleAutoCheck = {},
                    onDownload = { downloadClicks++ },
                    onCancelDownload = {},
                    onInstall = { installClicks++ },
                    onBack = {}
                )
                if (showDialog) {
                    UpdateDialog(
                        currentVersion = "1.0.0",
                        release = patchRelease,
                        state = UpdateState.ReadyToInstall(patchRelease, File("fake.apk"), "0123456789abcdef"),
                        onDownload = {},
                        onCancelDownload = {},
                        onInstall = { installClicks++ },
                        onDismiss = {
                            dismissClicks++
                            showDialog = false
                        }
                    )
                }
            }
        }

        // Verify dialog first while visible above Settings
        composeRule.onNodeWithText("Mixtape Update Available").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("What's New in 1.5.0").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("Features").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("Fixes").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("• Crossfade curve editor in Sound EQ").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("• Native DSD256 dithering toggle").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("• Fixed occasional gapless handoff crackle on Bluetooth").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("Install Update").performClick()
        assertEquals(1, installClicks)
        composeRule.onNodeWithText("Later").performClick()
        assertEquals(1, dismissClicks)
        composeRule.waitForIdle()

        // Now verify UpdatesSettingsScreen: Check for updates, patch notes card, and Download Update button
        composeRule.onNodeWithTag("updates_settings_screen").performScrollToNode(hasTestTag("check_updates_button"))
        composeRule.onNodeWithText("Check for updates").performClick()
        assertEquals(1, checkClicks)

        composeRule.onNodeWithTag("updates_settings_screen").performScrollToNode(hasText("What's New in 1.5.0"))
        composeRule.onNodeWithText("What's New in 1.5.0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Features").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Fixes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Download Update").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, downloadClicks)
    }

    @Test
    fun patchNotesParserAndMultiVersionAggregation_groupFeaturesAndFixesCleanly() {
        val raw = """
            ## New Features
            - **AutoEQ** library refresh
            ## Bug Fixes
            - fix: Prevent notification duplicate on process restart
            - Resolved USB DAC sample rate mismatch
        """.trimIndent()
        val sections = PatchNotesParser.parse(raw)
        assertEquals(2, sections.size)
        assertEquals(PatchCategory.FEATURES, sections[0].category)
        assertEquals(listOf("AutoEQ library refresh"), sections[0].items)
        assertEquals(PatchCategory.FIXES, sections[1].category)
        assertEquals(
            listOf("Prevent notification duplicate on process restart", "Resolved USB DAC sample rate mismatch"),
            sections[1].items
        )

        val multiReleaseJson = """
            [
              {
                "tag_name": "v1.2.0",
                "prerelease": false,
                "draft": false,
                "body": "## Features\n- Param EQ preset sharing",
                "assets": [{"name": "Mixtape-1.2.0.apk", "browser_download_url": "https://example.com/1.2.apk", "size": 100}]
              },
              {
                "tag_name": "v1.1.0",
                "prerelease": false,
                "draft": false,
                "body": "## Fixes\n- Fixed lock-screen artwork refresh",
                "assets": [{"name": "Mixtape-1.1.0.apk", "browser_download_url": "https://example.com/1.1.apk", "size": 100}]
              },
              {
                "tag_name": "v1.0.0",
                "prerelease": false,
                "draft": false,
                "body": "## Changes\n- Initial release",
                "assets": [{"name": "Mixtape-1.0.0.apk", "browser_download_url": "https://example.com/1.0.apk", "size": 100}]
              }
            ]
        """.trimIndent()

        val aggregated = GitHubUpdateClient.parseLatestStableRelease(multiReleaseJson, installedVersion = "1.0.0")
        assertNotNull(aggregated)
        assertEquals("1.2.0", aggregated!!.versionName)
        assertTrue(aggregated.releaseNotes.contains("Param EQ preset sharing"))
        assertTrue(aggregated.releaseNotes.contains("Fixed lock-screen artwork refresh"))
        assertFalse(aggregated.releaseNotes.contains("Initial release"))
    }
}
