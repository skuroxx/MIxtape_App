package com.example

/**
 * Which ACTION_VIEW data may be played as a shared audio file. MainActivity has several VIEW filters (audio files, and
 * the Discord OAuth redirect scheme, which is BROWSABLE). Only the schemes the audio filter declares may start playback;
 * anything else (such as the Discord redirect, or a scheme chosen by a web page) must not interrupt the user's music.
 */
internal fun isSharedAudioScheme(scheme: String?): Boolean =
    scheme.equals("content", ignoreCase = true) || scheme.equals("file", ignoreCase = true)
