package com.example.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.example.R

/** One selectable launcher icon. [alias] is the activity-alias declared in AndroidManifest.xml. */
data class AppLogo(
    val name: String,
    val tagline: String,
    val alias: String,
    @DrawableRes val preview: Int
)

val AppLogos: List<AppLogo> = listOf(
    AppLogo("Mixtape", "The original", "com.example.LauncherMixtape", R.drawable.logo_preview_mixtape),
    AppLogo("Static", "Ink on paper", "com.example.LauncherStatic", R.drawable.logo_preview_static),
    AppLogo("Mercury", "Liquid chrome", "com.example.LauncherMercury", R.drawable.logo_preview_mercury),
    AppLogo("Prism", "Light through glass", "com.example.LauncherPrism", R.drawable.logo_preview_prism),
    AppLogo("Nitrous", "Violet storm", "com.example.LauncherNitrous", R.drawable.logo_preview_nitrous)
)

fun appLogoByName(name: String): AppLogo = AppLogos.firstOrNull { it.name == name } ?: AppLogos.first()

/**
 * Enables the alias for [logo] and disables the others. The enable happens first so the app
 * always has at least one launcher entry. DONT_KILL_APP keeps playback alive; some launchers
 * take a few seconds to refresh the icon.
 */
fun applyAppLogo(context: Context, logo: AppLogo) {
    val pm = context.packageManager
    val target = ComponentName(context.packageName, logo.alias)
    if (pm.getComponentEnabledSetting(target) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
        pm.setComponentEnabledSetting(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    }
    AppLogos.filter { it.alias != logo.alias }.forEach {
        val c = ComponentName(context.packageName, it.alias)
        if (pm.getComponentEnabledSetting(c) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
            pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
