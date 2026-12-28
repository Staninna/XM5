// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from PairFree's SonySession (https://github.com/Omega-Destroyer/PairFree, GPL-3.0-or-later), commit 401e377,
// android/protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/sony/SonySession.kt.
// Changed for XM5: one headset battery, an XM5 state in place of PairFree's shared screens (noise cancelling, battery,
// Speak-to-Chat readings for the watchdog, the equalizer screen), the noise mode as a row of its own, multipoint as an
// ordinary general setting, and no device report. The message layouts, reads and writes are PairFree's, unchanged.

package io.github.staninna.xm5.sony

/**
 * What the headset has told so far. The first fields are what XM5's own cards show; [groups] holds every other setting
 * the headset has, as rows. A feature is null (or missing from [groups]) until the headset lists its function and
 * answers its read.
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
    /** Noise cancelling, ambient sound or off; null until the headset says, or in a mode XM5 doesn't know. */
    val noiseMode: SonyNoise.Mode? = null,
    /** The modes the headset has, in the order the buttons show them. */
    val noiseModes: List<SonyNoise.Mode> = emptyList(),
    val speakToChat: Boolean? = null,
    val eq: SonyEq? = null,
    /** The user's own slot a slider writes to: the one the headset holds, else the one it held last. Null without slots. */
    val eqSlot: Int? = null,
    /** Every other setting, grouped, for the settings list. */
    val groups: List<SettingGroup> = emptyList(),
    /** The paired devices, where the headset manages them (SonyDevices). */
    val devices: DeviceList? = null,
)

/** What one batch of bytes from the headset did: [changed] the state, [acked] the message in flight, and the ACKs to send back. */
public class Fed(
    public val changed: Boolean,
    public val acked: Boolean,
    public val replies: List<ByteArray>,
    /** The messages that came in, for the log. */
    public val messages: List<SonyMessage> = emptyList(),
)

/**
 * One connection to a WH-1000XM5 (docs/sony/PROTOCOL.md in PairFree). It asks which table set the headset speaks,
 * its model name and firmware and which functions it has; then it reads each function, and every reply or
 * notification updates [state]. Each change becomes the message Sony's app sends for it and shows at once; the
 * headset's notification confirms it.
 *
 * [lastEqSlot] is the equalizer slot of the user's own that was in use last, from an earlier connection.
 */
public class Xm5Session(tableSet: Int = 2, private var lastEqSlot: Int? = null) {
    public var tableSet: Int = tableSet
        private set

    /** The frames' sequence numbers and acknowledgements, and the split of the channel's bytes into messages. */
    private val link = SonyLink()
    private val parser = SonyParser()

    public var state: HeadsetState = HeadsetState(tableSet = tableSet)
        private set

    public var modelName: String? = null
        private set
    public var firmware: String? = null
        private set

    /** The functions the headset listed (table 1); see data/sony/functions.json. */
    public var functions: Set<Int> = emptySet()
        private set

    /** The functions set 2 lists in table 2 (voice guidance among them). */
    public var functions2: Set<Int> = emptySet()

    /** Multipoint device management: the list's type (null without it), the list, pairing mode, the last failure. */
    private var devicesType: Int? = null
    private var pairedDevices: List<PairedDevice>? = null
    private var pairingMode = false
    private var deviceFailure: String? = null

    /**
     * What the headset is doing to its devices for XM5: [action] on [address], or reading its list first (null). [then]
     * is the device to connect after this one is let go.
     */
    private data class Move(val action: DeviceAction?, val address: String, val then: String? = null)

    private var move: Move? = null

    /** This phone's name in the headset's list, for [switchTo]. */
    private var thisPhone: String? = null

    /**
     * Counts the steps and the signs of life of the [move], and is null while there is none. Whoever runs the session
     * calls [devicesTimeout] when it stays the same for too long.
     */
    public var moving: Int? = null
        private set
    private var steps = 0

