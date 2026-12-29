package com.example.ui.settings

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes for the Settings hierarchy.
 * Supports full subscreen navigation (category list -> dedicated subscreen).
 */
sealed interface SettingsRoute {
    @Serializable
    data object Main : SettingsRoute

    @Serializable
    data object Connections : SettingsRoute

    @Serializable
    data object Appearance : SettingsRoute

    @Serializable
    data object Playback : SettingsRoute

    @Serializable
    data object SoundEq : SettingsRoute

    @Serializable
    data object Lyrics : SettingsRoute

    @Serializable
    data object Library : SettingsRoute

    @Serializable
    data object Integrations : SettingsRoute

    @Serializable
    data object Experimental : SettingsRoute

    @Serializable
    data object About : SettingsRoute

    @Serializable
    data object Updates : SettingsRoute

    @Serializable
    data object Stats : SettingsRoute
}
