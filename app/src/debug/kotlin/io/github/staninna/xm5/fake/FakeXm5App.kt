// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.fake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.staninna.xm5.Xm5App
import io.github.staninna.xm5.bluetooth.AndroidHeadset
import io.github.staninna.xm5.bluetooth.HeadsetAccess
import io.github.staninna.xm5.bluetooth.OpenedLink
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * The debug build's application: the real headset, or a fake one once [FakeReceiver] is told a state. With the fake:
 *
 *     adb shell am broadcast -n io.github.staninna.xm5.dev/io.github.staninna.xm5.fake.FakeReceiver --es state connected
 */
class FakeXm5App : Xm5App() {
    private val prefs by lazy { getSharedPreferences("fake", MODE_PRIVATE) }

    /** The state the fake is in, or null for the real headset. Kept, so it survives the process. */
    var state: String?
        get() = prefs.getString("state", null)
        set(value) = prefs.edit().putString("state", value).apply()

    val fake: FakeHeadset by lazy { FakeHeadset(scope) }
    private val real by lazy { AndroidHeadset(this, pairing) }

    override val headset: HeadsetAccess = object : HeadsetAccess {
        override fun allowed() = real.allowed()
        override fun bluetoothOn() = if (state == null) real.bluetoothOn() else state != "bluetooth_off"
        override fun paired() = if (state == null) real.paired() else state != "unpaired"
        override fun phoneName() = if (state == null) real.phoneName() else "Pixel"
        override suspend fun withPhone() = if (state == null) real.withPhone() else state !in setOf("away", "bluetooth_off", "unpaired")

        override suspend fun open(log: (String) -> Unit): OpenedLink {
            if (state == null) return real.open(log)
            delay(800)
            // Also when it went away while the call was still going out.
            if (state !in setOf("connected", "connecting", "silent")) throw IOException("read failed, socket might closed or timeout, read ret: -1")
            val link = if (state == "connecting") DiallingLink() else fake.link()
            link.connect()
            return OpenedLink(link, 2, "Fake")
        }
    }
}

/**
 * Puts the fake headset in a state (`--es state`): connected, connecting, silent, no_channel, away, bluetooth_off,
 * unpaired, or real for the real headset again. `--es play laptop` or `--es play phone` says which device plays,
 * `--es places full` fills both places, `--es refuse yes` makes connecting a device fail, `--ei battery 9` and
 * `--ez charging true` set the battery, `--ei noise 0|1|2` presses the button (cancelling, ambient, off).
 */
class FakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.xm5 as? FakeXm5App ?: return
        val fake = app.fake
        intent.getStringExtra("play")?.let { who ->
            fake.devices = fake.devices.map { if (it.name == "Work laptop") it.copy(slot = if (who == "laptop") 2 else it.slot) else it }
            fake.playing = if (who == "laptop") 2 else 1
            fake.tellDevices()
        }
        intent.getStringExtra("places")?.let {
            fake.devices = fake.devices.map { if (it.name == "Work laptop") it.copy(slot = 2) else it }
            fake.tellDevices()
        }
        intent.getStringExtra("refuse")?.let { fake.refuses = it == "yes" }
        if (intent.hasExtra("battery")) {
            fake.set(1, 0x22, 0, intent.getIntExtra("battery", 72), if (intent.getBooleanExtra("charging", false)) 1 else 0)
        }
        when (intent.getIntExtra("noise", -1)) {
            0 -> fake.set(1, 0x66, 0x17, 1, 1, 0, 0, 12)
            1 -> fake.set(1, 0x66, 0x17, 1, 1, 1, 0, 12)
            2 -> fake.set(1, 0x66, 0x17, 1, 0, 0, 0, 12)
        }
        val state = intent.getStringExtra("state") ?: return
        app.state = state.takeIf { it != "real" }
        fake.silent = state == "silent"
        if (state == "away" || state == "bluetooth_off" || state == "no_channel" || state == "unpaired") fake.hangUp()
        if (state == "connected") app.connectWhenWithPhone()
    }
}
