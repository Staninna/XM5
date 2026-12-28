// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.bluetooth

import io.github.staninna.xm5.sony.HeadsetState
import io.github.staninna.xm5.sony.SonyNames
import io.github.staninna.xm5.sony.SonyWire
import io.github.staninna.xm5.sony.SonyOut
import io.github.staninna.xm5.sony.Xm5Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** The headset stopped acknowledging messages: the channel is open, but nobody answers on it. */
class SilentHeadsetException(message: String) : IOException(message)

/** A control channel to the headset: the classic serial channel, or Sony's GATT service. */
interface ControlLink {
    /** Opens the channel; throws an IOException when it does not open. */
    suspend fun connect()

    suspend fun send(frame: ByteArray)

    /** The bytes of each read, as they come. Ends with an IOException when the channel closes. */
    fun reads(): Flow<ByteArray>

    fun close()
}

/**
 * Runs one [Xm5Session] over a [ControlLink], as PairFree's conversation loop does for Sony: one message in flight,
 * each waiting [replyMs] for its acknowledgement and sent again up to [resends] times. A message never acknowledged
 * leaves the two sides' sequence numbers in doubt, so the channel closes (a [SilentHeadsetException]), as Sony's app
 * does.
 *
 * Everything here, and every call into [session], must run on one thread (the caller's single-threaded dispatcher).
 */
class Conversation(
    private val link: ControlLink,
    val session: Xm5Session,
    private val onState: (HeadsetState) -> Unit,
    /** Each Speak-to-Chat reading the headset sent. */
    private val onSpeakToChat: (Boolean) -> Unit,
    private val replyMs: Long = 750,
    private val resends: Int = 10,
    private val pollMs: Long = 30_000,
    /** How many polls between two Speak-to-Chat re-reads. */
    private val speakToChatEvery: Int = 2,
    private val deviceMs: Long = 20_000,
    /** Each message sent and received, for the log. */
    private val log: (String) -> Unit = {},
) {
    private val queue = Channel<SonyOut>(Channel.UNLIMITED)
    private val acks = Channel<Unit>(Channel.CONFLATED)

    /** The headset let a message go unanswered: why the channel closed. */
    private var silent = false

    /** Where the wait for the headset's news about a device runs, while [run] does. */
    private var waits: CoroutineScope? = null
    private var wait: Job? = null
    private var waitingFor: Int? = null

    /** Queues [out] to send; drops what the session refuses (firmware update, test, logs). */
    fun enqueue(out: SonyOut?) {
        if (out != null && session.allowed(out)) queue.trySend(out)
        watchDevices()
    }

    /** Connecting a device takes the headset a while. It gets [deviceMs] after each sign of life to say how it went. */
    private fun watchDevices() {
        if (session.moving == waitingFor) return
        waitingFor = session.moving
        wait?.cancel()
        wait = if (waitingFor == null) null else waits?.launch {
            delay(deviceMs)
            log("no news from the headset about the device for ${deviceMs / 1000} s: not waiting any longer")
            // The time is up, so this wait must not be the one that is cancelled below.
            wait = null
            enqueue(session.devicesTimeout())
            onState(session.state)
        }
    }

    /** Talks over the open link until it closes; always ends with an exception, and closes the link. */
    suspend fun run(): Nothing {
        try {
            coroutineScope {
                waits = this
                // A read waits inside Bluetooth until the headset speaks or the channel closes, and cancelling does
                // not wake it. So the channel closes as soon as a loop fails or the service stops, which ends the read.
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        link.close()
                    }
                }
                launch { readLoop() }
                launch { pollLoop() }
                session.start().forEach(::enqueue)
                sendLoop()
            }
        } catch (e: IOException) {
            throw if (silent) SilentHeadsetException("no acknowledgement after ${resends + 1} tries") else e
        } finally {
            queue.close()
            link.close()
        }
    }

    private suspend fun readLoop() {
        link.reads().collect { bytes ->
            val fed = session.feed(bytes)
            for (m in fed.messages) if (m.dataType != SonyWire.ACK) {
                log("<- " + SonyNames.describe(session.tableSet, if (m.dataType == SonyWire.TABLE2) 2 else 1, m.payload))
            }
            for (ack in fed.replies) link.send(ack)
            if (fed.acked) acks.trySend(Unit)
            session.takeOutbox().forEach(::enqueue)
            watchDevices()
            if (fed.changed) onState(session.state)
            session.takeSpeakToChatReadings().forEach(onSpeakToChat)
        }
        throw IOException("channel closed")
    }

    private suspend fun CoroutineScope.sendLoop(): Nothing {
        for (out in queue) {
            // A write can wait inside Bluetooth just as a read can: closing the channel frees that one too.
            val hangUp = launch {
                delay(replyMs * (resends + 1) + HANG_UP_MARGIN_MS)
                silent = true
                link.close()
            }
            val frame = session.bytes(out)
            // A stale ACK must not answer this message.
            while (acks.tryReceive().isSuccess) Unit
            var answered = false
            for (attempt in 0..resends) {
                log((if (attempt == 0) "-> " else "-> again: ") + SonyNames.describe(session.tableSet, out.table, out.payload))
                link.send(frame)
                if (withTimeoutOrNull(replyMs) { acks.receive() } != null) {
                    answered = true
                    break
                }
            }
            hangUp.cancel()
            if (!answered) {
                silent = true
                throw IOException("no acknowledgement")
            }
        }
        throw IOException("queue closed")
    }

    /** The battery now and then (changes also arrive as notifications), and Speak-to-Chat as the watchdog's safety net. */
    private suspend fun pollLoop() {
        var n = 0
        while (true) {
            delay(pollMs)
            n++
            session.batteryRequests().forEach(::enqueue)
            if (n % speakToChatEvery == 0) enqueue(session.speakToChatRequest())
        }
    }

    private companion object {
        const val HANG_UP_MARGIN_MS = 1_000L
    }
}
