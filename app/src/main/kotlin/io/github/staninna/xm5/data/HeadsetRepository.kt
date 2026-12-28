// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.data

import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.HeadsetState
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyNoise
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the connection to the headset is. */
enum class Link { DISCONNECTED, CONNECTING, CONNECTED }

/** Why there is no connection. The details go to the log. */
enum class Ended {
    /** Android has no headset connected to this phone. */
    NOT_WITH_PHONE,

    /** The headset is connected to this phone, but its control channel did not open. */
    NO_CHANNEL,

    /** The headset stopped answering. */
    SILENT,

    /** The channel closed: the headset went off or out of range. */
    LOST,

    /** The user disconnected this phone from XM5's device list. */
    SENT_AWAY,
}

/**
 * What the screens, the notification and the tile show. [headset] is null while not connected; [ended] says why the
 * last connection ended, while there is none.
 */
data class LiveState(
    val link: Link = Link.DISCONNECTED,
    val headset: HeadsetState? = null,
    val route: String? = null,
    val ended: Ended? = null,
) {
    /** The headset once it is connected and has listed its functions; null before that. */
    val ready: HeadsetState? get() = headset?.takeIf { link == Link.CONNECTED && it.functionsKnown }
}

/** What the running connection does for the screens, the notification and the tile. */
interface HeadsetControl {
    fun setNoiseMode(mode: SonyNoise.Mode)
    fun setSpeakToChat(on: Boolean)
    /** Any setting from the settings list. */
    fun change(change: SettingChange)
    /** Connect, disconnect, forget or play from one of the headset's paired devices. */
    fun deviceAction(action: DeviceAction, address: String)
    /** Has the headset connect to a paired device, or play from it when it is connected already. */
    fun switchTo(address: String)
    fun setPairingMode(on: Boolean)
    fun refreshDevices()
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

    private val _log = MutableStateFlow<List<String>>(emptyList())

    /**
     * What XM5 and the headset said to each other, newest last, at most [LOG_LINES] lines. It stays in memory on
     * the phone: nothing is written to disk or sent anywhere unless the user shares it.
     */
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    fun log(line: String) {
        val stamped = "${synchronized(time) { time.format(Date()) }} $line"
        synchronized(_log) { _log.value = (_log.value + stamped).takeLast(LOG_LINES) }
    }

    fun clearLog() {
        synchronized(_log) { _log.value = emptyList() }
    }

    companion object {
        const val LOG_LINES = 2_000
    }
}
