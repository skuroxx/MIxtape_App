package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.canvas.CanvasServices
import com.example.data.model.LyricsState
import com.example.data.model.PlaybackState
import com.example.data.model.UserSettings
import com.example.download.TrackDownloads
import com.example.player.AudioCache
import com.example.player.SoundEngine

@Composable
fun AboutSettingsScreen(
    playbackState: PlaybackState = PlaybackState(),
    settings: UserSettings = UserSettings(),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showDiagnostics by remember { mutableStateOf(false) }
    var showAppLicense by remember { mutableStateOf(false) }
    var showOpenSourceLicenses by remember { mutableStateOf(false) }
    var showDisclaimer by remember { mutableStateOf(false) }

    if (showDiagnostics) {
        val spotifyAuth by CanvasServices.session(context).state.collectAsStateWithLifecycle()
        val usbDac by SoundEngine.usbDac.collectAsStateWithLifecycle()
        val pcmActive by SoundEngine.anyNativePcmActive.collectAsStateWithLifecycle()
        val downloads by TrackDownloads.downloads.collectAsStateWithLifecycle()
        val audioCacheBytes by androidx.compose.runtime.produceState(initialValue = 0L, showDiagnostics) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                AudioCache.sizeBytes(context)
            }
        }
        val audioCacheMb = "%.1f MB".format(audioCacheBytes / 1048576.0)
        val diag = com.example.player.PlaybackDiagnostics.snapshot()
        androidx.compose.runtime.LaunchedEffect(Unit) { com.example.player.dsp.OutputRouter.start(context) }
        val route by com.example.player.dsp.OutputRouter.route.collectAsStateWithLifecycle()
        val lyricsInfo = when (val ls = playbackState.lyricsState) {
            is LyricsState.Loaded -> "Loaded (${ls.source}, ${if (ls.synced != null) "Synced" else "Plain"})"
            is LyricsState.Loading -> "Loading…"
            is LyricsState.Unavailable -> "Unavailable"
            is LyricsState.Idle -> "Idle"
        }
        val recorded by androidx.compose.runtime.produceState(initialValue = "", showDiagnostics) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.diagnostics.Diagnostics.report(context)
            }
        }
        val reportText = remember(recorded, playbackState, settings, spotifyAuth, usbDac, pcmActive, downloads.size, audioCacheMb, diag, route) {
            val cacheReadMb = "%.2f MB".format(diag.cacheBytesRead / 1048576.0)
            val netReadMb = "%.2f MB".format(diag.networkBytesDownloaded / 1048576.0)
            val hitPct = "%.0f%%".format(diag.cacheHitRate * 100f)
            // The saved settings and what is actually in force are different things while a bypass mode is on.
            val modes = com.example.audio.eq.BypassModes.active(settings.soundOriginalQuality, settings.bitPerfectDac, settings.soundPureDirect)
            val bypassNote = if (modes.isEmpty()) "" else " [bypassed by ${com.example.audio.eq.BypassModes.labels(modes)}]"
            val published = com.example.player.dsp.DspDiagnostics.published
            val format32 = com.example.audio.eq.OutputFormatStatus.of(
                settings.soundHiResOutput, settings.soundOriginalQuality,
                com.example.player.PlaybackTuning.activeFloatOutput, com.example.player.PlaybackDiagnostics.audioTrackEncoding
            )
            val routeHow = when (route.source) {
                com.example.audio.eq.RouteDecision.Source.ANDROID_SELECTED -> "selected by Android"
                com.example.audio.eq.RouteDecision.Source.INFERRED -> "INFERRED by Mixtape, not confirmed by Android"
                com.example.audio.eq.RouteDecision.Source.ASSUMED -> "assumed (no output reported)"
            }
            buildString {
                appendLine("Mixtape ${com.example.BuildConfig.VERSION_NAME} Diagnostics")
                appendLine("• Track: ${playbackState.currentTrack?.let { "${it.title} — ${it.artist}" } ?: "None"}")
                appendLine("• Stream Format: ${playbackState.activeFormatBadge.ifBlank { "Idle" }}")
                appendLine("• Loudness Normalization: ${if (settings.audioNormalization) "${settings.loudnessTargetLufs} LUFS" else "Off"}$bypassNote")
                appendLine("• Crossfade: ${if (settings.crossfadeSeconds > 0) "${settings.crossfadeSeconds}s (${settings.crossfadeCurve})" else "Off"}$bypassNote")
                appendLine("• Audio Output: ${if (pcmActive) "Native DSP (PCM)" else "Platform"} • USB DAC: ${usbDac ?: "None"}")
                appendLine("• Bypass Modes: ${if (modes.isEmpty()) "None" else com.example.audio.eq.BypassModes.labels(modes)}")
                appendLine("• Active Output: ${route.kind.label}${route.activeDeviceName?.let { " · $it" } ?: ""} — $routeHow")
                appendLine("• Connected Outputs: ${route.connected.joinToString("; ") { "${it.name} (${it.kind?.label ?: "other"})" }.ifEmpty { "None reported" }}")
                appendLine("• EQ Profile: ${if (settings.eqAutoSwitch) "Automatic" else "Manual (${com.example.audio.eq.OutputKind.fromKey(settings.eqManualOutput).label})"} • In use: ${published?.let { "${it.kind.label}, from ${it.profileSource.label}" } ?: "not yet"}")
                appendLine("• 32-bit Output: ${format32.headline()} • ${format32.requestedLine()} • ${format32.forcedLine()} • ${format32.playerLine()} • ${format32.actualLine()}")
                appendLine("• Lyrics: $lyricsInfo (Preferred: ${settings.lyricsSource})")
                appendLine("• Spotify Auth: ${spotifyAuth.name} • Motion Art: ${if (settings.motionArtwork) "On" else "Off"}")
                appendLine("• Cache & Offline: Audio $audioCacheMb • Offline Downloads ${downloads.size}")
                appendLine("• Cache I/O: Hits ${diag.cacheHits}/${diag.cacheHits + diag.cacheMisses} ($hitPct) • Cached Read $cacheReadMb • Net $netReadMb")
                appendLine("• Timings: Resolve ${diag.resolveAvgMs}ms • HTTP ${diag.httpConnectAvgMs}ms • Warm ${diag.warmAvgMs}ms • 1st Audio ${diag.firstAudioAvgMs}ms")
                appendLine("• Transitions: Resume ${diag.resumeAvgMs}ms • Switch ${diag.transitionAvgMs}ms • Standby ${diag.standbyPrepAvgMs}ms • Rebuffers ${diag.rebuffers}")
                appendLine("• Prefetch: Ready ${diag.prefetchReady}/${diag.prefetchStarted} (Cancel ${diag.prefetchCancelled}, Fail ${diag.prefetchFailed})")
                appendLine()
                append(recorded)
            }.trimEnd()
        }
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            title = { Text("Playback & Source Diagnostics") },
            text = {
                Text(
                    text = reportText,
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(reportText))
                        android.widget.Toast.makeText(context, "Diagnostics copied", android.widget.Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnostics = false }) { Text("Close") }
            }
        )
    }

    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "About",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    com.example.ui.components.MixtapeLogo(
                        iconSize = 64.dp,
                        showWordmark = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Version ${com.example.BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Next-Generation Android Audio & Motion Experience",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SettingCategoryHeader(title = "Engine & Architecture")
            }

            item {
                SettingRow(
                    title = "Media Transport",
                    description = "AndroidX Media3 / ExoPlayer with DASH, HLS & direct transport",
                    leadingIcon = Icons.Default.Info
                )
            }

            item {
                SettingRow(
                    title = "Design System",
                    description = "Obsidian Glass UI with refractive surfaces and fluid typography",
                    leadingIcon = Icons.Default.Description
                )
            }

            item {
                SettingRow(
                    title = "Playback & Source Diagnostics",
                    description = "Inspect live codec/bitrate, LUFS loudness, Spotify session health, lyrics status, and cache usage",
                    leadingIcon = Icons.Default.Code,
                    onClick = { showDiagnostics = true },
                    trailing = {
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                var crashReporting by remember { mutableStateOf(com.example.diagnostics.SentryReporting.isEnabled(context)) }
                SettingSwitchRow(
                    title = "Crash reporting",
                    description = "Send crash and freeze reports (no account data, stream links and tokens removed) to help fix bugs",
                    checked = crashReporting,
                    onCheckedChange = { enabled ->
                        crashReporting = enabled
                        com.example.diagnostics.SentryReporting.setEnabled(context, enabled)
                    },
                    leadingIcon = Icons.Default.BugReport,
                    enabled = com.example.diagnostics.SentryReporting.isConfigured
                )
            }

            item {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                var sending by remember { mutableStateOf(false) }
                SettingRow(
                    title = "Report a bug",
                    description = "Copies a log (tokens and stream links removed) and opens @MixtapeSupportBot on Telegram. Paste it into the chat.",
                    leadingIcon = Icons.Default.BugReport,
                    enabled = !sending,
                    onClick = {
                        sending = true
                        scope.launch {
                            try {
                                com.example.diagnostics.BugReport.report(context)
                            } finally {
                                sending = false
                            }
                        }
                    },
                    trailing = {
                        Text(
                            text = if (sending) "…" else "Telegram",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    modifier = Modifier.testTag("report_bug")
                )
            }

            item {
                SettingCategoryHeader(title = "Legal & Open Source")
            }

            item {
                SettingRow(
                    title = "Disclaimer",
                    description = "Independent open-source project for educational and research use. No media hosting or brand affiliation.",
                    leadingIcon = Icons.Default.Info,
                    onClick = { showDisclaimer = true },
                    trailing = {
                        Text(
                            text = "View",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                SettingRow(
                    title = "App License (GPL-3.0)",
                    description = "GNU General Public License v3.0 — same license used by SimpMusic and LastWave",
                    leadingIcon = Icons.Default.Description,
                    onClick = { showAppLicense = true },
                    trailing = {
                        Text(
                            text = "View",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }

            item {
                SettingRow(
                    title = "Open Source Licenses",
                    description = "GPL-3.0, Apache 2.0, MIT, SIL OFL 1.1, and third-party SDK notices",
                    leadingIcon = Icons.Default.Security,
                    onClick = { showOpenSourceLicenses = true },
                    trailing = {
                        Text(
                            text = "View",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
        }
    }

    if (showDisclaimer) {
        AlertDialog(
            onDismissRequest = { showDisclaimer = false },
            title = { Text("Disclaimer") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = MIXTAPE_DISCLAIMER,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(MIXTAPE_DISCLAIMER))
                        android.widget.Toast.makeText(context, "Disclaimer copied", android.widget.Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { showDisclaimer = false }) { Text("Close") }
            }
        )
    }

    if (showAppLicense) {
        val gplSummary = remember { APP_GPL3_NOTICE }
        AlertDialog(
            onDismissRequest = { showAppLicense = false },
            title = { Text("GNU General Public License v3.0") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = gplSummary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(gplSummary))
                        android.widget.Toast.makeText(context, "License notice copied", android.widget.Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { showAppLicense = false }) { Text("Close") }
            }
        )
    }

    if (showOpenSourceLicenses) {
        val licensesText by androidx.compose.runtime.produceState(initialValue = OPEN_SOURCE_LICENSES_NOTICE, showOpenSourceLicenses) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                loadBundledLicenseTexts(context) ?: OPEN_SOURCE_LICENSES_NOTICE
            }
        }
        AlertDialog(
            onDismissRequest = { showOpenSourceLicenses = false },
            title = { Text("Open Source & Third-Party Licenses") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = licensesText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(licensesText))
                        android.widget.Toast.makeText(context, "Licenses copied", android.widget.Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { showOpenSourceLicenses = false }) { Text("Close") }
            }
        )
    }
}

private val MIXTAPE_DISCLAIMER = """
Mixtape is an independent, non-commercial, open-source music client created for learning and research.

• No Affiliation: Mixtape is not connected to, sponsored by, endorsed by, or maintained by Google LLC, YouTube, YouTube Music, Spotify, Apple Inc., Last.fm, Discord Inc., or any related company.
• No Hosted Media: Mixtape does not host, mirror, or redistribute copyrighted audio on private servers. Playback streams and track metadata are retrieved directly from publicly accessible services at runtime.
• Trademarks: All brand names, icons, product names, and logos referenced in the app remain the property of their respective owners.
""".trimIndent()

private val APP_GPL3_NOTICE = """
Mixtape Android Music Player
Licensed under the GNU General Public License v3.0 (GPL-3.0), matching the license used by SimpMusic and LastWave.

Copyright (C) Mixtape contributors

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

Key conditions for GitHub & binary distribution:
• Anyone may run, study, share, and modify this software.
• Any redistributed binary (APK/AAB) or modified version published on GitHub or elsewhere must remain licensed under GPL-3.0 with complete corresponding source code and license notices preserved.

Full license text: see the root LICENSE file in the Mixtape repository or https://www.gnu.org/licenses/gpl-3.0.html
""".trimIndent()

private val OPEN_SOURCE_LICENSES_NOTICE = """
APPLICATION & COPYLEFT UPSTREAMS (GPL-3.0)
• Mixtape — GNU General Public License v3.0 (GPL-3.0)
• SimpMusic (maxrave-dev/SimpMusic) — GPL-3.0
  Spotify Canvas & TOTP integration, mesh backdrop & cache layout patterns
• LastWave (Clash-Projects/LastWave-Native) — GPL-3.0
  DSD decimation engine (lastwave::dsd) & playback architecture patterns
• InnerTune (z-huang/InnerTune) — GPL-3.0
  Vendored InnerTube backup search client (:innertune)
• InnerTubeX (MetrolistGroup/innertubex) — GPL-3.0
  Primary YouTube Music InnerTube API client
• QuackJS (MetrolistGroup/quackjs) — GPL-3.0
  JavaScript runtime for signature evaluation
• PipePipeExtractor (maxrave-dev/PipePipeExtractor) — GPL-3.0
  Fallback stream extraction library

PERMISSIVE LIBRARIES & AUDIO MODULES
• decent-usb-audio-driver (Copyright (c) 2026 Marcelo Silva, via LastWave) — MIT License
  Direct USB DAC usbdevfs audio driver
• AutoEq (jaakkopasanen/AutoEq) — MIT License
  Headphone ParametricEQ profiles & measurements attribution (oratory1990, crinacle, Rtings, Innerfidelity, Headphone.com Legacy, Kuulokenurkka, HypetheSonics, Super Review)
• Sentry Android SDK (getsentry/sentry-java) — MIT License
• AndroidX & Jetpack (Media3 / ExoPlayer, Compose UI & Material 3, Navigation, Room, DataStore, Lifecycle, Core KTX, Palette, ProfileInstaller) — Apache License 2.0
• Kotlin, Kotlinx Coroutines & Kotlinx Serialization (JetBrains) — Apache License 2.0
• Ktor Client (JetBrains) — Apache License 2.0
• OkHttp & Okio (Square, Inc.) — Apache License 2.0
• Coil (coil-kt) — Apache License 2.0
• Haze (chrisbanes/haze) — Apache License 2.0
• desugar_jdk_libs_nio (Google / OpenJDK) — GNU GPL v2 with Classpath Exception

TYPOGRAPHY (SIL OFL 1.1 — full texts in assets & third_party_licenses/)
• Plus Jakarta Sans — Copyright 2020 The Plus Jakarta Sans Project Authors (tokotype/PlusJakartaSans)
• Inter — Copyright 2016 The Inter Project Authors (rsms/inter)
• Montserrat — Copyright 2011 The Montserrat Project Authors (JulietaUla/Montserrat)
• Roboto Flex — Copyright 2017 The Roboto Flex Project Authors (TypeNetwork/Roboto-Flex)

OPTIONAL PROPRIETARY THIRD-PARTY SDK (NOT BUNDLED IN GPL-3.0 SOURCE)
• Discord Social SDK (discord_partner_sdk.aar) — Proprietary License (Discord Inc.)
  Optional separately obtained component for local Rich Presence; disabled cleanly when absent.
""".trimIndent()

private fun loadBundledLicenseTexts(context: android.content.Context): String? = runCatching {
    val assetFiles = listOf(
        "THIRD_PARTY_NOTICES.md",
        "AutoEq-NOTICE.txt",
        "decent-usb-audio-driver-MIT.txt",
        "Sentry-MIT.txt",
        "PlusJakartaSans-OFL.txt",
        "Inter-OFL.txt",
        "Montserrat-OFL.txt",
        "RobotoFlex-OFL.txt",
        "Apache-2.0.txt"
    )
    val sections = assetFiles.mapNotNull { name ->
        runCatching {
            context.assets.open(name).bufferedReader().use { it.readText().trim() }
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { content ->
            "============================================================\n$name\n============================================================\n$content"
        }
    }
    if (sections.isEmpty()) null else sections.joinToString("\n\n")
}.getOrNull()
