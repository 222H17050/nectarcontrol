// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.walkthrough

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.nectarlink.android.R
import app.nectarlink.android.core.CoreState
import app.nectarlink.android.core.PairingState
import app.nectarlink.android.ui.pairing.PairingActions
import app.nectarlink.android.ui.pairing.QrScanner
import app.nectarlink.core.DiscoveredDevice

/**
 * First-run setup: welcome, the permissions needed by PC control, and pairing.
 * Power-level and feature-guidance steps from other builds are not part of
 * this Control PC app.
 */
@Composable
fun WalkthroughScreen(
    state: CoreState,
    step: WalkthroughStep,
    pairingActions: PairingActions,
    onStepChange: (WalkthroughStep) -> Unit,
    onSkip: () -> Unit,
    onFinishToHome: () -> Unit,
    onAccessChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = step.previous != null) {
        step.previous?.let(onStepChange)
    }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onSkip) { Text(stringResource(R.string.walkthrough_action_skip)) }
        }
        Text(
            stringResource(R.string.walkthrough_step_progress, step.index + 1, WalkthroughStep.entries.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (step) {
            WalkthroughStep.Welcome -> WelcomeStep(onContinue = { onStepChange(WalkthroughStep.Permissions) })
            WalkthroughStep.Permissions -> PermissionsStep(onAccessChanged = onAccessChanged)
            WalkthroughStep.Pair -> PairStep(state = state, pairingActions = pairingActions)
            WalkthroughStep.Done -> DoneStep(onFinish = onFinishToHome)
        }
    }
}

@Composable
private fun WelcomeStep(onContinue: () -> Unit) {
    Text(stringResource(R.string.walkthrough_welcome_title), style = MaterialTheme.typography.headlineMedium)
    Text(
        stringResource(R.string.walkthrough_welcome_subtitle),
        style = MaterialTheme.typography.bodyLarge,
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.walkthrough_welcome_tls_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.walkthrough_welcome_tls_body))
            Text(stringResource(R.string.walkthrough_welcome_lan_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.walkthrough_welcome_lan_body))
            Text(stringResource(R.string.walkthrough_welcome_local_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.walkthrough_welcome_local_body))
        }
    }
    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.walkthrough_action_get_started))
    }
}

@Composable
private fun PermissionsStep(onAccessChanged: () -> Unit) {
    val context = LocalContext.current
    val permissions = buildList {
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var granted by remember {
        mutableStateOf(
            permissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            },
        )
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result.values.all { it }
        onAccessChanged()
    }
    Text(stringResource(R.string.walkthrough_permissions_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.walkthrough_permissions_subtitle))
    Text(stringResource(R.string.walkthrough_permissions_granted_badge, if (granted) permissions.size else 0, permissions.size))

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PermissionLine(
                stringResource(R.string.walkthrough_perm_notif_title),
                stringResource(R.string.walkthrough_perm_notif_does),
            )
            PermissionLine(
                stringResource(R.string.action_allow_camera),
                stringResource(R.string.camera_permission_needed),
            )
            PermissionLine(
                stringResource(R.string.remote_dictate),
                stringResource(R.string.remote_dictate_hint, stringResource(R.string.your_pc)),
            )
        }
    }
    Button(onClick = { request.launch(permissions.toTypedArray()) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.walkthrough_perm_action_grant))
    }
    OutlinedButton(
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.walkthrough_perm_battery_title))
    }
    OutlinedButton(
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_control))
    }
}

@Composable
private fun PermissionLine(title: String, body: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PairStep(state: CoreState, pairingActions: PairingActions) {
    var scanning by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        pairingActions.visible(true)
        onDispose { pairingActions.visible(false) }
    }
    Text(stringResource(R.string.walkthrough_pair_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.walkthrough_pair_subtitle))
    Text(
        stringResource(R.string.walkthrough_pair_usb_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = { scanning = !scanning }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (scanning) R.string.walkthrough_pair_hide_qr else R.string.walkthrough_pair_scan_qr))
    }
    if (scanning) {
        QrScanner(onLink = { pairingActions.join(it) }, modifier = Modifier.height(260.dp).fillMaxWidth())
    }
    val pairing = state.pairing
    when {
        pairing is PairingState.Paired -> Text(
            stringResource(R.string.pair_done, pairing.name),
            style = MaterialTheme.typography.titleMedium,
        )
        pairing is PairingState.Failed -> Text(
            stringResource(R.string.pair_failed_title),
            color = MaterialTheme.colorScheme.error,
        )
        pairing is PairingState.Connecting -> Text(
            stringResource(R.string.pair_connecting, state.nameOf(pairing.peer) ?: pairing.peer),
            style = MaterialTheme.typography.bodyMedium,
        )
        pairing !is PairingState.Idle -> Text(stringResource(R.string.pair_looking), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        stringResource(R.string.walkthrough_pair_nearby_heading),
        style = MaterialTheme.typography.titleMedium,
    )
    NearbyDevices(state.discovered, onPair = pairingActions::pairNearby)
}

@Composable
private fun NearbyDevices(devices: List<DiscoveredDevice>, onPair: (String) -> Unit) {
    if (devices.isEmpty()) {
        Text(
            stringResource(R.string.pair_looking),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    devices.forEach { device ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.name ?: stringResource(R.string.your_pc),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onPair(device.id) }) { Text(stringResource(R.string.action_pair)) }
            }
        }
    }
}

@Composable
private fun DoneStep(onFinish: () -> Unit) {
    Text(stringResource(R.string.walkthrough_action_done), style = MaterialTheme.typography.headlineMedium)
    Text(
        stringResource(R.string.walkthrough_pair_ready_title),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.walkthrough_action_done))
    }
}
