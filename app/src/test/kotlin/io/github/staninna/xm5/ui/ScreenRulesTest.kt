// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.Setting
import io.github.staninna.xm5.sony.SettingGroup
import io.github.staninna.xm5.sony.SettingTab
import io.github.staninna.xm5.sony.Xm5Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenRulesTest {
    private val ready = Setup(bluetoothAllowed = true, paired = true, bluetoothOn = true)

    @Test
    fun theFirstMissingThingGetsTheButton() {
        val off = LiveState()
        assertEquals(Help.ALLOW, helpFor(Setup(), off))
        assertEquals(Help.OPEN_PERMISSIONS, helpFor(Setup(permissionBlocked = true, bluetoothOn = false), off))
        assertEquals(Help.TURN_BLUETOOTH_ON, helpFor(ready.copy(bluetoothOn = false, paired = false), off))
        assertEquals(Help.PAIR, helpFor(ready.copy(paired = false), off))
        assertEquals(Help.CONNECT, helpFor(ready, off))
    }

    @Test
    fun nothingToHelpWithWhileConnectingOrConnected() {
        assertNull(helpFor(ready, LiveState(Link.CONNECTING)))
        assertNull(helpFor(ready, LiveState(Link.CONNECTED)))
    }

    @Test
    fun whatTheBigCardShowsIsNotListedAgain() {
        val groups = listOf(
            SettingGroup("power", SettingTab.DEVICE, listOf(Setting.Toggle("auto_off", true))),
            SettingGroup(
                "noise", SettingTab.HOME,
                listOf(
                    Setting.Choice(Xm5Session.NOISE_MODE_KEY, "ambient", listOf("ambient")),
                    Setting.Toggle(VOICE_FOCUS, false),
                    Setting.Toggle("wind", false),
                ),
            ),
            SettingGroup("ambient_sound", SettingTab.HOME, listOf(Setting.Toggle(VOICE_FOCUS, false))),
        )
        val shown = listed(groups)
        assertEquals(listOf("noise", "power"), shown.map { it.key })
        assertEquals(listOf("wind"), shown.first().settings.map { it.key })
    }
}
