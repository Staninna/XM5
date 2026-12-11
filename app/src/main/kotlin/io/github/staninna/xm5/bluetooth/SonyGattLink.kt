// SPDX-License-Identifier: GPL-3.0-or-later
// From PairFree (https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later), commit 401e377,
// android/app/src/main/kotlin/io/github/omegadestroyer/pairfree/bluetooth/GattLink.kt, with Sony's settings from
// android/core/src/main/kotlin/io/github/omegadestroyer/pairfree/brands/Sony.kt (SonySpec.open's GattSpec).
// Changed for XM5: only Sony's route is kept (write without response, the length characteristic, the wait before
// the MTU request); JBL's raw steps, Sennheiser's pairing, the battery and metadata steps and the retry settings
// are left out.

package io.github.staninna.xm5.bluetooth

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresPermission
import io.github.staninna.xm5.sony.SonyWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/**
 * Sony's GATT service (TANDEM_V2_HPC_SERVICE), which Sony's app opens instead of the serial channel while the
 * phone's LE Audio profile has the headset (PairFree's docs/sony/PROTOCOL.md, "LE Audio: Sony's GATT service").
 * The frames are the serial channel's. Order: connectGatt over LE, 1 s later the MTU request (517), then service
 * discovery, the write length read from [LENGTH], the notification on [NOTIFY]; frames go to [WRITE] without a
 * response, in chunks of that length, one write at a time.
 */
