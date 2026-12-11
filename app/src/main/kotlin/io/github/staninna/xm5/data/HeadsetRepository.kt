// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.data

import io.github.staninna.xm5.sony.HeadsetState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the connection to the headset is. */
enum class Link { DISCONNECTED, CONNECTING, CONNECTED }

/**
 * What the screens, the notification and the tile show. [headset] is null while not connected; [ended] says why the
 * last connection ended, while disconnected.
 */
data class LiveState(
    val link: Link = Link.DISCONNECTED,
    val headset: HeadsetState? = null,
    val route: String? = null,
    val ended: String? = null,
)

/** What the running connection does for the screens, the notification and the tile. */
interface HeadsetControl {
    fun setNoiseCancelling(on: Boolean)
    fun setSpeakToChat(on: Boolean)
    fun setAutoPowerOff(on: Boolean)
    fun eqPreset(id: Int)
    fun eqCurve(gains: List<Int>)
    fun eqClearBass(level: Int)

    /** The watchdog was switched on: act on what the headset said last. */
    fun recheckSpeakToChat()
}

/** The one place the live connection is published; the service fills it, everything else reads it. */
class HeadsetRepository {
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    @Volatile
    var control: HeadsetControl? = null
        private set

    fun publish(state: LiveState) {
        _state.value = state
    }

    fun attach(control: HeadsetControl?) {
        this.control = control
    }
}
