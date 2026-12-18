# Mixtape v42 – Stage 3 (Phase 1: Discord removal) – static edits only, NOT built or run

Removed: integrations/discord/ (DiscordGatewayRpc.kt, DiscordPresence.kt), security/WebViewPolicy.kt + its test (no WebView
bridge remains), Discord settings row + login dialog (IntegrationsSettingsScreen.kt), UserSettings.discordRichPresence and its
DataStore key, MusicPlaybackService attach/detach, PulseViewModel.setEnabled call, DISCORD_APPLICATION_ID (build.gradle.kts,
.env.example), @JavascriptInterface proguard rule (it was the only bridge in the app), backup exclusions for discord_rpc_prefs, README section.
Added: MixtapeApplication.onCreate deletes legacy "discord_rpc_prefs" (stored user tokens) on existing installs.
Kept: Redactor/SafeLog + tests; other WebViews (BotGuard / InnerTubeX poToken path) untouched and still need a security review.
Verification: repo-wide search shows only the wipe code and changelog history mention Discord; bracket balance checked on edited files.
Not verified: compilation, tests, behaviour of upgrade wipe on a device.
