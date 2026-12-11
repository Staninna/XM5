// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Android calls this when the associated headset connects or disconnects (after Pairing.observe). It starts and
 * stops [HeadsetService]; an app with a companion association may start a foreground service from the background.
 */
class Xm5CompanionService : CompanionDeviceService() {
    private fun appeared() {
        HeadsetService.start(this)
    }

    private fun disappeared() {
        HeadsetService.stop(this)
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
