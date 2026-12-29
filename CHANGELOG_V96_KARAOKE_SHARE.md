# v96 – Karaoke share, Mixtape logo, theater blend

## Share lyrics
- **Output selector** (Lyrics mode, synced lyrics): *Image* · *Karaoke video* · *Audio*.
  - **Karaoke video**: story-size MP4, the selected lines light up word by word (line by line when only line timing exists),
    progress bar and timestamps move with the song, cover drifts in slowly. The real music for exactly that stretch is cut
    from the song and muxed in, so picture and audio have the same length (selected lines + 0.6 s lead-in + 0.8 s tail, max 60 s).
  - **Audio**: Save / Share give the song clip as `.m4a`; *Stories* sends the card as a video with that music (Instagram only
    accepts video as a story background).
  - Live animated preview of the video inside the sheet; progress + Cancel while exporting.
- **Real timestamp**: the card now shows the time of the selected lyric in the song (not the time you pressed share).
- **Mixtape logo**: the white note-M + wordmark lockup (vector, `ic_mixtape_logo_white.xml`, also `mixtape_logo_white.svg`)
  replaces the text tag / bitmap icon on every card, including the Instagram-style Glass pill and the Quote card.
- **Old cards are back in the picker**: Glass, Quote, Classic, Midnight, Paper.
- Stories / Save / Share work for all three outputs (Movies/Mixtape, Music/Mixtape).

## Audio source
Downloaded file first, otherwise the bytes ExoPlayer cached (read through the same cache factory). Any codec is decoded,
trimmed at sample level, faded and encoded to AAC-LC. If the song has never been played or downloaded and there is no network,
the video exports without music (toast) and the audio clip says why it can't be made.

## Theater mode
- The cover now fades into the lyrics with an eased (smoothstep) mask instead of a linear one.
- A tiny, smooth copy of the cover's colours continues behind the lyrics panel with a soft scrim, so artwork and live lyrics
  read as one surface.

## Files
New: `KaraokeModels.kt`, `LyricsClipAudio.kt`, `KaraokeVideoExporter.kt`, `KaraokeTimelineTest.kt`, two vector drawables.
Changed: `LyricsCardRenderer.kt`, `LyricsShareDialog.kt`, `NowPlayingSheet.kt`, `TheaterModeScreen.kt`.
