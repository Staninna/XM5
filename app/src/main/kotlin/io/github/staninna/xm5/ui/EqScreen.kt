// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.SonyEq
import io.github.staninna.xm5.sony.SonyEqs
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The name of what the equalizer holds: a preset or a slot, or the user's own curve on a headset without slots. */
@Composable
fun presetLabel(eq: SonyEq): String = eq.presets.firstOrNull { it.first == eq.preset }?.let { presetName(it) } ?: stringResource(R.string.eq_custom)

/** A preset by the headset's name for it. The user's own slots have Sony's numbers, and the names Sony's app gives them. */
@Composable
fun presetName(preset: Pair<Int, String>): String = when {
    SonyEqs.of(preset.first)?.custom != true -> preset.second
    preset.first == MANUAL_SLOT -> stringResource(R.string.eq_slot_manual)
    else -> stringResource(R.string.eq_slot, preset.first - MANUAL_SLOT)
}

private const val MANUAL_SLOT = 0xA0

/** One preset or slot; the one that is on fills with colour and squares off. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PresetButton(preset: Pair<Int, String>, on: Boolean, onPick: () -> Unit) {
    ToggleButton(checked = on, onCheckedChange = { onPick() }, modifier = Modifier.height(48.dp).semantics { role = Role.RadioButton }) {
        Text(presetName(preset))
    }
}

/** The headset's presets and the user's own slots, five bands and Clear Bass, on one screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqScreen(eq: SonyEq?, slot: Int?, actions: Actions, back: () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.eq_title)) }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            // The sliders take what the presets leave, within reason; the page scrolls only when that is too little.
            val height = (maxHeight - ROOM_FOR_THE_REST).coerceIn(SLIDER_HEIGHTS)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (eq == null) {
                    Text(stringResource(R.string.state_disconnected), style = MaterialTheme.typography.bodyLarge)
                    return@Column
                }
                if (eq.presets.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (p in eq.presets) PresetButton(p, on = eq.preset == p.first) { actions.eqPreset(p.first) }
                    }
                }
                val gains = eq.gains
                if (eq.customizable && gains.isNotEmpty() && gains.size == eq.frequencies.size) {
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    eq.presets.firstOrNull { it.first == slot }?.let { stringResource(R.string.eq_saves_to, presetName(it)) }.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { actions.eqCurve(List(gains.size) { 0 }) }) { Text(stringResource(R.string.eq_flat)) }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                eq.clearBass?.let {
                                    Band(stringResource(R.string.clear_bass), stringResource(R.string.clear_bass), it, eq.center, height, bass = true) { v -> actions.eqClearBass(v) }
                                }
                                eq.frequencies.forEachIndexed { i, hz ->
                                    Band(short(hz), spoken(hz), gains[i], eq.center, height) { v -> actions.eqCurve(gains.toMutableList().also { it[i] = v }) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One tall slider from -[range] to +[range] steps. It sends its value once the finger lets go, and springs to a new place when a preset moves it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Band(label: String, spoken: String, value: Int, range: Int, height: androidx.compose.ui.unit.Dp, bass: Boolean = false, onDone: (Int) -> Unit) {
    val state = remember(range) {
        SliderState(value.toFloat(), steps = (2 * range - 1).coerceAtLeast(0), trackRange = -range.toFloat()..range.toFloat()).apply { shouldAutoSnap = false }
    }
    var dragging by remember { mutableStateOf(false) }
    val released = remember { booleanArrayOf(false) }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(value, dragging, range) {
        if (dragging) return@LaunchedEffect
        // Just let go: the headset's word on the new value is on its way.
        if (released[0]) delay(SETTLE_MS)
        released[0] = false
        animate(state.value, value.toFloat(), animationSpec = spring) { v, _ -> state.value = v.coerceIn(state.trackRange) }
    }
    val colors = if (bass) {
        SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.tertiary, activeTrackColor = MaterialTheme.colorScheme.tertiary, inactiveTrackColor = MaterialTheme.colorScheme.tertiaryContainer)
    } else {
        SliderDefaults.colors()
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            state.value.roundToInt().let { if (it > 0) "+$it" else "$it" },
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
        VerticalSlider(
            state = state,
            onValueChange = {
                dragging = true
                state.value = it
            },
            onValueChangeFinished = {
                released[0] = true
                dragging = false
                onDone(state.value.roundToInt())
            },
            topToBottom = false,
            colors = colors,
            track = { SliderDefaults.CenteredTrack(sliderState = it, colors = colors, drawTick = { _, _ -> }) },
            modifier = Modifier.height(height).semantics { contentDescription = spoken },
        )
        Text(
            label.replace(' ', '\n'),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            minLines = 2,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** What the presets, the texts and the edges take of the page. */
private val ROOM_FOR_THE_REST = 400.dp
private val SLIDER_HEIGHTS = 200.dp..320.dp

private fun short(hz: Int): String = if (hz < 1000) "$hz" else "${kilo(hz)}k"

@Composable
private fun spoken(hz: Int): String = if (hz < 1000) stringResource(R.string.hertz, hz) else stringResource(R.string.kilohertz, kilo(hz))

private fun kilo(hz: Int): String = if (hz % 1000 == 0) "${hz / 1000}" else "${hz / 1000.0}"
