// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The Quick Settings tile: it names the noise mode that is on, with the battery under it. A tap switches noise
 * cancelling on or off. It is active while noise cancelling is on, and unavailable while disconnected.
 */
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
        app.repository.control?.setNoiseMode(if (nc) SonyNoise.Mode.OFF else SonyNoise.Mode.NOISE_CANCELLING)
    }

    private fun show(s: LiveState) {
        val tile = qsTile ?: return
        val nc = s.headset?.noiseCancelling
        val mode = s.headset?.noiseMode?.takeIf { s.link == Link.CONNECTED }
        tile.label = getString(mode?.status ?: R.string.tile_label)
        tile.icon = Icon.createWithResource(this, mode?.icon ?: R.drawable.ic_mode_nc)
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
