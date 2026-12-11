// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.PowerActions
import io.github.staninna.xm5.sony.Setting
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SettingGroup
import io.github.staninna.xm5.sony.SettingTab
import kotlin.math.roundToInt

/** Every setting the headset has beyond XM5's own cards, group by group, in the order of the tabs Sony's app uses. */
@Composable
fun SettingsList(groups: List<SettingGroup>, onChange: (SettingChange) -> Unit) {
    for (group in groups.sortedBy { SettingTab.entries.indexOf(it.tab) }) {
        key(group.key) {
            Text(
                SettingLabels.group(group.key),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
            )
            Group {
                for (setting in group.settings) {
                    key(setting.key) { SettingRow(setting, onChange) }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(setting: Setting, onChange: (SettingChange) -> Unit) {
    val title = SettingLabels.title(setting.key)
    val note = SettingLabels.note(setting.key)
    val colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    when (setting) {
        is Setting.Toggle -> ListItem(
            headlineContent = { Text(title) },
            supportingContent = note?.let { { Text(it) } },
            trailingContent = { Switch(checked = setting.on, onCheckedChange = null, enabled = setting.enabled) },
            colors = colors,
            modifier = Modifier.toggleable(value = setting.on, enabled = setting.enabled, role = Role.Switch) {
                onChange(SettingChange.Toggle(setting.key, it))
            },
        )
        is Setting.Choice -> {
            var open by remember { mutableStateOf(false) }
            ListItem(
                headlineContent = { Text(title) },
                supportingContent = { Text(listOfNotNull(SettingLabels.option(setting.value), note).joinToString("\n")) },
                colors = colors,
                modifier = Modifier.toggleable(value = false, role = Role.Button) { open = true },
            )
            if (open) ChoiceDialog(title, setting, onPick = { onChange(SettingChange.Choice(setting.key, it)) }, onDismiss = { open = false })
        }
        is Setting.Level -> Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(setting.value.toString(), style = MaterialTheme.typography.labelLarge)
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Keyed by the value the headset holds, so a change from elsewhere moves the slider.
            key(setting.value) {
                var v by remember { mutableFloatStateOf(setting.value.toFloat()) }
                Slider(
                    value = v,
                    onValueChange = { v = it },
                    onValueChangeFinished = { onChange(SettingChange.Level(setting.key, v.roundToInt())) },
                    valueRange = setting.min.toFloat()..setting.max.toFloat(),
                    steps = (setting.max - setting.min - 1).coerceAtLeast(0),
                    enabled = setting.enabled,
                )
            }
        }
        is Setting.Action -> {
            var confirm by remember { mutableStateOf(false) }
            val press = { onChange(SettingChange.Press(setting.key)) }
            ListItem(
                headlineContent = { Text(title) },
                supportingContent = note?.let { { Text(it) } },
                trailingContent = {
                    FilledTonalButton(onClick = { if (setting.key == PowerActions.POWER_OFF) confirm = true else press() }) {
                        Text(
                            stringResource(
                                when {
                                    setting.key == PowerActions.POWER_OFF -> R.string.action_turn_off
                                    setting.active -> R.string.action_stop
                                    else -> R.string.action_start
                                },
                            ),
                        )
                    }
                },
                colors = colors,
            )
            if (confirm) {
                AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text(stringResource(R.string.confirm_power_off_title)) },
                    text = { Text(stringResource(R.string.confirm_power_off_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirm = false
                            press()
                        }) { Text(stringResource(R.string.action_turn_off)) }
                    },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) } },
                )
            }
        }
        is Setting.Information -> ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(SettingLabels.option(setting.value).takeIf { setting.value == io.github.staninna.xm5.sony.CodecInUse.OTHER } ?: setting.value) },
            colors = colors,
        )
    }
}

@Composable
private fun ChoiceDialog(title: String, setting: Setting.Choice, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                for (option in setting.options) {
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = option == setting.value, role = Role.RadioButton) {
                            onPick(option)
                            onDismiss()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == setting.value, onClick = null)
                        Text(SettingLabels.option(option), modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
