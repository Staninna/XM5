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
        val address = ascii(laptop).toIntArray()
        assertEquals(out(0x3C, 2, 0, *address, table = 2), listed().deviceAction(DeviceAction.DISCONNECT, laptop))
        assertEquals(out(0x3C, 2, 2, *address, table = 2), listed().deviceAction(DeviceAction.UNPAIR, laptop))
        assertEquals(out(0x3C, 1, *ascii(phone).toIntArray(), table = 2), listed().deviceAction(DeviceAction.PLAY, phone))
        assertEquals(out(0x3C, 2, 1, *ascii(tablet).toIntArray(), table = 2), listed().deviceAction(DeviceAction.CONNECT, tablet))
        val s = listed()
        assertNull("already connected", s.deviceAction(DeviceAction.CONNECT, laptop))
        assertNull("already playing", s.deviceAction(DeviceAction.PLAY, laptop))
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

    /** A session that has the list: the phone and the laptop connected, [playing] is the slot that plays. */
    private fun listed(playing: Int = 2) = session().also {
        it.receive(message(*list(0x37, playing), table = 2))
        it.takeOutbox()
    }

    /** A list with the phone in place 1, and the laptop and the tablet in the places given (0 is not connected). */
    private fun places(laptopSlot: Int, tabletSlot: Int, playing: Int) = message(
        *(
            listOf(0x37, 2, 3) + device(phone, 1, "Pixel") + device(laptop, laptopSlot, "Laptop") + device(tablet, tabletSlot, "Tablet") + playing
            ).toIntArray(),
        table = 2,
    )

    private fun result(action: Int, code: Int, address: String) = message(0x3D, 2, action, code, *ascii(address).toIntArray(), table = 2)

    private val readTheList = out(0x36, 2, table = 2)
    private fun act(action: Int, address: String) = out(0x3C, 2, action, *ascii(address).toIntArray(), table = 2)

    @Test
    fun oneThingAtATimeUntilTheHeadsetSaysHowItWent() {
        val s = listed()
        assertNull(s.moving)
        s.deviceAction(DeviceAction.CONNECT, tablet)
        assertEquals(tablet, s.state.devices!!.busy)
        assertNull("still at it", s.deviceAction(DeviceAction.DISCONNECT, laptop))
        val before = s.moving
        s.receive(result(1, 0x12, tablet))
        assertEquals("in progress", tablet, s.state.devices!!.busy)
        assertTrue("a sign of life starts the wait again", s.moving != before)
        s.receive(result(1, 0x10, tablet))
        assertNull(s.state.devices!!.busy)
        assertTrue(s.state.devices!!.devices.last().connected)
        assertEquals(listOf(readTheList), s.takeOutbox())
    }

    @Test
    fun aHeadsetThatNeverSaysHowItWentEndsTheWait() {
        val s = listed()
        assertNull("nothing to wait for", s.devicesTimeout())
        s.deviceAction(DeviceAction.CONNECT, tablet)
        assertEquals(readTheList, s.devicesTimeout())
        assertNull(s.state.devices!!.busy)
        assertNull(s.moving)
        assertEquals(SonyDevices.FAILED_NO_OUTCOME, s.state.devices!!.failure)
    }

    @Test
    fun switchingToAConnectedDevicePlaysFromIt() {
        val s = listed(playing = 1)
        assertEquals("a fresh list first", readTheList, s.switchTo(laptop, "Pixel"))
        assertEquals(laptop, s.state.devices!!.busy)
        s.receive(places(2, 0, playing = 1))
        assertEquals(listOf(out(0x3C, 1, *ascii(laptop).toIntArray(), table = 2)), s.takeOutbox())
        s.receive(message(0x3D, 1, 0, *ascii(laptop).toIntArray(), table = 2))
        assertNull(s.state.devices!!.busy)
        assertEquals("Laptop", s.state.devices!!.devices.single { it.playing }.name)
    }

    @Test
    fun switchingWithAFreePlaceConnects() {
        val s = listed()
        s.switchTo(tablet, "Pixel")
        s.receive(places(0, 0, playing = 1))
        assertEquals(listOf(act(1, tablet)), s.takeOutbox())
        // The list can say it before the result does.
        s.receive(places(0, 2, playing = 1))
        assertNull(s.state.devices!!.busy)
        assertTrue(s.takeOutbox().isEmpty())
    }

    @Test
    fun switchingWithBothPlacesTakenLetsGoOfTheOneThatIsNotPlaying() {
        val s = listed()
        s.switchTo(tablet, "Pixel")
        s.receive(places(2, 0, playing = 1))
        assertEquals("the laptop is not playing", listOf(act(0, laptop)), s.takeOutbox())
        assertEquals("the tablet is where it goes", tablet, s.state.devices!!.busy)
        s.receive(result(0, 0x02, laptop))
        assertTrue("not before the place is free", s.takeOutbox().isEmpty())
        s.receive(result(0, 0x00, laptop))
        assertEquals(listOf(act(1, tablet)), s.takeOutbox())
        s.receive(result(1, 0x10, tablet))
        assertEquals(listOf(readTheList), s.takeOutbox())
        assertNull(s.state.devices!!.failure)
    }

    @Test
    fun aPlaceThatDoesNotComeFreeEndsTheSwitch() {
        val s = listed()
        s.switchTo(tablet, "Pixel")
        s.receive(places(2, 0, playing = 1))
        s.takeOutbox()
        s.receive(result(0, 0x01, laptop))
        assertEquals("no connect", listOf(readTheList), s.takeOutbox())
        assertEquals(SonyDevices.FAILED_DISCONNECT, s.state.devices!!.failure)
        assertNull(s.state.devices!!.busy)
    }

    @Test
    fun thisPhoneIsNeverLetGo() {
        val s = listed()
        s.switchTo(tablet, "Pixel")
        s.receive(places(2, 0, playing = 2))
        assertTrue("the laptop plays, so the place to give up is this phone's", s.takeOutbox().isEmpty())
        assertEquals(SonyDevices.FAILED_THIS_PHONE, s.state.devices!!.failure)
        // Nothing plays: the laptop goes.
        s.switchTo(tablet, "Pixel")
        s.receive(places(2, 0, playing = 0))
        assertEquals(listOf(act(0, laptop)), s.takeOutbox())
    }

    @Test
    fun theKindOfDeviceIsInItsClass() {
        assertEquals(DeviceKind.PHONE, DeviceKind.of(0x5A020C))
        assertEquals(DeviceKind.COMPUTER, DeviceKind.of(0x2A010C))
        assertEquals(DeviceKind.TABLET, DeviceKind.of(0x5A011C))
        assertEquals(DeviceKind.OTHER, DeviceKind.of(0x240404))
        assertEquals(DeviceKind.PHONE, listed().state.devices!!.devices.first().kind)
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
