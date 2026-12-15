// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.sony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Multipoint device management on table 2, in the layouts libmdr documents. */
class SonyDevicesTest {
    private val phone = "AA:BB:CC:DD:EE:01"
    private val laptop = "AA:BB:CC:DD:EE:02"
    private val tablet = "AA:BB:CC:DD:EE:03"

    private fun ascii(s: String) = s.encodeToByteArray().map { it.toInt() }

    /** One device of a type 2 list: address, slot, three class bytes, name. */
    private fun device(address: String, slot: Int, name: String) =
        ascii(address) + slot + listOf(0x5A, 0x02, 0x0C) + name.encodeToByteArray().size + ascii(name)

    private fun list(command: Int, playing: Int) = (
        listOf(command, 2, 3) + device(phone, 1, "Pixel") + device(laptop, 2, "Laptop") + device(tablet, 0, "Tablet") + playing
        ).toIntArray()

    /** A set 2 session whose table 2 lists device management (with class of device) and the choice of player. */
    private fun session(): Xm5Session {
        val s = Xm5Session(2)
        s.receive(message(0x01, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00))
        s.receive(message(0x07, 0x00, 0x00))
        s.takeOutbox()
        s.receive(message(0x07, 0x00, 2, 0x32, 0, 0x31, 0, table = 2))
        return s
    }

    @Test
    fun readsPairingModeThenTheList() {
        val s = session()
        assertEquals(listOf(out(0x32, 2, table = 2), out(0x36, 2, table = 2)), s.takeOutbox())
        assertEquals("known before its list", DeviceList(canChoosePlayer = true), s.state.devices)
        s.receive(message(0x33, 2, 1, 0, table = 2))
        assertTrue(s.state.devices!!.pairingMode)
        s.receive(message(*list(0x37, 2), table = 2))
        val d = s.state.devices!!.devices
        assertEquals(listOf("Pixel", "Laptop", "Tablet"), d.map { it.name })
        assertEquals(listOf(true, true, false), d.map { it.connected })
        assertEquals("slot 2 plays", listOf(false, true, false), d.map { it.playing })
    }

    @Test
    fun noDeviceManagementWithoutItsFunction() {
        val s = Xm5Session(2)
        s.receive(message(0x07, 0x00, 1, 0x55, 0, table = 2))
        assertNull(s.state.devices)
        assertNull(s.setPairingMode(true))
        assertNull(s.devicesRequest())
    }

    @Test
    fun actionsFitTheDevice() {
        val s = session()
        s.receive(message(*list(0x37, 2), table = 2))
        val address = ascii(laptop).toIntArray()
        assertEquals(out(0x3C, 2, 0, *address, table = 2), s.deviceAction(DeviceAction.DISCONNECT, laptop))
        assertEquals(out(0x3C, 2, 2, *address, table = 2), s.deviceAction(DeviceAction.UNPAIR, laptop))
        assertNull("already connected", s.deviceAction(DeviceAction.CONNECT, laptop))
        assertNull("already playing", s.deviceAction(DeviceAction.PLAY, laptop))
        assertEquals(out(0x3C, 1, *ascii(phone).toIntArray(), table = 2), s.deviceAction(DeviceAction.PLAY, phone))
        assertEquals(out(0x3C, 2, 1, *ascii(tablet).toIntArray(), table = 2), s.deviceAction(DeviceAction.CONNECT, tablet))
        assertNull("not connected", s.deviceAction(DeviceAction.PLAY, tablet))
        assertNull("not in the list", s.deviceAction(DeviceAction.CONNECT, "11:22:33:44:55:66"))
        assertEquals(out(0x34, 2, 1, 0, table = 2), s.setPairingMode(true))
        assertTrue(s.state.devices!!.pairingMode)
    }

    @Test
    fun resultsUpdateTheList() {
        val s = session()
        s.receive(message(*list(0x37, 2), table = 2))
        s.takeOutbox()
        // Disconnected: read the list again.
        s.receive(message(0x3D, 2, 0, 0x00, *ascii(laptop).toIntArray(), table = 2))
        assertNull(s.state.devices!!.failure)
        assertEquals(listOf(out(0x36, 2, table = 2)), s.takeOutbox())
        // A connection error.
        s.receive(message(0x3D, 2, 1, 0x11, *ascii(tablet).toIntArray(), table = 2))
        assertEquals(SonyDevices.FAILED_CONNECT, s.state.devices!!.failure)
        // Busy, and still in progress (nothing yet).
        s.takeOutbox()
        s.receive(message(0x3D, 2, 1, 0x12, *ascii(tablet).toIntArray(), table = 2))
        assertTrue(s.takeOutbox().isEmpty())
        s.receive(message(0x3D, 2, 1, 0x13, *ascii(tablet).toIntArray(), table = 2))
        assertEquals(SonyDevices.FAILED_BUSY, s.state.devices!!.failure)
        // The phone plays now.
        s.receive(message(0x3D, 1, 0, *ascii(phone).toIntArray(), table = 2))
        assertEquals(listOf(true, false, false), s.state.devices!!.devices.map { it.playing })
        assertNull(s.state.devices!!.failure)
        s.receive(message(0x3D, 1, 2, *ascii(laptop).toIntArray(), table = 2))
        assertEquals(SonyDevices.FAILED_PLAY_CALL, s.state.devices!!.failure)
    }

    @Test
    fun aListThatDoesNotAddUpIsIgnored() {
        assertNull(SonyDevices.readList(2, list(0x37, 2).dropLast(5).map { it.toByte() }.toByteArray()))
        assertNull("another type", SonyDevices.readList(0, list(0x37, 2).map { it.toByte() }.toByteArray()))
        val withoutClass = (listOf(0x39, 0, 1) + ascii(phone) + 0 + 3 + ascii("Mac") + 0).map { it.toByte() }.toByteArray()
        val read = SonyDevices.readList(0, withoutClass)!!
        assertEquals(listOf(PairedDevice(phone, "Mac", connected = false, playing = false)), read)
        assertFalse(read.single().playing)
    }
}
