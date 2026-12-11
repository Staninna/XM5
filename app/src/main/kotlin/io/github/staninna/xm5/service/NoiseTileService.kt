// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The Quick Settings tile: active while noise cancelling is on, the battery as its subtitle, unavailable while disconnected. */
class NoiseTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        val app = xm5 ?: return
        scope?.cancel()
        scope = MainScope().also { s -> s.launch { app.repository.state.collect(::show) } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val app = xm5 ?: return
        val nc = app.repository.state.value.headset?.noiseCancelling ?: return
        app.repository.control?.setNoiseCancelling(!nc)
    }

    private fun show(s: LiveState) {
        val tile = qsTile ?: return
        val nc = s.headset?.noiseCancelling
        tile.label = getString(R.string.tile_label)
        tile.state = when {
            s.link != Link.CONNECTED || nc == null -> Tile.STATE_UNAVAILABLE
            nc -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.subtitle = when {
            s.link == Link.CONNECTING -> getString(R.string.state_connecting)
            s.link != Link.CONNECTED -> getString(R.string.state_disconnected)
            else -> s.headset?.battery?.let { getString(R.string.percent, it) }
        }
        tile.updateTile()
    }
}
