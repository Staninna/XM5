// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The body of a page: it starts under the top bar and scrolls on behind the navigation bar. */
@Composable
fun PageBody(padding: PaddingValues, edge: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).verticalScroll(rememberScrollState())
            .padding(bottom = padding.calculateBottomPadding()).padding(horizontal = edge, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}

/** Rows that belong together: round on the outside of the group, nearly square between them. Each row gets its shapes. */
@Composable
fun Rows(title: String?, rows: List<@Composable (ListItemShapes) -> Unit>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        title?.let { GroupTitle(it) }
        rows.forEachIndexed { i, row -> row(rowShapes(i, rows.size)) }
    }
}

@Composable
fun GroupTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, bottom = 6.dp),
    )
}

/** The shapes of row [index] of [count]; it rounds off all around while pressed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rowShapes(index: Int, count: Int): ListItemShapes {
    val top = if (index == 0) OUTSIDE else INSIDE
    val bottom = if (index == count - 1) OUTSIDE else INSIDE
    val rest = RoundedCornerShape(top, top, bottom, bottom)
    return ListItemDefaults.shapes(rest, selectedShape = rest, pressedShape = RoundedCornerShape(PRESSED), focusedShape = rest, hoveredShape = rest, draggedShape = rest)
}

private val OUTSIDE = 24.dp
private val INSIDE = 4.dp
private val PRESSED = 16.dp

/** A row looks the same whether its switch is on or off: the switch says it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rowColors(): ListItemColors {
    val c = MaterialTheme.colorScheme
    return ListItemDefaults.segmentedColors(
        containerColor = c.surfaceContainer,
        disabledContainerColor = c.surfaceContainer,
        selectedContainerColor = c.surfaceContainer,
        selectedContentColor = c.onSurface,
        selectedLeadingContentColor = c.onSurfaceVariant,
        selectedTrailingContentColor = c.onSurfaceVariant,
        selectedSupportingContentColor = c.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchRow(title: String, body: String?, checked: Boolean, shapes: ListItemShapes, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onChange,
        shapes = shapes,
        enabled = enabled,
        modifier = Modifier.semantics { role = Role.Switch },
        supportingContent = body?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = rowColors(),
    ) { Text(title) }
}

/** A row that opens something. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OpenRow(title: String, body: String?, shapes: ListItemShapes, icon: Int? = null, onClick: () -> Unit) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        leadingContent = icon?.let { { Icon(painterResource(it), null) } },
        supportingContent = body?.let { { Text(it) } },
        colors = rowColors(),
    ) { Text(title) }
}

/** A row that holds something else than a tap: buttons, a slider or a value. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlainRow(shapes: ListItemShapes, body: String? = null, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    SegmentedListItem(
        shapes = shapes,
        supportingContent = body?.let { { Text(it) } },
        trailingContent = trailing,
        colors = rowColors(),
        content = content,
    )
}

/** A slider over whole steps that sends its value once the finger lets go, and follows the headset the rest of the time. */
@Composable
fun StepSlider(label: String, value: Int, min: Int, max: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onDone: (Int) -> Unit) {
    var held by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(dragging, value) {
        if (dragging) return@LaunchedEffect
        // The new value comes back in a moment. When it does not, the headset did not take it.
        delay(SETTLE_MS)
        held = null
    }
    Slider(
        value = held ?: value.toFloat(),
        onValueChange = {
            dragging = true
            held = it
        },
        onValueChangeFinished = {
            dragging = false
            held?.let { onDone(it.roundToInt()) }
        },
        valueRange = min.toFloat()..max.toFloat(),
        steps = (max - min - 1).coerceAtLeast(0),
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = label },
    )
}

/** How long a slider keeps the value just set while the headset takes it over. */
const val SETTLE_MS = 500L

@Composable
fun BackButton(back: () -> Unit) {
    IconButton(onClick = back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
}
