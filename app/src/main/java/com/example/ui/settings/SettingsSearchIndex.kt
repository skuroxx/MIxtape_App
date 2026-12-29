package com.example.ui.settings

/** One searchable setting: where it lives, what it is called and what it does. */
data class SettingsSearchEntry(
    val route: SettingsRoute,
    val section: String,
    val title: String,
    val description: String,
    val keywords: String = "",
    /** Title of the row on the page to scroll to and flash, when it differs from [title] (see SettingsFocus). */
    val focus: String = title
) {
    /** Name of the settings page the entry lives on, for the result subtitle. */
    val pageName: String
        get() = when (route) {
            SettingsRoute.Appearance -> "Appearance & Visuals"
            SettingsRoute.Playback -> "Audio & Playback"
            SettingsRoute.Lyrics -> "Lyrics"
            SettingsRoute.Library -> "Library & Content"
            SettingsRoute.Integrations -> "Integrations"
            SettingsRoute.Experimental -> "Experimental Features"
            SettingsRoute.About -> "About"
            SettingsRoute.Updates -> "App Updates"
            SettingsRoute.SoundEq -> "Sound & EQ"
            else -> "Settings"
        }
}

/** Pure search over [entries]: every word typed must match the title, section, description or keywords. */
object SettingsSearch {
    fun search(query: String, source: List<SettingsSearchEntry> = entries): List<SettingsSearchEntry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return source.mapNotNull { e ->
            val title = e.title.lowercase()
            val rest = (e.section + " " + e.description + " " + e.keywords).lowercase()
            var score = 0
            for (w in words) {
                score += when {
                    title.startsWith(w) -> 5
                    title.contains(w) -> 3
                    rest.contains(w) -> 1
                    else -> return@mapNotNull null
                }
            }
            e to score
        }.sortedByDescending { it.second }.map { it.first }.take(25)
    }

    private val curated: List<SettingsSearchEntry> = listOf(
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Theme mode", "System follows your phone. AMOLED uses pure black.", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "UI Theme", "Glass UI uses Liquid Glass and floating pills. Material 3 Expressive uses tonal surfaces and wavy loaders.", "glass ui material 3 expressive"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Lyrics text style", "Choose typography personality for synced and static lyrics", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Bold Fonts & Rich Typography", "Makes all headings, body text and synchronized lyrics thicker and bolder", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Adapt to song colours", "On: the app takes the colour of the cover that is playing. Off: your accent palette is used everywhere.", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Accent palette", "Choosing a palette turns off song colours so it can show", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "iOS-Style Translucent Material", "Managed by Glass UI. Material 3 Expressive uses clean tonal surfaces.", "glass ui blur"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Lightweight / Classic Effects", "Turn off live Haze blur, Liquid Glass refraction, and GPU swirl shaders for locked 60/120fps and lower battery use", "performance fps lag classic blur battery smooth"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "Dynamic Song Wallpaper", "Tint background atmosphere, seekbars, and glows with current song colors", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Dolby Atmos", "Dolby Atmos", "Play genuine Atmos versions of tracks from your Atmos addon", "atmos dolby spatial surround eac3 joc addon"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Theme & Typography", "App logo", "Choose the icon shown on your home screen", "icon launcher logo nitrous mercury prism static mixtape"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Modern Floating Docks Navigation", "Material 3 uses a floating Material 3 navigation bar.", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Hide Navigation Tabs", "Hide bottom tabs for an edge-to-edge, distraction-free viewing experience", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Edge to Edge Mini Player Artwork", "Let the cover fill the end of the mini player. Off puts it inside with a margin", "circle"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Square Mini Player Artwork", "Use a square cover in the mini player instead of a circle", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Mini Player Seekbar", "Show song progress as a ring around the cover, a half ring, a bottom line, or not at all", "progress ring wavy"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Swipe Mini Player to Skip", "Swipe left/right on the mini player to change tracks, or swipe down to pause", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Navigation & Dock", "Tap Mini Player Cover for Lyrics", "Tapping the mini player cover opens Now Playing straight to live lyrics", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Artwork & Dynamic Canvas", "Artwork Resolution", "Choose cover art sharpness. Lower resolutions reduce RAM and GPU usage.", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Artwork & Dynamic Canvas", "Full-Screen Edge-to-Edge Artwork", "Bleed static and animated cover art edge-to-edge behind the player controls", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Album Screen", "Album Layout", "Square edge-to-edge cover that melts into the cover colour, centred title, Shuffle / Play / Add buttons", "album screen layout cover"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Album Screen", "Album Colour", "Where the album page colour comes from: the cover as it is, a more vivid version, a dark tint of it, or plain black", "album colour color background vivid black"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Album Screen", "Album Track Rows", "Show a track number or a small cover at the start of each song", "album track numbers covers"),
        SettingsSearchEntry(SettingsRoute.Appearance, "Artwork & Dynamic Canvas", "Gradient Blur on Artwork", "Soften the lower part of the cover while no video is playing", ""),
        SettingsSearchEntry(SettingsRoute.Appearance, "Artwork & Dynamic Canvas", "Tactile Haptics", "Subtle tactile click feedback for scrubbing seekbars and tapping buttons", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Streaming quality", "Stream quality", "", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Streaming quality", "Download quality", "", "saavn jiosaavn"),
        SettingsSearchEntry(SettingsRoute.Playback, "Streaming quality", "Now playing", "", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Autoplay Similar Songs", "When the current queue finishes, seamlessly discover and play related tracks based on previous songs", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Auto-Clear Played Songs from Queue", "Automatically remove completed songs from the queue as you listen so only upcoming tracks remain", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Shuffle Unplayed First", "Shuffle plays every song once before any song repeats", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Background Playback", "Keep playing when you leave the app or lock the screen. Off: music pauses as soon as the app is closed.", "background service notification"),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Unrestricted Battery Use", "Allowed: Android will not stop playback in the background", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Crossfade", "Simultaneously fades out the ending track while blending in the next track for a seamless overlap", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "Crossfade curve", "", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Queue & Autoplay", "DJ-style transition", "", ""),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Equalizer", "", ""),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Tone Boost", "Brighter treble or more bass: off, crisp, punch or heavy", "kick boost"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Studio Clarity", "Less low-mid mud, with a little more presence, air and depth", "clarity studio master air detail"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Play through", "Choose the output the music is sent to: speaker, Bluetooth, wired headphones or a USB DAC", "output device speaker bluetooth headphones usb dac route switch audio device"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Connect a device", "Pair a Bluetooth speaker or headphones in Android's settings", "bluetooth pair connect speaker headphones"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "EQ preset", "Choose an equalizer profile", ""),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "AutoEq headphone correction", "Correct your headphones towards a neutral sound with a profile from the AutoEq project", "autoeq auto eq headphone correction oratory1990 crinacle rtings parametric profile import"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Preamp", "Raise (+) with a loudness boost or lower (-) the whole signal before the output", ""),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Switch profile automatically", "Load a different EQ for Bluetooth, wired headphones, USB DAC or the phone speaker", "output device bluetooth wired usb dac speaker headphones profile automatic switch"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Per-output EQ profiles", "Separate EQ and AutoEq settings for each output", "device speaker bluetooth wired usb dac per output profile customize", focus = "Switch profile automatically"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "AutoEq correction strength", "Reduce headphone correction without turning it off", "autoeq strength intensity slider percent correction", focus = "Correction strength"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Frequency response graph", "Measured, target and corrected response of the applied EQ", "graph curve response frequency measured target corrected", focus = "Frequency response"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Custom parametric EQ", "Edit bands: filter type, frequency, gain and Q; import and export", "parametric equalizer bands peak shelf frequency gain q import export preset"),
        SettingsSearchEntry(SettingsRoute.SoundEq, "Sound & EQ", "Audio diagnostics", "Output, sample rate, DSP state, underruns and errors", "diagnostics underrun errors sample rate channels dsp status debug"),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Skip silence", "Cut silent gaps and long quiet intros inside tracks", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Skip Music-Video Intros & Outros", "Use SponsorBlock chapters on YouTube uploads to jump past non-musical spoken intros and long outros", "sponsorblock sponsor block skip intro outro"),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Pure Direct", "Bypass the equalizer, preamp, loudness normalisation and in-app volume for an untouched signal", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "USB DAC output", "", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Bit-perfect USB (Android 14+)", "Ask a USB DAC for bit-perfect mixing: no resampling, mixing or software volume. Implies Pure Direct.", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Hi-res output (32-bit float)", "Keep decoded audio in floating point for the cleanest path to the DAC. Applies the next time the app starts.", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Playback speed", "Tempo of the music (pitch follows the pitch slider)", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Playback pitch", "Raise or lower the pitch without changing the tempo", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Player volume", "Master gain inside Mixtape, on top of the phone volume", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Audio Normalization (ReplayGain / EBU R128)", "Keep loudness consistent between quiet lossless masters and loud releases without squashing dynamics", ""),
        SettingsSearchEntry(SettingsRoute.Playback, "Sound engine", "Target loudness level", "-14 LUFS is standard streaming loudness; -16 / -18 LUFS gives audiophile releases extra headroom", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Display & 60 FPS Engine", "Font Size Scale", "Make lyrics larger or smaller", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Display & 60 FPS Engine", "Bold Lyrics Typography", "Make active and background lyric words bolder and more legible", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Display & 60 FPS Engine", "Animated Fluid Rotating Artwork in Lyrics", "Show rotating album artwork floating in lyrics view with ambient fluid gradient backdrop", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Display & 60 FPS Engine", "Animation & Syllable Engine", "", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Sync & Timing", "Time Sync Offset", "Synchronized", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Language & Multi-Lingual", "Romanization", "Convert Romaji, Pinyin, Hangul, and Cyrillic to phonetic Latin script", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Language & Multi-Lingual", "Translations", "Render translated lines underneath synchronized lyrics when available", ""),
        SettingsSearchEntry(SettingsRoute.Lyrics, "Provider Pipeline & Fallback", "Preferred Provider / Fallback", "Prioritize provider for synced TTML / LRC timestamps with robust LRCLIB fallback", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Playlist Import", "Import Spotify & YT Music Playlist", "Paste a Spotify or YouTube Music playlist link to import all tracks into your queue", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Local Files & Storage", "Include Local Audio Files", "Adds an \\\"On this device\\\" playlist with the songs stored on your phone: FLAC, WAV, ALAC, MP3, AAC, OGG (Library > Playlists)", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Local Files & Storage", "Custom Download Folder", "Choose where downloaded songs are saved", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Downloads & Offline", "Downloads", "Songs are saved in the app's Music folder for offline listening. Use the download button in the player.", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Downloads & Offline", "Offline Cache Limit", "Storage reserved for pre-buffered audio", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Downloads & Offline", "Cache liked songs", "Keeps your newest liked songs saved in the offline cache so they keep playing on a bad connection. Only on Wi-Fi / unmetered networks; uses the cache limit above.", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Downloads & Offline", "Cache Top 25 Most Played + Liked on Wi-Fi", "Smart rule: keep your 25 most played songs & favorites pre-cached automatically over Wi-Fi", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Export Backup (.mixtape.json)", "Save Playlists, Liked Songs, Listening Stats, Per-Song EQ, and Settings to a portable file (never includes account cookies)", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Restore from Backup", "Import and merge playlists, likes, play counts, and visual/audio preferences from a .mixtape JSON file", ""),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Clear Player cache", "Delete pre-buffered audio. The song playing and the next one are kept.", "", focus = "Player cache"),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Clear Canvas cache", "Delete canvas and animated-artwork videos and remembered canvas lookups.", "", focus = "Canvas cache"),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Clear Thumbnail cache", "Delete cached album artwork.", "", focus = "Thumbnail cache"),
        SettingsSearchEntry(SettingsRoute.Library, "Backup & Restore", "Clear Everything above and temporary files", "Everything above plus temporary files. Downloads and playlists are kept.", "", focus = "Everything above and temporary files"),
        SettingsSearchEntry(SettingsRoute.Integrations, "Social & Scrobbling", "Last.fm Scrobbler", "Needs a Last.fm sign-in. Not available in this beta.", ""),
        SettingsSearchEntry(SettingsRoute.Integrations, "Social & Scrobbling", "Discord Rich Presence", "Show what you are listening to on your Discord profile (song, artist & elapsed bar).", "discord rpc rich presence"),
        SettingsSearchEntry(SettingsRoute.Integrations, "Motion & Video Loops", "Animated artwork", "Looping cover videos from Apple Music. No account needed", ""),
        SettingsSearchEntry(SettingsRoute.Integrations, "Motion & Video Loops", "Enable Canvas", "", ""),
        SettingsSearchEntry(SettingsRoute.Integrations, "Motion & Video Loops", "Spotify lyrics", "", ""),
        SettingsSearchEntry(SettingsRoute.About, "Engine & Architecture", "Media Transport", "AndroidX Media3 / ExoPlayer with DASH, HLS & direct transport", ""),
        SettingsSearchEntry(SettingsRoute.About, "Engine & Architecture", "Design System", "Obsidian Glass UI with refractive surfaces and fluid typography", ""),
        SettingsSearchEntry(SettingsRoute.About, "Engine & Architecture", "Playback & Source Diagnostics", "Inspect live codec/bitrate, LUFS loudness, Spotify session health, lyrics status, and cache usage", ""),
        SettingsSearchEntry(SettingsRoute.About, "Legal & Open Source", "App License (GPL-3.0)", "GNU General Public License v3.0 — same license used by SimpMusic and LastWave", "gpl gplv3 gpl-3.0 license licence simpmusic lastwave github"),
        SettingsSearchEntry(SettingsRoute.About, "Legal & Open Source", "Open Source Licenses", "GPL-3.0, Apache 2.0, MIT, SIL OFL 1.1, and third-party SDK notices", "licenses licences open source legal notices copyright"),
        SettingsSearchEntry(SettingsRoute.Updates, "App Updates", "Check for updates", "Check GitHub for new stable Mixtape releases, verify signatures, and install updates", "update version release download install stable channel"),
        SettingsSearchEntry(SettingsRoute.Updates, "App Updates", "Automatic update checks", "Periodically check for stable updates in the background", "auto update notification channel"),
        SettingsSearchEntry(SettingsRoute.Experimental, "Experimental Features", "Fluid Stereo", "Wide, moving stereo field", "fluid stereo spatial", focus = "Fluid Stereo: Sound That Flows"),
        SettingsSearchEntry(SettingsRoute.Experimental, "Experimental Features", "3D Spatial Audio", "Head-tracked spatial sound", "3d spatial surround", focus = "3D Spatial Audio — Sound All Around You"),
        SettingsSearchEntry(SettingsRoute.Experimental, "Experimental Features", "Skull Crusher", "Extra bass boost", "bass skull crusher", focus = "Skull Crusher — Extreme Bass"),
    )

    /** The hand-written entries, plus every settings row the build found that none of them already points at. */
    val entries: List<SettingsSearchEntry> = curated + GeneratedSettingsIndex.entries.filter { found ->
        curated.none { it.route == found.route && (it.title.equals(found.title, true) || it.focus.equals(found.title, true)) }
    }
}
