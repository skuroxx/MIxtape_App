# Mixtape v77: SimpMusic-style cache clears + PipePipe dependency (static edits; NOT built or run)

Source compared: SimpMusic `composeApp` (the uploaded zip has an empty `core/`, so `core/service/spotify`, the media
code and `CacheRepository` could not be read).

## Done (CODE: written, not compiled here)
- `cache/AppCaches.kt`: per-category size + clear (Player, Canvas, Thumbnails, Temp) and `clearAll`.
  Mirrors SimpMusic `SettingsViewModel.clearPlayerCache / clearCanvasCache / clearThumbnailCache`.
  Player clear goes through `AudioCache.clearSafely`, which keeps the playing and prepared-next streams.
- Library settings: three separate Clear rows with sizes, plus the existing "Clear Cache & Temporary Files" (all).
  Search index updated.
- SimpMusic's "Clear downloaded cache" is deliberately NOT ported: Mixtape downloads are saved tracks, not cache.
- PipePipe: `com.github.maxrave-dev:PipePipeExtractor:78e6f0d162` (SimpMusic's coordinate and commit) added to the
  version catalog and `:app`; nanojson forced to `c7a6c1c0...` in every project (SimpMusic's fix for a
  `NoSuchMethodError`); SimpMusic's proguard keep rules added.

## Not done
- No PipePipe call site. Its package is `dev.maxrave.pipepipe.extractor`, and its source is not in the zip, so the
  class and method names could not be checked. Writing an adapter blind would risk the build.
- Spotify canvas is NOT replaced. Mixtape's existing port (`canvas/SpotifyCanvasProvider.kt`) could not be diffed
  against the original because `core/service/spotify` is missing.
- Loudness: Mixtape's chain (YouTube `loudnessDb` -> ReplayGain -> `FallbackGainPlan`) is its own; SimpMusic's
  loudness code is in the missing `core`, so nothing was taken from it.
- Unverified: Gradle resolve of the JitPack artifact, R8 with the new dependency, APK size/method count.
