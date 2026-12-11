// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from PairFree's SonySession (https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later), commit 401e377,
// android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/sony/SonySession.kt.
// Changed for XM5: only what the WH-1000XM5 needs (handshake, one battery with its charging state, noise control,
// Speak-to-Chat, the equalizer with Clear Bass, automatic power-off), and an XM5 state in place of PairFree's
// shared screens. The message layouts, reads and writes are PairFree's, unchanged.

package io.github.staninna.xm5.sony

/**
 * What the headset has told so far, for the screens, the notification and the tile. A feature is null until the
 * headset lists its function and answers its read.
 */
public data class HeadsetState(
    val tableSet: Int = 2,
    val modelName: String? = null,
    val firmware: String? = null,
    /** True once the headset listed its functions: from then on, a null feature means it does not have it. */
    val functionsKnown: Boolean = false,
    val battery: Int? = null,
    val charging: Boolean? = null,
    /** Noise cancelling on (true) or off or ambient sound (false); null without noise cancelling. */
    val noiseCancelling: Boolean? = null,
    val speakToChat: Boolean? = null,
    val eq: SonyEq? = null,
    /** Automatic power-off as a switch: on (a time, or when taken off) or off (never); null when the headset offers no "never". */
    val autoPowerOff: Boolean? = null,
)

/** What one batch of bytes from the headset did: [changed] the state, [acked] the message in flight, and the ACKs to send back. */
public class Fed(public val changed: Boolean, public val acked: Boolean, public val replies: List<ByteArray>)

/**
 * One connection to a WH-1000XM5 (docs/sony/PROTOCOL.md in PairFree). It asks which table set the headset speaks,
 * its model name and firmware and which functions it has; then it reads each function XM5 offers, and every reply
 * or notification updates [state]. Each change becomes the message Sony's app sends for it and shows at once; the
 * headset's notification confirms it.
 */
public class Xm5Session(tableSet: Int = 2) {
    public var tableSet: Int = tableSet
        private set

    /** The frames' sequence numbers and acknowledgements, and the split of the channel's bytes into messages. */
    private val link = SonyLink()
    private val parser = SonyParser()

    public var state: HeadsetState = HeadsetState(tableSet = tableSet)
        private set

    /** The functions the headset listed (table 1); see data/sony/functions.json. */
    public var functions: Set<Int> = emptySet()
        private set

    private var noise: SonyNoise? = null
    private var eq: SonyEq? = null
    private var autoOff: SonyAutoOff? = null
    private var batteryTypes: List<Int> = emptyList()
    private var speakToChatPreview = OFF_V2
    private var speakToChatType: Int? = null
    private val outbox = mutableListOf<SonyOut>()

    /** Each Speak-to-Chat reading the headset sent (a reply or a notification), oldest first; [takeSpeakToChatReadings] empties it. */
    private val speakToChatReadings = mutableListOf<Boolean>()

    /** The frame of [message], with the current sequence number. Send it again unchanged until it is acknowledged. */
    public fun bytes(message: SonyOut): ByteArray = link.frame(message)

    /** What to send on opening the channel: the protocol request, which every table set answers the same way. */
    public fun start(): List<SonyOut> = listOf(SonyOut.table1(CONNECT_GET_PROTOCOL_INFO, FIXED))

    /** What the session wants sent next: the reads that follow the headset's answers. */
    public fun takeOutbox(): List<SonyOut> = outbox.toList().also { outbox.clear() }

    /** The Speak-to-Chat readings since the last call. */
    public fun takeSpeakToChatReadings(): List<Boolean> = speakToChatReadings.toList().also { speakToChatReadings.clear() }

    /** The battery reads, to send again now and then. */
    public fun batteryRequests(): List<SonyOut> =
        batteryTypes.map { SonyOut.table1(if (tableSet == 1) S1.COMMON_GET_BATTERY_LEVEL else S2.POWER_GET_STATUS, it) }

    /** The Speak-to-Chat read, for the watchdog's periodic check; null when the headset has none. */
    public fun speakToChatRequest(): SonyOut? = speakToChatType?.let { SonyOut.table1(SYSTEM_GET_PARAM, it) }

    /** Every message from the headset is acknowledged at once; an acknowledgement of theirs answers the message waiting. */
    public fun feed(bytes: ByteArray): Fed {
        var changed = false
        var acked = false
        val now = ArrayList<ByteArray>()
        for (message in parser.feed(bytes)) {
            if (message.dataType == SonyWire.ACK) {
                if (link.acked(message)) acked = true
            } else {
                val (ack, fresh) = link.received(message)
                now += ack
                if (fresh && receive(message)) changed = true
            }
        }
        return Fed(changed, acked, now)
    }

