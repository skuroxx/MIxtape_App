# Mixtape v82 - Spotify Canvas login fix + guest attempt (static edits; NOT built or run)

Compared against maxrave-dev/SimpMusic (HEAD 04b39c5) and maxrave-dev/core `service/spotify`.

## Matches SimpMusic (verified, unchanged)
TOTP key (kotlin-onetimepassword base32-decodes, so the HMAC key is the ASCII digit text), secret list format and newest
entry (v61 on 2026-12-17), server-time -> /api/token (transport, then init), clienttoken body, Pathfinder searchTracks
hash, canvaz-cache protobuf request/response field numbers.

## Fixed
- Login false positive (SpotifyLoginActivity.checkForSession): any single long cookie on the sign-in page (e.g.
  `__Host-device_id`) passed `SpDcCookie.normalize` and was saved as sp_dc, so "Spotify connected" could fire before
  signing in and Canvas then failed with a bogus cookie. Now only a real `sp_dc=` pair counts
  (`SpDcCookie.fromCookieHeader`).
- Client token now always uses SimpMusic's client_id constant instead of the token response's `clientId`.

## Added
- Guest attempt (never-signed-in only): same hops with a cookie-less token. Failures are swallowed, never reach the gate
  or UI; a 401/403 pauses guest lookups 6 h, three other failures pause 30 min; guest timeout 8 s. Saved-but-expired
  sessions are not retried as guests. Spotify lyrics stay login-only.
- `SpotifyCredentialGate.isLoggedOut()` (default false, so existing fakes keep the old behaviour).

## Must verify on a device
1. Compile (no Gradle here), then run `SpotifyLoginModeTest` / `SpotifyTokenSourceTest`.
2. Whether Spotify serves guest tokens for canvaz-cache today (could not be tested from the sandbox). If refused, logs show
   "guest lookup refused" once, then Apple Music as before.
3. Real login round trip: sign in, confirm "Spotify connected" only appears after the sign-in finishes.
