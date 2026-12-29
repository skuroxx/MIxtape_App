# V86: swiping the app away from Recents now stops playback

- Bug: `MusicPlaybackService.onTaskRemoved` kept playing whenever "Background playback" was on (the default),
  which contradicted the setting's own text ("Swiping the app away from Recents always stops playback").
- Fix: `onTaskRemoved` now always stops the watch, pauses both decks (also a mid-crossfade outgoing deck),
  releases audio focus and calls `pauseAllPlayersAndStopSelf()`, which removes the notification.
- "Background playback" keeps its meaning: it only controls leaving the app / locking the screen.
- Removed the now-unused `shouldPreservePlaybackOnTaskRemoved` and its unit test.
- "Resume last song" is unaffected: the controller saves the position when playback stops.
