// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.fake

import io.github.staninna.xm5.bluetooth.Conversation
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.SonyDevices
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.sony.Xm5Session
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole conversations, from the handshake on, with the headset the debug build uses. */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeHeadsetTest {
    private fun ascii(s: String) = s.encodeToByteArray().joinToString(" ") { "%02x".format(it) }

    /** Runs [block] once the session knows the headset, and ends the conversation after it. */
    private fun talk(block: TestScope.(FakeHeadset, Xm5Session, (Xm5Session.() -> io.github.staninna.xm5.sony.SonyOut?) -> Unit) -> Unit) = runTest {
        val fake = FakeHeadset(this)
        val link = fake.link()
        link.connect()
        val session = Xm5Session(2)
        val c = Conversation(link, session, onState = {}, onSpeakToChat = {})
        val run = launch { runCatching { c.run() } }
        advanceTimeBy(500)
        block(fake, session) { act ->
            c.enqueue(session.act())
            runCurrent()
        }
        run.cancel()
    }

    @Test
    fun theHandshakeEndsInAFullState() = talk { _, s, _ ->
        val h = s.state
        assertEquals("WH-1000XM5", h.modelName)
        assertEquals(72, h.battery)
        assertEquals(3, h.noiseModes.size)
        assertEquals(SonyNoise.Mode.NOISE_CANCELLING, h.noiseMode)
        assertEquals(listOf("Pixel", "Work laptop", "Tablet", "Old phone"), h.devices!!.devices.map { it.name })
        assertEquals(0xA1, h.eqSlot)
        assertTrue(h.groups.flatMap { it.settings }.any { it.key.endsWith("TOUCH_PANEL_SETTING") })
    }

    @Test
    fun aNoiseModeGoesToTheHeadset() = talk { fake, s, send ->
        send { setNoiseMode(SonyNoise.Mode.AMBIENT) }
        assertEquals("68 17 01 01 01 00 0c", fake.received.last())
        assertEquals(SonyNoise.Mode.AMBIENT, s.state.noiseMode)
    }

    @Test
    fun aThirdDeviceTakesThePlaceOfTheOneNotPlaying() = talk { fake, s, send ->
        val (phone, laptop, tablet) = fake.devices.map { it.address }
        send { switchTo(laptop, "Pixel") }
        advanceTimeBy(5_000)
        assertEquals(listOf(phone, laptop), s.state.devices!!.devices.filter { it.connected }.map { it.address })
        fake.received.clear()
        send { switchTo(tablet, "Pixel") }
        advanceTimeBy(1_000)
        assertEquals(tablet, s.state.devices!!.busy)
        advanceTimeBy(5_000)
        assertNull(s.state.devices!!.busy)
        assertEquals(listOf(phone, tablet), s.state.devices!!.devices.filter { it.connected }.map { it.address })
        assertEquals(
            listOf("T2 36 02", "T2 3c 02 00 ${ascii(laptop)}", "T2 3c 02 01 ${ascii(tablet)}", "T2 36 02"),
            fake.received.distinct().let { it + fake.received.last() },
        )
    }

    @Test
    fun aHeadsetThatNeverSaysHowConnectingWentIsNotWaitedForForever() = talk { fake, s, send ->
        fake.deviceMs = 60_000
        val laptop = fake.devices[1].address
        send { deviceAction(DeviceAction.CONNECT, laptop) }
        advanceTimeBy(19_000)
        assertEquals(laptop, s.state.devices!!.busy)
        advanceTimeBy(2_000)
        assertNull(s.state.devices!!.busy)
        assertEquals(SonyDevices.FAILED_NO_OUTCOME, s.state.devices!!.failure)
    }
}
