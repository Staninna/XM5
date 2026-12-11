// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingTest {
    @Test
    fun picksThePairedHeadsetNotItsLeAudioSide() {
        val devices = listOf(
            "AA:00:00:00:00:01" to "Car",
            "AA:00:00:00:00:02" to "LE_WH-1000XM5",
            "AA:00:00:00:00:03" to "WH-1000XM5",
        )
        assertEquals("AA:00:00:00:00:03", Pairing.pickHeadset(devices))
    }

    @Test
    fun noneWhenNotPaired() {
        assertNull(Pairing.pickHeadset(listOf("AA:00:00:00:00:01" to "WF-1000XM5", "AA:00:00:00:00:04" to null)))
    }
}
