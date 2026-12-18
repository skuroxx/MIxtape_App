# Mixtape v44 – Dual-mode Canvas: no-login (Apple Music) / login (Spotify sp_dc) (static edits; NOT built or run)

All UI lives in Settings > Integrations > "Motion & Video Loops".

## Behaviour
- No-login mode (default): "Animated artwork" switch always usable, "No account needed". Spotify provider returns nothing; Apple Music wins.
- Login mode: paste `sp_dc` in "Log in to Spotify". "Enable Canvas" goes from greyed to usable. Order: Spotify Canvas -> Apple Music (-> Tidal).
- 401/403 (token or API hop), or an `isAnonymous:true` token (dead cookie), => tokens dropped, provider fails quietly, resolver falls to Apple.
  No dialog/toast. Cool-down 15 min (DEGRADED); 3 strikes in a row => EXPIRED (stops asking; cookie kept; status text in Integrations only).
- Behaviour change: the old anonymous-token Spotify path (and embed-page fallback) is removed; Canvas now requires the cookie, per spec.

## Files
New: SpDcCookie.kt (pure parser), SpotifySession.kt (Keystore AES-GCM store, state flow), data/local/CanvasCacheDao.kt,
     tools/mixtape-spdc-extension/ (MV3 desktop helper), test canvas/SpotifyLoginModeTest.kt.
Changed: SpotifyCanvasProvider (cookie gate, SpotifySessionTokenSource), CanvasServices (session, Gated Apple/Tidal, cache hooks),
     CanvasCache (Room-backed), CanvasArtworkResolver (Stale fallback), Entities/PulseDatabase (v1->v2 MIGRATION, non-destructive),
     SettingComponents (`enabled`), IntegrationsSettingsScreen, NowPlayingSheet, Redactor (sp_dc), backup_rules + data_extraction_rules.

## Offline
Resolved URL + source stored in Room `canvas_cache` (survives restarts/OS cache clears). Videos are never expired, only marked stale and
used when the network fails. Video BYTES come from the shared ExoPlayer disk cache: a loop already played will replay offline;
one never played will not. (Pre-downloading MP4s would be a separate step.)

## Must verify on a device / real build
1. Compile (no Gradle in the authoring sandbox). `LocalClipboardManager` may be flagged deprecated on the newest Compose BOM.
2. Room migration 1->2 on an existing install (liked songs must survive).
3. Real sp_dc round trip: token mint, TOTP secret rotation, isAnonymous behaviour, canvaz hop.
4. Revoke the cookie (log out of Spotify in browser) and confirm silent fallback + EXPIRED text after 3 attempts.
