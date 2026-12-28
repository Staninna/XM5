// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.bluetooth

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.staninna.xm5.data.Pairing
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** What the app asks Android about the headset, and the way in. The debug build can put a fake headset here. */
interface HeadsetAccess {
    /** XM5 may use Bluetooth (the Nearby devices permission). */
    fun allowed(): Boolean
    fun bluetoothOn(): Boolean

    /** XM5 is paired with a headset (the companion device association). */
    fun paired(): Boolean

    /** This phone's Bluetooth name, which the headset's device list shows for it; null when Android won't tell. */
    fun phoneName(): String?

    /** Whether Android has the headset connected for music, calls or LE Audio. Only then is there anything to dial. */
    suspend fun withPhone(): Boolean

    /** Opens the control channel; throws an IOException when it does not open. */
    suspend fun open(log: (String) -> Unit): OpenedLink

    val usable: Boolean get() = allowed() && paired() && bluetoothOn()
}

/**
 * Waits up to [ms] for Android to report the headset connected. It reports the audio link a moment after the headset
 * itself appears, so one look is not enough.
 */
suspend fun HeadsetAccess.awaitWithPhone(ms: Long): Boolean = withTimeoutOrNull(ms) {
    while (!withPhone()) delay(1_000)
    true
} ?: false

/** The real headset, through Android's Bluetooth. */
class AndroidHeadset(private val context: Context, private val pairing: Pairing) : HeadsetAccess {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun allowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun bluetoothOn(): Boolean = adapter?.isEnabled == true

    override fun paired(): Boolean = pairing.address() != null

    override fun phoneName(): String? = try {
        adapter?.name
    } catch (_: SecurityException) {
        null
    }

    override suspend fun withPhone(): Boolean = try {
        device()?.let { HeadsetLinks.connectedForAudio(context, it) } ?: false
    } catch (_: SecurityException) {
        false
    }

    override suspend fun open(log: (String) -> Unit): OpenedLink = try {
        HeadsetLinks.open(context, device() ?: throw IOException("no paired headset"), log)
    } catch (e: SecurityException) {
        throw IOException("no Bluetooth permission", e)
    }

    private fun device() = pairing.address()?.let { HeadsetLinks.device(context, it) }
}