    /** Applies one message from the headset. Returns true when [state] changed. */
    public fun receive(message: SonyMessage): Boolean {
        val p = message.payload
        if (p.isEmpty() || message.dataType != SonyWire.TABLE1) return false
        val before = state
        receiveTable1(p)
        refresh()
        return state != before
    }

    private fun receiveTable1(p: ByteArray) {
        when (p.u8(0)) {
            CONNECT_RET_PROTOCOL_INFO -> {
                // Sony's app reads 4 bytes from set 1 and 8 from set 2 (Gadgetbridge picks the set the same way).
                tableSet = when (p.size) {
                    SET1_PROTOCOL_REPLY -> 1
                    SET2_PROTOCOL_REPLY -> 2
                    else -> tableSet
                }
                outbox += SonyOut.table1(CONNECT_GET_DEVICE_INFO, MODEL_NAME)
                outbox += SonyOut.table1(CONNECT_GET_DEVICE_INFO, FW_VERSION)
                outbox += SonyOut.table1(CONNECT_GET_SUPPORT_FUNCTION, FIXED)
            }
            CONNECT_RET_DEVICE_INFO -> if (p.size >= 3 && p.size >= 3 + p.u8(2)) {
                val text = p.copyOfRange(3, 3 + p.u8(2)).decodeToString().trim()
                when (p.u8(1)) {
                    MODEL_NAME -> state = state.copy(modelName = text.ifEmpty { null })
                    FW_VERSION -> state = state.copy(firmware = text.ifEmpty { null })
                }
            }
            CONNECT_RET_SUPPORT_FUNCTION -> if (p.size >= 3) supportFunctions(p)
            else -> if (tableSet == 1) receiveSet1(p) else receiveSet2(p)
        }
    }

    /** The functions the headset has, then a read for each XM5 offers. */
    private fun supportFunctions(p: ByteArray) {
        val count = p.u8(2)
        // Set 1: one byte per function. Set 2: a function and its version.
        val width = if (tableSet == 1) 1 else 2
        if (p.size < 3 + count * width) return
        functions = (0 until count).map { p.u8(3 + it * width) }.toSet()
        val f = functions
        batteryTypes = if (tableSet == 1) {
            listOfNotNull(0.takeIf { SonyFunction.Set1.BATTERY_LEVEL in f })
        } else {
            // Headphones have one battery: type 0, or 8 with thresholds.
            listOfNotNull(
                (if (SonyFunction.Set2.BATTERY_LEVEL_WITH_THRESHOLD in f) 8 else 0).takeIf {
                    SonyFunction.Set2.BATTERY_LEVEL_INDICATOR in f || SonyFunction.Set2.BATTERY_LEVEL_WITH_THRESHOLD in f
                },
            )
        }
        outbox += batteryRequests()
        SonyNoise.typeFor(tableSet, f)?.let { outbox += SonyOut.table1(NCASM_GET_PARAM, it) }
        SonyEq.of(tableSet, f)?.let { e ->
            eq = e
            outbox += SonyOut.table1(EQEBB_GET_CAPABILITY, e.type)
            outbox += SonyOut.table1(EQEBB_GET_EXTENDED_INFO, e.type)
            outbox += SonyOut.table1(EQEBB_GET_PARAM, e.type)
        }
        speakToChatType = when {
            tableSet == 1 -> S1_SMART_TALKING.takeIf { SonyFunction.Set1.SMART_TALKING_MODE in f }
            SonyFunction.Set2.SMART_TALKING_MODE_TYPE2 in f -> S2_SMART_TALKING_TYPE2
            SonyFunction.Set2.SMART_TALKING_MODE_TYPE1 in f -> S2_SMART_TALKING_TYPE1
            else -> null
        }
        speakToChatRequest()?.let { outbox += it }
        SonyAutoOff.of(tableSet, f)?.let { a ->
            autoOff = a
            outbox += a.requests
        }
        state = state.copy(functionsKnown = true)
    }

    private fun receiveSet1(p: ByteArray) {
        when (p.u8(0)) {
            S1.COMMON_RET_BATTERY_LEVEL, S1.COMMON_NTFY_BATTERY_LEVEL -> battery(p)
            NCASM_RET_PARAM, NCASM_NTFY_PARAM -> SonyNoise.of(1, p)?.let { noise = it }
            SYSTEM_RET_CAPABILITY -> readControls(p)
            SYSTEM_RET_PARAM, SYSTEM_NTFY_PARAM -> if (!readControls(p) && p.size == 4 && p.u8(1) == S1_SMART_TALKING) {
                // Speak-to-chat: its parameter, then 1 for on.
                if (p.u8(2) == S1_MODE_ON_OFF) speakToChat(p.u8(3) == 1)
            }
            else -> readEq(p)
        }
    }

