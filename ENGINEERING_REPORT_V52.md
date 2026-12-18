# Mixtape v52 (static edits; NOT compiled or run)
Resume last song (PlaybackSessionStore + controller), resume after calls (MusicPlaybackService interruption watch),
SponsorBlock fixes, beat-pulse backdrop (BeatPulse.kt), MarqueeText, animated 3-dots, settings search,
YouTube/Google sign-in (account/YouTubeAccountSession.kt + YouTubeLoginDialog.kt), Accounts block in Settings.
Discord Rich Presence: the existing PresenceBackend seam still needs the official Discord Social SDK + DISCORD_APPLICATION_ID.
Verify on device: compile, `testDebugUnitTest`, Google sign-in in the WebView, call-end resume, SponsorBlock on a real song.
