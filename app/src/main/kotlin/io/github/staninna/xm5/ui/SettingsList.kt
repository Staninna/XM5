// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.CodecInUse
import io.github.staninna.xm5.sony.PowerActions
import io.github.staninna.xm5.sony.Setting
import io.github.staninna.xm5.sony.SettingChange

/** One setting of the headset, as the row that fits it. */
@Composable
fun SettingRow(setting: Setting, shapes: ListItemShapes, onChange: (SettingChange) -> Unit) {
    val title = SettingLabels.title(setting.key)
    val note = SettingLabels.note(setting.key)
    when (setting) {
        is Setting.Toggle -> SwitchRow(title, note, setting.on, shapes, setting.enabled) { onChange(SettingChange.Toggle(setting.key, it)) }
        is Setting.Choice ->
            if (setting.options.size <= MOST_BUTTONS) ButtonsRow(title, note, setting, shapes, onChange) else ListRow(title, note, setting, shapes, onChange)
        is Setting.Level -> PlainRow(shapes, trailing = { Text(setting.value.toString(), style = MaterialTheme.typography.labelLarge) }) {
            Column {
                Text(title)
                note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                StepSlider(title, setting.value, setting.min, setting.max, enabled = setting.enabled) { onChange(SettingChange.Level(setting.key, it)) }
            }
        }
        is Setting.Action -> ActionRow(title, note, setting, shapes) { onChange(SettingChange.Press(setting.key)) }
        is Setting.Information -> PlainRow(shapes, body = if (setting.value == CodecInUse.OTHER) SettingLabels.option(setting.value) else setting.value) { Text(title) }
    }
}

/** Up to three options stand side by side as connected buttons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ButtonsRow(title: String, note: String?, setting: Setting.Choice, shapes: ListItemShapes, onChange: (SettingChange) -> Unit) {
    // An option set elsewhere that has no button here still has to show.
    val elsewhere = setting.value?.takeIf { it !in setting.options }?.let { SettingLabels.option(it) }
    PlainRow(shapes) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title)
            listOfNotNull(elsewhere, note).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                setting.options.forEachIndexed { i, option ->
                    ToggleButton(
                        checked = option == setting.value,
                        onCheckedChange = { if (option != setting.value) onChange(SettingChange.Choice(setting.key, option)) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            setting.options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) { Text(SettingLabels.option(option), textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

@Composable
private fun ListRow(title: String, note: String?, setting: Setting.Choice, shapes: ListItemShapes, onChange: (SettingChange) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OpenRow(title, listOfNotNull(SettingLabels.option(setting.value), note).joinToString("\n"), shapes) { open = true }
    if (open) ChoiceDialog(title, setting, onPick = { onChange(SettingChange.Choice(setting.key, it)) }, onDismiss = { open = false })
}

@Composable
private fun ActionRow(title: String, note: String?, setting: Setting.Action, shapes: ListItemShapes, onPress: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val label = stringResource(
        when {
            setting.key == PowerActions.POWER_OFF -> R.string.action_turn_off
            setting.active -> R.string.action_stop
            else -> R.string.action_start
        },
    )
    PlainRow(
        shapes,
        body = note,
        trailing = { FilledTonalButton(onClick = { if (setting.key == PowerActions.POWER_OFF) confirm = true else onPress() }) { Text(label) } },
    ) { Text(title) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.confirm_power_off_title)) },
            text = { Text(stringResource(R.string.confirm_power_off_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onPress()
                }) { Text(stringResource(R.string.action_turn_off)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MOST_BUTTONS = 3
