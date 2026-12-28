// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.SonyEq
import io.github.staninna.xm5.sony.SonyEqs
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

/** Sony's presets, a five-band curve of the user's own and Clear Bass, on one screen. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EqScreen(eq: SonyEq?, slot: Int?, actions: Actions, back: () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.eq_title)) }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (eq == null) {
                Text(stringResource(R.string.state_disconnected), style = MaterialTheme.typography.bodyLarge)
                return@Column
            }
            if (eq.presets.isNotEmpty()) {
                Text(stringResource(R.string.eq_presets), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in eq.presets) {
                        FilterChip(selected = eq.preset == p.first, onClick = { actions.eqPreset(p.first) }, label = { Text(presetName(p)) })
                    }
                }
            }
            val gains = eq.gains
            if (eq.customizable && gains.isNotEmpty() && gains.size == eq.frequencies.size) {
                Group {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.eq_curve), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { actions.eqCurve(List(gains.size) { 0 }) }) { Text(stringResource(R.string.eq_flat)) }
                        }
                        eq.presets.firstOrNull { it.first == slot }?.let {
                            Text(
                                stringResource(R.string.eq_saves_to, presetName(it)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        eq.frequencies.forEachIndexed { i, hz ->
                            // Keyed by the value the headset holds, so a change from elsewhere moves the slider.
                            key(i, gains[i]) {
                                StepSlider(frequency(hz), gains[i], eq.center) { v -> actions.eqCurve(gains.toMutableList().also { it[i] = v }) }
                            }
                        }
                    }
                }
            }
            eq.clearBass?.takeIf { eq.customizable }?.let { bass ->
                Group {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.clear_bass), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.clear_bass_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        key(bass) { StepSlider("", bass, eq.center) { actions.eqClearBass(it) } }
                    }
                }
            }
        }
    }
}

/** A slider from -[range] to +[range] steps that sends its value once the finger lets go. */
@Composable
private fun StepSlider(label: String, value: Int, range: Int, onDone: (Int) -> Unit) {
    var v by remember { mutableFloatStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp))
        Slider(
            value = v,
            onValueChange = { v = it.roundToInt().toFloat() },
            onValueChangeFinished = { onDone(v.roundToInt()) },
            valueRange = -range.toFloat()..range.toFloat(),
            steps = (2 * range - 1).coerceAtLeast(0),
            modifier = Modifier.weight(1f),
        )
        Text(
            v.roundToInt().let { if (it > 0) "+$it" else "$it" },
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp),
        )
    }
}

private fun frequency(hz: Int): String = when {
    hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000} kHz"
    hz >= 1000 -> "${hz / 1000.0} kHz"
    else -> "$hz Hz"
}
