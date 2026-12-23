package com.example.ui

/**
 * When the app asks a new listener for their name: once the saved settings have been read and the entry screen is
 * done, if the name is still a placeholder (empty, "Guest" or "Listener") and they have not been asked before.
 * Someone who already has a real name is never asked, and nobody is asked twice.
 */
internal fun shouldAskForName(
    settingsLoaded: Boolean,
    entryFinished: Boolean,
    hasAskedForName: Boolean,
    userName: String
): Boolean =
    settingsLoaded && entryFinished && !hasAskedForName &&
        userName.trim().lowercase() in PLACEHOLDER_NAMES

private val PLACEHOLDER_NAMES = setOf("", "guest", "listener")
