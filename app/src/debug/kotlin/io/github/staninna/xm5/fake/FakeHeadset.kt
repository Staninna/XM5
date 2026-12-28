// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.fake

import io.github.staninna.xm5.bluetooth.ControlLink
import io.github.staninna.xm5.sony.SonyFrame
import io.github.staninna.xm5.sony.SonyFunction
import io.github.staninna.xm5.sony.SonyMessage
import io.github.staninna.xm5.sony.SonyParser
import io.github.staninna.xm5.sony.SonyWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** One device the fake headset knows: its place (0 is not connected) and its Bluetooth class. */
data class FakeDevice(val address: String, val name: String, val slot: Int, val deviceClass: Int)

/**
 * A WH-1000XM5 made of the message layouts XM5 reads, for the unit tests and for the debug build on an emulator. It
 * keeps what it is told and answers from that. It is not in the release: this folder is only in debug builds.
 */
class FakeHeadset(private val scope: CoroutineScope, private val phone: String = "Pixel") {
    private val f = SonyFunction.Set2
    private val f2 = SonyFunction.Set2Table2

    /** Stops acknowledging and answering, with the channel still open. */
    @Volatile
    var silent = false

    /** How long it takes to connect or disconnect a device. */
    var deviceMs = 1_500L

    /** Connecting a device fails. */
    var refuses = false

    /** What the app sent, as table and bytes ("T2 3c 02 ..."), without the acknowledgements. */
    val received = mutableListOf<String>()

    var devices = listOf(
        FakeDevice("AA:BB:CC:DD:EE:01", phone, 1, 0x5A020C),
        FakeDevice("AA:BB:CC:DD:EE:02", "Work laptop", 0, 0x2A010C),
        FakeDevice("AA:BB:CC:DD:EE:03", "Tablet", 0, 0x5A011C),
        FakeDevice("AA:BB:CC:DD:EE:04", "Old phone", 0, 0x5A020C),
    )
    var playing = 1
    private var pairing = 0

    /** Each value by its table, its GET command and its type: what follows the type in the reply. */
    private val values = mutableMapOf(
        Triple(1, 0x22, 0) to listOf(72, 0),
        Triple(1, 0x12, 2) to listOf(0x10),
        // Noise: changed, on, ambient (1) or noise cancelling (0), voice, level.
        Triple(1, 0x66, 0x17) to listOf(1, 1, 0, 0, 12),
        Triple(1, 0xF6, 0x0C) to listOf(1, 1),
        Triple(1, 0xE6, 1) to listOf(1),
        Triple(1, 0xF6, 1) to listOf(0),
        Triple(1, 0xE6, 0) to listOf(0),
        Triple(1, 0x20, 5) to listOf(2, 0x10, 0x11),
        Triple(1, 0x26, 5) to listOf(0x10, 0),
        // The NC/AMB button: noise control, or nothing.
        Triple(1, 0xF0, 3) to listOf(1, 4, 1, 0, 2, 0, 0, 0, 0xFF, 0, 0),
        Triple(1, 0xF6, 3) to listOf(1, 0),
        Triple(1, 0xD6, 0xD1) to listOf(0, 0),
        Triple(1, 0xD6, 0xD2) to listOf(0, 0),
        Triple(2, 0x46, 3) to listOf(0),
        Triple(2, 0x46, 33) to listOf(0),
    )

    /** The equalizer's slots and presets, each with its curve: Clear Bass, then five bands, 10 is flat. */
    private val curves = linkedMapOf(
        0x00 to listOf(10, 10, 10, 10, 10, 10),
        0x10 to listOf(9, 10, 12, 13, 15, 17),
        0x11 to listOf(16, 12, 10, 11, 12, 13),
        0x12 to listOf(10, 9, 9, 8, 7, 5),
        0x13 to listOf(11, 8, 8, 7, 5, 3),
        0x14 to listOf(7, 12, 14, 13, 11, 9),
        0x15 to listOf(10, 10, 10, 12, 16, 18),
        0x16 to listOf(18, 14, 10, 10, 10, 10),
        0x17 to listOf(3, 14, 15, 14, 9, 7),
        0xA0 to listOf(10, 10, 10, 10, 10, 10),
        0xA1 to listOf(14, 12, 9, 11, 13, 15),
        0xA2 to listOf(6, 13, 15, 14, 12, 9),
    )
    private var preset = 0xA1

