// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import io.github.staninna.xm5.data.Ended
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState

/** Where setup stands: what Android said the last time the app looked. */
data class Setup(
    val bluetoothAllowed: Boolean = false,
    /** Android no longer asks for the permission: only its own settings page can still give it. */
    val permissionBlocked: Boolean = false,
    val paired: Boolean = false,
    val bluetoothOn: Boolean = true,
)

/** The one button that helps, whatever is missing. */
enum class Help { ALLOW, OPEN_PERMISSIONS, TURN_BLUETOOTH_ON, PAIR, CONNECT }

/** What stands between the user and the headset, the first thing first; null while connected or connecting. */
fun helpFor(setup: Setup, state: LiveState): Help? = when {
    !setup.bluetoothAllowed -> if (setup.permissionBlocked) Help.OPEN_PERMISSIONS else Help.ALLOW
    !setup.bluetoothOn -> Help.TURN_BLUETOOTH_ON
    !setup.paired -> Help.PAIR
    state.link == Link.DISCONNECTED -> Help.CONNECT
    else -> null
}

/** The log can say more about this end of the connection than the screen does. */
val Ended.worthSharing: Boolean get() = this != Ended.SENT_AWAY && this != Ended.LOST
