// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter

/**
 * What XM5 and the headset said to each other since the app started: each message by Sony's name and its bytes,
 * the connection's steps and the watchdog's actions. It stays on the phone; Share hands it to an app the user picks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(lines: List<String>, actions: Actions, back: () -> Unit) {
    val list = rememberLazyListState()
    // New lines pull the list along only while it is at its end: whoever scrolled up is reading.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.drop(1).filter { !it }.collect { follow = !list.canScrollForward } }
    LaunchedEffect(lines) { if (follow && lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.log_title)) },
                navigationIcon = { BackButton(back) },
                actions = {
                    TextButton(onClick = actions::shareLog, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.log_share)) }
                    TextButton(onClick = actions::clearLog, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.log_clear)) }
                },
            )
        },
    ) { padding ->
        if (lines.isEmpty()) {
            Text(
                stringResource(R.string.log_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(16.dp),
            )
            return@Scaffold
        }
        SelectionContainer(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                itemsIndexed(lines) { _, line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }
}
