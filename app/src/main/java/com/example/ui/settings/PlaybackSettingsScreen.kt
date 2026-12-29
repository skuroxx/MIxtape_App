package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.audio.AudioQualityProfile
import com.example.audio.eq.BypassModes
import com.example.data.model.UserSettings
import kotlin.math.roundToInt

@Composable
fun PlaybackSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit,
    audioQuality: AudioQualityProfile = AudioQualityProfile.HIGH,
    onSelectAudioQuality: (AudioQualityProfile) -> Unit = {},
    activeFormat: String = "",
    onOpenSoundEq: () -> Unit = {}
) {
    // Which bypass modes are on decides what is usable. Disabled rows keep their saved value; nothing is deleted.
    val modes = BypassModes.active(settings.soundOriginalQuality, settings.bitPerfectDac, settings.soundPureDirect)
    val direct = modes.isNotEmpty()
    val offWhile = BypassModes.offWhile(modes)
    val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsFocusEffect(settingsListState)
    SettingSubscreenScaffold(
        title = "Audio & Playback",
        onBack = onBack
    ) { paddingValues ->
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {

            item {
                SettingCategoryHeader(title = "Streaming quality")
            }

            // The real stream profiles: what YouTube Music serves, picked by the resolver at play time.
            item {
                SettingGroup {
                    SettingSlot {
                // High stream = JioSaavn 320 kbps; the rest play YouTube's own audio
                val highStream = StreamChoice("High stream", "320 kbps, falls back to YouTube if the song isn't found", AudioQualityProfile.HIGH, true)
                val choices = listOf(highStream) + AudioQualityProfile.menuChoices(audioQuality).map {
                    StreamChoice(
                        "YouTube ${it.displayName}",
                        if (it == AudioQualityProfile.HIGH) "Best YouTube audio" else it.subtitle,
                        it,
                        false
                    )
                }
                val current = if (audioQuality == AudioQualityProfile.HIGH && settings.soundPreferJioSaavn) highStream
                    else choices.first { !it.saavn && it.profile == audioQuality }
                SettingDropdownRow(
                    title = "Stream quality",
                    description = if (settings.soundOriginalQuality) "Temporarily using max quality while Original quality is on"
                        else current.subtitle,
                    leadingIcon = Icons.Default.HighQuality,
                    options = choices,
                    selected = current,
                    optionLabel = { it.label },
                    optionSubtitle = { it.subtitle },
                    onSelect = {
                        onUpdateSettings(settings.copy(soundPreferJioSaavn = it.saavn))
                        onSelectAudioQuality(it.profile)
                    },
                    enabled = !settings.soundOriginalQuality,
                    disabledReason = "Turn off Original quality in Sound & EQ first."
                )
            }
                    SettingSlot {
                val download = AudioQualityProfile.fromId(settings.downloadQuality)
                SettingDropdownRow(
                    title = "Download quality",
                    description = download.subtitle,
                    leadingIcon = Icons.Default.HighQuality,
                    options = AudioQualityProfile.menuChoices(download),
                    selected = download,
                    optionLabel = { it.displayName },
                    optionSubtitle = { it.subtitle },
                    onSelect = { onUpdateSettings(settings.copy(downloadQuality = it.id)) }
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Now playing",
                    description = if (activeFormat.isNotBlank()) activeFormat else "Play a song to see the exact stream format (codec, bitrate)",
                    leadingIcon = Icons.Default.GraphicEq
                )
            }
                    SettingSlot {
                SettingRow(
                    title = "Original quality",
                    description = if (settings.soundOriginalQuality) "On: stream quality, crossfade, loudness, volume and effects are bypassed. Tap to open the switch in Sound & EQ."
                    else "Off. Tap to open the temporary bypass switch in Sound & EQ.",
                    leadingIcon = Icons.Default.HighQuality,
                    onClick = onOpenSoundEq,
                    trailing = {
                        Text(
                            text = if (settings.soundOriginalQuality) "On" else "Off",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                }
            }

            item { SettingCategoryHeader(title = "Dolby Atmos") }

            item {
                SettingGroup {
                    SettingSlot { AtmosSettingsSection(settings = settings, onUpdateSettings = onUpdateSettings) }
                }
            }

            item { SettingCategoryHeader(title = "Audio mode") }

            item {
                SettingGroup {
                    SettingSlot {
                // Bit-perfect implies Pure Direct: show it on and lock it, but never overwrite the saved choice
                SettingSwitchRow(
                    title = "Pure Direct",
                    description = if (settings.bitPerfectDac) "On because Bit-perfect USB is on. Your own Pure Direct choice is kept."
                    else "Bypass the equalizer, preamp, loudness normalisation, crossfade and in-app volume for an untouched signal",
                    leadingIcon = Icons.Default.GraphicEq,
                    enabled = !settings.bitPerfectDac,
                    disabledReason = "Turn off Bit-perfect DAC first (it already includes Pure Direct).",
                    checked = settings.soundPureDirect || settings.bitPerfectDac,
                    onCheckedChange = { onUpdateSettings(settings.copy(soundPureDirect = it)) }
                )
            }
                    SettingSlot {
                val usb by com.example.player.SoundEngine.usbDac.collectAsState()
                SettingSwitchRow(
                    title = "USB DAC output",
                    description = usb?.let { "Connected: $it. Audio is routed to it automatically." }
                        ?: "Send audio to a USB DAC or USB headset whenever one is plugged in. None connected right now.",
                    leadingIcon = Icons.Default.HighQuality,
                    checked = settings.soundPreferUsbDac,
                    onCheckedChange = { onUpdateSettings(settings.copy(soundPreferUsbDac = it)) }
                )
            }
                    SettingSlot {
                val usb by com.example.player.SoundEngine.usbDac.collectAsState()
                val supported = android.os.Build.VERSION.SDK_INT >= 34
                SettingSwitchRow(
                    title = "Bit-perfect USB (Android 14+)",
                    description = when {
                        !supported -> "Needs Android 14 or newer. Your saved choice is kept."
                        usb == null -> "Ask a USB DAC for bit-perfect mixing: no resampling, mixing or software volume. Takes effect when a USB DAC is connected. Implies Pure Direct."
                        else -> "Ask $usb for bit-perfect mixing: no resampling, mixing or software volume. Implies Pure Direct."
                    },
                    leadingIcon = Icons.Default.Wifi,
                    enabled = supported,
                    disabledReason = "Needs Android 14 or newer.",
                    checked = settings.bitPerfectDac,
                    onCheckedChange = { onUpdateSettings(settings.copy(bitPerfectDac = it)) }
                )
            }
                    SettingSlot {
                val context = androidx.compose.ui.platform.LocalContext.current
                val status by com.example.player.usb.UsbDirectConfig.status.collectAsState()
                val supported = android.os.Build.VERSION.SDK_INT >= 29
                SettingSwitchRow(
                    title = "Direct USB output (experimental)",
                    description = when {
                        !supported -> "Needs Android 10 or newer. Your saved choice is kept."
                        settings.usbDirectOutput -> status
                        else -> "Stream straight to a USB DAC, bypassing Android's mixer and the sound engine (no EQ, ReplayGain or crossfade). Falls back to normal output if the DAC can't take the format."
                    },
                    leadingIcon = Icons.Default.Wifi,
                    enabled = supported,
                    disabledReason = "Not available on this Android version.",
                    checked = settings.usbDirectOutput,
                    onCheckedChange = { on ->
                        onUpdateSettings(settings.copy(usbDirectOutput = on))
                        if (on) runCatching {
                            val driver = com.decent.usbaudio.UsbAudioDevice.getInstance(context)
                            driver.findUsbAudioDevice()?.let { d -> if (!driver.hasPermission(d)) driver.requestPermission(d) { } }
                        }
                    }
                )
            }
                    if (settings.usbDirectOutput) SettingSlot {
                SettingSwitchRow(
                    title = "Native DSD over PCM (DoP)",
                    description = "Only for DACs that support DoP. The volume buttons do not work during DSD: set the level on the DAC first.",
                    leadingIcon = Icons.Default.HighQuality,
                    checked = com.example.playback.dsd.Dop.enabledForUi,
                    onCheckedChange = { com.example.playback.dsd.Dop.set(it) }
                )
            }
                }
            }

            if (settings.usbDirectOutput) {
            item {
                SettingGroup {
                    SettingSlot {
                    SettingSliderRow(
                        title = "Direct USB buffer",
                        description = "Larger buffers survive busy phones and fussy DACs; smaller ones react faster to pause and seek.",
                        leadingIcon = Icons.Default.Speed,
                        value = settings.usbDirectBufferMs.toFloat(),
                        valueRange = 40f..480f,
                        steps = 10,
                        valueLabel = { "${it.toInt()} ms" },
                        onValueChangeFinished = { onUpdateSettings(settings.copy(usbDirectBufferMs = com.example.player.usb.UsbDirectConfig.normalizeBufferMs(it.toInt()))) }
                    )
                }
                    SettingSlot {
                    SettingSwitchRow(
                        title = "Fixed volume (full scale)",
                        description = if (settings.usbDirectFixedVolume) "Sends full-scale audio and leaves volume to the DAC. This can be very loud: lower the DAC or amp first."
                        else "Follows the system media volume with a software gain, so the volume keys work. Turn on for an untouched signal.",
                        leadingIcon = Icons.AutoMirrored.Filled.VolumeUp,
                        checked = settings.usbDirectFixedVolume,
                        onCheckedChange = { onUpdateSettings(settings.copy(usbDirectFixedVolume = it)) }
                    )
                }
                }
            }
            }

            item { SettingCategoryHeader(title = "Headphones & network") }

            item {
                val extras = com.example.player.PlaybackExtras.values
                fun save(v: com.example.player.PlaybackExtras.Values) = com.example.player.PlaybackExtras.set(v)
                SettingGroup {
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Crossfeed",
                            description = "Blends a little of each side into the other, for headphones",
                            checked = extras.crossfeed,
                            onCheckedChange = { save(extras.copy(crossfeed = it)) }
                        )
                    }
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Mono audio",
                            description = "Same sound in both ears",
                            checked = extras.mono,
                            onCheckedChange = { save(extras.copy(mono = it)) }
                        )
                    }
                    SettingSlot {
                        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            val percent = kotlin.math.abs(extras.balance * 100).toInt()
                            androidx.compose.material3.Text(
                                "Balance: " + if (percent == 0) "Centre" else "$percent% " + if (extras.balance < 0) "left" else "right",
                                style = MaterialTheme.typography.titleMedium
                            )
                            androidx.compose.material3.Slider(
                                value = extras.balance,
                                // snaps to the centre so it is easy to get back to
                                onValueChange = { save(extras.copy(balance = if (kotlin.math.abs(it) < 0.05f) 0f else it)) },
                                valueRange = -1f..1f
                            )
                        }
                    }
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Weak network fallback",
                            description = "If High keeps buffering, continue at Normal for a while",
                            checked = extras.weakNetworkFallback,
                            onCheckedChange = { save(extras.copy(weakNetworkFallback = it)) }
                        )
                    }
                    SettingSlot {
                        SettingSwitchRow(
                            title = "Preload next songs on Wi-Fi",
                            description = "Keeps the next three songs ready for patchy signal",
                            checked = extras.deepPreload,
                            onCheckedChange = { save(extras.copy(deepPreload = it)) }
                        )
                    }
                }
            }

            item { SettingCategoryHeader(title = "Output format") }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSwitchRow(
                    title = "Hi-res output (32-bit float)",
                    description = if (settings.soundOriginalQuality) "Requested by Original quality while it is on. Your own choice is kept."
                    else "Keep decoded audio in floating point for the cleanest path to the DAC. Takes effect after you restart the app.",
                    leadingIcon = Icons.Default.HighQuality,
                    enabled = !settings.soundOriginalQuality,
                    disabledReason = "Turn off Original quality in Sound & EQ first.",
                    checked = settings.soundHiResOutput || settings.soundOriginalQuality,
                    onCheckedChange = { onUpdateSettings(settings.copy(soundHiResOutput = it)) }
                )
            }
                }
            }

            item {
                OutputFormatStatusCard(requested = settings.soundHiResOutput, originalQuality = settings.soundOriginalQuality)
            }

            item { SettingCategoryHeader(title = "Volume & loudness") }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSliderRow(
                    title = "Player volume",
                    description = offWhile ?: "Master gain inside Mixtape, on top of the phone volume",
                    leadingIcon = Icons.AutoMirrored.Filled.VolumeUp,
                    value = settings.inAppGlassVolume,
                    valueRange = 0.2f..1.0f,
                    steps = 15,
                    valueLabel = { "${(it * 100).roundToInt()}%" },
                    onValueChangeFinished = { onUpdateSettings(settings.copy(inAppGlassVolume = it)) },
                    enabled = !direct,
                    disabledReason = "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first."
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Audio Normalization (ReplayGain / EBU R128)",
                    description = offWhile ?: "Keep loudness consistent between quiet lossless masters and loud releases without squashing dynamics",
                    leadingIcon = Icons.Default.NetworkCheck,
                    enabled = !direct,
                    disabledReason = "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first.",
                    checked = settings.audioNormalization,
                    onCheckedChange = { onUpdateSettings(settings.copy(audioNormalization = it)) }
                )
            }
                }
            }

            if (settings.audioNormalization) {
            item {
                SettingGroup {
                    SettingSlot {
                    val targets = listOf(-14, -16, -18)
                    SettingDropdownRow(
                        title = "Target loudness level",
                        description = offWhile ?: "-14 LUFS is standard streaming loudness; -16 / -18 LUFS gives audiophile releases extra headroom",
                        leadingIcon = Icons.Default.Tune,
                        options = targets,
                        selected = settings.loudnessTargetLufs.takeIf { it in targets } ?: -14,
                        optionLabel = { "$it LUFS" },
                        onSelect = { onUpdateSettings(settings.copy(loudnessTargetLufs = it)) },
                        enabled = !direct,
                        disabledReason = "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first."
                    )
                }
                }
            }
            }

            item { SettingCategoryHeader(title = "Transitions") }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSliderRow(
                    title = "Crossfade",
                    description = offWhile ?: "Simultaneously fades out the ending track while blending in the next track for a seamless overlap. Dolby Atmos tracks can't be blended, so they always play gapless instead.",
                    leadingIcon = Icons.Default.Timelapse,
                    value = settings.crossfadeSeconds.toFloat(),
                    valueRange = 0f..12f,
                    steps = 11,
                    valueLabel = { if (it < 0.5f) "Off" else "${it.toInt()} s" },
                    onValueChangeFinished = { onUpdateSettings(settings.copy(crossfadeSeconds = it.toInt())) },
                    enabled = !direct,
                    disabledReason = "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first."
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Crossfade curve",
                    description = when {
                        direct -> offWhile
                        settings.crossfadeSeconds > 0 -> "Shape how outgoing and incoming tracks overlap"
                        else -> "Enable Crossfade above to choose an overlap curve"
                    },
                    leadingIcon = Icons.Default.Tune,
                    options = com.example.player.CrossfadeCurve.labels,
                    selected = settings.crossfadeCurve.takeIf { it in com.example.player.CrossfadeCurve.labels } ?: "Smooth S-Curve",
                    optionLabel = { it },
                    onSelect = { onUpdateSettings(settings.copy(crossfadeCurve = it, djTransition = it == "DJ EQ Cut" || settings.djTransition)) },
                    enabled = !direct && settings.crossfadeSeconds > 0,
                    disabledReason = if (direct) "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first." else "Set Crossfade above 0 seconds first."
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "DJ-style transition",
                    description = when {
                        direct -> offWhile
                        settings.crossfadeSeconds > 0 -> "Low-pass and high-pass filter sweeps during the crossfade: the old song gets muffled while the new one opens up, like a DJ mix"
                        else -> "Turn Crossfade on first. Then the old song is filtered out while the new one opens up, like a DJ mix"
                    },
                    leadingIcon = Icons.Default.GraphicEq,
                    enabled = !direct && settings.crossfadeSeconds > 0,
                    disabledReason = if (direct) "Turn off " + com.example.audio.eq.BypassModes.labels(modes) + " (Sound & EQ) first." else "Set Crossfade above 0 seconds first.",
                    checked = settings.djTransition,
                    onCheckedChange = { on ->
                        // The "DJ EQ Cut" curve is the DJ transition: turning the switch off moves to the normal curve.
                        val curve = if (!on && settings.crossfadeCurve == "DJ EQ Cut") "Smooth S-Curve" else settings.crossfadeCurve
                        onUpdateSettings(settings.copy(djTransition = on, crossfadeCurve = curve))
                    }
                )
            }
                }
            }

            item {
                SettingCategoryHeader(title = "Queue & Autoplay")
            }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSwitchRow(
                    title = "Autoplay Similar Songs",
                    description = "When the current queue finishes, seamlessly discover and play related tracks based on previous songs",
                    leadingIcon = Icons.Default.AutoAwesome,
                    checked = settings.autoplaySimilarSongs,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoplaySimilarSongs = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Auto-Clear Played Songs from Queue",
                    description = "Automatically remove completed songs from the queue as you listen so only upcoming tracks remain",
                    leadingIcon = Icons.Default.ClearAll,
                    checked = settings.autoClearPlayedTracks,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoClearPlayedTracks = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Shuffle Unplayed First",
                    description = "Shuffle plays every song once before any song repeats",
                    leadingIcon = Icons.Default.Sync,
                    checked = settings.shuffleUnplayedFirst,
                    onCheckedChange = { onUpdateSettings(settings.copy(shuffleUnplayedFirst = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Background Playback",
                    description = "Keep playing when you leave the app or lock the screen. Off: music pauses as soon as you leave the app. Swiping the app away from Recents always stops playback.",
                    leadingIcon = Icons.Default.PlayArrow,
                    checked = settings.backgroundPlayback,
                    onCheckedChange = { onUpdateSettings(settings.copy(backgroundPlayback = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Resume Last Song on Start",
                    description = "Reopen the last queue and song at the spot where you left it. Press play to continue.",
                    leadingIcon = Icons.Default.PlayArrow,
                    checked = settings.resumeLastSession,
                    onCheckedChange = { onUpdateSettings(settings.copy(resumeLastSession = it)) }
                )
            }
                    SettingSlot {
                val context = androidx.compose.ui.platform.LocalContext.current
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                var unrestricted by remember { mutableStateOf(com.example.player.BatteryOptimization.isIgnoring(context)) }
                // coming back from the system dialog: re-check
                androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                        if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            unrestricted = com.example.player.BatteryOptimization.isIgnoring(context)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(obs)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                }
                SettingRow(
                    title = "Unrestricted Battery Use",
                    description = if (unrestricted) "Allowed: Android will not stop playback in the background"
                    else "Recommended: stops Android from freezing the player after a while in the background",
                    leadingIcon = Icons.Default.NetworkCheck,
                    onClick = { if (!unrestricted) com.example.player.BatteryOptimization.request(context) },
                    trailing = {
                        Text(
                            text = if (unrestricted) "On" else "Allow",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
                }
            }

            item { SettingCategoryHeader(title = "Tempo & skipping") }

            item {
                SettingGroup {
                    SettingSlot {
                SettingSliderRow(
                    title = "Playback speed",
                    description = "Tempo of the music (pitch follows the pitch slider)",
                    leadingIcon = Icons.Default.Speed,
                    value = settings.playbackSpeed,
                    valueRange = 0.5f..2.0f,
                    steps = 29,
                    valueLabel = { String.format(java.util.Locale.US, "%.2fx", it) },
                    onValueChangeFinished = { onUpdateSettings(settings.copy(playbackSpeed = (it * 20f).roundToInt() / 20f)) }
                )
            }
                    SettingSlot {
                SettingSliderRow(
                    title = "Playback pitch",
                    description = "Raise or lower the pitch without changing the tempo",
                    leadingIcon = Icons.Default.GraphicEq,
                    value = settings.playbackPitch,
                    valueRange = 0.5f..2.0f,
                    steps = 29,
                    valueLabel = { String.format(java.util.Locale.US, "%.2fx", it) },
                    onValueChangeFinished = { onUpdateSettings(settings.copy(playbackPitch = (it * 20f).roundToInt() / 20f)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Skip silence",
                    description = "Cut silent gaps and long quiet intros inside tracks",
                    leadingIcon = Icons.Default.PlayArrow,
                    checked = settings.skipSilence,
                    onCheckedChange = { onUpdateSettings(settings.copy(skipSilence = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Skip Music-Video Intros & Outros",
                    description = "Use SponsorBlock chapters on YouTube uploads to jump past non-musical spoken intros and long outros",
                    leadingIcon = Icons.Default.Timelapse,
                    checked = settings.skipIntrosOutros,
                    onCheckedChange = { onUpdateSettings(settings.copy(skipIntrosOutros = it)) }
                )
            }
                    SettingSlot {
                SettingSwitchRow(
                    title = "Offline mode",
                    description = "Play only downloaded, on-device and fully cached songs and never use the network. Songs that are not available offline are skipped. Handy on flights and in poor signal",
                    leadingIcon = Icons.Default.Tune,
                    checked = settings.offlineMode,
                    onCheckedChange = { onUpdateSettings(settings.copy(offlineMode = it)) }
                )
            }
                    SettingSlot {
                SettingDropdownRow(
                    title = "Prefetch on mobile data",
                    description = "How much of the next songs is loaded ahead when you are not on Wi-Fi. Wi-Fi only can add a short pause between songs on mobile data",
                    leadingIcon = Icons.Default.Tune,
                    options = com.example.player.PrefetchDataPolicy.labels,
                    selected = com.example.player.PrefetchDataPolicy.fromLabel(settings.prefetchOnMobileData).label,
                    optionLabel = { it },
                    onSelect = { onUpdateSettings(settings.copy(prefetchOnMobileData = it)) }
                )
            }
                }
            }

            item { SettingCategoryHeader(title = "Advanced audio") }

            item {
                SettingGroup {
                    SettingSlot {
                SettingRow(
                    title = "Sound & EQ",
                    description = "Preamp, equalizer, AutoEq headphone correction, custom EQ, per-output profiles, Original quality and diagnostics",
                    leadingIcon = Icons.Default.Equalizer,
                    onClick = onOpenSoundEq
                )
            }
                }
            }
        }
    }
}

private data class StreamChoice(val label: String, val subtitle: String, val profile: AudioQualityProfile, val saavn: Boolean)
