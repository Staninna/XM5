// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.sony

/**
 * Decides when to turn Speak-to-Chat off. Every time the headset is read as having it on (at connect, on each
 * notification, on the periodic re-read), [onReading] says whether to send the turn-off.
 *
 * One incident is the stretch from the first "on" reading to the next "off" reading. It is counted once, however
 * many turn-offs it takes. While a turn-off is in flight (sent less than [retryAfterMs] ago), more "on" readings
 * wait, so the headset is not flooded; after that, the next "on" reading sends it again.
 */
public class SpeakToChatWatchdog(private val retryAfterMs: Long = DEFAULT_RETRY_AFTER_MS) {
    /** What to do about one reading. */
    public sealed interface Action {
        /** Leave it as it is. */
        public data object None : Action

        /** Send the turn-off. [newIncident] is true for the first turn-off of an incident: count it. */
        public data class TurnOff(val newIncident: Boolean) : Action
    }

    private var incidentOpen = false
    private var lastSentAt: Long? = null

    /** The headset reads Speak-to-Chat as [on]; the watchdog is [enabled]; the time is [nowMs] (any monotonic clock). */
    public fun onReading(on: Boolean, enabled: Boolean, nowMs: Long): Action {
        if (!on) {
            incidentOpen = false
            lastSentAt = null
            return Action.None
        }
        if (!enabled) return Action.None
        val last = lastSentAt
        if (last != null && nowMs - last < retryAfterMs) return Action.None
        val first = !incidentOpen
        incidentOpen = true
        lastSentAt = nowMs
        return Action.TurnOff(newIncident = first)
    }

    /** Forgets everything: the headset disconnected. */
    public fun reset() {
        incidentOpen = false
        lastSentAt = null
    }

    public companion object {
        public const val DEFAULT_RETRY_AFTER_MS: Long = 3_000
    }
}
