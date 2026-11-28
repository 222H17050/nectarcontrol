// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.nectarlink.android.BuildConfig
import app.nectarlink.android.R
import app.nectarlink.android.core.CoreState
import app.nectarlink.android.core.Device
import app.nectarlink.android.ui.AppLanguage
import app.nectarlink.android.ui.Link
import app.nectarlink.android.ui.theme.Appearance

/**
 * Settings for the parts this build keeps: appearance, paired PCs, connection
 * behavior, touchpad/PC control and app information.
 */
@Composable
fun SettingsScreen(
    state: CoreState,
    appearance: Appearance,
    onAppearance: ((Appearance) -> Appearance) -> Unit,
    touchpadSensitivity: Float,
    onTouchpadSensitivity: (Float) -> Unit,
    onUnpair: (String) -> Unit,
    onPairNew: () -> Unit,
    onSetUnlockEnabled: (String, Boolean) -> Unit,
    backgroundServiceEnabled: Boolean,
    onToggleBackgroundService: (Boolean) -> Unit,
    volumeKeysControlPc: Boolean,
    onSetVolumeKeysControlPc: (Boolean) -> Unit,
    hideFromRecents: Boolean,
    onSetHideFromRecents: (Boolean) -> Unit,
    onOpenWalkthrough: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var pickLanguage by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf<Device?>(null) }
    val sectionTitles = mapOf(
        "appearance" to stringResource(R.string.settings_appearance),
        "devices" to stringResource(R.string.settings_devices),
        "background" to stringResource(R.string.settings_background_title),
        "remote" to stringResource(R.string.settings_remote),
        "about" to stringResource(R.string.settings_about),
        "support" to stringResource(R.string.community_title),
    )
    val labels = SETTINGS_SEARCH_INDEX.associate { it.title to stringResource(it.title) }
    val results = remember(query, sectionTitles, labels) {
        searchSettings(query, SETTINGS_SEARCH_INDEX, { sectionTitles[it].orEmpty() }, { labels.getValue(it) })
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        item(key = "title") {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)
        }
        item(key = "search") {
            TextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.settings_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotBlank()) {
            item(key = "results") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.settings_search_none),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (results.isEmpty()) {
                            Text(stringResource(R.string.settings_search_none))
                        } else {
                            results.forEach { entry ->
                                val title = labels.getValue(entry.title)
                                Text("${sectionTitles[entry.section].orEmpty()} · $title")
                            }
                        }
                    }
                }
            }
        }
        item(key = "appearance") {
            SettingsCard(stringResource(R.string.settings_appearance)) {
                Text(stringResource(R.string.settings_theme))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("hive" to R.string.theme_hive, "bloom" to R.string.theme_bloom, "graphite" to R.string.theme_graphite).forEach { (theme, label) ->
                        OutlinedButton(
                            onClick = { onAppearance { it.copy(theme = theme) } },
                            enabled = appearance.theme != theme,
                        ) { Text(stringResource(label)) }
                    }
                }
                Text(stringResource(R.string.settings_mode))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to R.string.settings_mode, "light" to R.string.mode_light, "dark" to R.string.mode_dark).forEach { (mode, label) ->
                        OutlinedButton(
                            onClick = { onAppearance { it.copy(mode = mode) } },
                            enabled = appearance.mode != mode,
                        ) { Text(stringResource(label)) }
                    }
                }
                if (AppLanguage.supported) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { pickLanguage = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.settings_language), modifier = Modifier.weight(1f))
                        Text(AppLanguage.current(context))
                    }
                }
                CheckboxRow(stringResource(R.string.settings_dynamic_color), appearance.dynamicColor) {
                    onAppearance { it.copy(dynamicColor = it.dynamicColor.not()) }
                }
                CheckboxRow(stringResource(R.string.settings_amoled), appearance.amoled) {
                    onAppearance { it.copy(amoled = it.amoled.not()) }
                }
                CheckboxRow(stringResource(R.string.settings_comb_motion), appearance.combMotion) {
                    onAppearance { it.copy(combMotion = it.combMotion.not()) }
                }
            }
        }
        item(key = "devices") {
            SettingsCard(stringResource(R.string.settings_devices)) {
                Button(onClick = onPairNew, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_pair_new))
                }
                state.devices.forEach { device ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(
                                    if (device.online) R.string.walkthrough_pair_device_online else R.string.walkthrough_pair_device_offline,
                                    device.name,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (!device.isAndroid && app.nectarlink.android.unlock.UnlockKeys.supported(context)) {
                                CheckboxRow(stringResource(R.string.unlock_pc_toggle), device.unlockEnabled) {
                                    onSetUnlockEnabled(device.id, !device.unlockEnabled)
                                }
                            }
                            TextButton(onClick = { confirmUnpair = device }) {
                                Text(stringResource(R.string.action_unpair))
                            }
                        }
                    }
                }
                Text(stringResource(R.string.guide_away_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.relay_settings_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.companion_wake_title), style = MaterialTheme.typography.titleSmall)
            }
        }
        item(key = "background") {
            SettingsCard(stringResource(R.string.settings_background_title)) {
                CheckboxRow(stringResource(R.string.settings_run_in_background), backgroundServiceEnabled, onToggleBackgroundService)
                CheckboxRow(stringResource(R.string.settings_hide_from_recents), hideFromRecents, onSetHideFromRecents)
                Text(stringResource(R.string.background_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.background_text), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.battery_open_oem_settings)) }
            }
        }
        item(key = "control") {
            SettingsCard(stringResource(R.string.settings_remote)) {
                Text(stringResource(R.string.settings_touchpad_sensitivity))
                Slider(
                    value = touchpadSensitivity,
                    onValueChange = onTouchpadSensitivity,
                    valueRange = 0.4f..3f,
                    modifier = Modifier.fillMaxWidth(),
                )
                CheckboxRow(stringResource(R.string.settings_volume_keys_control_pc), volumeKeysControlPc, onSetVolumeKeysControlPc)
                TextButton(onClick = onOpenWalkthrough, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.walkthrough_action_get_started))
                }
            }
        }
        item(key = "about") {
            SettingsCard(stringResource(R.string.settings_about)) {
                Text("Nectar Control ${BuildConfig.VERSION_NAME}")
                Text(stringResource(R.string.settings_own_name), style = MaterialTheme.typography.titleSmall)
                Text(app.nectarlink.android.ui.Preferences.ownName(context).ifBlank { android.os.Build.MODEL })
            }
        }
        item(key = "support") {
            SettingsCard(stringResource(R.string.community_title)) {
                listOf(
                    R.string.community_discord_title to Link.DISCORD,
                    R.string.community_x_title to Link.X,
                    R.string.community_github_title to Link.REPO,
                    R.string.support_title to Link.DONATE,
                ).forEach { (label, link) ->
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
                }
            }
        }
    }

    if (pickLanguage && AppLanguage.supported) {
        AlertDialog(
            onDismissRequest = { pickLanguage = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column {
                    AppLanguage.languages.forEach { (tag, name) ->
                        TextButton(onClick = {
                            AppLanguage.set(context, tag)
                            pickLanguage = false
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickLanguage = false }) { Text(stringResource(R.string.action_close_all)) } },
        )
    }
    confirmUnpair?.let { device ->
        AlertDialog(
            onDismissRequest = { confirmUnpair = null },
            title = { Text(stringResource(R.string.action_unpair)) },
            text = { Text(stringResource(R.string.action_unpair)) },
            confirmButton = {
                TextButton(onClick = {
                    onUnpair(device.id)
                    confirmUnpair = null
                }) { Text(stringResource(R.string.action_unpair)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun CheckboxRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Checkbox(checked = checked, onCheckedChange = null)
    }
}