    private fun receiveSet2(p: ByteArray) {
        when (p.u8(0)) {
            S2.POWER_RET_STATUS, S2.POWER_NTFY_STATUS -> battery(p)
            S2.POWER_RET_CAPABILITY, S2.POWER_RET_PARAM, S2.POWER_NTFY_PARAM -> readControls(p)
            NCASM_RET_PARAM, NCASM_NTFY_PARAM -> SonyNoise.of(2, p)?.let { noise = it }
            SYSTEM_RET_PARAM, SYSTEM_NTFY_PARAM -> if (!readControls(p)) {
                // Set 2's on and off are 0 and 1 (Sony's app: OnOffSettingValue, ProtocolOnOff); the mode, then the preview.
                if (p.size == 4 && p.u8(1) == speakToChatType) {
                    speakToChatPreview = p.u8(3)
                    speakToChat(p.u8(2) == ON_V2)
                }
            }
            else -> readEq(p)
        }
    }

    private fun speakToChat(on: Boolean) {
        state = state.copy(speakToChat = on)
        speakToChatReadings += on
    }

    /** Automatic power-off, from any reply about it; false when [p] is not about it. */
    private fun readControls(p: ByteArray): Boolean {
        autoOff?.read(p)?.let {
            autoOff = it
            return true
        }
        return false
    }

    private fun readEq(p: ByteArray) {
        val e = eq ?: return
        e.read(p)?.let { eq = it }
    }

    /** One battery reply: the type, then the level and the charging state (1 charging); set 2's thresholds after them. */
    private fun battery(p: ByteArray) {
        if (p.size < 4) return
        if (p.u8(1) !in batteryTypes) return
        val level = p.u8(2).takeIf { it in 0..100 } ?: return
        state = state.copy(battery = level, charging = p.u8(3) == CHARGING)
    }

    /** Puts what the session holds where [state] shows it. */
    private fun refresh() {
        val n = noise?.takeIf { it.hasNoiseCancelling }
        state = state.copy(
            tableSet = tableSet,
            noiseCancelling = n?.mode?.let { it == SonyNoise.Mode.NOISE_CANCELLING },
            eq = eq,
            autoPowerOff = autoOffSwitch(),
        )
    }

    /** Automatic power-off as a switch: shown when the headset offers "never" and at least one other choice. */
    private fun autoOffSwitch(): Boolean? {
        val (held, offered) = autoOff?.setting ?: return null
        if (NEVER !in offered || offered.none { it != NEVER }) return null
        return held != NEVER
    }

    /** Noise cancelling on, or off (the headset's off mode, not ambient sound). Null when the headset has none. */
    public fun setNoiseCancelling(on: Boolean): SonyOut? {
        val n = noise?.takeIf { it.hasNoiseCancelling } ?: return null
        val out = n.set(mode = if (on) SonyNoise.Mode.NOISE_CANCELLING else SonyNoise.Mode.OFF) ?: return null
        noise = n.after(out)
        refresh()
        return out
    }

    /** Speak-to-Chat on or off, as Sony's app writes it. Null when the headset has none. */
    public fun setSpeakToChat(on: Boolean): SonyOut? {
        val out = if (tableSet == 1) {
            SonyOut.table1(SYSTEM_SET_PARAM, speakToChatType ?: return null, S1_MODE_ON_OFF, if (on) 1 else 0)
        } else {
            // Mode, then preview, as Sony's app writes them; the preview stays as the headset last said, else off.
            SonyOut.table1(SYSTEM_SET_PARAM, speakToChatType ?: return null, if (on) ON_V2 else OFF_V2, speakToChatPreview)
        }
        state = state.copy(speakToChat = on)
        return out
    }

    /**
     * Automatic power-off on or off. On takes "when taken off" where the headset offers it, else the shortest time;
     * off is "never". Null when the headset offers no such switch.
     */
    public fun setAutoPowerOff(on: Boolean): SonyOut? {
        val a = autoOff ?: return null
        val (_, offered) = a.setting ?: return null
        val option = if (on) {
            if (WHEN_TAKEN_OFF in offered) WHEN_TAKEN_OFF else offered.firstOrNull { it != NEVER } ?: return null
        } else {
            NEVER.takeIf { it in offered } ?: return null
        }
        val (out, next) = a.set(option) ?: return null
        autoOff = next
        refresh()
        return out
    }

