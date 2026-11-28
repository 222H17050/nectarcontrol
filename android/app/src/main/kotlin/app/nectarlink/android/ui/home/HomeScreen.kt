// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.nectarlink.android.R
import app.nectarlink.android.core.CoreState
import app.nectarlink.android.core.Device

/**
 * Home shows only paired PCs and other paired devices. A PC's card connects,
 * wakes and controls it; a phone or tablet's card offers Control as well.
 */
@Composable
fun HomeScreen(
    state: CoreState,
    onRing: (String, Boolean) -> Unit,
    onStopRinging: () -> Unit,
    onPairNew: () -> Unit,
    onRefresh: () -> Unit,
    onPower: (String, Boolean) -> Unit,
    onUnlock: (String) -> Unit,
    onWake: (String) -> Unit,
    onSetReconnect: (String, Boolean) -> Unit,
    onRemote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pcs = state.devices.filterNot { it.isAndroid }
    val peers = state.devices.filter { it.isAndroid }
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onPairNew) { Text(stringResource(R.string.action_pair_new)) }
                OutlinedButton(onClick = onRefresh) { Text(stringResource(R.string.action_refresh)) }
            }
        }
        if (pcs.isEmpty() && peers.isEmpty()) {
            item { Text(stringResource(R.string.home_no_pc_body)) }
        }
        items(pcs, key = { it.id }) { device ->
            PcCard(
                device = device,
                ringing = state.ringingPeer == device.id,
                onRing = onRing,
                onStopRinging = onStopRinging,
                onPower = onPower,
                onUnlock = onUnlock,
                onWake = onWake,
                onSetReconnect = onSetReconnect,
                onRemote = onRemote,
            )
        }
        items(peers, key = { it.id }) { device ->
            PeerCard(device = device, onRemote = onRemote)
        }
    }
}

@Composable
private fun PcCard(
    device: Device,
    ringing: Boolean,
    onRing: (String, Boolean) -> Unit,
    onStopRinging: () -> Unit,
    onPower: (String, Boolean) -> Unit,
    onUnlock: (String) -> Unit,
    onWake: (String) -> Unit,
    onSetReconnect: (String, Boolean) -> Unit,
    onRemote: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable { onRemote(device.id) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(device.name, fontWeight = FontWeight.Bold)
            Text(
                if (device.online) {
                    stringResource(R.string.pc_locked, device.name)
                } else {
                    stringResource(R.string.action_disconnect)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = { onRemote(device.id) }) { Text(stringResource(R.string.action_remote_pc)) }
                if (ringing) {
                    OutlinedButton(onClick = onStopRinging) { Text(stringResource(R.string.action_stop_ringing)) }
                } else {
                    OutlinedButton(onClick = { onRing(device.id, true) }) { Text(stringResource(R.string.action_ring_pc)) }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { onWake(device.id) }) { Text(stringResource(R.string.action_wake_pc)) }
                if (device.unlockEnabled) {
                    OutlinedButton(onClick = { onUnlock(device.id) }) { Text(stringResource(R.string.action_unlock_pc)) }
                }
                OutlinedButton(onClick = { onPower(device.id, true) }) { Text(stringResource(R.string.action_sleep_pc)) }
            }
            OutlinedButton(onClick = { onSetReconnect(device.id, !device.reconnect) }) {
                Text(stringResource(if (device.reconnect) R.string.action_stop_reconnecting else R.string.action_reconnect))
            }
        }
    }
}

@Composable
private fun PeerCard(device: Device, onRemote: (String) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable { onRemote(device.id) }) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(device.name, fontWeight = FontWeight.Bold)
                Text(
                    if (device.online) stringResource(R.string.pc_locked, device.name)
                    else stringResource(R.string.action_disconnect),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(onClick = { onRemote(device.id) }) { Text(stringResource(R.string.action_remote_pc)) }
        }
    }
}