class SonyGattLink(
    private val context: Context,
    private val device: BluetoothDevice,
    private val log: ((String) -> Unit)? = null,
) : ControlLink {
    private var gatt: BluetoothGatt? = null
    private var write: BluetoothGattCharacteristic? = null
    private var commandService: BluetoothGattService? = null

    /** The bytes one write may hold, once read from [LENGTH]; 17 until then (Sony's default). */
    @Volatile private var chunk = DEFAULT_CHUNK
    private val ready = CompletableDeferred<Unit>()
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val written = Channel<Int>(Channel.CONFLATED)
    private val writeLock = Mutex()
    @Volatile private var closed = false
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var discovering = false
    private var mtuSilent: Runnable? = null

    @Suppress("MissingPermission")
    private fun discover(gatt: BluetoothGatt): Boolean {
        if (!discovering) discovering = gatt.discoverServices()
        return discovering
    }

    @Suppress("MissingPermission")
    private fun askMtu(gatt: BluetoothGatt) {
        if (!gatt.requestMtu(MTU)) {
            log?.invoke("gatt: mtu request refused")
            discover(gatt)
        } else {
            // Where Android never answers the request, go on with the least MTU instead of waiting out the whole connection.
            val silent = Runnable {
                if (!closed && !discovering) {
                    log?.invoke("gatt: no mtu answer, discovering services")
                    discover(gatt)
                }
            }
            mtuSilent = silent
            main.postDelayed(silent, MTU_MS)
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when {
                newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS -> {
                    log?.invoke("gatt: link up")
                    // Sony's app sleeps before it asks for the MTU.
                    discovering = true
                    main.postDelayed({
                        if (closed) return@postDelayed
                        discovering = false
                        askMtu(gatt)
                    }, MTU_DELAY_MS)
                }
                newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS -> fail("disconnected (status $status)")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            log?.invoke("mtu $mtu (status $status)")
            mtuSilent?.let(main::removeCallbacks)
            if (!discover(gatt)) fail("could not discover services")
        }

        @Suppress("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (write != null) return
            log?.invoke("gatt: ${gatt.services.size} services (status $status)")
            val service = gatt.getService(SERVICE)
            commandService = service
            val notify = service?.getCharacteristic(NOTIFY)
            val w = service?.getCharacteristic(WRITE)
            if (status != BluetoothGatt.GATT_SUCCESS || notify == null || w == null) {
                fail("no command service (status $status)")
                return
            }
            write = w
            // Sony reads how long a write may be before it subscribes.
            val lengthChar = service.getCharacteristic(LENGTH)
            if (lengthChar != null && gatt.readCharacteristic(lengthChar)) return
            log?.invoke("gatt: write length could not be read, using $chunk")
            subscribeNotify(gatt)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (characteristic.uuid == LENGTH) lengthRead(gatt, value, status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            if (characteristic.uuid == LENGTH) lengthRead(gatt, characteristic.value ?: ByteArray(0), status)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) ready.complete(Unit) else fail("subscribe refused (status $status)")
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            written.trySend(status)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == NOTIFY) incoming.trySend(value.copyOf())
        }

        // Android 13 and later call both forms; before 13 only this one.
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || characteristic.uuid != NOTIFY) return
            @Suppress("DEPRECATION")
            characteristic.value?.let { incoming.trySend(it.copyOf()) }
        }
    }

    private fun lengthRead(gatt: BluetoothGatt, value: ByteArray, status: Int) {
        // two bytes, big-endian: how many bytes one write may hold (Sony's WRITABLE_VALUE_LENGTH); anything else leaves the default
        if (status == BluetoothGatt.GATT_SUCCESS && value.size >= 2) {
            val n = ((value[0].toInt() and 0xFF) shl 8) or (value[1].toInt() and 0xFF)
            if (n in 1..MAX_CHUNK) chunk = n
        }
        log?.invoke("gatt: writes of up to $chunk bytes (status $status)")
        subscribeNotify(gatt)
    }

    @Suppress("MissingPermission")
    private fun subscribeNotify(gatt: BluetoothGatt) {
        val notify = commandService?.getCharacteristic(NOTIFY)
        val cccd = notify?.getDescriptor(CCCD)
        if (notify == null || cccd == null || !gatt.setCharacteristicNotification(notify, true)) return fail("could not subscribe")
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            (cccd.setValue(value) && gatt.writeDescriptor(cccd))
        }
        if (!ok) fail("could not subscribe")
    }

    private fun fail(reason: String) {
        log?.invoke("gatt: $reason")
        val e = IOException(reason)
        ready.completeExceptionally(e)
        incoming.close(e)
    }

    /** Connects over LE and subscribes; throws an IOException when that does not happen within [CONNECT_MS]. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override suspend fun connect() {
        try {
            if (closed) throw IOException("closed")
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) ?: throw IOException("connectGatt failed")
            withTimeoutOrNull(CONNECT_MS) { ready.await() } ?: throw IOException("no answer over LE")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /** Writes one frame, in pieces of the write length, one write at a time and in order (Sony's app). */
    @Suppress("MissingPermission")
    override suspend fun send(frame: ByteArray): Unit = writeLock.withLock {
        val g = gatt ?: throw IOException("not connected")
        val w = write ?: throw IOException("not connected")
        val pieces = if (frame.size > chunk) frame.toList().chunked(chunk).map { it.toByteArray() } else listOf(frame)
        for (piece in pieces) {
            while (written.tryReceive().isSuccess) Unit
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(w, piece, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                w.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                (w.setValue(piece) && g.writeCharacteristic(w))
            }
            if (!ok) throw IOException("write refused")
            val status = withTimeoutOrNull(WRITE_MS) { written.receive() } ?: throw IOException("write not acknowledged")
            if (status != BluetoothGatt.GATT_SUCCESS) throw IOException("write failed (status $status)")
        }
    }

    /** Each notification as it comes. Ends with an IOException when the link drops. */
    override fun reads(): Flow<ByteArray> = incoming.receiveAsFlow()

    @Suppress("MissingPermission")
    override fun close() {
        closed = true
        mtuSilent?.let(main::removeCallbacks)
        val g = gatt
        gatt = null
        try {
            g?.disconnect()
            g?.close()
        } catch (_: SecurityException) {
        }
        fail("closed")
    }

    companion object {
        private val SERVICE: UUID = UUID.fromString(SonyWire.GATT_SERVICE)
        private val NOTIFY: UUID = UUID.fromString(SonyWire.GATT_NOTIFY)
        private val WRITE: UUID = UUID.fromString(SonyWire.GATT_WRITE)
        private val LENGTH: UUID = UUID.fromString(SonyWire.GATT_LENGTH)
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val MTU = 517

        /** PairFree's wait before the MTU request (Sony's app sleeps 1 s). */
        private const val MTU_DELAY_MS = 1_050L
        private const val MTU_MS = 3_000L
        const val CONNECT_MS = 10_000L
        private const val DEFAULT_CHUNK = 17
        private const val MAX_CHUNK = 512
        private const val WRITE_MS = 3_000L
    }
}