    private var out: Channel<ByteArray>? = null
    private var seq = 0

    /** A new channel to it, as each connection opens one. */
    fun link(): ControlLink = object : ControlLink {
        private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private val parser = SonyParser()

        override suspend fun connect() {
            out = incoming
            seq = 0
        }

        override suspend fun send(frame: ByteArray) {
            if (incoming.isClosedForSend) throw IOException("socket closed")
            if (silent) return
            for (m in parser.feed(frame)) if (m.dataType != SonyWire.ACK) {
                incoming.trySend(SonyFrame.ack(m.seq))
                handle(m)
            }
        }

        override fun reads(): Flow<ByteArray> = incoming.receiveAsFlow()

        override fun close() {
            incoming.close()
        }
    }

    /** Hangs up, as a headset that is switched off does. */
    fun hangUp() {
        out?.close()
    }

    /** Changes a value as its buttons would, and tells the app: [get] is the read command. */
    fun set(table: Int, get: Int, type: Int, vararg value: Int) {
        values[Triple(table, get, type)] = value.toList()
        // Status and param families alike: the notification comes three after the read.
        say(table, get + 3, type, *value)
    }

    fun tellDevices() = say(2, 0x39, 2, *list().toIntArray())

    private fun say(table: Int, vararg bytes: Int) {
        if (silent) return
        val payload = ByteArray(bytes.size) { bytes[it].toByte() }
        out?.trySend(SonyFrame.build(if (table == 2) SonyWire.TABLE2 else SonyWire.TABLE1, seq, payload))
        seq = 1 - seq
    }

    private fun handle(m: SonyMessage) {
        val table = if (m.dataType == SonyWire.TABLE2) 2 else 1
        val p = m.payload.map { it.toInt() and 0xFF }
        received += (if (table == 2) "T2 " else "") + p.joinToString(" ") { "%02x".format(it) }
        when {
            table == 1 && p[0] == 0x00 -> say(1, 0x01, 0, 3, 0, 0, 0, 0, 0)
            table == 1 && p[0] == 0x04 -> text(if (p[1] == 1) "WH-1000XM5" else "2.3.1").let { say(1, 0x05, p[1], it.size, *it.toIntArray()) }
            p[0] == 0x06 -> (if (table == 1) FUNCTIONS else FUNCTIONS2).let { l -> say(table, 0x07, 0, l.size, *l.flatMap { listOf(it, 0) }.toIntArray()) }
            table == 1 && p[0] in 0x50..0x5B -> equalizer(p)
            table == 1 && p[0] == 0xD0 -> text(if (p[1] == 0xD1) "MULTIPOINT_SETTING" else "TOUCH_PANEL_SETTING").let {
                say(1, 0xD1, p[1], 0, 1, it.size, *it.toIntArray(), 0)
            }
            // Power off.
            table == 1 && p[0] == 0x24 -> hangUp()
            table == 2 && p[0] in 0x32..0x3C -> peripheral(p)
            else -> {
                val get = p[0] and 0xF8 or if (p[0] and 7 < 2 && p[0] and 8 == 0) 0 else if (p[0] and 0xF in 2..5) 2 else 6
                val key = Triple(table, get, p.getOrElse(1) { 0 })
                when (p[0] and 0xF) {
                    0x0, 0x2, 0x6 -> values[key]?.let { say(table, p[0] + 1, p[1], *it.toIntArray()) }
                    0x4 -> set(table, p[0] - 2, p[1], *p.drop(2).toIntArray())
                    0x8 -> set(table, p[0] - 2, p[1], *p.drop(2).toIntArray())
                }
            }
        }
    }

