# v47 (from v46)
- Notification small icon: monochrome Mixtape "M" (ic_stat_mixtape, 5 densities); old ic_music_notification removed.
- DJ-style crossfade: DjFilter.kt (own 24 dB/oct biquad LP/HP, 16-bit + float PCM), per-deck processor in AuraRenderersFactory,
  CrossfadeEngine.djMode + CrossfadeDeckHost.setDjFilters, "DJ-style transition" setting (default on, needs crossfade > 0).
- Spotify: in-app login (SpotifyLoginActivity, WebView, FLAG_SECURE, https-only, WebView wiped after capture) replaces cookie paste;
  cookie-helper extension removed. Session still sp_dc under the hood, stored encrypted.
- Spotify lyrics: SpotifyCanvasProvider.fetchLyricsLrc + SpotifyLyricsMapper, new source "Spotify" in MultiSourceLyricsProvider and picker,
  "Spotify lyrics" switch (spotifyLyrics pref).
- Tests added: DjFilterTest, SpotifyLyricsMapperTest. NOT compiled or run (no Android SDK in the sandbox).
- Not done: animated artwork quality review.
