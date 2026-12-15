// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.DeviceList
import io.github.staninna.xm5.sony.HeadsetState
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.selection.toggleable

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
    val keep by keepSpeakToChatOff.collectAsState()
    val count by turnedOffCount.collectAsState()
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    val step = when {
        !s.bluetoothAllowed -> Page.PERMISSION
        !s.paired -> Page.PAIR
        else -> page
    }
    BackHandler(enabled = step == Page.EQ || step == Page.LOG || step == Page.DEVICES) { page = Page.HOME }
    AnimatedContent(targetState = step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { p ->
        when (p) {
            Page.PERMISSION -> SetupStep(
                title = stringResource(R.string.setup_permission_title),
                body = stringResource(R.string.setup_permission_body),
                button = stringResource(R.string.setup_permission_button),
                onClick = actions::askPermissions,
            )
            Page.PAIR -> PairStep(actions)
            Page.HOME -> HomeScreen(state, keep, count, actions, openEq = { page = Page.EQ }, openLog = { page = Page.LOG }, openDevices = { page = Page.DEVICES })
            Page.EQ -> EqScreen(state.headset?.eq, actions, back = { page = Page.HOME })
            Page.DEVICES -> DevicesScreen(state.headset?.devices, actions, back = { page = Page.HOME })
            Page.LOG -> {
                val lines by log.collectAsState()
                LogScreen(lines, actions, back = { page = Page.HOME })
            }
        }
    }
}

private enum class Page { PERMISSION, PAIR, HOME, EQ, LOG, DEVICES }

@Composable
private fun SetupStep(title: String, body: String, button: String, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = RoundedCornerShape(40.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(112.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.ic_headphones), null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(56.dp),
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(32.dp))
            Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp)) {
                Text(button, style = MaterialTheme.typography.titleMedium)
            }
            extra()
        }
    }
}

@Composable
private fun PairStep(actions: Actions) {
    var error by remember { mutableStateOf<String?>(null) }
    SetupStep(
        title = stringResource(R.string.setup_pair_title),
        body = stringResource(R.string.setup_pair_body),
        button = stringResource(R.string.setup_pair_button),
        onClick = {
            error = null
            actions.pair { error = it }
        },
    ) {
        error?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(state: LiveState, keepOff: Boolean, count: Int, actions: Actions, openEq: () -> Unit, openLog: () -> Unit, openDevices: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text(stringResource(R.string.headset_name)) }, scrollBehavior = scroll) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusCard(state, actions)
            val h = state.headset
            if (state.link == Link.CONNECTED && h != null && h.functionsKnown) {
                h.noiseCancelling?.let { NoiseCancellingTile(it) { on -> actions.setNoiseCancelling(on) } }
                SpeakToChatCard(h, keepOff, count, actions)
                h.eq?.let { eq ->
                    if (eq.presets.isNotEmpty() || eq.customizable) {
                        Group {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.eq_title)) },
                                supportingContent = { Text(presetLabel(eq)) },
                                leadingContent = { Icon(painterResource(R.drawable.ic_equalizer), null) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                modifier = Modifier.toggleable(value = false, role = Role.Button) { openEq() },
                            )
                        }
                    }
                }
                h.devices?.let { d ->
                    Group {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.devices_title)) },
                            supportingContent = { Text(devicesSummary(d)) },
                            leadingContent = { Icon(painterResource(R.drawable.ic_headphones), null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.toggleable(value = false, role = Role.Button) { openDevices() },
                        )
                    }
                }
                SettingsList(h.groups, actions::change)
                Text(
                    listOfNotNull(h.modelName, h.firmware?.let { stringResource(R.string.firmware, it) }, state.route).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            Group {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.log_title)) },
                    supportingContent = { Text(stringResource(R.string.log_body)) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.toggleable(value = false, role = Role.Button) { openLog() },
                )
            }
            Text(
                stringResource(R.string.firmware_updates),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatusCard(state: LiveState, actions: Actions) {
    val h = state.headset
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        state.link == Link.CONNECTED && h?.functionsKnown == true -> stringResource(R.string.state_connected)
                        state.link == Link.DISCONNECTED -> stringResource(R.string.state_disconnected)
                        else -> stringResource(R.string.state_connecting)
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when (state.link) {
                        Link.DISCONNECTED -> stringResource(R.string.disconnected_hint)
                        else -> h?.battery?.let { battery(it, h.charging == true) } ?: stringResource(R.string.reading_headset)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (state.link == Link.DISCONNECTED) {
                    state.ended?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.last_ended, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = actions::connect) { Text(stringResource(R.string.connect_now)) }
                }
            }
            when {
                state.link == Link.CONNECTED && h?.battery != null -> BatteryBadge(h.battery, h.charging == true)
                state.link != Link.DISCONNECTED -> CircularProgressIndicator(Modifier.size(40.dp))
            }
        }
    }
}

@Composable
private fun battery(level: Int, charging: Boolean): String =
    stringResource(if (charging) R.string.battery_charging else R.string.battery_level, level)

@Composable
private fun BatteryBadge(level: Int, charging: Boolean) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(80.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(
                painterResource(if (charging) R.drawable.ic_bolt else R.drawable.ic_battery), null,
                tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(R.string.percent, level),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** The big noise cancelling switch: a tile whose corners round off and colour fills in when it is on. */
@Composable
private fun NoiseCancellingTile(on: Boolean, onChange: (Boolean) -> Unit) {
    val motion = MaterialTheme.motionScheme
    val radius by animateDpAsState(if (on) 48.dp else 28.dp, motion.defaultSpatialSpec(), label = "radius")
    val container by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        motion.defaultEffectsSpec(), label = "container",
    )
    val content = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = RoundedCornerShape(radius),
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange),
    ) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_noise), null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.nc_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(stringResource(if (on) R.string.nc_is_on else R.string.nc_is_off), style = MaterialTheme.typography.bodyMedium)
            }
            // The tile is filled with primary when on, so the switch's on-colours are inverted to stay visible.
            Switch(
                checked = on,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.onPrimary,
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun SpeakToChatCard(h: HeadsetState, keepOff: Boolean, count: Int, actions: Actions) {
    val stc = h.speakToChat ?: return
    Group {
        SwitchRow(
            title = stringResource(R.string.stc_keep_off_title),
            body = if (keepOff) {
                if (count == 0) stringResource(R.string.stc_keep_off_never) else pluralStringResource(R.plurals.stc_turned_off, count, count)
            } else {
                stringResource(R.string.stc_keep_off_body)
            },
            checked = keepOff,
            onChange = actions::setKeepSpeakToChatOff,
        )
        if (!keepOff) {
            SwitchRow(
                title = stringResource(R.string.stc_title),
                body = stringResource(R.string.stc_body),
                checked = stc,
                onChange = actions::setSpeakToChat,
            )
        }
    }
}

@Composable
fun Group(content: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
fun BackButton(back: () -> Unit) {
    IconButton(onClick = back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
}

/** "Playing from …" or how many devices are connected. */
@Composable
private fun devicesSummary(d: DeviceList): String {
    val playing = d.devices.firstOrNull { it.playing }
    val connected = d.devices.count { it.connected }
    return when {
        d.pairingMode -> stringResource(R.string.devices_pairing_now)
        playing != null -> stringResource(R.string.devices_summary_playing, playing.name, connected)
        d.devices.isEmpty() -> stringResource(R.string.devices_body)
        else -> pluralStringResource(R.plurals.devices_summary_connected, connected, connected)
    }
}
