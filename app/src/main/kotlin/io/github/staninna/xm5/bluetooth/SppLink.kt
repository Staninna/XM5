// SPDX-License-Identifier: GPL-3.0-or-later
// From PairFree (https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later), commit 401e377,
// android/app/src/main/kotlin/io/github/omegadestroyer/pairfree/bluetooth/SppLink.kt.
// Changed for XM5: only what Sony's serial channel uses (the secure socket, then the insecure one); the other
// brands' probes, direct channels and frame logging are left out.

package io.github.staninna.xm5.bluetooth

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.SystemClock
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/**
 * The headset's control channel: classic Bluetooth serial (RFCOMM) on Sony's service [uuid]. The headset must
 * already be paired and connected for audio. The socket is created up front so [close] can abort a [connect] that
 * is still waiting.
 */
class SppLink @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT) constructor(
    private val device: BluetoothDevice,
    private val uuid: String,
    private val log: ((String) -> Unit)? = null,
) : ControlLink {
    @Volatile
    private var socket: BluetoothSocket = device.createRfcommSocketToServiceRecord(UUID.fromString(uuid))
    @Volatile
    private var closed = false
    private val writeLock = Mutex()
    private var lastWrite = 0L

    /** Blocks until the channel is open. Only one app can hold it; Sony's app must not hold it. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override suspend fun connect() = withContext(Dispatchers.IO) {
        var failure: IOException? = null
        for (attempt in 1..2) {
            if (closed) break
            val tried = try {
                if (attempt == 1) socket else device.createInsecureRfcommSocketToServiceRecord(UUID.fromString(uuid))
            } catch (e: Exception) {
                log?.invoke("socket attempt $attempt not made: ${e.javaClass.simpleName}")
                null
            } ?: continue
            socket = tried
            try {
                tried.connect()
                if (attempt > 1) log?.invoke("opened on socket attempt $attempt")
                return@withContext
            } catch (e: IOException) {
                failure = e
                log?.invoke("socket attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}")
                try {
                    tried.close()
                } catch (_: IOException) {
                }
                if (attempt < 2) delay(RETRY_GAP_MS)
            }
        }
        // A socket that did not open is closed here: a retry makes a new link and drops this one.
        close()
        throw failure ?: IOException("no socket could be made")
    }

    /** Sends one frame, at least [WRITE_GAP_MS] after the previous one. */
    override suspend fun send(frame: ByteArray): Unit = writeLock.withLock {
        val wait = lastWrite + WRITE_GAP_MS - SystemClock.elapsedRealtime()
        if (wait > 0) delay(wait)
        withContext(Dispatchers.IO) {
            socket.outputStream.write(frame)
            socket.outputStream.flush()
        }
        lastWrite = SystemClock.elapsedRealtime()
    }

    /** The bytes of each read, as they come. Ends with an IOException when the channel closes. */
    override fun reads(): Flow<ByteArray> = flow {
        val buffer = ByteArray(1024)
        val input = socket.inputStream
        while (true) {
            val n = input.read(buffer)
            if (n < 0) throw IOException("channel closed")
            emit(buffer.copyOf(n))
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        closed = true
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    companion object {
        /** A short gap between writes (PairFree's, from the SOUNDPEATS app). */
        const val WRITE_GAP_MS = 50L

        /** A pause before the next socket attempt. */
        const val RETRY_GAP_MS = 700L
    }
}
