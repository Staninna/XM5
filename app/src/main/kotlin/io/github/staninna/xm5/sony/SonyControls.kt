// SPDX-License-Identifier: GPL-3.0-or-later
// From PairFree (https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later), commit 401e377,
// android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/sony/SonyControls.kt.
// Changed for XM5: the package name; only SonyAutoOff is kept, and its row (PairFree's Setting type) is left out.

package io.github.staninna.xm5.sony

/**
 * Automatic power-off (docs/sony/PROTOCOL.md section 7), as Sony's app reads and writes it: the earbuds list the
 * choices they offer, and the setting holds the active one and a time, which they keep for when a time is chosen
 * again. Set 1 sends it as SYSTEM type 4, its two ids after a parameter type of 1; set 2 as POWER type 4, or 5 on
 * earbuds that can also turn off when taken off.
 */
public data class SonyAutoOff(
    val tableSet: Int,
    val type: Int,
    val choices: List<Int> = emptyList(),
    val active: Int? = null,
    val time: Int? = null,
) {
    /** The reads to send: what the earbuds offer, then what is set. */
    public val requests: List<SonyOut>
        get() = if (tableSet == 1) {
            listOf(SonyOut.table1(S1.SYSTEM_GET_CAPABILITY, type), SonyOut.table1(S1.SYSTEM_GET_PARAM, type))
        } else {
            listOf(SonyOut.table1(S2.POWER_GET_CAPABILITY, type), SonyOut.table1(S2.POWER_GET_PARAM, type))
        }

    /** This setting with [p] applied, or null when [p] is not about it. */
    public fun read(p: ByteArray): SonyAutoOff? {
        if (p.size < 2 || p.u8(1) != type) return null
        val capability = if (tableSet == 1) S1.SYSTEM_RET_CAPABILITY else S2.POWER_RET_CAPABILITY
        val params = if (tableSet == 1) setOf(S1.SYSTEM_RET_PARAM, S1.SYSTEM_NTFY_PARAM) else setOf(S2.POWER_RET_PARAM, S2.POWER_NTFY_PARAM)
        return when (p.u8(0)) {
            capability -> {
                if (p.size < 3 || p.size != 3 + p.u8(2)) return null
                copy(choices = (0 until p.u8(2)).map { p.u8(3 + it) }.filter { it in OPTIONS })
            }
            in params -> {
                // Set 1: parameter type 1, then the active id and the time; set 2: the two ids alone.
                val at = if (tableSet == 1) 3 else 2
                if (p.size != at + 2 || (tableSet == 1 && p.u8(2) != ACTIVE_AND_TIME)) return null
                copy(active = p.u8(at), time = p.u8(at + 1))
            }
            else -> null
        }
    }

    /**
     * The row as (the option held, the options offered), once the earbuds have said both what they offer and what
     * is set. XM5: PairFree's `Setting.Choice` with the same content.
     */
    public val setting: Pair<String, List<String>>?
        get() {
            val a = active ?: return null
            if (choices.isEmpty()) return null
            val shown = (choices + a).distinct().filter { it in OPTIONS }.sortedBy { ORDER.indexOf(it) }
            return OPTIONS.getValue(a) to shown.map { OPTIONS.getValue(it) }
        }

    /** The message for [option] and the setting as it will be, as Sony's app writes it. */
    public fun set(option: String): Pair<SonyOut, SonyAutoOff>? {
        val id = OPTIONS.entries.firstOrNull { it.value == option }?.key ?: return null
        if (id !in choices && id != active) return null
        // A time is both the active id and the time; the other choices keep the time the earbuds hold.
        val t = if (id in TIMES) id else time ?: choices.firstOrNull { it in TIMES } ?: return null
        val out = if (tableSet == 1) {
            SonyOut.table1(S1.SYSTEM_SET_PARAM, type, ACTIVE_AND_TIME, id, t)
        } else {
            SonyOut.table1(S2.POWER_SET_PARAM, type, id, t)
        }
        return out to copy(active = id, time = t)
    }

    public companion object {
        private val S1 = SonyCommand.Set1
        private val S2 = SonyCommand.Set2
        public const val KEY: String = "auto_off"

        /** Set 1's SYSTEM type, and set 2's POWER types, for automatic power-off. */
        public const val SET1_TYPE: Int = 4
        public const val SET2_TYPE: Int = 4
        public const val SET2_TYPE_WEARING: Int = 5
        private const val ACTIVE_AND_TIME = 1

        // Sony's AutoPowerOffElementId and AutoPowerOffElements: times, then when taken off and never.
        private const val WHEN_TAKEN_OFF = 0x10
        private const val NEVER = 0x11
        private val TIMES = mapOf(0 to 5, 4 to 15, 1 to 30, 2 to 60, 3 to 180)
        private val ORDER = TIMES.keys.toList() + WHEN_TAKEN_OFF + NEVER

        /** Each id by the option the shared row shows: minutes, `when_taken_off` or `never` (as JBL's row names it). */
        private val OPTIONS: Map<Int, String> = TIMES.mapValues { it.value.toString() } + (WHEN_TAKEN_OFF to "when_taken_off") + (NEVER to "never")

        /** The setting for what the earbuds list, or null when they have none. */
        public fun of(tableSet: Int, functions: Set<Int>): SonyAutoOff? = when {
            tableSet == 1 -> SonyAutoOff(1, SET1_TYPE).takeIf { SonyFunction.Set1.AUTO_POWER_OFF in functions }
            SonyFunction.Set2.AUTO_POWER_OFF_WITH_WEARING_DETECTION in functions -> SonyAutoOff(2, SET2_TYPE_WEARING)
            SonyFunction.Set2.AUTO_POWER_OFF in functions -> SonyAutoOff(2, SET2_TYPE)
            else -> null
        }
    }
}
