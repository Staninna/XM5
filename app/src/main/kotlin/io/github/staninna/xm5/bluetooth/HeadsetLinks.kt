// SPDX-License-Identifier: GPL-3.0-or-later
// The route choice follows PairFree's SonySpec.open and SonyModels.identify
// (android/core/src/main/kotlin/io/github/omegadestroyer/pairfree/brands/Sony.kt,
// android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/sony/SonyModels.kt, commit 401e377).

package io.github.staninna.xm5.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresPermission
import io.github.staninna.xm5.sony.SonyWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** An open channel and the table set its service speaks. */
class OpenedLink(val link: ControlLink, val tableSet: Int, val route: String)

/**
 * Opens the headset's control channel the way Sony's app does: Sony's GATT service while the phone's LE Audio
 * profile has the headset (table set 2), three tries 2 s apart; otherwise, and when those fail (PairFree's own
 * fallback), the classic serial channel. The serial service is set 2's where the phone lists it, else set 1's,
 * else set 2's, which the WH-1000XM5 speaks.
 */
object HeadsetLinks {
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    suspend fun open(context: Context, device: BluetoothDevice, log: (String) -> Unit): OpenedLink {
        val offers = device.uuids.orEmpty().map { it.uuid.toString().lowercase() }
        val service = when {
            SonyWire.SET2_SERVICE.lowercase() in offers -> SonyWire.SET2_SERVICE
            SonyWire.SET1_SERVICE.lowercase() in offers -> SonyWire.SET1_SERVICE
            else -> SonyWire.SET2_SERVICE
        }
        val tableSet = if (service == SonyWire.SET1_SERVICE) 1 else 2
        if (tableSet == 2 && leAudioConnected(context, device)) {
            for (attempt in 1..GATT_TRIES) {
                currentCoroutineContext().ensureActive()
                val link = SonyGattLink(context, device, log)
                try {
                    log("LE Audio is on: Sony's GATT service, try $attempt of $GATT_TRIES")
                    connect(link)
                    return OpenedLink(link, 2, "LE Audio")
                } catch (e: IOException) {
                    log("GATT failed: ${e.message}")
                    if (attempt < GATT_TRIES) delay(2_000)
                }
            }
            log("no answer over GATT; trying the serial channel")
        }
        val link = SppLink(device, service, log)
        connect(link)
        return OpenedLink(link, tableSet, "Bluetooth Classic")
    }

    /** Opens [link], and closes it when that fails or is cancelled: dialling blocks, and only closing ends it early. */
    private suspend fun connect(link: ControlLink) {
        try {
            coroutineScope {
                val guard = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (this@coroutineScope.coroutineContext.job.isCancelled) link.close()
                    }
                }
                link.connect()
                guard.cancel()
            }
        } catch (e: Throwable) {
            link.close()
            throw e
        }
    }

    /** Whether Android has [device] connected for music, calls or LE Audio. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    suspend fun connectedForAudio(context: Context, device: BluetoothDevice): Boolean =
        profileHas(context, device, BluetoothProfile.A2DP) || profileHas(context, device, BluetoothProfile.HEADSET) || leAudioConnected(context, device)

    /** Whether the phone's LE Audio profile has [device] connected; false before Android 13. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private suspend fun leAudioConnected(context: Context, device: BluetoothDevice): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && profileHas(context, device, BluetoothProfile.LE_AUDIO)

    /** Whether the phone's Bluetooth [wanted] profile has [device] connected; false when it does not answer within 2 s. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private suspend fun profileHas(context: Context, device: BluetoothDevice, wanted: Int): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        val answer = CompletableDeferred<Boolean>()
        val listener = object : BluetoothProfile.ServiceListener {
            @Suppress("MissingPermission")
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val connected = try {
                    proxy.connectedDevices.any { it.address == device.address }
                } catch (_: SecurityException) {
                    false
                }
                answer.complete(connected)
                adapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) {
                answer.complete(false)
            }
        }
        if (!adapter.getProfileProxy(context, listener, wanted)) return false
        return withTimeoutOrNull(2_000) { answer.await() } ?: false
    }

    /** The headset as a [BluetoothDevice], or null when the address is not valid. */
    fun device(context: Context, address: String): BluetoothDevice? {
        val adapter: BluetoothAdapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return if (BluetoothAdapter.checkBluetoothAddress(address)) adapter.getRemoteDevice(address) else null
    }

    private const val GATT_TRIES = 3
}