    private fun equalizer(p: List<Int>) {
        if (p[1] != 0) return
        when (p[0]) {
            0x50 -> say(1, 0x51, 0, 6, 21, curves.size, *curves.keys.flatMap { listOf(it, 0) }.toIntArray())
            0x5A -> say(1, 0x5B, 0, 6, 0x10, 0, 1, 1, 0x01, 0x90, 2, 0, 1, 1, 0x09, 0xC4, 1, 0x18, 0x9C, 2, 0, 16)
            0x56 -> say(1, 0x57, 0, preset, 6, *curves.getValue(preset).toIntArray())
            0x58 -> {
                preset = p[2]
                if (p[3] > 0) curves[preset] = p.drop(4)
                say(1, 0x59, 0, preset, 6, *curves.getValue(preset).toIntArray())
            }
        }
    }

    private fun peripheral(p: List<Int>) {
        when (p[0]) {
            0x32 -> say(2, 0x33, 2, pairing, 0)
            0x34 -> {
                pairing = p[2]
                say(2, 0x35, 2, pairing, 0)
            }
            0x36 -> if (p[1] == 2) say(2, 0x37, 2, *list().toIntArray())
            0x3C -> if (p[1] == 1) {
                val address = p.drop(2)
                devices.firstOrNull { text(it.address) == address && it.slot != 0 }?.let { playing = it.slot }
                say(2, 0x3D, 1, 0, *address.toIntArray())
                tellDevices()
            } else {
                move(p[2], p.drop(3))
            }
        }
    }

    /** Disconnects (0), connects (1) or forgets (2) a device: first "in progress", then the outcome. */
    private fun move(action: Int, address: List<Int>) {
        val family = action shl 4
        fun result(code: Int) = say(2, 0x3D, 2, action, family or code, *address.toIntArray())
        result(2)
        scope.launch {
            delay(deviceMs)
            val target = devices.firstOrNull { text(it.address) == address }
            val free = listOf(1, 2).firstOrNull { slot -> devices.none { it.slot == slot } }
            if (target == null || action == 1 && (free == null || refuses)) {
                result(1)
                return@launch
            }
            devices = when (action) {
                0 -> devices.map { if (it == target) it.copy(slot = 0) else it }
                1 -> devices.map { if (it == target) it.copy(slot = free!!) else it }
                else -> devices - target
            }
            if (devices.none { it.slot == playing }) playing = devices.firstOrNull { it.slot != 0 }?.slot ?: 0
            result(0)
            tellDevices()
            if (action != 1 && target.name == phone) hangUp()
        }
    }

    private fun list(): List<Int> = listOf(devices.size) + devices.flatMap { d ->
        text(d.address) + d.slot + listOf(16, 8, 0).map { d.deviceClass shr it and 0xFF } + text(d.name).size + text(d.name)
    } + playing

    private fun text(s: String): List<Int> = s.encodeToByteArray().map { it.toInt() and 0xFF }

    private val FUNCTIONS = listOf(
        f.CODEC_INDICATOR, f.BATTERY_LEVEL_INDICATOR, f.MODE_NC_ASM_NOISE_CANCELLING_DUAL_AMBIENT_SOUND_MODE_LEVEL_ADJUSTMENT, f.PRESET_EQ,
        f.UPSCALING_AUTO_OFF, f.PLAYBACK_CONTROL_BY_WEARING_REMOVING_HEADPHONE_ON_OFF, f.SMART_TALKING_MODE_TYPE2,
        f.AUTO_POWER_OFF_WITH_WEARING_DETECTION, f.ASSIGNABLE_SETTING, f.CONNECTION_MODE_SOUND_QUALITY_CONNECTION_QUALITY, f.GENERAL_SETTING_1,
        f.GENERAL_SETTING_2, f.POWER_OFF,
    )
    private val FUNCTIONS2 = listOf(
        f2.PAIRING_DEVICE_MANAGEMENT_WITH_BLUETOOTH_CLASS_OF_DEVICE_CLASSIC_BT, f2.SOURCE_SWITCH_CONTROL,
        f2.VOICE_GUIDANCE_SETTING_ONLY_ON_OFF_SWITCH, f2.VOICE_GUIDANCE_VOLUME_SETTING_MTK_FIXED_TO_5_STEPS,
    )
}

/** A link that never opens, for the connecting state. */
class DiallingLink : ControlLink {
    override suspend fun connect() = awaitCancellation()
    override suspend fun send(frame: ByteArray) = Unit
    override fun reads(): Flow<ByteArray> = throw IOException("not open")
    override fun close() = Unit
}
