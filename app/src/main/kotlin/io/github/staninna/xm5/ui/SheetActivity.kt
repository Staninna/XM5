// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.HeadsetControl
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.service.HeadsetService
import io.github.staninna.xm5.sony.HeadsetState
import io.github.staninna.xm5.xm5

/**
 * The small sheet over whatever is on the screen: Android opens it when the Quick Settings tile is held. Swiping it
 * down, or a tap beside it, brings back what was there.
 */
class SheetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = xm5 ?: return finish()
        // The first steps need the whole screen.
        if (!app.headset.allowed() || !app.headset.paired()) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return finish()
        }
        setContent {
            Xm5Theme {
                val state by app.repository.state.collectAsState()
                Sheet(state, control = { app.repository.control }, onConnect = { HeadsetService.start(this) }, onClose = ::finish)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(state: LiveState, control: () -> HeadsetControl?, onConnect: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val h = state.ready
            if (h == null) NotReady(state, onConnect) else Controls(h, control)
        }
    }
}

@Composable
private fun Controls(h: HeadsetState, control: () -> HeadsetControl?) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        HeadsetHero(h, { control()?.setNoiseMode(it) }, { control()?.change(it) })
    }
    h.eq?.takeIf { it.presets.isNotEmpty() }?.let { eq ->
        Column {
            GroupTitle(stringResource(R.string.eq_title), Modifier.padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // What is on comes first: the row is longer than the screen.
                for (p in eq.presets.sortedByDescending { it.first == eq.preset }) PresetButton(p, on = eq.preset == p.first) { control()?.eqPreset(p.first) }
            }
        }
    }
    h.devices?.takeIf { it.devices.isNotEmpty() }?.let { list ->
        Column {
            GroupTitle(stringResource(R.string.devices_title), Modifier.padding(horizontal = 16.dp))
            DeviceButtons(list, { control()?.switchTo(it) })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotReady(state: LiveState, onConnect: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.link == Link.DISCONNECTED) {
            HeadphonesShape(size = 112.dp)
            Text(stringResource(R.string.state_disconnected), style = MaterialTheme.typography.headlineSmallEmphasized)
            Button(onClick = onConnect) { Text(stringResource(R.string.connect_now)) }
        } else {
            LoadingIndicator(Modifier.size(96.dp))
            Text(stringResource(R.string.state_connecting), style = MaterialTheme.typography.titleLargeEmphasized)
        }
    }
}
