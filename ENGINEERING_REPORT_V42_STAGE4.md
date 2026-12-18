# Mixtape v42 – Stage 4: official Discord integration scaffold (static edits; NOT built or run)

Added (integrations/discord/): PresenceData+PresenceMapper (pure, tested), PresenceBackend interface,
UnavailablePresenceBackend (default, honest), DiscordPresence (Player listener, enabled+available gating, de-dupes updates).
Wiring: UserSettings.discordRichPresence (+DataStore key), PulseViewModel.setEnabled, MusicPlaybackService attach/detach,
IntegrationsSettingsScreen row ("Soon" while no SDK; switch + Connect only when a real backend + Application ID exist),
DISCORD_APPLICATION_ID -> BuildConfig from .env ("0" = unconfigured).
Test added (not run): PresenceMapperTest.

STILL NEEDED to make it work (cannot be done in this sandbox):
1. Discord Developer Portal app + Application ID in .env.
2. Social SDK Android package + docs (native lib + headers), and a JNI/Kotlin bridge class implementing PresenceBackend,
   assigned to DiscordPresence.backend at startup. Native function names must come from the real SDK docs.
3. OAuth redirect registered in the portal; account-linking flow via the SDK's official login (no WebView, no token handling).
4. Add the SDK's token/prefs files to backup_rules.xml / data_extraction_rules.xml once their names are known.
5. Test on a real phone. Confirm Discord's terms allow a music app.