    private var noise: SonyNoise? = null
    private var eq: SonyEq? = null
    private var ebb: SonyEbb? = null
    private var effect: SonyEffect? = null
    private var ultAssign: SonyUltAssign? = null
    private var battery: Int? = null
    private var charging: Boolean? = null
    private var batteryTypes: List<Int> = emptyList()
    private var dsee: Boolean? = null
    private var pauseWhenOff: Boolean? = null
    private var speakToChat: Boolean? = null
    private var speakToChatPreview = OFF_V2
    private var speakToChatType: Int? = null
    private var voiceGuidance: Boolean? = null
    private var voiceGuidanceType: Int? = null
    private var voiceGuidanceLanguage: Int? = null
    private var autoOff: SonyAutoOff? = null
    private var keys: SonyKeys? = null
    private var connectionType: Int? = null
    private var connectionMode: Int? = null
    private val s1Switches = linkedMapOf<String, Boolean>()   // set 1's vibration and power saving, by key
    private val switches = linkedMapOf<String, Boolean>()     // set 2's simple switches the headset answered, by key
    private var bgm: Pair<Boolean, Int>? = null               // the background music effect: on, and the room size
    private var guidanceVolume: Int? = null
    private var guidanceVolumeType: Int? = null
    private var lrBalance: Int? = null          // the left-right balance correction: 0 on, 1 off, 2 off and not set up yet
    private var upmix: Int? = null              // the listening option: none, cinema, game or music upmix
    private var codec: String? = null
    private var leAudio: Boolean? = null        // LE Audio on or off (LEA type 12)
    private var leMode: Int? = null             // the LE Audio connection mode
    private var alertsExpected = false          // a change of ours makes the headset ask to confirm a reconnection: XM5 confirms it
    private var maxVolume: Int? = null          // the volume limit's step, 0 to 4
    private var optimizerType: Int? = null      // the noise cancelling optimizer the headset has, by its type
    private var optimizing = false
    private val generalTitles = linkedMapOf<Int, String>()     // each general setting the headset described as a switch: its title
    private val generalValues = linkedMapOf<Int, Boolean>()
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
        val messages = parser.feed(bytes)
        for (message in messages) {
            if (message.dataType == SonyWire.ACK) {
                if (link.acked(message)) acked = true
            } else {
                val (ack, fresh) = link.received(message)
                now += ack
                if (fresh && receive(message)) changed = true
            }
        }
        return Fed(changed, acked, now, messages)
    }

    /** Applies one message from the headset. Returns true when [state] changed. */
    public fun receive(message: SonyMessage): Boolean {
        val p = message.payload
        if (p.isEmpty() || message.dataType == SonyWire.ACK) return false
        val before = state
        if (message.dataType == SonyWire.TABLE2) {
            if (tableSet == 1 && (p.u8(0) == S1T2.VOICE_GUIDANCE_RET_PARAM || p.u8(0) == S1T2.VOICE_GUIDANCE_NTFY_PARAM) &&
                p.size == 4 && p.u8(1) == VOICE_GUIDANCE_SETTING && p.u8(2) == ON_OFF_DETAIL
            ) {
                voiceGuidance = p.u8(3) == 1
            }
            if (tableSet == 2) receiveSet2Table2(p)
        } else {
            receiveTable1(p)
        }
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
                // Set 2 lists the functions of its second table on their own (voice guidance among them).
                if (tableSet == 2) outbox += SonyOut.table2(S2T2.CONNECT_GET_SUPPORT_FUNCTION, FIXED)
            }
            CONNECT_RET_DEVICE_INFO -> if (p.size >= 3 && p.size >= 3 + p.u8(2)) {
                val text = p.copyOfRange(3, 3 + p.u8(2)).decodeToString().trim()
                when (p.u8(1)) {
                    MODEL_NAME -> modelName = text.ifEmpty { null }
                    FW_VERSION -> firmware = text.ifEmpty { null }
                }
            }
            CONNECT_RET_SUPPORT_FUNCTION -> if (p.size >= 3) supportFunctions(p)
            else -> if (tableSet == 1) receiveSet1(p) else receiveSet2(p)
        }
    }

    /** The functions the headset has, then a read for each. */
    private fun supportFunctions(p: ByteArray) {
        val count = p.u8(2)
        // Set 1: one byte per function. Set 2: a function and its version.
        val width = if (tableSet == 1) 1 else 2
        if (p.size < 3 + count * width) return
        functions = (0 until count).map { p.u8(3 + it * width) }.toSet()
        val f = functions
        // The codec the headphones are decoding; they notify on their own when it changes.
        if (tableSet == 1 && SonyFunction.Set1.CODEC_INDICATOR in f) outbox += SonyOut.table1(S1.COMMON_GET_AUDIO_CODEC, CODEC_TYPE_SET1)
        if (tableSet == 2 && SonyFunction.Set2.CODEC_INDICATOR in f) outbox += SonyOut.table1(S2.COMMON_GET_STATUS, CODEC_TYPE_SET2)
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
        // The extra bass level, the sound effect and the ULT button's effects share the EQEBB command (SonyEffects.kt).
        val ebbType = if (tableSet == 1) SonyEbb.TYPE_SET1.takeIf { SonyFunction.Set1.EBB in f } else SonyEbb.TYPE_SET2.takeIf { SonyFunction.Set2.EBB in f }
        ebbType?.let {
            ebb = SonyEbb(it)
            outbox += SonyOut.table1(EQEBB_GET_CAPABILITY, it)
            outbox += SonyOut.table1(EQEBB_GET_PARAM, it)
        }
        if (tableSet == 2 && SonyFunction.Set2.CLASSIC_ONLY_LE_CLASSIC_SETTING in f) outbox += SonyOut.table1(S2.LEA_GET_PARAM, LEA_CLASSIC_ONLY_TYPE)
        if (tableSet == 2 && SonyFunction.Set2.LR_BALANCE_CORRECTION in f) outbox += SonyOut.table1(EQEBB_GET_PARAM, LR_BALANCE_TYPE)
        if (tableSet == 2 && SonyFunction.Set2.SOUND_EFFECT in f) {
            effect = SonyEffect()
            outbox += SonyOut.table1(EQEBB_GET_CAPABILITY, SonyEffect.TYPE)
            outbox += SonyOut.table1(EQEBB_GET_PARAM, SonyEffect.TYPE)
        }
        if (tableSet == 2 && SonyFunction.Set2.ULT_SOUND_EFFECT_ASSIGN in f) {
            ultAssign = SonyUltAssign()
            outbox += SonyOut.table1(EQEBB_GET_CAPABILITY, SonyUltAssign.TYPE)
            outbox += SonyOut.table1(EQEBB_GET_PARAM, SonyUltAssign.TYPE)
        }
        if (tableSet == 1) {
            if (SonyFunction.Set1.UPSCALING in f) outbox += SonyOut.table1(AUDIO_GET_PARAM, S1_UPSCALING)
            if (SonyFunction.Set1.CONTROL_BY_WEARING in f) outbox += SonyOut.table1(SYSTEM_GET_PARAM, S1_CONTROL_BY_WEARING)
            speakToChatType = S1_SMART_TALKING.takeIf { SonyFunction.Set1.SMART_TALKING_MODE in f }
            speakToChatRequest()?.let { outbox += it }
            if (SonyFunction.Set1.VIBRATOR in f) outbox += SonyOut.table1(SYSTEM_GET_PARAM, S1_VIBRATOR)
            if (SonyFunction.Set1.POWER_SAVING_MODE in f) outbox += SonyOut.table1(SYSTEM_GET_PARAM, S1_POWER_SAVING)
            if (SonyFunction.Set1.VOICE_GUIDANCE in f) outbox += SonyOut.table2(S1T2.VOICE_GUIDANCE_GET_PARAM, VOICE_GUIDANCE_SETTING, ON_OFF_DETAIL)
        } else {
            if (SonyFunction.Set2.UPSCALING_AUTO_OFF in f) outbox += SonyOut.table1(AUDIO_GET_PARAM, S2_UPSCALING)
            if (SonyFunction.Set2.PLAYBACK_CONTROL_BY_WEARING_REMOVING_HEADPHONE_ON_OFF in f) outbox += SonyOut.table1(SYSTEM_GET_PARAM, S2_CONTROL_BY_WEARING)
            speakToChatType = when {
                SonyFunction.Set2.SMART_TALKING_MODE_TYPE2 in f -> S2_SMART_TALKING_TYPE2
                SonyFunction.Set2.SMART_TALKING_MODE_TYPE1 in f -> S2_SMART_TALKING_TYPE1
                else -> null
            }
            speakToChatRequest()?.let { outbox += it }
            for (s in S2_SWITCHES.filter { it.table == 1 && it.function in f }) outbox += SonyOut.table1(s.get, s.type)
            if (SonyFunction.Set2.BGM_MODE_SMALL_MIDDLE_LARGE in f) outbox += SonyOut.table1(AUDIO_GET_PARAM, S2_BGM)
            if (SonyFunction.Set2.UPMIX_SERIES in f) outbox += SonyOut.table1(AUDIO_GET_PARAM, S2_UPMIX_SERIES)
        }
        SonyAutoOff.of(tableSet, f)?.let { a ->
            autoOff = a
            outbox += a.requests
        }
        SonyKeys.of(tableSet, f)?.let { k ->
            keys = k
            outbox += k.requests
        }
        connectionType = when {
            tableSet == 1 -> S1_CONNECTION_MODE.takeIf { SonyFunction.Set1.CONNECTION_MODE in f }
            SonyFunction.Set2.CONNECTION_MODE_SOUND_QUALITY_SOUND_WITH_LDAC_STATUS_QUALITY_CONNECTION_QUALITY in f -> S2_CONNECTION_MODE_LDAC
            SonyFunction.Set2.CONNECTION_MODE_SOUND_QUALITY_CONNECTION_QUALITY in f -> S2_CONNECTION_MODE
            else -> null
        }
        connectionType?.let { outbox += SonyOut.table1(AUDIO_GET_PARAM, it) }
        // The noise cancelling optimizer: set 1's one type, set 2's by which variant the headset lists (OptInquiredType).
        optimizerType = when {
            tableSet == 1 -> S1_OPTIMIZER.takeIf { SonyFunction.Set1.NC_OPTIMIZER in f }
            SonyFunction.Set2.NC_OPTIMIZER_PERSONAL_BAROMETRIC in f -> 0
            SonyFunction.Set2.NC_OPTIMIZER_PERSONAL in f -> 1
            SonyFunction.Set2.NC_OPTIMIZER_BAROMETRIC in f -> 2
            else -> null
        }
        // The general settings: what each is (its title, in English), then its value (Sony's app: GENERAL_SETTING1 to 4).
        val general = if (tableSet == 1) {
            listOf(SonyFunction.Set1.GENERAL_SETTING1, SonyFunction.Set1.GENERAL_SETTING2, SonyFunction.Set1.GENERAL_SETTING3)
        } else {
            listOf(SonyFunction.Set2.GENERAL_SETTING_1, SonyFunction.Set2.GENERAL_SETTING_2, SonyFunction.Set2.GENERAL_SETTING_3, SonyFunction.Set2.GENERAL_SETTING_4)
        }
        general.forEachIndexed { i, function ->
            if (function in f) outbox += SonyOut.table1(GS_GET_CAPABILITY, GS_FIRST_TYPE + i, DISPLAY_ENGLISH)
        }
        state = state.copy(functionsKnown = true)
    }

    /**
     * A general setting's description. Set 1: the type, the title's format, length and text, the summary's length and
     * text, then the setting type (1 a switch). Set 2: the type, the setting type (0 a switch), then the title and
     * summary the same way. Only switches are offered; a list type is another page of Sony's app.
     */
    private fun readGeneralCapability(p: ByteArray) {
        if (p.size < 2) return
        val type = p.u8(1)
        val titleAt = if (tableSet == 1) 2 else 3
        if (p.size < titleAt + 2) return
        val format = p.u8(titleAt)
        val length = p.u8(titleAt + 1)
        if (p.size < titleAt + 2 + length + 1) return
        val title = p.copyOfRange(titleAt + 2, titleAt + 2 + length).decodeToString().trim()
        val switch = if (tableSet == 1) {
            val summary = p.u8(titleAt + 2 + length)
            val at = titleAt + 3 + length + summary
            at < p.size && p.u8(at) == GS1_BOOLEAN
        } else {
            p.u8(2) == GS2_BOOLEAN
        }
        if (!switch || title.isEmpty()) return
        generalTitles[type] = if (format == (if (tableSet == 1) GS1_ENUM_NAME else GS2_ENUM_NAME)) title else RAW_TITLE + title
        outbox += SonyOut.table1(GS_GET_PARAM, type)
    }

    /** A general setting's value: the type, the setting type, then on (set 1: 1, set 2: 0) or off. */
    private fun readGeneralParam(p: ByteArray) {
        if (p.size != 4 || p.u8(1) !in generalTitles) return
        generalValues[p.u8(1)] = p.u8(3) == if (tableSet == 1) 1 else ON_V2
    }

    /** The optimizer's status: its type, enabled, then idle (0) or measuring (1 personal, 2 air pressure). */
    private fun readOptimizer(p: ByteArray) {
        if (p.size == 4 && p.u8(1) == optimizerType) optimizing = p.u8(3) != OPT_IDLE
    }

    /** Set 2's second table: the functions it lists, voice guidance, the volume limit and LE Audio's mode. */
    private fun receiveSet2Table2(p: ByteArray) {
        when (p.u8(0)) {
            S2T2.CONNECT_RET_SUPPORT_FUNCTION -> {
                // A function and its version each, as in table 1.
                if (p.size < 3 || p.size < 3 + p.u8(2) * 2) return
                functions2 = (0 until p.u8(2)).map { p.u8(3 + it * 2) }.toSet()
                val f = SonyFunction.Set2Table2
                voiceGuidanceType = when {
                    f.VOICE_GUIDANCE_SETTING_ONLY_ON_OFF_SWITCH in functions2 -> S2_GUIDANCE_ON_OFF
                    f.VOICE_GUIDANCE_SETTING_SUPPORT_LANGUAGE_SWITCH in functions2 -> S2_GUIDANCE_LANGUAGE
                    f.VOICE_GUIDANCE_SETTING_MTK_TRANSFER_WITHOUT_DISCONNECTION_SUPPORT_LANGUAGE_SWITCH_AND_VOLUME_ADJUSTMENT in functions2 ||
                        f.VOICE_GUIDANCE_SETTING_MTK_TRANSFER_WITHOUT_DISCONNECTION_SUPPORT_LANGUAGE_SWITCH in functions2 -> S2_GUIDANCE_MTK_LANGUAGE
                    f.VOICE_GUIDANCE_SETTING_MTK_TRANSFER_WITHOUT_DISCONNECTION_NOT_SUPPORT_LANGUAGE_SWITCH in functions2 -> S2_GUIDANCE_MTK
                    else -> null
                }
                voiceGuidanceType?.let { outbox += SonyOut.table2(S2T2.VOICE_GUIDANCE_GET_PARAM, it) }
                for (s in S2_SWITCHES.filter { it.table == 2 && it.function in functions2 }) outbox += SonyOut.table2(s.get, s.type)
                guidanceVolumeType = when {
                    f.VOICE_GUIDANCE_VOLUME_SETTING_MTK_FIXED_TO_5_STEPS in functions2 -> S2_GUIDANCE_VOLUME_5
                    f.VOICE_GUIDANCE_SETTING_MTK_TRANSFER_WITHOUT_DISCONNECTION_SUPPORT_LANGUAGE_SWITCH_AND_VOLUME_ADJUSTMENT in functions2 -> S2_GUIDANCE_VOLUME
                    else -> null
                }
                guidanceVolumeType?.let { outbox += SonyOut.table2(S2T2.VOICE_GUIDANCE_GET_PARAM, it) }
                if (f.LE_AUDIO_CONNECTION_MODE in functions2) outbox += SonyOut.table2(S2T2.LEA_GET_PARAM, LEA_MODE_TYPE)
                if (f.MAX_VOLUME_LEVEL_LIMIT in functions2) outbox += SonyOut.table2(S2T2.SAFE_LISTENING_GET_PARAM, MAX_VOL_LV_LIMIT)
                devicesType = SonyDevices.type(functions2)
                devicesType?.let { outbox += SonyDevices.requests(it) }
            }
            S2T2.POWER_RET_PARAM, S2T2.POWER_NTFY_PARAM, S2T2.SYSTEM_RET_PARAM, S2T2.SYSTEM_NTFY_PARAM -> readSwitch(2, p)
            S2T2.PERI_RET_PARAM, S2T2.PERI_NTFY_PARAM -> devicesType?.let { t ->
                SonyDevices.readList(t, p)?.let {
                    pairedDevices = it
                    listArrived()
                }
            }
            S2T2.PERI_RET_STATUS, S2T2.PERI_NTFY_STATUS -> devicesType?.let { t -> SonyDevices.readPairingMode(t, p)?.let { pairingMode = it } }
            S2T2.PERI_NTFY_EXTENDED_PARAM -> devicesType?.let { t ->
                when (val r = SonyDevices.readResult(t, p)) {
                    is SonyDevices.Result.InProgress -> if (move != null) moving = ++steps
                    is SonyDevices.Result.Changed -> {
                        deviceFailure = r.failure
                        if (!moveEnded(r)) outbox += SonyDevices.listRequest(t)
                    }
                    is SonyDevices.Result.Playing -> {
                        deviceFailure = r.failure
                        if (move?.action == DeviceAction.PLAY) rest()
                        if (r.address != null) pairedDevices = pairedDevices?.map { it.copy(playing = it.connected && it.address == r.address) }
                        else if (r.failure == null) outbox += SonyDevices.listRequest(t)
                    }
                    null -> Unit
                }
            }
            // The LE Audio connection mode: the type, then 0 to 2; a notification may add the result.
            S2T2.LEA_RET_PARAM, S2T2.LEA_NTFY_PARAM -> if (p.size >= 3 && p.u8(1) == LEA_MODE_TYPE && p.u8(2) in LE_MODES) leMode = p.u8(2)
            // The volume limit's step: the type, then 0 to 4 (Sony's app: SafeListeningInquiredType.MAX_VOL_LV_LIMIT).
            S2T2.SAFE_LISTENING_RET_PARAM, S2T2.SAFE_LISTENING_NTFY_PARAM ->
                if (p.size == 3 && p.u8(1) == MAX_VOL_LV_LIMIT && p.u8(2) in 0 until MAX_VOLUME_STEPS) maxVolume = p.u8(2)
            // The type, on (0) or off (1), and on two types the language, which a change to type 2 sends back.
            S2T2.VOICE_GUIDANCE_RET_PARAM, S2T2.VOICE_GUIDANCE_NTFY_PARAM -> when {
                p.size >= 3 && p.u8(1) == voiceGuidanceType -> {
                    voiceGuidance = p.u8(2) == ON_V2
                    if (p.size >= 4) voiceGuidanceLanguage = p.u8(3)
                }
                // The volume, -2 to 2, a signed byte.
                p.size >= 3 && p.u8(1) == guidanceVolumeType -> guidanceVolume = p[2].toInt()
                else -> readSwitch(2, p)
            }
        }
    }

    /** Automatic power-off and the keys' functions, from any reply about them; false when [p] is about neither. */
    private fun readControls(p: ByteArray): Boolean {
        autoOff?.read(p)?.let {
            autoOff = it
            return true
        }
        keys?.read(p)?.let {
            keys = it
            return true
        }
        return false
    }

    private fun receiveSet1(p: ByteArray) {
        when (p.u8(0)) {
            GS_RET_CAPABILITY -> readGeneralCapability(p)
            GS_RET_PARAM, GS_NTFY_PARAM -> readGeneralParam(p)
            OPT_RET_STATUS, OPT_NTFY_STATUS -> readOptimizer(p)
            S1.COMMON_RET_BATTERY_LEVEL, S1.COMMON_NTFY_BATTERY_LEVEL -> battery(p)
            S1.COMMON_RET_AUDIO_CODEC, S1.COMMON_NTFY_AUDIO_CODEC -> readCodec(p, CODEC_TYPE_SET1)
            NCASM_RET_PARAM, NCASM_NTFY_PARAM -> SonyNoise.of(1, p)?.let { noise = it }
            AUDIO_RET_PARAM, AUDIO_NTFY_PARAM -> when {
                // Upscaling: its setting type, then off (0) or auto (1).
                p.size == 4 && p.u8(1) == S1_UPSCALING -> dsee = p.u8(3) == 1
                // Connection mode: its setting type, then sound quality (0) or a stable connection (1).
                p.size == 4 && p.u8(1) == S1_CONNECTION_MODE && connectionType != null -> connectionMode = p.u8(3)
            }
            SYSTEM_RET_CAPABILITY -> readControls(p)
            SYSTEM_RET_PARAM, SYSTEM_NTFY_PARAM -> if (!readControls(p) && p.size == 4) when (p.u8(1)) {
                // Control by wearing: its setting type, then 1 for on. Speak-to-chat: its parameter, then 1 for on.
                S1_CONTROL_BY_WEARING -> pauseWhenOff = p.u8(3) == 1
                // Vibration and power saving: the setting type 0 (on or off), then 1 for on.
                S1_VIBRATOR -> s1Switches["vibrator"] = p.u8(3) == 1
                S1_POWER_SAVING -> s1Switches["power_saving"] = p.u8(3) == 1
                S1_SMART_TALKING -> if (p.u8(2) == S1_MODE_ON_OFF) speakToChat(p.u8(3) == 1)
            }
            else -> readEq(p)
        }
    }

    private fun receiveSet2(p: ByteArray) {
        when (p.u8(0)) {
            GS_RET_CAPABILITY -> readGeneralCapability(p)
            GS_RET_PARAM, GS_NTFY_PARAM -> readGeneralParam(p)
            OPT_RET_STATUS, OPT_NTFY_STATUS -> readOptimizer(p)
            S2.POWER_RET_STATUS, S2.POWER_NTFY_STATUS -> battery(p)
            S2.COMMON_RET_STATUS, S2.COMMON_NTFY_STATUS -> readCodec(p, CODEC_TYPE_SET2)
            S2.POWER_RET_CAPABILITY -> readControls(p)
            S2.POWER_RET_PARAM, S2.POWER_NTFY_PARAM -> if (!readControls(p)) readSwitch(1, p)
            S2.SAR_AUTO_PLAY_RET_PARAM, S2.SAR_AUTO_PLAY_NTFY_PARAM -> readSwitch(1, p)
            // LE Audio on (0) or off (1), then how the change was made (LEA type 12).
            S2.LEA_RET_PARAM, S2.LEA_NTFY_PARAM ->
                if (p.size >= 3 && p.u8(1) == LEA_CLASSIC_ONLY_TYPE && p.u8(2) in 0..1) leAudio = p.u8(2) == ON_V2
            S2.ALERT_NTFY_PARAM -> confirmAlert(p)
            NCASM_RET_PARAM, NCASM_NTFY_PARAM -> SonyNoise.of(2, p)?.let { noise = it }
            AUDIO_RET_PARAM, AUDIO_NTFY_PARAM -> when {
                // Upscaling: off (0) or auto (1).
                p.size == 3 && p.u8(1) == S2_UPSCALING -> dsee = p.u8(2) == 1
                // Connection mode: sound quality (0), a stable connection (1) or, on some, low latency (2).
                p.size == 3 && p.u8(1) == connectionType -> connectionMode = p.u8(2)
                // The background music effect: on or off, then the room size (0 small, 1 middle, 2 large).
                p.size == 4 && p.u8(1) == S2_BGM -> bgm = (p.u8(2) == ON_V2) to p.u8(3)
                p.size == 3 && p.u8(1) == S2_UPMIX_SERIES && p.u8(2) in UPMIX_OPTIONS -> upmix = p.u8(2)
                else -> readSwitch(1, p)
            }
            SYSTEM_RET_CAPABILITY -> readControls(p)
            SYSTEM_RET_PARAM, SYSTEM_NTFY_PARAM -> if (!readControls(p)) when {
                // Set 2's on and off are 0 and 1 (Sony's app: OnOffSettingValue, ProtocolOnOff).
                p.size == 3 && p.u8(1) == S2_CONTROL_BY_WEARING -> pauseWhenOff = p.u8(2) == ON_V2
                // Speak-to-chat: the mode, then the preview.
                p.size == 4 && p.u8(1) == speakToChatType -> {
                    speakToChatPreview = p.u8(3)
                    speakToChat(p.u8(2) == ON_V2)
                }
                else -> readSwitch(1, p)
            }
            else -> readEq(p)
        }
    }

    private fun speakToChat(on: Boolean) {
        speakToChat = on
        speakToChatReadings += on
    }

    /** One of set 2's simple switches: its type, then on (0) or off (1) (Sony's OnOffSettingValue). */
    private fun readSwitch(table: Int, p: ByteArray) {
        // Battery safe mode (power type 11) has a fourth byte, whether its effect is active now; the switch is the third.
        if (tableSet != 2 || !(p.size == 3 || p.size == 4 && table == 1 && p.u8(1) == BATTERY_SAFE_TYPE)) return
        val s = S2_SWITCHES.firstOrNull { it.table == table && it.type == p.u8(1) && p.u8(0) in it.replies } ?: return
        switches[s.key] = p.u8(2) == ON_V2
    }

    private fun readEq(p: ByteArray) {
        if ((p.u8(0) == EQEBB_RET_PARAM || p.u8(0) == EQEBB_NTFY_PARAM) && p.size == 3 && p.u8(1) == LR_BALANCE_TYPE) {
            lrBalance = p.u8(2).takeIf { it in 0..2 }
            return
        }
        ebb?.read(p)?.let { ebb = it; return }
        effect?.read(p)?.let { effect = it; return }
        ultAssign?.read(p)?.let { ultAssign = it; return }
        val e = eq ?: return
        e.read(p)?.let { eq = it }
    }

    /** One battery reply: the type, then the level and the charging state (1 charging); set 2's thresholds after them. */
    private fun battery(p: ByteArray) {
        if (p.size < 4) return
        if (p.u8(1) !in batteryTypes) return
        battery = p.u8(2).takeIf { it in 0..100 } ?: return
        charging = p.u8(3) == CHARGING
    }

    /** `[command, type, codec]`, the codec as the app's AudioCodec numbers it; 0 (not settled) and out of range show nothing. */
    private fun readCodec(p: ByteArray, type: Int) {
        if (p.size != 3 || p.u8(1) != type) return
        codec = when (p.u8(2)) {
            0x01 -> "SBC"
            0x02 -> "AAC"
            0x10 -> "LDAC"
            0x20 -> "aptX"
            0x21 -> "aptX HD"
            0x30 -> "LC3".takeIf { tableSet == 2 }
            0xFF -> CodecInUse.OTHER
            else -> null
        }
    }

    /** Puts what the session holds where [state] shows it. */
    private fun refresh() {
        val n = noise?.takeIf { it.hasNoiseCancelling }
        val slots = eq?.presets.orEmpty().map { it.first }.filter { SonyEqs.of(it)?.custom == true }
        eq?.preset?.takeIf { it in slots }?.let { lastEqSlot = it }
        state = state.copy(
            noiseMode = noise?.mode,
            noiseModes = noise?.let {
                listOfNotNull(SonyNoise.Mode.NOISE_CANCELLING.takeIf { _ -> it.hasNoiseCancelling }, SonyNoise.Mode.AMBIENT.takeIf { _ -> it.hasAmbient }, SonyNoise.Mode.OFF)
            }.orEmpty(),
            eqSlot = lastEqSlot?.takeIf { it in slots } ?: slots.firstOrNull(),
            tableSet = tableSet,
            modelName = modelName,
            firmware = firmware,
            battery = battery,
            charging = charging,
            noiseCancelling = n?.mode?.let { it == SonyNoise.Mode.NOISE_CANCELLING },
            speakToChat = speakToChat,
            eq = eq,
            groups = groups(),
            devices = devicesType?.let {
                DeviceList(pairedDevices.orEmpty(), pairingMode, SonyDevices.canChoosePlayer(functions2), deviceFailure, busy = move?.let { m -> m.then ?: m.address })
            },
        )
    }

    /**
     * The message for [action] on a paired device, or null when the headset doesn't manage devices or the action
     * doesn't fit the device (connect a connected one, play from one that isn't connected).
     */
    public fun deviceAction(action: DeviceAction, address: String): SonyOut? {
        val type = devicesType ?: return null
        if (move != null) return null
        val device = pairedDevices?.firstOrNull { it.address == address } ?: return null
        val fits = when (action) {
            DeviceAction.CONNECT -> !device.connected
            DeviceAction.DISCONNECT -> device.connected
            DeviceAction.UNPAIR -> true
            DeviceAction.PLAY -> device.connected && !device.playing && SonyDevices.canChoosePlayer(functions2)
        }
        if (!fits) return null
        val out = SonyDevices.action(type, action, address) ?: return null
        deviceFailure = null
        begin(Move(action, address))
        refresh()
        return out
    }

    /**
     * Has the headset go to the device at [address]: connect it, or play from it when it is connected already. With
     * both places taken it first lets go of the one that is not playing. It asks for the list first, because devices
     * come and go on their own, and each next step waits for the headset's answer to the one before. [phone] is this
     * phone's name in the list: XM5 never lets go of this phone itself, since the connection it asks over ends then.
     */
    public fun switchTo(address: String, phone: String?): SonyOut? {
        val type = devicesType ?: return null
        if (move != null || pairedDevices?.any { it.address == address } != true) return null
        deviceFailure = null
        thisPhone = phone
        begin(Move(null, address))
        refresh()
        return SonyDevices.listRequest(type)
    }

    /** The headset gave no news about what it was doing for too long: stop waiting, and read the list again. */
    public fun devicesTimeout(): SonyOut? {
        if (move == null) return null
        rest()
        deviceFailure = SonyDevices.FAILED_NO_OUTCOME
        refresh()
        return devicesRequest()
    }

    private fun begin(next: Move) {
        move = next
        moving = ++steps
    }

    /** Takes the outcome of the [move], when [r] is that. True when the next step is on its way. */
    private fun moveEnded(r: SonyDevices.Result.Changed): Boolean {
        val m = move ?: return false
        if (m.action != r.action || r.address != null && r.address != m.address) return false
        rest()
        if (r.failure != null) return false
        // The headset says it is done. The list that follows says the same.
        pairedDevices = if (m.action == DeviceAction.UNPAIR) pairedDevices?.filter { it.address != m.address }
        else pairedDevices?.map { if (it.address == m.address) it.copy(connected = m.action == DeviceAction.CONNECT, playing = false) else it }
        moveOn(DeviceAction.CONNECT, m.then ?: return false)
        return move != null
    }

    private fun rest() {
        move = null
        moving = null
    }

    /** Goes on with [action] on [address] as part of a [switchTo]. */
    private fun moveOn(action: DeviceAction, address: String, then: String? = null) {
        val out = devicesType?.let { SonyDevices.action(it, action, address) } ?: return rest()
        begin(Move(action, address, then))
        outbox += out
    }

    /** A new list from the headset: it can show that what XM5 waits for is done, or be the one [switchTo] asked for. */
    private fun listArrived() {
        val m = move ?: return
        val devices = pairedDevices.orEmpty()
        val device = devices.firstOrNull { it.address == m.address }
        when (m.action) {
            null -> switchWith(device, devices)
            DeviceAction.CONNECT -> if (device?.connected == true) rest()
            // With a next one to connect, only the headset's own answer frees the place.
            DeviceAction.DISCONNECT -> if (m.then == null && device?.connected != true) rest()
            DeviceAction.UNPAIR -> if (device == null) rest()
            DeviceAction.PLAY -> if (device?.playing == true) rest()
        }
    }

    private fun switchWith(target: PairedDevice?, devices: List<PairedDevice>) {
        val connected = devices.filter { it.connected }
        val idle = connected.filter { !it.playing }
        // With none playing, the choice is free, and this phone is the wrong one.
        val drop = idle.firstOrNull { it.name != thisPhone } ?: idle.firstOrNull()
        when {
            target == null -> fail(SonyDevices.FAILED_CONNECT)
            target.playing -> rest()
            target.connected -> if (SonyDevices.canChoosePlayer(functions2)) moveOn(DeviceAction.PLAY, target.address) else fail(SonyDevices.FAILED_PLAY)
            connected.size < PLACES -> moveOn(DeviceAction.CONNECT, target.address)
            drop == null || drop.name == thisPhone -> fail(SonyDevices.FAILED_THIS_PHONE)
            else -> moveOn(DeviceAction.DISCONNECT, drop.address, then = target.address)
        }
    }

    private fun fail(failure: String) {
        rest()
        deviceFailure = failure
    }

    /** Puts the headset in pairing mode, or out of it. */
    public fun setPairingMode(on: Boolean): SonyOut? {
        val type = devicesType ?: return null
        pairingMode = on
        deviceFailure = null
        refresh()
        return SonyDevices.pairingMode(type, on)
    }

    /** Reads the device list again. */
    public fun devicesRequest(): SonyOut? = devicesType?.let(SonyDevices::listRequest)

    /** Every setting the headset has beyond XM5's own cards. */
    private fun groups(): List<SettingGroup> = listOfNotNull(
        group("noise", SettingTab.HOME, noiseRows()),
        group(
            "sound", SettingTab.SOUND,
            listOfNotNull(
                eq?.ult?.let { Setting.Choice(ULT_KEY, ULT_MODES[it] ?: OFF, ULT_MODES.values.toList()) },
                upmix?.let { Setting.Choice(UPMIX_KEY, UPMIX_OPTIONS[it], UPMIX_OPTIONS.values.toList()) },
                ebb?.takeIf { it.known }?.let { Setting.Level(EBB_KEY, it.level!!, it.min!!, it.max!!) },
                effect?.takeIf { it.current != null && it.offered.isNotEmpty() }?.let { e ->
                    Setting.Choice(EFFECT_KEY, SonyEffectNames.BY_ID[e.current] ?: OFF, e.offered.mapNotNull { SonyEffectNames.BY_ID[it] })
                },
                dsee?.let { Setting.Toggle("dsee", it) },
                bgm?.let { (on, room) -> Setting.Choice(BGM_KEY, if (on) BGM_ROOMS[room] ?: OFF else OFF, listOf(OFF) + BGM_ROOMS.values) },
            ) + switchRows(SettingTab.SOUND) + listOfNotNull(lrBalance?.let { Setting.Toggle("lr_balance_correction", it == 0, enabled = it != 2) }),
        ),
        group("touch", SettingTab.CONTROLS, keys?.settings.orEmpty() + listOfNotNull(pauseWhenOff?.let { Setting.Toggle("pause_taken_off", it) })),
        group(
            "ult_button", SettingTab.CONTROLS,
            ultAssign?.takeIf { it.items.isNotEmpty() && it.min != null && it.max != null }?.items.orEmpty()
                .map { (id, on) -> Setting.Toggle(ULT_BUTTON_KEY + SonyEffectNames.BY_ID.getValue(id), on) },
        ),
        group(
            "connection", SettingTab.DEVICE,
            listOfNotNull(
                codec?.let { Setting.Information(CodecInUse.KEY, it) },
                connectionMode?.let { m ->
                    Setting.Choice(CONNECTION_KEY, CONNECTION_OPTIONS[m], (listOf(SOUND_QUALITY, STABLE) + m).distinct().mapNotNull { CONNECTION_OPTIONS[it] })
                },
                leAudio?.let { Setting.Toggle("le_audio", it) },
                leMode?.let { Setting.Choice(LE_MODE_KEY, LE_MODES[it], LE_MODES.values.toList()) },
            ) + generalRows(),
        ),
        group(
            "device", SettingTab.DEVICE,
            listOfNotNull(
                autoOff?.setting,
                voiceGuidance?.let { Setting.Toggle("voice_guidance", it) },
                guidanceVolume?.let { Setting.Level(GUIDANCE_VOLUME_KEY, it.coerceIn(-GUIDANCE_VOLUME_MAX, GUIDANCE_VOLUME_MAX), -GUIDANCE_VOLUME_MAX, GUIDANCE_VOLUME_MAX) },
                maxVolume?.let { Setting.Level(MAX_VOLUME_KEY, it + 1, 1, MAX_VOLUME_STEPS) },
            ) + switchRows(SettingTab.DEVICE),
        ),
        group(PowerActions.GROUP, SettingTab.DEVICE, listOfNotNull(Setting.Action(PowerActions.POWER_OFF).takeIf { hasPowerOff })),
    )

    /** The headset lists power off (set 1's function 33, set 2's 35), which Sony's app offers as a button. */
    private val hasPowerOff: Boolean
        get() = if (tableSet == 1) SonyFunction.Set1.POWER_OFF in functions else SonyFunction.Set2.POWER_OFF in functions

    /** The general settings the headset described as switches (multipoint, the touch panel and others), keyed by their title. */
    private fun generalRows(): List<Setting> = generalTitles.entries.mapNotNull { (type, title) ->
        generalValues[type]?.let { Setting.Toggle(GS_KEY + title, it) }
    }

    private fun switchRows(tab: SettingTab): List<Setting> =
        S2_SWITCHES.filter { it.tab == tab }.mapNotNull { s -> switches[s.key]?.let { Setting.Toggle(s.key, it) } } +
            (if (tab == SettingTab.DEVICE) s1Switches.map { (key, on) -> Setting.Toggle(key, on) } else emptyList())

    /** The noise rows: the mode (where the headset has both noise cancelling and ambient sound), the ambient level, voice focus, wind, the optimizer. */
    private fun noiseRows(): List<Setting> = buildList {
        val n = noise
        if (n != null) {
            if (n.hasNoiseCancelling && n.hasAmbient) add(Setting.Choice(NOISE_MODE_KEY, n.mode?.let(NOISE_MODES::get), NOISE_MODES.values.toList()))
            if (!n.hasNoiseCancelling) add(Setting.Toggle("ambient_sound", n.mode == SonyNoise.Mode.AMBIENT))
            n.wind?.let { add(Setting.Toggle("wind_reduction", it, enabled = n.mode == SonyNoise.Mode.NOISE_CANCELLING)) }
            if (n.hasAmbient) {
                // The ambient level and voice focus do nothing outside ambient sound: shown, greyed out.
                val ambient = n.mode == SonyNoise.Mode.AMBIENT
                n.level?.let { add(Setting.Level("ambient_volume", it.coerceIn(0, AMBIENT_MAX), 0, AMBIENT_MAX, enabled = ambient)) }
                n.voice?.let { add(Setting.Toggle("voice_focus", it, enabled = ambient)) }
            }
        }
        if (optimizerType != null) add(Setting.Action(OPTIMIZER_KEY, active = optimizing))
    }

    private fun group(key: String, tab: SettingTab, settings: List<Setting>) = settings.takeIf { it.isNotEmpty() }?.let { SettingGroup(key, tab, it) }

    /**
     * The messages for a change from the settings list, or null when the headset does not have the setting.
     * The change shows in [state] at once.
     */
    public fun change(change: SettingChange): List<SonyOut>? {
        val setting = state.groups.flatMap { it.settings }.firstOrNull { it.key == change.key } ?: return null
        val out: SonyOut = when (change) {
            is SettingChange.Toggle -> {
                if (setting !is Setting.Toggle || !setting.enabled) return null
                val on = change.on
                when (change.key) {
                    "ambient_sound" -> noiseSet(mode = if (on) SonyNoise.Mode.AMBIENT else SonyNoise.Mode.OFF)
                    "wind_reduction" -> noiseSet(wind = on)
                    "voice_focus" -> noiseSet(voice = on)
                    "dsee" -> if (tableSet == 1) SonyOut.table1(AUDIO_SET_PARAM, S1_UPSCALING, S1_AUTO_OFF, if (on) 1 else 0)
                    else SonyOut.table1(AUDIO_SET_PARAM, S2_UPSCALING, if (on) 1 else 0)
                    "pause_taken_off" -> if (tableSet == 1) SonyOut.table1(SYSTEM_SET_PARAM, S1_CONTROL_BY_WEARING, S1_ON_OFF, if (on) 1 else 0)
                    else SonyOut.table1(SYSTEM_SET_PARAM, S2_CONTROL_BY_WEARING, if (on) ON_V2 else OFF_V2)
                    "voice_guidance" -> voiceGuidanceSet(on)
                    "le_audio" -> {
                        leAudio = on
                        alertsExpected = true
                        // On changes the connection method too (the app's SETTING_AND_CONNECTION_METHOD_CHANGE, 0); off only the setting (1).
                        SonyOut.table1(S2.LEA_SET_PARAM, LEA_CLASSIC_ONLY_TYPE, if (on) ON_V2 else OFF_V2, if (on) 0 else 1)
                    }
                    "lr_balance_correction" -> {
                        lrBalance = if (on) 0 else 1
                        SonyOut.table1(EQEBB_SET_PARAM, LR_BALANCE_TYPE, if (on) 0 else 1)
                    }
                    else -> s1SwitchSet(change.key, on) ?: ultButtonSet(change.key, on) ?: generalSet(change.key.removePrefix(GS_KEY).takeIf { change.key.startsWith(GS_KEY) }, on) ?: S2_SWITCHES.firstOrNull { it.key == change.key }?.let { s ->
                        switches[s.key] = on
                        val v = if (on) ON_V2 else OFF_V2
                        // Battery safe mode also takes the effect control: 0 leaves the effect as it is (BatterySafeModeEffectStatusControl).
                        if (s.table == 1 && s.type == BATTERY_SAFE_TYPE) SonyOut.table1(s.set, s.type, v, 0)
                        else if (s.table == 1) SonyOut.table1(s.set, s.type, v) else SonyOut.table2(s.set, s.type, v)
                    }
                }?.also {
                    when (change.key) {
                        "dsee" -> dsee = on
                        "pause_taken_off" -> pauseWhenOff = on
                        "voice_guidance" -> voiceGuidance = on
                    }
                } ?: return null
            }
            is SettingChange.Level -> {
                if (setting !is Setting.Level || !setting.enabled) return null
                val v = change.value.coerceIn(setting.min, setting.max)
                when (change.key) {
                    "ambient_volume" -> noiseSet(level = v)
                    EBB_KEY -> ebb?.set(v)?.also { ebb = ebb?.after(v) }
                    MAX_VOLUME_KEY -> maxVolume?.let {
                        maxVolume = v - 1
                        SonyOut.table2(S2T2.SAFE_LISTENING_SET_PARAM, MAX_VOL_LV_LIMIT, v - 1)
                    }
                    // The volume, then whether to play a sample of it (Sony's app plays one: feedbackSound).
                    GUIDANCE_VOLUME_KEY -> guidanceVolumeType?.let { type ->
                        guidanceVolume = v
                        SonyOut.table2(S2T2.VOICE_GUIDANCE_SET_PARAM, type, v and 0xFF, ON_V2)
                    }
                    else -> return null
                } ?: return null
            }
            is SettingChange.Choice -> {
                if (setting !is Setting.Choice || change.option !in setting.options) return null
                when {
                    change.key == NOISE_MODE_KEY -> NOISE_MODES.entries.firstOrNull { it.value == change.option }?.key?.let { noiseSet(mode = it) }
                    change.key == SonyAutoOff.KEY -> autoOff?.set(change.option)?.let { (out, next) ->
                        autoOff = next
                        out
                    }
                    change.key == CONNECTION_KEY -> connectionSet(change.option)
                    change.key == LE_MODE_KEY -> LE_MODES.entries.firstOrNull { it.value == change.option }?.key?.let { v ->
                        leMode = v
                        alertsExpected = true
                        SonyOut.table2(S2T2.LEA_SET_PARAM, LEA_MODE_TYPE, v)
                    }
                    change.key == UPMIX_KEY -> UPMIX_OPTIONS.entries.firstOrNull { it.value == change.option }?.key?.let { v ->
                        upmix = v
                        SonyOut.table1(AUDIO_SET_PARAM, S2_UPMIX_SERIES, v)
                    }
                    change.key == EFFECT_KEY -> SonyEffectNames.BY_ID.entries.firstOrNull { it.value == change.option }?.key?.let { id ->
                        effect?.set(id)?.also { effect = effect?.copy(current = id) }
                    }
                    change.key == ULT_KEY -> ULT_MODES.entries.firstOrNull { it.value == change.option }?.key?.let { eqSet(eq?.setUlt(it)) }
                    change.key == BGM_KEY -> {
                        val room = BGM_ROOMS.entries.firstOrNull { it.value == change.option }?.key
                        val previous = bgm?.second ?: 0
                        bgm = (room != null) to (room ?: previous)
                        SonyOut.table1(AUDIO_SET_PARAM, S2_BGM, if (room != null) ON_V2 else OFF_V2, room ?: previous)
                    }
                    else -> keys?.set(change.key, change.option)?.let { (out, next) ->
                        keys = next
                        out
                    }
                } ?: return null
            }
            // The screen asks the user to confirm power off first. Set 1: the fixed value, then user power off; set 2:
            // power status type 3, power off, then user power off.
            is SettingChange.Press -> when (change.key) {
                // Start, or cancel one under way: the type, enabled (0), then start (1) or cancel (0) (Sony's OPT_SET_STATUS).
                OPTIMIZER_KEY -> optimizerType?.let { type ->
                    val start = !optimizing
                    optimizing = start
                    SonyOut.table1(OPT_SET_STATUS, type, 0, if (start) 1 else 0)
                } ?: return null
                PowerActions.POWER_OFF -> if (tableSet == 1) SonyOut.table1(S1.COMMON_SET_POWER_OFF, FIXED, USER_POWER_OFF)
                else SonyOut.table1(S2.POWER_SET_STATUS, S2_POWER_OFF, USER_POWER_OFF)
                else -> return null
            }
        }
        refresh()
        return listOf(out)
    }

    private fun noiseSet(mode: SonyNoise.Mode? = null, level: Int? = null, voice: Boolean? = null, wind: Boolean? = null): SonyOut? {
        val n = noise ?: return null
        val out = n.set(mode, level, voice, wind) ?: return null
        noise = n.after(out)
        return out
    }

    private fun voiceGuidanceSet(on: Boolean): SonyOut? = if (tableSet == 1) {
        SonyOut.table2(S1T2.VOICE_GUIDANCE_SET_PARAM, VOICE_GUIDANCE_SETTING, ON_OFF_DETAIL, if (on) 1 else 0)
    } else {
        // Set 2: the type and on (0) or off (1); the language-switch type also sends the language the headset uses.
        val type = voiceGuidanceType
        val value = if (on) ON_V2 else OFF_V2
        when (type) {
            null -> null
            S2_GUIDANCE_LANGUAGE -> voiceGuidanceLanguage?.let { SonyOut.table2(S2T2.VOICE_GUIDANCE_SET_PARAM, type, value, it) }
            else -> SonyOut.table2(S2T2.VOICE_GUIDANCE_SET_PARAM, type, value)
        }
    }

    private fun connectionSet(option: String): SonyOut? {
        val type = connectionType ?: return null
        val mode = CONNECTION_OPTIONS.entries.firstOrNull { it.value == option }?.key ?: return null
        connectionMode = mode
        return if (tableSet == 1) SonyOut.table1(AUDIO_SET_PARAM, type, S1_SOUND_CONNECTION, mode) else SonyOut.table1(AUDIO_SET_PARAM, type, mode)
    }

    /**
     * The headset asks to confirm a reconnection after the LE Audio switch or mode (Sony's app shows a dialog and answers `ALERT_SET_PARAM`): a fixed
     * message is type 0, a flexible one type 6, each with the message and an action type (0 confirmation only: no answer; 1 and 2 a positive or negative
     * answer). The user has already chosen the change, so XM5 answers positive, once, and only after a change of its own.
     */
    private fun confirmAlert(p: ByteArray) {
        if (!alertsExpected || p.size < 4) return
        val action = when (p.u8(1)) {
            0 -> p.u8(3)
            6 -> p.getOrNull(4 + p.u8(3))?.toInt()?.and(0xFF) ?: return
            else -> return
        }
        if (action == 0) return
        alertsExpected = false
        outbox += SonyOut.table1(S2.ALERT_SET_PARAM, p.u8(1), p.u8(2), 1)
    }

    /** Set 1's vibration and power saving: the system type, setting type 0, then 1 or 0. */
    private fun s1SwitchSet(key: String, on: Boolean): SonyOut? {
        if (tableSet != 1 || key !in s1Switches) return null
        s1Switches[key] = on
        return SonyOut.table1(SYSTEM_SET_PARAM, if (key == "vibrator") S1_VIBRATOR else S1_POWER_SAVING, S1_ON_OFF, if (on) 1 else 0)
    }

    /** One of the ULT button's effects turned on or off. */
    private fun ultButtonSet(key: String, on: Boolean): SonyOut? {
        if (!key.startsWith(ULT_BUTTON_KEY)) return null
        val id = SonyEffectNames.BY_ID.entries.firstOrNull { ULT_BUTTON_KEY + it.value == key }?.key ?: return null
        val out = ultAssign?.set(id, on) ?: return null
        ultAssign = ultAssign?.after(id, on)
        return out
    }

    /** A general setting by its title: the type, the switch type, then on or off as the set writes them. */
    private fun generalSet(title: String?, on: Boolean): SonyOut? {
        val type = generalTitles.entries.firstOrNull { it.value == title }?.key ?: return null
        generalValues[type] = on
        return if (tableSet == 1) SonyOut.table1(GS_SET_PARAM, type, GS1_BOOLEAN, if (on) 1 else 0)
        else SonyOut.table1(GS_SET_PARAM, type, GS2_BOOLEAN, if (on) ON_V2 else OFF_V2)
    }

    /** Noise cancelling on, or off (the headset's off mode, not ambient sound). Null when the headset has none. */
    public fun setNoiseCancelling(on: Boolean): SonyOut? {
        noise?.takeIf { it.hasNoiseCancelling } ?: return null
        return setNoiseMode(if (on) SonyNoise.Mode.NOISE_CANCELLING else SonyNoise.Mode.OFF)
    }

    /** Noise cancelling, ambient sound or off. Null when the headset does not have [mode], or has not said what it holds. */
    public fun setNoiseMode(mode: SonyNoise.Mode): SonyOut? {
        val out = noiseSet(mode = mode) ?: return null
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
        speakToChat = on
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
        return eqSet(e.setCurve(gains = gains, slot = state.eqSlot))
    }

    /** Clear Bass, from flat in steps, with the bands as they are. */
    public fun eqClearBass(level: Int): SonyOut? {
        val e = eq?.takeIf { it.customizable && it.clearBassIndex != null } ?: return null
        return eqSet(e.setCurve(clearBass = level, slot = state.eqSlot))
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
        tableSet == 1 -> S1T2.NEVER_SEND
        out.table == 1 -> S2.NEVER_SEND
        else -> S2T2.NEVER_SEND
    }

    public companion object {
        private val S1 = SonyCommand.Set1
        private val S1T2 = SonyCommand.Set1Table2
        private val S2 = SonyCommand.Set2
        private val S2T2 = SonyCommand.Set2Table2

        // The commands both table sets number alike (data/sony/commands.json).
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
        private const val EQEBB_RET_PARAM = SonyCommand.Set1.EQEBB_RET_PARAM
        private const val EQEBB_SET_PARAM = SonyCommand.Set1.EQEBB_SET_PARAM
        private const val EQEBB_NTFY_PARAM = SonyCommand.Set1.EQEBB_NTFY_PARAM
        private const val EQEBB_GET_EXTENDED_INFO = SonyCommand.Set1.EQEBB_GET_EXTENDED_INFO
        private const val AUDIO_GET_PARAM = SonyCommand.Set1.AUDIO_GET_PARAM
        private const val AUDIO_RET_PARAM = SonyCommand.Set1.AUDIO_RET_PARAM
        private const val AUDIO_SET_PARAM = SonyCommand.Set1.AUDIO_SET_PARAM
        private const val AUDIO_NTFY_PARAM = SonyCommand.Set1.AUDIO_NTFY_PARAM
        private const val SYSTEM_RET_CAPABILITY = SonyCommand.Set1.SYSTEM_RET_CAPABILITY
        private const val SYSTEM_GET_PARAM = SonyCommand.Set1.SYSTEM_GET_PARAM
        private const val SYSTEM_RET_PARAM = SonyCommand.Set1.SYSTEM_RET_PARAM
        private const val SYSTEM_SET_PARAM = SonyCommand.Set1.SYSTEM_SET_PARAM
        private const val SYSTEM_NTFY_PARAM = SonyCommand.Set1.SYSTEM_NTFY_PARAM

        /** The inquired type of the connect requests: always 0. */
        private const val FIXED = 0
        private const val MODEL_NAME = 1
        private const val FW_VERSION = 2
        private const val SET1_PROTOCOL_REPLY = 4
        private const val SET2_PROTOCOL_REPLY = 8
        private const val CHARGING = 1

        // Set 1's types (Sony's app: AudioInquiredType, SystemInquiredType and their parameters).
        private const val S1_UPSCALING = 2
        private const val S1_AUTO_OFF = 0
        private const val S1_CONTROL_BY_WEARING = 3
        private const val S1_ON_OFF = 0
        private const val S1_VIBRATOR = 1
        private const val S1_POWER_SAVING = 2
        private const val S1_SMART_TALKING = 5
        private const val S1_MODE_ON_OFF = 1
        private const val VOICE_GUIDANCE_SETTING = 1
        private const val ON_OFF_DETAIL = 1
        private const val S1_CONNECTION_MODE = 1
        private const val S1_SOUND_CONNECTION = 0

        // Set 2's types; on is 0 and off 1 there.
        private const val S2_UPSCALING = 1
        private const val S2_CONTROL_BY_WEARING = 1
        /** Set 2's speak-to-chat: SYSTEM type 2 (function F2) or 0x0C (function FC), then the mode and the preview. */
        public const val S2_SMART_TALKING_TYPE1: Int = 2
        public const val S2_SMART_TALKING_TYPE2: Int = 0x0C
        /** Power off: set 2's power status type for it, and the value both sets write (PowerOffSettingValue.USER_POWER_OFF). */
        private const val S2_POWER_OFF = 3
        private const val USER_POWER_OFF = 1
        /** The noise cancelling optimizer's commands, the same in both sets; set 1's type (NC_OPTIMIZER) and idle status. */
        private const val OPT_RET_STATUS = 0x83
        private const val OPT_SET_STATUS = 0x84
        private const val OPT_NTFY_STATUS = 0x85
        private const val S1_OPTIMIZER = 1
        private const val OPT_IDLE = 0
        public const val OPTIMIZER_KEY: String = "nc_optimizer"

        /** The general settings' commands, the same in both sets, and their types (GENERAL_SETTING1 is D1). */
        private const val GS_GET_CAPABILITY = 0xD0
        private const val GS_RET_CAPABILITY = 0xD1
        private const val GS_GET_PARAM = 0xD6
        private const val GS_RET_PARAM = 0xD7
        private const val GS_SET_PARAM = 0xD8
        private const val GS_NTFY_PARAM = 0xD9
        private const val GS_FIRST_TYPE = 0xD1
        /** The description is asked in English (DisplayLanguage.ENGLISH). */
        private const val DISPLAY_ENGLISH = 1
        /** A switch, and a title that is one of Sony's names rather than text: set 1 (1, 2) and set 2 (0, 1) number them differently. */
        private const val GS1_BOOLEAN = 1
        private const val GS2_BOOLEAN = 0
        private const val GS1_ENUM_NAME = 2
        private const val GS2_ENUM_NAME = 1
        /** A general setting's row: this, then its title (Sony's name, or [RAW_TITLE] and the text the headset gave). */
        public const val GS_KEY: String = "sony_gs_"
        public const val RAW_TITLE: String = "raw:"

        /** The noise mode row, where the headset has both noise cancelling and ambient sound. */
        public const val NOISE_MODE_KEY: String = "noise_mode"
        private val NOISE_MODES = linkedMapOf(SonyNoise.Mode.NOISE_CANCELLING to "anc", SonyNoise.Mode.AMBIENT to "ambient", SonyNoise.Mode.OFF to "off")

        /** Set 2's background music effect (AudioInquiredType.BGM_MODE) and its room sizes (RoomSize). */
        private const val S2_BGM = 3
        public const val BGM_KEY: String = "bgm_effect"
        public const val UPMIX_KEY: String = "upmix_series"
        public const val LE_MODE_KEY: String = "le_audio_mode"
        /** The inquired type of the codec reads: a fixed value in set 1, AUDIO_CODEC in set 2. */
        private const val CODEC_TYPE_SET1 = 0
        private const val CODEC_TYPE_SET2 = 2
        private const val LEA_CLASSIC_ONLY_TYPE = 12
        private const val LEA_MODE_TYPE = 2
        private val LE_MODES = linkedMapOf(0 to "le_high_reliability", 1 to "le_low_latency", 2 to "le_low_latency_eq")
        private const val S2_UPMIX_SERIES = 10
        private val UPMIX_OPTIONS = linkedMapOf(0 to "off", 1 to "upmix_cinema", 2 to "upmix_game", 3 to "upmix_music")
        public const val ULT_KEY: String = "ult_mode"
        public const val EBB_KEY: String = "ebb"
        public const val EFFECT_KEY: String = "sound_effect"
        public const val ULT_BUTTON_KEY: String = "ult_button_"
        private val ULT_MODES = linkedMapOf(0 to "off", 1 to "ult_1", 2 to "ult_2")
        private val BGM_ROOMS = linkedMapOf(0 to "small", 1 to "medium", 2 to "large")
        private const val OFF = "off"

        /** Set 2's voice guidance volume types (VoiceGuidanceInquiredType VOLUME and VOLUME_SETTING_FIXED_TO_5_STEPS): -2 to 2. */
        private const val S2_GUIDANCE_VOLUME = 32
        private const val S2_GUIDANCE_VOLUME_5 = 33
        public const val GUIDANCE_VOLUME_KEY: String = "voice_guidance_volume"
        public const val MAX_VOLUME_KEY: String = "max_volume_limit"
        private const val MAX_VOL_LV_LIMIT = 5
        private const val MAX_VOLUME_STEPS = 5
        private const val GUIDANCE_VOLUME_MAX = 2

        /**
         * One of set 2's settings that is a type byte, then on (0) or off (1), in the same command family both ways
         * (Sony's app: the param messages with OnOffSettingValue): read with [get], written with [set], answered and
         * notified with [replies]; [function] in table [table]'s list says the headset has it.
         */
        private data class S2Switch(val key: String, val tab: SettingTab, val table: Int, val function: Int, val type: Int, val get: Int, val set: Int, val replies: Set<Int>)

        private val S2_SWITCHES: List<S2Switch> by lazy {
            val power = setOf(SonyCommand.Set2.POWER_RET_PARAM, SonyCommand.Set2.POWER_NTFY_PARAM)
            val audio = setOf(AUDIO_RET_PARAM, AUDIO_NTFY_PARAM)
            val system = setOf(SYSTEM_RET_PARAM, SYSTEM_NTFY_PARAM)
            val guidance = setOf(SonyCommand.Set2Table2.VOICE_GUIDANCE_RET_PARAM, SonyCommand.Set2Table2.VOICE_GUIDANCE_NTFY_PARAM)
            val sar = setOf(SonyCommand.Set2.SAR_AUTO_PLAY_RET_PARAM, SonyCommand.Set2.SAR_AUTO_PLAY_NTFY_PARAM)
            val powerT2 = setOf(SonyCommand.Set2Table2.POWER_RET_PARAM, SonyCommand.Set2Table2.POWER_NTFY_PARAM)
            val systemT2 = setOf(SonyCommand.Set2Table2.SYSTEM_RET_PARAM, SonyCommand.Set2Table2.SYSTEM_NTFY_PARAM)
            val f = SonyFunction.Set2
            val f2 = SonyFunction.Set2Table2
            val g = SonyCommand.Set2Table2.VOICE_GUIDANCE_GET_PARAM
            val s = SonyCommand.Set2Table2.VOICE_GUIDANCE_SET_PARAM
            listOf(
                // PowerInquiredType.POWER_SAVE_MODE
                S2Switch("power_saving", SettingTab.DEVICE, 1, f.POWER_SAVING_MODE_ON_OFF, 6, SonyCommand.Set2.POWER_GET_PARAM, SonyCommand.Set2.POWER_SET_PARAM, power),
                // AudioInquiredType: SOUND_LEAKAGE_REDUCTION, VOICE_CONTENTS, UPMIX_CINEMA
                S2Switch("sound_leakage_reduction", SettingTab.SOUND, 1, f.SOUND_LEAKAGE_REDUCTION, 7, AUDIO_GET_PARAM, AUDIO_SET_PARAM, audio),
                S2Switch("voice_contents", SettingTab.SOUND, 1, f.VOICE_CONTENTS, 6, AUDIO_GET_PARAM, AUDIO_SET_PARAM, audio),
                S2Switch("upmix_cinema", SettingTab.SOUND, 1, f.UPMIX_CINEMA, 4, AUDIO_GET_PARAM, AUDIO_SET_PARAM, audio),
                // SystemInquiredType.VIBRATOR (0) and AUTO_VOLUME (10)
                S2Switch("vibrator", SettingTab.DEVICE, 1, f.VIBRATOR_ON_OFF, 0, SYSTEM_GET_PARAM, SYSTEM_SET_PARAM, system),
                S2Switch("adaptive_volume", SettingTab.SOUND, 1, f.AUTO_VOLUME, 10, SYSTEM_GET_PARAM, SYSTEM_SET_PARAM, system),
                // VoiceGuidanceInquiredType: BATTERY_LV_VOICE, POWER_ONOFF_SOUND, SOUNDEFFECT_ULT_BEEP_ONOFF
                S2Switch("battery_voice", SettingTab.DEVICE, 2, f2.VOICE_GUIDANCE_BATTERY_LEVEL_VOICE, 48, g, s, guidance),
                S2Switch("power_sound", SettingTab.DEVICE, 2, f2.VOICE_GUIDANCE_POWER_ON_OFF_SOUND, 49, g, s, guidance),
                S2Switch("ult_beep", SettingTab.DEVICE, 2, f2.VOICE_GUIDANCE_SOUND_EFFECT_ULT_BEEP_ON_OFF, 50, g, s, guidance),
                // Table 2's PowerInquiredType: AUTO_STANDBY, CARING_CHARGE_WITH_THRESHOLD (the param is on or off; the threshold is read-only status)
                S2Switch("auto_standby", SettingTab.DEVICE, 2, f2.AUTO_STANDBY, 0, SonyCommand.Set2Table2.POWER_GET_PARAM, SonyCommand.Set2Table2.POWER_SET_PARAM, powerT2),
                S2Switch("caring_charge_threshold", SettingTab.DEVICE, 2, f2.CARING_CHARGE_WITH_THRESHOLD, 1, SonyCommand.Set2Table2.POWER_GET_PARAM, SonyCommand.Set2Table2.POWER_SET_PARAM, powerT2),
                // Table 1's PowerInquiredType CARING_CHARGE (12), BATTERY_SAFE_MODE (11), STAMINA (14) and AUTOMATIC_TOUCH_PANEL_BACKLIGHT_TURN_OFF (15); SARAutoPlayInquiredType AUTO_PLAY (1)
                S2Switch("caring_charge", SettingTab.DEVICE, 1, f.CARING_CHARGE, 12, SonyCommand.Set2.POWER_GET_PARAM, SonyCommand.Set2.POWER_SET_PARAM, power),
                S2Switch("battery_safe_mode", SettingTab.DEVICE, 1, f.BATTERY_SAFE_MODE, BATTERY_SAFE_TYPE, SonyCommand.Set2.POWER_GET_PARAM, SonyCommand.Set2.POWER_SET_PARAM, power),
                S2Switch("stamina", SettingTab.DEVICE, 1, f.STAMINA, 14, SonyCommand.Set2.POWER_GET_PARAM, SonyCommand.Set2.POWER_SET_PARAM, power),
                S2Switch("touch_panel_backlight_off", SettingTab.DEVICE, 1, f.AUTOMATIC_TOUCH_PANEL_BACKLIGHT_TURN_OFF, 15, SonyCommand.Set2.POWER_GET_PARAM, SonyCommand.Set2.POWER_SET_PARAM, power),
                S2Switch("auto_play", SettingTab.DEVICE, 1, f.AUTO_PLAY, 1, SonyCommand.Set2.SAR_AUTO_PLAY_GET_PARAM, SonyCommand.Set2.SAR_AUTO_PLAY_SET_PARAM, sar),
                // Table 2's SystemInquiredType: AUTO_VOLUME_OPTIMIZER, AUTO_VOLUME_WITH_LIMITATION
                S2Switch("auto_volume_optimizer", SettingTab.SOUND, 2, f2.AUTO_VOLUME_OPTIMIZER, 3, SonyCommand.Set2Table2.SYSTEM_GET_PARAM, SonyCommand.Set2Table2.SYSTEM_SET_PARAM, systemT2),
                S2Switch("auto_volume_limited", SettingTab.SOUND, 2, f2.AUTO_VOLUME_WITH_LIMITATION, 4, SonyCommand.Set2Table2.SYSTEM_GET_PARAM, SonyCommand.Set2Table2.SYSTEM_SET_PARAM, systemT2),
            )
        }
        /** How many devices the headset holds a connection to at once. */
        private const val PLACES = 2
        private const val ON_V2 = 0
        private const val OFF_V2 = 1
        private const val LR_BALANCE_TYPE = 0x50
        private const val BATTERY_SAFE_TYPE = 11

        // Set 2's connection mode types (AudioInquiredType), and its voice guidance types (VoiceGuidanceInquiredType).
        private const val S2_CONNECTION_MODE = 0
        private const val S2_CONNECTION_MODE_LDAC = 2
        private const val S2_GUIDANCE_MTK = 0
        private const val S2_GUIDANCE_MTK_LANGUAGE = 1
        private const val S2_GUIDANCE_LANGUAGE = 2
        private const val S2_GUIDANCE_ON_OFF = 3

        // Sony's connection modes (ConnectionModeSettingValue, PriorMode) by the option the row shows.
        public const val CONNECTION_KEY: String = "connection_priority"
        private const val SOUND_QUALITY = 0
        private const val STABLE = 1
        private val CONNECTION_OPTIONS = mapOf(SOUND_QUALITY to "sound_quality", STABLE to "stable", 2 to "low_latency")

        /** The highest ambient sound level Gadgetbridge reads from Sony's headsets. */
        private const val AMBIENT_MAX = 20
    }
}
