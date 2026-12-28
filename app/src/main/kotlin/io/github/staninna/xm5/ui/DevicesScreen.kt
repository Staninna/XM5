// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.DeviceKind
import io.github.staninna.xm5.sony.DeviceList
import io.github.staninna.xm5.sony.PairedDevice
import io.github.staninna.xm5.sony.SonyDevices
import io.github.staninna.xm5.xm5

/** The devices the headset has paired: the one that plays on top, the others under it, and a way to pair a new one. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DevicesScreen(list: DeviceList?, actions: Actions, back: () -> Unit) {
    val thisPhone = thisPhoneName()
    var forget by remember { mutableStateOf<PairedDevice?>(null) }
    val onAction = { action: DeviceAction, d: PairedDevice -> if (action == DeviceAction.UNPAIR) forget = d else actions.deviceAction(action, d.address) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.devices_title)) },
                navigationIcon = { BackButton(back) },
                actions = { TextButton(onClick = actions::refreshDevices, enabled = list != null) { Text(stringResource(R.string.devices_refresh)) } },
            )
        },
        bottomBar = { if (list != null) PairNewButton(list.pairingMode, actions::setPairingMode) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (list == null) {
                Text(stringResource(R.string.devices_unavailable), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            DeviceFailure(list.failure, actions::shareLog)
            val playing = list.devices.firstOrNull { it.playing }
            playing?.let { PlayingCard(it, it.name == thisPhone, list, onAction) }
            val others = (list.devices - setOfNotNull(playing)).sortedByDescending { it.connected }
            Rows(
                null,
                others.map { d ->
                    { shapes -> DeviceRow(d, d.name == thisPhone, list, shapes, onGo = { actions.switchTo(d.address) }, onAction = { onAction(it, d) }) }
                },
            )
            if (list.devices.isEmpty()) {
                Text(stringResource(R.string.devices_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                stringResource(R.string.devices_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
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
private fun PlayingCard(d: PairedDevice, isThisPhone: Boolean, list: DeviceList, onAction: (DeviceAction, PairedDevice) -> Unit) {
    HeroCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KindOrProgress(d, list.busy == d.address, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(d.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(status(d, isThisPhone, list), style = MaterialTheme.typography.bodyMedium)
            }
            DeviceMenu(d, isThisPhone, enabled = list.busy == null) { onAction(it, d) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeviceRow(d: PairedDevice, isThisPhone: Boolean, list: DeviceList, shapes: ListItemShapes, onGo: () -> Unit, onAction: (DeviceAction) -> Unit) {
    SegmentedListItem(
        onClick = { if (list.busy == null) onGo() },
        shapes = shapes,
        leadingContent = { KindOrProgress(d, list.busy == d.address, 24.dp) },
        supportingContent = { Text(status(d, isThisPhone, list)) },
        trailingContent = { DeviceMenu(d, isThisPhone, enabled = list.busy == null, onAction = onAction) },
        colors = rowColors(),
    ) { Text(d.name) }
}

/** What the device is, or the loading shape while the headset is busy with it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KindOrProgress(d: PairedDevice, busy: Boolean, size: Dp) {
    if (busy) LoadingIndicator(Modifier.size(size), color = MaterialTheme.colorScheme.primary) else Icon(painterResource(d.kind.icon), null, Modifier.size(size))
}

private val DeviceKind.icon: Int
    get() = when (this) {
        DeviceKind.COMPUTER -> R.drawable.ic_laptop
        DeviceKind.PHONE -> R.drawable.ic_phone
        DeviceKind.TABLET -> R.drawable.ic_tablet
        DeviceKind.OTHER -> R.drawable.ic_device
    }

@Composable
private fun DeviceMenu(d: PairedDevice, isThisPhone: Boolean, enabled: Boolean, onAction: (DeviceAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.devices_menu, d.name)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val pick = { action: DeviceAction ->
                open = false
                onAction(action)
            }
            if (d.connected) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.devices_disconnect))
                            if (isThisPhone) Text(stringResource(R.string.devices_this_phone_note), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = { pick(DeviceAction.DISCONNECT) },
                )
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.devices_forget)) }, onClick = { pick(DeviceAction.UNPAIR) })
        }
    }
}

@Composable
private fun PairNewButton(pairing: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pairing) {
            Text(stringResource(R.string.devices_pairing_mode_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = { onChange(false) }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text(stringResource(R.string.devices_pairing_stop), style = MaterialTheme.typography.titleMedium)
            }
        } else {
            Button(onClick = { onChange(true) }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(24.dp))
                Text(stringResource(R.string.devices_pairing_mode), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** One button per device, side by side. The one that plays is filled; a tap has the headset go to that device. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceButtons(list: DeviceList, onGo: (String) -> Unit, modifier: Modifier = Modifier, edge: Dp = 16.dp) {
    val thisPhone = thisPhoneName()
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (d in list.devices.sortedByDescending { it.connected }) {
            val status = status(d, d.name == thisPhone, list)
            ToggleButton(
                checked = d.playing,
                onCheckedChange = { if (!d.playing && list.busy == null) onGo(d.address) },
                modifier = Modifier.height(64.dp).semantics { stateDescription = status },
                shapes = ToggleButtonDefaults.shapesFor(64.dp),
                colors = ToggleButtonDefaults.colors(
                    containerColor = if (d.connected) c.secondaryContainer else c.surfaceContainer,
                    contentColor = if (d.connected) c.onSecondaryContainer else c.onSurface,
                    checkedContainerColor = c.primary,
                    checkedContentColor = c.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                KindOrProgress(d, list.busy == d.address, ButtonDefaults.MediumIconSize)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(d.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(status, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}

/** Why the last thing asked of a device did not work, with the log one tap away. */
@Composable
fun DeviceFailure(key: String?, onShareLog: () -> Unit, modifier: Modifier = Modifier) {
    key ?: return
    Row(modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(failureText(key), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onShareLog) { Text(stringResource(R.string.share_log)) }
    }
}

@Composable
private fun status(d: PairedDevice, isThisPhone: Boolean, list: DeviceList): String {
    val state = stringResource(
        when {
            list.busy == d.address -> R.string.devices_busy
            d.playing -> R.string.devices_playing
            d.connected -> R.string.devices_state_connected
            else -> R.string.devices_state_not_connected
        },
    )
    return if (isThisPhone) stringResource(R.string.devices_this_phone, state) else state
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
        SonyDevices.FAILED_NO_OUTCOME -> R.string.devices_failed_no_outcome
        SonyDevices.FAILED_THIS_PHONE -> R.string.devices_failed_this_phone
        else -> R.string.devices_failed_play
    },
)

/** This phone's Bluetooth name, which the headset's list shows for it; null when Android won't tell. */
@Composable
private fun thisPhoneName(): String? {
    val context = LocalContext.current
    return remember { context.xm5?.headset?.phoneName() }
}
