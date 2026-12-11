// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.data

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.regex.Pattern

/**
 * The one-time association with the headset through CompanionDeviceManager. It lets XM5 learn when the headset
 * connects and disconnects, and start its foreground service then, even from the background (Android 12+).
 * An association does not survive a Seedvault restore: with none, the app shows the pairing step again.
 */
class Pairing(private val context: Context) {
    private val cdm: CompanionDeviceManager? = context.getSystemService(CompanionDeviceManager::class.java)

    /** The associated headset's Bluetooth address, or null with no association. */
    fun address(): String? {
        val cdm = cdm ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm.myAssociations.firstNotNullOfOrNull { it.deviceMacAddress?.toString()?.uppercase() }
        } else {
            @Suppress("DEPRECATION")
            cdm.associations.firstOrNull()?.uppercase()
        }
    }

    /** Asks Android to find a WH-1000XM5; [onDialog] gets the system dialog to launch, [onFailure] a reason. */
    fun request(onDialog: (IntentSender) -> Unit, onFailure: (String) -> Unit) {
        val cdm = cdm ?: return onFailure("This phone has no companion device support.")
        val filter = BluetoothDeviceFilter.Builder()
            .setNamePattern(Pattern.compile(NAME_PATTERN))
            // A headset already paired and connected is not discoverable, so a scan never finds it. Android only
            // matches paired devices when the filter names an address: give it the paired WH-1000XM5's, if any.
            .apply { bondedHeadset()?.let { setAddress(it) } }
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) = onDialog(intentSender)
                override fun onAssociationCreated(associationInfo: AssociationInfo) = Unit
                override fun onFailure(error: CharSequence?) = onFailure(error?.toString() ?: "No headset found.")
            })
        } else {
            @Suppress("DEPRECATION")
            cdm.associate(request, object : CompanionDeviceManager.Callback() {
                @Deprecated("Deprecated in Java")
                override fun onDeviceFound(intentSender: IntentSender) = onDialog(intentSender)
                override fun onFailure(error: CharSequence?) = onFailure(error?.toString() ?: "No headset found.")
            }, Handler(Looper.getMainLooper()))
        }
    }

    /** The address of a WH-1000XM5 already paired with this phone, or null. */
    private fun bondedHeadset(): String? = try {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
            ?.map { it.address to it.name }
            ?.let(::pickHeadset)
    } catch (e: SecurityException) {
        Log.w(TAG, "no permission to list paired devices", e)
        null
    }

    /** After the dialog: bonds the headset if it is not yet, and has Android report when it comes and goes. */
    fun finish(device: BluetoothDevice?) {
        try {
            if (device != null && device.bondState == BluetoothDevice.BOND_NONE) device.createBond()
        } catch (e: SecurityException) {
            Log.w(TAG, "no permission to bond", e)
        }
        observe()
    }

    /** Has Android report when the associated headset connects and disconnects (to XM5's CompanionDeviceService). */
    fun observe() {
        val cdm = cdm ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                for (a in cdm.myAssociations) {
                    cdm.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(a.id).build())
                }
            } else {
                @Suppress("DEPRECATION")
                address()?.let { cdm.startObservingDevicePresence(it) }
            }
        } catch (e: Exception) {
            // The association may have gone (a restore, or removed in the system settings).
            Log.w(TAG, "could not observe the headset's presence", e)
        }
    }

    companion object {
        private const val TAG = "XM5"

        /** The headset's Bluetooth name; not its LE Audio side, whose name starts with `LE_`. */
        const val NAME_PATTERN = "^(?!LE_).*WH-1000XM5.*$"

        private val NAME_REGEX = Regex(NAME_PATTERN)

        /** The first (address, name) pair whose name is the headset's, or null. */
        fun pickHeadset(devices: List<Pair<String, String?>>): String? =
            devices.firstOrNull { (_, name) -> name != null && NAME_REGEX.matches(name) }?.first
    }
}