    /** Selects one of the headset's EQ presets. */
    public fun eqPreset(id: Int): SonyOut? {
        val e = eq ?: return null
        if (e.presets.none { it.first == id }) return null
        return eqSet(e.selectPreset(id))
    }

    /** Puts a curve of the user's own on the headset: [gains] from flat, one per frequency band. */
    public fun eqCurve(gains: List<Int>): SonyOut? {
        val e = eq ?: return null
        if (gains.size != e.frequencies.size) return null
        return eqSet(e.setCurve(gains = gains))
    }

    /** Clear Bass, from flat in steps, with the bands as they are. */
    public fun eqClearBass(level: Int): SonyOut? {
        val e = eq?.takeIf { it.customizable && it.clearBassIndex != null } ?: return null
        return eqSet(e.setCurve(clearBass = level))
    }

    private fun eqSet(out: SonyOut?): SonyOut? {
        out ?: return null
        eq = eq?.after(out)
        refresh()
        return out
    }

    /** False for what is never sent: firmware update, test and log commands. */
    public fun allowed(out: SonyOut): Boolean = out.command !in when {
        tableSet == 1 && out.table == 1 -> S1.NEVER_SEND
        tableSet == 1 -> SonyCommand.Set1Table2.NEVER_SEND
        out.table == 1 -> S2.NEVER_SEND
        else -> SonyCommand.Set2Table2.NEVER_SEND
    }

    public companion object {
        private val S1 = SonyCommand.Set1
        private val S2 = SonyCommand.Set2
        // Both table sets number these alike (data/sony/commands.json).
        private const val CONNECT_GET_PROTOCOL_INFO = SonyCommand.Set1.CONNECT_GET_PROTOCOL_INFO
        private const val CONNECT_RET_PROTOCOL_INFO = SonyCommand.Set1.CONNECT_RET_PROTOCOL_INFO
        private const val CONNECT_GET_DEVICE_INFO = SonyCommand.Set1.CONNECT_GET_DEVICE_INFO
        private const val CONNECT_RET_DEVICE_INFO = SonyCommand.Set1.CONNECT_RET_DEVICE_INFO
        private const val CONNECT_GET_SUPPORT_FUNCTION = SonyCommand.Set1.CONNECT_GET_SUPPORT_FUNCTION
        private const val CONNECT_RET_SUPPORT_FUNCTION = SonyCommand.Set1.CONNECT_RET_SUPPORT_FUNCTION
        private const val NCASM_GET_PARAM = SonyCommand.Set1.NCASM_GET_PARAM
        private const val NCASM_RET_PARAM = SonyCommand.Set1.NCASM_RET_PARAM
        private const val NCASM_NTFY_PARAM = SonyCommand.Set1.NCASM_NTFY_PARAM
        private const val EQEBB_GET_CAPABILITY = SonyCommand.Set1.EQEBB_GET_CAPABILITY
        private const val EQEBB_GET_PARAM = SonyCommand.Set1.EQEBB_GET_PARAM
        private const val EQEBB_GET_EXTENDED_INFO = SonyCommand.Set1.EQEBB_GET_EXTENDED_INFO
        private const val SYSTEM_RET_CAPABILITY = SonyCommand.Set1.SYSTEM_RET_CAPABILITY
        private const val SYSTEM_GET_PARAM = SonyCommand.Set1.SYSTEM_GET_PARAM
        private const val SYSTEM_RET_PARAM = SonyCommand.Set1.SYSTEM_RET_PARAM
        private const val SYSTEM_SET_PARAM = SonyCommand.Set1.SYSTEM_SET_PARAM
        private const val SYSTEM_NTFY_PARAM = SonyCommand.Set1.SYSTEM_NTFY_PARAM

        private const val FIXED = 0
        private const val MODEL_NAME = 1
        private const val FW_VERSION = 2
        private const val SET1_PROTOCOL_REPLY = 4
        private const val SET2_PROTOCOL_REPLY = 8
        private const val CHARGING = 1

        // Set 1's speak-to-chat: SYSTEM type 5, parameter 1 (on/off), then 1 for on.
        private const val S1_SMART_TALKING = 5
        private const val S1_MODE_ON_OFF = 1

        // Set 2's speak-to-chat: SYSTEM type 2 (function F2) or 0x0C (function FC), then the mode and the preview; on is 0.
        public const val S2_SMART_TALKING_TYPE1: Int = 2
        public const val S2_SMART_TALKING_TYPE2: Int = 0x0C
        private const val ON_V2 = 0
        private const val OFF_V2 = 1

        // SonyAutoOff's option names.
        private const val WHEN_TAKEN_OFF = "when_taken_off"
        private const val NEVER = "never"
    }
}
