// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.staninna.xm5.xm5

/**
 * Android calls this when the associated headset connects or disconnects (after Pairing.observe). It starts
 * [HeadsetService] once the headset is connected to this phone and not only near it; an app with a companion
 * association may start a foreground service from the background.
 * A "gone" report does not stop the service: Android also sends one while the headset is still connected (its BLE
 * side going quiet, or the association just made), which cut a working connection. When the headset really goes,
 * the control channel closes and the service stops by itself after a few tries.
 */
class Xm5CompanionService : CompanionDeviceService() {
    private fun appeared() {
        xm5?.repository?.log("Android reports the headset near")
        xm5?.connectWhenWithPhone()
    }

    private fun disappeared() {
        Log.i("XM5", "Android reports the headset gone; the service ends when the channel closes")
    }

    // Android 12: by address.
    @Deprecated("Deprecated in Java")
    override fun onDeviceAppeared(address: String) = appeared()

    @Deprecated("Deprecated in Java")
    override fun onDeviceDisappeared(address: String) = disappeared()

    // Android 13 to 15: by association.
    @Deprecated("Deprecated in Java")
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) = appeared()

    @Deprecated("Deprecated in Java")
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) = disappeared()

    // Android 16: one event for every kind of presence.
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED, DevicePresenceEvent.EVENT_BLE_APPEARED -> appeared()
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> disappeared()
        }
    }
}
