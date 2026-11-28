// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.settings

import androidx.annotation.StringRes
import app.nectarlink.android.R

/** A setting search can find (#522): the section it's in and its title. */
internal data class SettingsSearchEntry(val section: String, @StringRes val title: Int)

/** Every setting this build shows, by section. */
internal val SETTINGS_SEARCH_INDEX: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry("appearance", R.string.settings_appearance),
    SettingsSearchEntry("appearance", R.string.settings_theme),
    SettingsSearchEntry("appearance", R.string.theme_hive),
    SettingsSearchEntry("appearance", R.string.theme_bloom),
    SettingsSearchEntry("appearance", R.string.theme_graphite),
    SettingsSearchEntry("appearance", R.string.settings_mode),
    SettingsSearchEntry("appearance", R.string.settings_language),
    SettingsSearchEntry("appearance", R.string.settings_comb_motion),
    SettingsSearchEntry("appearance", R.string.settings_amoled),
    SettingsSearchEntry("appearance", R.string.settings_theme_artwork_color),
    SettingsSearchEntry("appearance", R.string.settings_dynamic_color),
    SettingsSearchEntry("appearance", R.string.settings_home_card_color),
    SettingsSearchEntry("devices", R.string.settings_devices),
    SettingsSearchEntry("devices", R.string.settings_own_name),
    SettingsSearchEntry("devices", R.string.unlock_pc_toggle),
    SettingsSearchEntry("devices", R.string.companion_wake_title),
    SettingsSearchEntry("devices", R.string.guide_away_title),
    SettingsSearchEntry("devices", R.string.relay_settings_title),
    SettingsSearchEntry("background", R.string.settings_background_title),
    SettingsSearchEntry("background", R.string.settings_run_in_background),
    SettingsSearchEntry("background", R.string.settings_hide_from_recents),
    SettingsSearchEntry("background", R.string.background_title),
    SettingsSearchEntry("background", R.string.battery_open_oem_settings),
    SettingsSearchEntry("remote", R.string.settings_remote),
    SettingsSearchEntry("remote", R.string.settings_touchpad_sensitivity),
    SettingsSearchEntry("remote", R.string.settings_volume_keys_control_pc),
    SettingsSearchEntry("about", R.string.settings_about),
    SettingsSearchEntry("support", R.string.community_title),
    SettingsSearchEntry("support", R.string.support_title),
)

/** Which category chip shows [section], and its place in that category's list. */
internal fun settingsSectionPlace(section: String): Pair<String, Int> = when (section) {
    "appearance" -> "appearance" to 1
    "devices" -> "devices" to 1
    "background" -> "permissions" to 1
    "remote" -> "features" to 1
    "about" -> "features" to 2
    "support" -> "features" to 3
    else -> "all" to 0
}

/**
 * The entries whose title, or section's title, has every word of [query]
 * (any case), each title once, at most [limit].
 */
internal fun searchSettings(
    query: String,
    entries: List<SettingsSearchEntry>,
    sectionTitle: (String) -> String,
    label: (Int) -> String,
    limit: Int = 8,
): List<SettingsSearchEntry> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val seen = HashSet<String>()
    return entries.filter { entry ->
        val title = label(entry.title)
        val text = (title + " " + sectionTitle(entry.section)).lowercase()
        words.all { it in text } && seen.add(title)
    }.take(limit)
}
