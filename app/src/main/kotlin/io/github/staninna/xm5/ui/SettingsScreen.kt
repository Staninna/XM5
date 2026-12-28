// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.HeadsetState
import io.github.staninna.xm5.sony.Setting
import io.github.staninna.xm5.sony.SettingGroup
import io.github.staninna.xm5.sony.SettingTab
import io.github.staninna.xm5.sony.Xm5Session

/** Everything the headset can be set to beyond the home screen, and XM5's own rows: the watchdog and the log. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(state: LiveState, keepOff: Boolean, turnedOff: Int, actions: Actions, openLog: () -> Unit, back: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(title = { Text(stringResource(R.string.headset_settings)) }, navigationIcon = { BackButton(back) }, scrollBehavior = scroll)
        },
    ) { padding ->
        PageBody(padding) {
            val h = state.ready
            if (h == null) {
                Text(
                    stringResource(R.string.settings_disconnected),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                val all = h.groups.flatMap { it.settings }
                Rows(
                    stringResource(R.string.group_often),
                    listOfNotNull<@Composable (ListItemShapes) -> Unit>(
                        all.firstOrNull { it.key == TOUCH_PANEL }?.let { touch -> { shapes -> SettingRow(touch, shapes, actions::change) } },
                    ) + speakToChatRows(h, keepOff, turnedOff, actions),
                )
                for (group in listed(h.groups)) {
                    Rows(SettingLabels.group(group.key), group.settings.map { s -> { shapes -> SettingRow(s, shapes, actions::change) } })
                }
            }
            Rows(
                stringResource(R.string.group_app),
                listOf(
                    { shapes ->
                        OpenRow(stringResource(R.string.log_title), stringResource(R.string.log_body), shapes, onClick = openLog)
                    },
                    { shapes ->
                        PlainRow(shapes, body = stringResource(R.string.share_log_body), trailing = { TextButton(onClick = actions::shareLog) { Text(stringResource(R.string.log_share)) } }) {
                            Text(stringResource(R.string.share_log))
                        }
                    },
                ),
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val about = listOfNotNull(h?.modelName, h?.firmware?.let { stringResource(R.string.firmware, it) }, state.route.takeIf { h != null }).joinToString(" · ")
                if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.firmware_updates), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun speakToChatRows(h: HeadsetState, keepOff: Boolean, turnedOff: Int, actions: Actions): List<@Composable (ListItemShapes) -> Unit> {
    val on = h.speakToChat ?: return emptyList()
    return listOfNotNull(
        { shapes ->
            SwitchRow(
                stringResource(R.string.stc_keep_off_title),
                when {
                    !keepOff -> stringResource(R.string.stc_keep_off_body)
                    turnedOff == 0 -> stringResource(R.string.stc_keep_off_never)
                    else -> pluralStringResource(R.plurals.stc_turned_off, turnedOff, turnedOff)
                },
                keepOff,
                shapes,
                onChange = actions::setKeepSpeakToChatOff,
            )
        },
        if (keepOff) null else { shapes ->
            SwitchRow(stringResource(R.string.stc_title), stringResource(R.string.stc_body), on, shapes, onChange = actions::setSpeakToChat)
        },
    )
}

/** The groups in the order of the tabs Sony's app uses, without what has its place elsewhere: the big card and the rows on top. */
internal fun listed(groups: List<SettingGroup>): List<SettingGroup> = groups
    .sortedBy { SettingTab.entries.indexOf(it.tab) }
    .map { g -> g.copy(settings = g.settings.filter { it.key !in ELSEWHERE }) }
    .filter { it.settings.isNotEmpty() }

private const val TOUCH_PANEL = Xm5Session.GS_KEY + "TOUCH_PANEL_SETTING"
private val ELSEWHERE = setOf(Xm5Session.NOISE_MODE_KEY, "ambient_sound", AMBIENT_LEVEL, VOICE_FOCUS, TOUCH_PANEL)
