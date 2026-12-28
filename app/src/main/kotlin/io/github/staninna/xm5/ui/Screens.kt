// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Ended
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.DeviceList
import io.github.staninna.xm5.sony.HeadsetState
import kotlinx.coroutines.flow.StateFlow

@Composable
fun Xm5Screen(
    setup: StateFlow<Setup>,
    live: StateFlow<LiveState>,
    keepSpeakToChatOff: StateFlow<Boolean>,
    turnedOffCount: StateFlow<Int>,
    log: StateFlow<List<String>>,
    actions: Actions,
) {
    val s by setup.collectAsState()
    val state by live.collectAsState()
    if (!s.bluetoothAllowed || !s.paired) {
        FirstSteps(helpFor(s, state) ?: Help.PAIR, actions)
        return
    }
    Pages { page, open, back ->
        when (page) {
            Page.HOME -> HomeScreen(s, state, actions, open)
            Page.EQ -> EqScreen(state.headset?.eq, state.headset?.eqSlot, actions, back)
            Page.DEVICES -> DevicesScreen(state.headset?.devices, actions, back)
            Page.SETTINGS -> {
                val keep by keepSpeakToChatOff.collectAsState()
                val count by turnedOffCount.collectAsState()
                SettingsScreen(state, keep, count, actions, openLog = { open(Page.LOG) }, back = back)
            }
            Page.LOG -> {
                val lines by log.collectAsState()
                LogScreen(lines, actions, back)
            }
        }
    }
}

/** Before XM5 can talk to a headset: the permission, Bluetooth, and Android's pairing dialog, one step at a time. */
@Composable
private fun FirstSteps(help: Help, actions: Actions) {
    var error by remember(help) { mutableStateOf<String?>(null) }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HeadphonesShape(size = 224.dp)
            HelpText(help, null, Modifier.padding(top = 40.dp))
            HelpButton(help, actions) { error = it }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HelpText(help: Help, ended: Ended?, modifier: Modifier = Modifier) {
    val (title, body) = when (help) {
        Help.ALLOW -> R.string.setup_permission_title to R.string.setup_permission_body
        Help.OPEN_PERMISSIONS -> R.string.setup_permission_title to R.string.setup_permission_blocked
        Help.TURN_BLUETOOTH_ON -> R.string.bluetooth_off_title to R.string.bluetooth_off_body
        Help.PAIR -> R.string.setup_pair_title to R.string.setup_pair_body
        Help.CONNECT -> R.string.state_disconnected to when (ended) {
            Ended.NOT_WITH_PHONE -> R.string.ended_not_with_phone
            Ended.NO_CHANNEL -> R.string.ended_no_channel
            Ended.SILENT -> R.string.ended_silent
            Ended.SENT_AWAY -> R.string.ended_sent_away
            Ended.LOST, null -> R.string.disconnected_hint
        }
    }
    Column(modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun HelpButton(help: Help, actions: Actions, onFailure: (String) -> Unit = {}) {
    val label = when (help) {
        Help.ALLOW -> R.string.setup_permission_button
        Help.OPEN_PERMISSIONS -> R.string.setup_permission_open
        Help.TURN_BLUETOOTH_ON -> R.string.bluetooth_turn_on
        Help.PAIR -> R.string.setup_pair_button
        Help.CONNECT -> R.string.connect_now
    }
    Button(
        onClick = {
            when (help) {
                Help.ALLOW -> actions.askPermissions()
                Help.OPEN_PERMISSIONS -> actions.openPermissions()
                Help.TURN_BLUETOOTH_ON -> actions.turnBluetoothOn()
                Help.PAIR -> actions.pair(onFailure)
                Help.CONNECT -> actions.connect()
            }
        },
        modifier = Modifier.heightIn(min = 56.dp),
    ) { Text(stringResource(label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp)) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeScreen(setup: Setup, state: LiveState, actions: Actions, open: (Page) -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.headset_name)) }, scrollBehavior = scroll) },
    ) { padding ->
        // The device buttons run to the edge of the screen, so each part brings its own margin.
        PageBody(padding, edge = 0.dp) {
            val help = helpFor(setup, state)
            val h = state.ready
            Column(Modifier.padding(horizontal = 16.dp)) {
                when {
                    help != null -> NotConnectedHero(help, state.ended, actions)
                    h != null -> HeadsetHero(h, actions::setNoiseMode, actions::change)
                    else -> Connecting(state)
                }
            }
            if (help == null && h != null) Connected(h, actions, open)
            Rows(null, listOf { shapes ->
                OpenRow(stringResource(R.string.headset_settings), stringResource(R.string.headset_settings_body), shapes, R.drawable.ic_headphones) { open(Page.SETTINGS) }
            }, Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun ColumnScope.Connected(h: HeadsetState, actions: Actions, open: (Page) -> Unit) {
    h.eq?.takeIf { it.presets.isNotEmpty() || it.customizable }?.let { eq ->
        Rows(stringResource(R.string.group_sound), listOf { shapes ->
            OpenRow(stringResource(R.string.eq_title), presetLabel(eq), shapes, R.drawable.ic_equalizer) { open(Page.EQ) }
        }, Modifier.padding(horizontal = 16.dp))
    }
    h.devices?.let { Devices(it, actions) { open(Page.DEVICES) } }
}

@Composable
private fun Devices(list: DeviceList, actions: Actions, onManage: () -> Unit) {
    Column {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            GroupTitle(stringResource(R.string.devices_title), Modifier.weight(1f).padding(top = 6.dp))
            TextButton(onClick = onManage) { Text(stringResource(R.string.devices_manage)) }
        }
        DeviceButtons(list, actions::switchTo)
        DeviceFailure(list.failure, actions::shareLog, Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun Connecting(state: LiveState) {
    when {
        state.link == Link.CONNECTED -> ConnectingHero(stringResource(R.string.reading_headset), null)
        state.ended == Ended.SILENT -> ConnectingHero(stringResource(R.string.state_connecting), stringResource(R.string.connecting_again))
        else -> ConnectingHero(stringResource(R.string.state_connecting), null)
    }
}

/** Why there is no connection in one sentence, and the one button for it. Errors in Bluetooth's own words stay in the log. */
@Composable
private fun NotConnectedHero(help: Help, ended: Ended?, actions: Actions) {
    HeroCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HeadphonesShape()
            HelpText(help, ended, Modifier.padding(top = 24.dp))
            HelpButton(help, actions)
            if (help == Help.CONNECT && ended?.worthSharing == true) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ended == Ended.NOT_WITH_PHONE) TextButton(onClick = actions::openBluetoothSettings) { Text(stringResource(R.string.bluetooth_settings)) }
                    TextButton(onClick = actions::shareLog) { Text(stringResource(R.string.share_log)) }
                }
            }
        }
    }
}
