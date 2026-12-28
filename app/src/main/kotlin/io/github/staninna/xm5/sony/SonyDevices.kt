// SPDX-License-Identifier: GPL-3.0-or-later
// XM5's own code. The message layouts are those of Sony's table 2 peripheral commands as documented by libmdr
// (mos9527/SonyHeadphonesClient, libmdr/include/mdr/Generated/ProtocolV2T2.hpp and libmdr/src/HeadphonesV2T2.cpp).

package io.github.staninna.xm5.sony

/** One device the headset has paired. [connected] devices hold one of the headset's two connection slots. */
public data class PairedDevice(
    /** The Bluetooth address as the headset writes it, "AA:BB:CC:DD:EE:FF". */
    val address: String,
    val name: String,
    val connected: Boolean,
    /** The connected device whose sound the headset plays. */
    val playing: Boolean,
    val kind: DeviceKind = DeviceKind.OTHER,
)

/** What a paired device is, from its Bluetooth class. */
public enum class DeviceKind {
    COMPUTER, PHONE, TABLET, OTHER;

    public companion object {
        /** The major class is bits 8 to 12 (1 a computer, 2 a phone), the minor class bits 2 to 7 (7 a tablet among the computers). */
        public fun of(deviceClass: Int): DeviceKind = when (deviceClass shr 8 and 0x1F) {
            1 -> if (deviceClass shr 2 and 0x3F == 7) TABLET else COMPUTER
            2 -> PHONE
            else -> OTHER
        }
    }
}

/** The headset's paired devices and what can be done with them. */
public data class DeviceList(
    val devices: List<PairedDevice> = emptyList(),
    /** The headset is waiting for a new device to pair. */
    val pairingMode: Boolean = false,
    /** The headset can be told which connected device to play from. */
    val canChoosePlayer: Boolean = false,
    /** Why the last action failed, as a [SonyDevices] failure key; null when it worked or nothing was asked yet. */
    val failure: String? = null,
    /** The device the headset is connecting, switching to or letting go of, by address; null when it is at rest. */
    val busy: String? = null,
)

/** What can be done with a paired device. */
public enum class DeviceAction { CONNECT, DISCONNECT, UNPAIR, PLAY }

/**
 * Multipoint device management, table set 2, table 2 (PERI commands). The inquired type says which list the headset
 * keeps: 2 with each device's class of device, 0 without; 1 is the choice of the device to play from.
 *
 * - The list: PERI_GET_PARAM type, answered by RET_PARAM (and NTFY_PARAM on a change): type, a count, then per
 *   device 17 ASCII address bytes, a connection slot (0: not connected), on type 2 the Bluetooth class of device in
 *   three bytes, highest first, a name's length and its UTF-8 bytes; last the slot that plays.
 * - Pairing mode: PERI_GET_STATUS type, RET/NTFY_STATUS: type, mode (1: waiting for a device), enabled (0).
 *   PERI_SET_STATUS: type, mode, 0.
 * - Connect, disconnect, unpair: PERI_SET_EXTENDED_PARAM type, action (0 disconnect, 1 connect, 2 unpair), address.
 *   NTFY_EXTENDED_PARAM: type, action, result, address. The result's low half is 0 success, 1 an error, 2 in progress
 *   (the outcome follows), 3 busy.
 * - Play from: PERI_SET_EXTENDED_PARAM 1, address. NTFY_EXTENDED_PARAM: 1, result (0 success), address.
 */
public object SonyDevices {
    private val T2 = SonyCommand.Set2Table2
    private val F2 = SonyFunction.Set2Table2

    public const val CLASSIC: Int = 0
    public const val SOURCE_SWITCH: Int = 1
    public const val WITH_CLASS: Int = 2

    private const val DISCONNECT = 0
    private const val CONNECT = 1
    private const val UNPAIR = 2
    private const val NORMAL_MODE = 0
    private const val PAIRING_MODE = 1
    private const val ENABLE = 0
    private const val ADDRESS_LENGTH = 17

    /** The failure keys, one per kind of result (ui/SettingLabels.kt words them). */
    public const val FAILED_CONNECT: String = "connect"
    public const val FAILED_DISCONNECT: String = "disconnect"
    public const val FAILED_UNPAIR: String = "unpair"
    public const val FAILED_BUSY: String = "busy"
    public const val FAILED_PLAY: String = "play"
    public const val FAILED_PLAY_CALL: String = "play_call"
    public const val FAILED_PLAY_NOT_CONNECTED: String = "play_not_connected"
    public const val FAILED_PLAY_ASSISTANT: String = "play_assistant"
    /** The headset did not say how it went. */
    public const val FAILED_NO_OUTCOME: String = "no_outcome"
    /** Both places are taken and the one to give up is this phone, which XM5 talks to the headset over. */
    public const val FAILED_THIS_PHONE: String = "this_phone"

    private val ADDRESS = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")

    /** The list's type for what the headset listed in table 2, or null without device management. */
    public fun type(functions2: Set<Int>): Int? = when {
        F2.PAIRING_DEVICE_MANAGEMENT_WITH_BLUETOOTH_CLASS_OF_DEVICE_CLASSIC_BT in functions2 ||
            F2.PAIRING_DEVICE_MANAGEMENT_WITH_BLUETOOTH_CLASS_OF_DEVICE_CLASSIC_LE in functions2 -> WITH_CLASS
        F2.PAIRING_DEVICE_MANAGEMENT_CLASSIC_BT in functions2 -> CLASSIC
        else -> null
    }

    public fun canChoosePlayer(functions2: Set<Int>): Boolean = F2.SOURCE_SWITCH_CONTROL in functions2

