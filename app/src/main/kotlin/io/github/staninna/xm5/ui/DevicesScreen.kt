// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import android.bluetooth.BluetoothManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.DeviceList
import io.github.staninna.xm5.sony.PairedDevice
import io.github.staninna.xm5.sony.SonyDevices

/** The devices the headset has paired: connect, disconnect, forget, choose which one plays, pair a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(list: DeviceList?, actions: Actions, back: () -> Unit) {
    val thisPhone = thisPhoneName()
    var open by remember { mutableStateOf<PairedDevice?>(null) }
    var forget by remember { mutableStateOf<PairedDevice?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.devices_title)) },
                navigationIcon = { BackButton(back) },
                actions = { TextButton(onClick = actions::refreshDevices, enabled = list != null) { Text(stringResource(R.string.devices_refresh)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (list == null) {
                Text(stringResource(R.string.devices_unavailable), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            list.failure?.let { Text(failureText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Group {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.devices_pairing_mode)) },
                    supportingContent = { Text(stringResource(R.string.devices_pairing_mode_body)) },
                    trailingContent = { Switch(checked = list.pairingMode, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.toggleable(value = list.pairingMode, role = Role.Switch) { actions.setPairingMode(it) },
                )
            }
            val (connected, others) = list.devices.partition { it.connected }
            DeviceGroup(stringResource(R.string.devices_connected), connected, thisPhone) { open = it }
            DeviceGroup(stringResource(R.string.devices_paired), others, thisPhone) { open = it }
            if (list.devices.isEmpty()) {
                Text(stringResource(R.string.devices_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                stringResource(R.string.devices_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    open?.let { d ->
        DeviceDialog(
            device = d,
            isThisPhone = d.name == thisPhone,
            canChoosePlayer = list?.canChoosePlayer == true,
            onAction = { action ->
                open = null
                if (action == DeviceAction.UNPAIR) forget = d else actions.deviceAction(action, d.address)
            },
            onDismiss = { open = null },
        )
    }
    forget?.let { d ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text(stringResource(R.string.devices_forget_title, d.name)) },
            text = { Text(stringResource(if (d.name == thisPhone) R.string.devices_forget_this_body else R.string.devices_forget_body)) },
            confirmButton = {
                TextButton(onClick = {
                    forget = null
                    actions.deviceAction(DeviceAction.UNPAIR, d.address)
                }) { Text(stringResource(R.string.devices_forget)) }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DeviceGroup(title: String, devices: List<PairedDevice>, thisPhone: String?, onOpen: (PairedDevice) -> Unit) {
    if (devices.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp))
    Group {
        for (d in devices) {
            ListItem(
                headlineContent = { Text(d.name) },
                supportingContent = { Text(status(d, d.name == thisPhone)) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.toggleable(value = false, role = Role.Button) { onOpen(d) },
            )
        }
    }
}

@Composable
private fun status(d: PairedDevice, isThisPhone: Boolean): String {
    val state = stringResource(
        when {
            d.playing -> R.string.devices_playing
            d.connected -> R.string.devices_state_connected
            else -> R.string.devices_state_not_connected
        },
    )
    return if (isThisPhone) stringResource(R.string.devices_this_phone, state) else state
}

/** What can be done with one device, as a list of buttons. */
@Composable
private fun DeviceDialog(device: PairedDevice, isThisPhone: Boolean, canChoosePlayer: Boolean, onAction: (DeviceAction) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(device.name) },
        text = {
            Column(horizontalAlignment = Alignment.Start) {
                Text(device.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (isThisPhone && device.connected) {
                    Text(
                        stringResource(R.string.devices_this_phone_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (canChoosePlayer && device.connected && !device.playing) {
                    DialogAction(stringResource(R.string.devices_play)) { onAction(DeviceAction.PLAY) }
                }
                if (device.connected) {
                    DialogAction(stringResource(R.string.devices_disconnect)) { onAction(DeviceAction.DISCONNECT) }
                } else {
                    DialogAction(stringResource(R.string.devices_connect)) { onAction(DeviceAction.CONNECT) }
                }
                DialogAction(stringResource(R.string.devices_forget)) { onAction(DeviceAction.UNPAIR) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DialogAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label, modifier = Modifier.fillMaxWidth()) }
}

@Composable
private fun failureText(key: String): String = stringResource(
    when (key) {
        SonyDevices.FAILED_CONNECT -> R.string.devices_failed_connect
        SonyDevices.FAILED_DISCONNECT -> R.string.devices_failed_disconnect
        SonyDevices.FAILED_UNPAIR -> R.string.devices_failed_unpair
        SonyDevices.FAILED_BUSY -> R.string.devices_failed_busy
        SonyDevices.FAILED_PLAY_CALL -> R.string.devices_failed_play_call
        SonyDevices.FAILED_PLAY_NOT_CONNECTED -> R.string.devices_failed_play_not_connected
        SonyDevices.FAILED_PLAY_ASSISTANT -> R.string.devices_failed_play_assistant
        else -> R.string.devices_failed_play
    },
)

/** This phone's Bluetooth name, which the headset's list shows for it; null when Android won't tell. */
@Composable
private fun thisPhoneName(): String? {
    val context = LocalContext.current
    return remember {
        try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.name
        } catch (_: SecurityException) {
            null
        }
    }
}
