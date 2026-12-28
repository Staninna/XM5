// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.service.icon
import io.github.staninna.xm5.service.label
import io.github.staninna.xm5.sony.HeadsetState
import io.github.staninna.xm5.sony.Setting
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyNoise

/** The big card at the top. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), content = content)
    }
}

/** The battery, the noise buttons, and the ambient sound's own controls while it is on. */
@Composable
fun HeadsetHero(h: HeadsetState, onMode: (SonyNoise.Mode) -> Unit, onChange: (SettingChange) -> Unit) {
    HeroCard {
        BatteryNumber(h)
        NoiseButtons(h.noiseModes, h.noiseMode, onMode, Modifier.padding(top = 16.dp))
        AmbientControls(h, onChange)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BatteryNumber(h: HeadsetState, modifier: Modifier = Modifier) {
    val charging = h.charging == true
    val spoken = h.battery?.let { stringResource(if (charging) R.string.battery_charging else R.string.battery_level, it) }
    Row(
        modifier.then(if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken } else Modifier),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (h.battery == null) {
            Text(stringResource(R.string.state_connected), style = MaterialTheme.typography.headlineMediumEmphasized)
            return@Row
        }
        Text(stringResource(R.string.percent, h.battery), style = MaterialTheme.typography.displayLargeEmphasized)
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (charging) Icon(painterResource(R.drawable.ic_bolt), null, Modifier.size(20.dp))
            Text(stringResource(if (charging) R.string.charging else R.string.battery), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * One wide button per noise mode the headset has. The one that is on fills with the wallpaper's colour, and the one
 * under the finger grows while its neighbours make room.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoiseButtons(modes: List<SonyNoise.Mode>, on: SonyNoise.Mode?, onPick: (SonyNoise.Mode) -> Unit, modifier: Modifier = Modifier, height: Dp = 92.dp) {
    if (modes.isEmpty()) return
    val touches = remember(modes) { modes.map { MutableInteractionSource() } }
    val colors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        checkedContainerColor = MaterialTheme.colorScheme.primary,
        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
    )
    ButtonGroup(overflowIndicator = {}, modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        modes.forEachIndexed { i, mode ->
            customItem(
                {
                    ToggleButton(
                        checked = mode == on,
                        onCheckedChange = { onPick(mode) },
                        modifier = Modifier.weight(1f).height(height).animateWidth(touches[i]).semantics { role = Role.RadioButton },
                        shapes = ToggleButtonDefaults.shapesFor(height),
                        colors = colors,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        interactionSource = touches[i],
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(painterResource(mode.icon), null, Modifier.size(28.dp))
                            Text(
                                stringResource(mode.label),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                {},
            )
        }
    }
}

/** How much of the outside comes through, and voice focus: they slide out from under the buttons with ambient sound. */
@Composable
private fun AmbientControls(h: HeadsetState, onChange: (SettingChange) -> Unit) {
    val settings = h.groups.flatMap { it.settings }
    val level = settings.firstOrNull { it.key == AMBIENT_LEVEL } as? Setting.Level
    val voice = settings.firstOrNull { it.key == VOICE_FOCUS } as? Setting.Toggle
    if (level == null && voice == null) return
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = h.noiseMode == SonyNoise.Mode.AMBIENT,
        enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
    ) {
        Column(Modifier.padding(top = 16.dp)) {
            level?.let {
                val title = SettingLabels.title(it.key)
                Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics {})
                StepSlider(title, it.value, it.min, it.max) { v -> onChange(SettingChange.Level(it.key, v)) }
            }
            voice?.let {
                Row(
                    Modifier.fillMaxWidth().toggleable(value = it.on, role = Role.Switch) { on -> onChange(SettingChange.Toggle(it.key, on)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(SettingLabels.title(it.key), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                    Switch(checked = it.on, onCheckedChange = null)
                }
            }
        }
    }
}

/** While XM5 looks for the headset, or reads it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectingHero(title: String, body: String?) {
    HeroCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LoadingIndicator(Modifier.size(96.dp), color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
            body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
        }
    }
}

/** The settings that show in the big card, and so not in the list. */
const val AMBIENT_LEVEL = "ambient_volume"
const val VOICE_FOCUS = "voice_focus"