    /** The reads: pairing mode, then the list. */
    public fun requests(type: Int): List<SonyOut> = listOf(SonyOut.table2(T2.PERI_GET_STATUS, type), listRequest(type))

    public fun listRequest(type: Int): SonyOut = SonyOut.table2(T2.PERI_GET_PARAM, type)

    public fun pairingMode(type: Int, on: Boolean): SonyOut =
        SonyOut.table2(T2.PERI_SET_STATUS, type, if (on) PAIRING_MODE else NORMAL_MODE, ENABLE)

    /** The message for [action] on the device at [address], or null for an address the headset did not give. */
    public fun action(type: Int, action: DeviceAction, address: String): SonyOut? {
        if (!ADDRESS.matches(address)) return null
        val bytes = address.encodeToByteArray().map { it.toInt() }
        return when (action) {
            DeviceAction.CONNECT -> SonyOut.table2(T2.PERI_SET_EXTENDED_PARAM, type, CONNECT, *bytes.toIntArray())
            DeviceAction.DISCONNECT -> SonyOut.table2(T2.PERI_SET_EXTENDED_PARAM, type, DISCONNECT, *bytes.toIntArray())
            DeviceAction.UNPAIR -> SonyOut.table2(T2.PERI_SET_EXTENDED_PARAM, type, UNPAIR, *bytes.toIntArray())
            DeviceAction.PLAY -> SonyOut.table2(T2.PERI_SET_EXTENDED_PARAM, SOURCE_SWITCH, *bytes.toIntArray())
        }
    }

    /** The list from a RET_PARAM or NTFY_PARAM of [type], or null when [p] is something else or does not add up. */
    public fun readList(type: Int, p: ByteArray): List<PairedDevice>? {
        if (p.size < 4 || (p.u8(0) != T2.PERI_RET_PARAM && p.u8(0) != T2.PERI_NTFY_PARAM) || p.u8(1) != type) return null
        val count = p.u8(2)
        var at = 3
        val read = mutableListOf<Pair<PairedDevice, Int>>()
        repeat(count) {
            if (at + ADDRESS_LENGTH + 1 > p.size) return null
            val address = p.copyOfRange(at, at + ADDRESS_LENGTH).decodeToString()
            if (!ADDRESS.matches(address)) return null
            at += ADDRESS_LENGTH
            val slot = p.u8(at)
            at += 1
            var kind = DeviceKind.OTHER
            if (type == WITH_CLASS) {
                if (at + 3 > p.size) return null
                kind = DeviceKind.of((p.u8(at) shl 16) or (p.u8(at + 1) shl 8) or p.u8(at + 2))
                at += 3
            }
            if (at >= p.size) return null
            val length = p.u8(at)
            at += 1
            if (at + length > p.size) return null
            val name = p.copyOfRange(at, at + length).decodeToString().trim()
            at += length
            read += PairedDevice(address.uppercase(), name.ifEmpty { address.uppercase() }, slot != 0, false, kind) to slot
        }
        val playing = if (at < p.size) p.u8(at) else 0
        return read.map { (d, slot) -> d.copy(playing = d.connected && slot == playing) }
    }

    /** Pairing mode from a RET_STATUS or NTFY_STATUS of [type], or null. */
    public fun readPairingMode(type: Int, p: ByteArray): Boolean? {
        if (p.size < 4 || (p.u8(0) != T2.PERI_RET_STATUS && p.u8(0) != T2.PERI_NTFY_STATUS) || p.u8(1) != type) return null
        return p.u8(3) == ENABLE && p.u8(2) == PAIRING_MODE
    }

    /** The result of an action, from NTFY_EXTENDED_PARAM. */
    public sealed interface Result {
        /** The headset is at it; the outcome follows. */
        public data class InProgress(val address: String?) : Result
        /** The list changed: read it again. A failure key when it did not work. */
        public data class Changed(val failure: String?, val action: DeviceAction? = null, val address: String? = null) : Result
        /** The headset now plays from [address], or [failure]. */
        public data class Playing(val address: String?, val failure: String?) : Result
    }

    public fun readResult(type: Int, p: ByteArray): Result? {
        if (p.size < 3 || p.u8(0) != T2.PERI_NTFY_EXTENDED_PARAM) return null
        return when (p.u8(1)) {
            SOURCE_SWITCH -> {
                val address = p.address(3)
                when (p.u8(2)) {
                    0 -> Result.Playing(address, null)
                    2 -> Result.Playing(null, FAILED_PLAY_CALL)
                    3 -> Result.Playing(null, FAILED_PLAY_NOT_CONNECTED)
                    4 -> Result.Playing(null, FAILED_PLAY_ASSISTANT)
                    else -> Result.Playing(null, FAILED_PLAY)
                }
            }
            type -> {
                if (p.size < 4) return null
                val address = p.address(4)
                val action = when (p.u8(2)) {
                    CONNECT -> DeviceAction.CONNECT
                    DISCONNECT -> DeviceAction.DISCONNECT
                    else -> DeviceAction.UNPAIR
                }
                val failure = when (p.u8(3) and 0x0F) {
                    0 -> null
                    2 -> return Result.InProgress(address)
                    3 -> FAILED_BUSY
                    else -> when (action) {
                        DeviceAction.CONNECT -> FAILED_CONNECT
                        DeviceAction.DISCONNECT -> FAILED_DISCONNECT
                        else -> FAILED_UNPAIR
                    }
                }
                Result.Changed(failure, action, address)
            }
            else -> null
        }
    }

    private fun ByteArray.address(at: Int): String? = takeIf { it.size >= at + ADDRESS_LENGTH }
        ?.copyOfRange(at, at + ADDRESS_LENGTH)?.decodeToString()?.takeIf { ADDRESS.matches(it) }?.uppercase()

    private fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
}
