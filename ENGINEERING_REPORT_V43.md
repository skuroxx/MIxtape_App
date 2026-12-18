# Mixtape v43 – cover consistency, new logo, Apple/SimpMusic-style lyrics page, new share flow (static edits; NOT built or run)

1. Cover mismatch: the full player replaced the cover with a catalogue master (Apple/Deezer/Tidal) even when it already had a
   real square cover, and the lookup could match a compilation album ("Badshah's Hitlist" instead of the "O'Sajna" cover).
   Now the catalogue lookup only runs when the cover is a plain YouTube video frame. The mini player reads
   ArtworkRegistry.peekUrl(track) (+ ArtworkRegistry.version so it refreshes when a better cover is remembered).
2. Logo: ic_app_logo_stitch.png deleted. New logo = drawable-nodpi/ic_app_logo.png; launcher icons regenerated
   (mipmap-*/ic_launcher[_round].png, adaptive foreground/monochrome PNGs in drawable-nodpi, black adaptive background);
   old vector foreground/monochrome removed; splash icon background set. "TAPE" wordmark colour now the logo purple.
3. Lyrics page (NowPlayingSheet, LyricsPageParts.kt, SyncedLyricsPane): song header (cover, title, artist, like, share, more),
   heavier depth blur + distance fade, palette button (backdrop Fluid/Cover/Colour + text size), compact controls
   (seek bar, white play disc, info + queue row) that tuck away while the lyrics are scrolled and return after ~2.6 s.
4. Select lines panel (lyrics/ui/LyricsLineSelectSheet.kt) and Share lyrics sheet (LyricsShareDialog.kt, rewritten):
   background swatches, header/bar layout, left/centre, text size, post/story, "Include song link", Save image, Share.
   LyricsCardRenderer: new params bgColor, headerOnTop, centered, textScale (old calls still work).
5. Three-dots menu (TrackActionsSheet): "More like this song" hidden in the player (showRadioAction=false); "Share song" and
   "Share lyrics" merged into one "Share music" row (song link or lyrics card).

Not done / to check on device: nothing here was compiled. Likely first things to look at: rememberSaveable of the
LyricsBackdropStyle enum, Crossfade top bar height (52 dp), and the card layout on very long lines.
