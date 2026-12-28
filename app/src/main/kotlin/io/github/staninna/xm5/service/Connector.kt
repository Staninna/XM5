// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import io.github.staninna.xm5.data.Ended
import io.github.staninna.xm5.data.Link
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * When to dial the headset, when to try again and when to stop. It dials only while Android has the headset connected
 * to this phone, so XM5 stays quiet while the headset is off or with another device. A [request] during a wait ends
 * the wait and starts the count of tries again.
 */
class Connector(
    /** Pairing, permission and Bluetooth are all there. */
    private val usable: () -> Boolean,
    /** Waits up to the given time for Android to report the headset connected to this phone. */
    private val awaitWithPhone: suspend (Long) -> Boolean,
    /** Dials, and talks until the connection ends. */
    private val talk: suspend () -> Outcome,
    private val show: (Link, Ended?) -> Unit,
    private val log: (String) -> Unit = {},
) {
    /** How one connection went: why it [ended], whether the headset ever [answered], and whether the user sent it away. */
    data class Outcome(val ended: Ended, val answered: Boolean, val sentAway: Boolean = false)

    private val requests = Channel<Unit>(Channel.CONFLATED)

    /** Somebody wants the headset: the app, or Android reporting that it is back. */
    fun request() {
        requests.trySend(Unit)
    }

    /** True once for a request nobody acted on yet. */
    fun takeRequest(): Boolean = requests.tryReceive().isSuccess

    /** Connects and keeps the connection, until there is nothing left to try. */
    suspend fun run() {
        var failures = 0
        var asked = true
        var ended: Ended? = null
        while (usable()) {
            if (takeRequest()) asked = true
            if (asked) {
                failures = 0
                show(Link.CONNECTING, null)
            }
            if (!awaitWithPhone(LOOK_MS)) {
                if (takeRequest()) {
                    asked = true
                    continue
                }
                log("Android has no headset connected to this phone: not dialling")
                show(Link.DISCONNECTED, if (asked) Ended.NOT_WITH_PHONE else ended)
                return
            }
            show(Link.CONNECTING, ended.takeIf { it == Ended.SILENT })
            asked = false
            val outcome = talk()
            ended = outcome.ended
            if (outcome.sentAway) {
                takeRequest()
                log("this phone was disconnected on purpose: not reconnecting")
                show(Link.DISCONNECTED, Ended.SENT_AWAY)
                return
            }
            if (outcome.answered) {
                // Requests from while it was connected are out of date.
                takeRequest()
                failures = 0
            }
            failures++
            if (failures >= MAX_FAILURES) {
                if (takeRequest()) {
                    asked = true
                    continue
                }
                log("giving up after $failures tries")
                show(Link.DISCONNECTED, ended)
                return
            }
            // A headset that went silent is still there, so XM5 is still at it; one that hung up may be gone.
            show(if (ended == Ended.SILENT) Link.CONNECTING else Link.DISCONNECTED, ended)
            if (withTimeoutOrNull(RETRY_MS * failures) { requests.receive() } != null) asked = true
        }
        show(Link.DISCONNECTED, null)
    }

    companion object {
        /** How long after the headset appears Android may take to report its audio link. */
        const val LOOK_MS = 8_000L
        const val RETRY_MS = 3_000L
        const val MAX_FAILURES = 4
    }
}
