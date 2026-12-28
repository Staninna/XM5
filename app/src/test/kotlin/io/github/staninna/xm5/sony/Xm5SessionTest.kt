// SPDX-License-Identifier: GPL-3.0-or-later
// The byte layouts in these cases come from PairFree's SonyTest.kt (SonySessionTest; https://github.com/Omega-Destroyer/PairFree,
// GPL-3.0-or-later, commit 401e377), adapted to Xm5Session's smaller surface.

package io.github.staninna.xm5.sony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One XM5 connection on table set 2, against the layouts read from Sony's app. */
class Xm5SessionTest {
    private val f = SonyFunction.Set2

    /** A set 2 session that has listed [functions] (each with version 0). */
    private fun set2(vararg functions: Int): Xm5Session {
        val s = Xm5Session(2)
        s.receive(message(0x01, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00))
        s.takeOutbox()
        s.receive(message(*(intArrayOf(0x07, 0x00, functions.size) + functions.flatMap { listOf(it, 0) })))
        return s
    }

    @Test
    fun startsWithTheProtocolRequest() {
        assertEquals(listOf(out(0x00, 0x00)), Xm5Session(2).start())
    }

    @Test
    fun readsWhatTheHeadsetLists() {
        val s = set2(
            f.BATTERY_LEVEL_INDICATOR, f.MODE_NC_ASM_NOISE_CANCELLING_DUAL_AMBIENT_SOUND_MODE_LEVEL_ADJUSTMENT, f.PRESET_EQ,
            f.SMART_TALKING_MODE_TYPE2, f.AUTO_POWER_OFF_WITH_WEARING_DETECTION,
        )
        assertEquals(
            listOf(
                out(0x22, 0x00), out(0x66, 0x17), out(0x50, 0x00), out(0x5A, 0x00), out(0x56, 0x00), out(0xF6, 0x0C),
                out(0x20, 0x05), out(0x26, 0x05),
            ),
            s.takeOutbox(),
        )
        assertTrue(s.state.functionsKnown)
        assertEquals(listOf(out(0x22, 0x00)), s.batteryRequests())
        assertEquals(out(0xF6, 0x0C), s.speakToChatRequest())
    }

    @Test
    fun nothingIsShownThatTheHeadsetDoesNotList() {
        val s = set2(f.BATTERY_LEVEL_INDICATOR)
        assertNull(s.speakToChatRequest())
        assertNull(s.setSpeakToChat(false))
        assertNull(s.setNoiseCancelling(true))
        assertNull(s.change(SettingChange.Choice(SonyAutoOff.KEY, "never")))
        assertNull(s.change(SettingChange.Toggle(Xm5Session.GS_KEY + "TOUCH_PANEL_SETTING", false)))
        assertNull(s.eqPreset(0x10))
        assertNull(s.state.noiseCancelling)
        assertNull(s.state.eq)
        assertTrue(s.state.groups.isEmpty())
    }

    @Test
    fun theModelNameAndFirmware() {
        val s = Xm5Session(2)
        s.receive(message(0x05, 0x01, 10, *"WH-1000XM5".encodeToByteArray().map { it.toInt() }.toIntArray()))
        s.receive(message(0x05, 0x02, 5, *"1.1.3".encodeToByteArray().map { it.toInt() }.toIntArray()))
        assertEquals("WH-1000XM5", s.state.modelName)
        assertEquals("1.1.3", s.state.firmware)
    }

    @Test
    fun batteryAndCharging() {
        val s = set2(f.BATTERY_LEVEL_INDICATOR)
        s.receive(message(0x23, 0x00, 70, 1))
        assertEquals(70, s.state.battery)
        assertEquals(true, s.state.charging)
        s.receive(message(0x25, 0x00, 69, 0))
        assertEquals(69, s.state.battery)
        assertEquals(false, s.state.charging)
        // With thresholds: type 8, two more bytes after level and charging.
        val t = set2(f.BATTERY_LEVEL_WITH_THRESHOLD)
        assertEquals(listOf(out(0x22, 0x08)), t.batteryRequests())
        t.receive(message(0x23, 0x08, 55, 0, 20, 20))
        assertEquals(55, t.state.battery)
    }

    @Test
    fun noiseCancellingIsOnOrTheHeadsetsOff() {
        val s = set2(f.MODE_NC_ASM_NOISE_CANCELLING_DUAL_AMBIENT_SOUND_MODE_LEVEL_ADJUSTMENT)
        // 0x17: changed, on, ambient (1), voice off, level 12.
        s.receive(message(0x67, 0x17, 0x01, 0x01, 0x01, 0x00, 12))
        assertEquals("ambient is not noise cancelling", false, s.state.noiseCancelling)
        assertEquals(out(0x68, 0x17, 0x01, 0x01, 0x00, 0x00, 12), s.setNoiseCancelling(true))
        assertEquals(true, s.state.noiseCancelling)
        // Off is the headset's off mode, not ambient sound.
        assertEquals(out(0x68, 0x17, 0x01, 0x00, 0x00, 0x00, 12), s.setNoiseCancelling(false))
        assertEquals(false, s.state.noiseCancelling)
        // A notification replaces what showed.
        s.receive(message(0x69, 0x17, 0x01, 0x01, 0x00, 0x00, 5))
        assertEquals(true, s.state.noiseCancelling)
    }

    @Test
    fun speakToChatReadsAndWritesAsSonysApp() {
        val s = set2(f.SMART_TALKING_MODE_TYPE2)
        s.takeOutbox()
        // Set 2's on is 0: mode, then preview.
        s.receive(message(0xF7, 0x0C, 0x00, 0x01))
        assertEquals(true, s.state.speakToChat)
        assertEquals(out(0xF8, 0x0C, 0x01, 0x01), s.setSpeakToChat(false))
        assertEquals(false, s.state.speakToChat)
        // A notification, as the headset sends when it turns it on by itself.
        s.receive(message(0xF9, 0x0C, 0x00, 0x01))
        s.receive(message(0xF9, 0x0C, 0x01, 0x01))
        assertEquals(listOf(true, true, false), s.takeSpeakToChatReadings())
        assertEquals(emptyList<Boolean>(), s.takeSpeakToChatReadings())
        // The WF-1000XM5 report (data/sony/reports/WF-1000XM5_6.1.0.txt) answers f7 0c 01 01: off.
        s.receive(message(0xF7, 0x0C, 0x01, 0x01))
        assertEquals(false, s.state.speakToChat)
        // Other SYSTEM types are not Speak-to-Chat.
        s.receive(message(0xF7, 0x01, 0x00, 0x01))
        assertEquals(listOf(false), s.takeSpeakToChatReadings())
    }

    @Test
    fun speakToChatOfTheFirstType() {
        val s = set2(f.SMART_TALKING_MODE_TYPE1)
        assertEquals(out(0xF6, 0x02), s.speakToChatRequest())
        assertEquals(out(0xF8, 0x02, 0x01, 0x01), s.setSpeakToChat(false))
        assertEquals(out(0xF8, 0x02, 0x00, 0x01), s.setSpeakToChat(true))
    }

    /** The setting with [key], or null. */
    private fun Xm5Session.setting(key: String): Setting? = state.groups.flatMap { it.settings }.firstOrNull { it.key == key }

    private fun Xm5Session.autoOff(): String? = (setting(SonyAutoOff.KEY) as? Setting.Choice)?.value

    @Test
    fun autoPowerOffIsAChoice() {
        val s = set2(f.AUTO_POWER_OFF, f.AUTO_POWER_OFF_WITH_WEARING_DETECTION)
        assertEquals(listOf(out(0x20, 0x05), out(0x26, 0x05)), s.takeOutbox())
        assertNull("nothing until the headset answers", s.autoOff())
        // The WF-1000XM5 report: when taken off and never.
        s.receive(message(0x21, 0x05, 0x02, 0x10, 0x11))
        s.receive(message(0x27, 0x05, 0x10, 0x00))
        assertEquals("when_taken_off", s.autoOff())
        assertEquals(listOf(out(0x28, 0x05, 0x11, 0x00)), s.change(SettingChange.Choice(SonyAutoOff.KEY, "never")))
        assertEquals("never", s.autoOff())
        s.receive(message(0x29, 0x05, 0x10, 0x00))
        assertEquals("a notification updates it", "when_taken_off", s.autoOff())
        assertNull("only what the headset offers", s.change(SettingChange.Choice(SonyAutoOff.KEY, "5")))
    }

    @Test
    fun theEqualizerFromWhatTheHeadsetSays() {
        val s = set2(f.PRESET_EQ)
        s.takeOutbox()
        // Capability: 6 values, 21 steps, Off (no name) and Bright (named), then Custom.
        s.receive(message(0x51, 0x00, 6, 21, 3, 0x00, 0, 0x10, 2, 'B'.code, 'r'.code, 0xA0, 0))
        // Band information: Clear Bass, then 400 Hz, 1 kHz, 2500 Hz, 6300 Hz, 16 kHz.
        s.receive(message(0x5B, 0x00, 6, 0x10, 0, 1, 0x01, 0x01, 0x90, 0x02, 0, 1, 0x01, 0x09, 0xC4, 0x01, 0x18, 0x9C, 0x02, 0, 16))
        s.receive(message(0x57, 0x00, 0x10, 6, 12, 10, 11, 9, 10, 13))
        val eq = s.state.eq!!
        assertEquals(listOf(0x00 to "Off", 0x10 to "Br", 0xA0 to "Custom"), eq.presets)
        assertEquals(listOf(400, 1000, 2500, 6300, 16000), eq.frequencies)
        assertEquals(2, eq.clearBass)
        assertEquals(listOf(0, 1, -1, 0, 3), eq.gains)
        // A preset: its id, no values. The user's curve: Custom (A0) with every value, Clear Bass first.
        assertEquals(out(0x58, 0x00, 0x10, 0), s.eqPreset(0x10))
        assertEquals(out(0x58, 0x00, 0xA0, 6, 12, 15, 5, 10, 10, 10), s.eqCurve(listOf(5, -5, 0, 0, 0)))
        assertEquals(out(0x58, 0x00, 0xA0, 6, 7, 15, 5, 10, 10, 10), s.eqClearBass(-3))
        assertTrue(s.state.eq!!.holdsCustom)
        assertNull("not one of theirs", s.eqPreset(0x77))
        assertNull("one value per band", s.eqCurve(listOf(1, 2)))
    }

    @Test
    fun theEqualizerWritesIntoTheUserSettingTheHeadsetHolds() {
        val s = set2(f.PRESET_EQ)
        s.receive(message(0x51, 0x00, 6, 21, 3, 0x00, 0, 0xA1, 0, 0xA2, 0))
        s.receive(message(0x5B, 0x00, 6, 0x10, 0, 1, 0x01, 0x01, 0x90, 0x02, 0, 1, 0x01, 0x09, 0xC4, 0x01, 0x18, 0x9C, 0x02, 0, 16))
        s.receive(message(0x57, 0x00, 0xA1, 6, 10, 10, 10, 10, 10, 10))
        assertEquals(out(0x58, 0x00, 0xA1, 6, 10, 15, 5, 10, 10, 10), s.eqCurve(listOf(5, -5, 0, 0, 0)))
    }

    /** A headset with an equalizer that lists [presets] and holds [held], flat. */
    private fun equalizer(presets: List<Int>, held: Int, lastEqSlot: Int? = null): Xm5Session {
        val s = Xm5Session(2, lastEqSlot)
        s.receive(message(0x01, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00))
        s.receive(message(0x07, 0x00, 1, f.PRESET_EQ, 0))
        s.receive(message(0x51, 0x00, 6, 21, presets.size, *presets.flatMap { listOf(it, 0) }.toIntArray()))
        s.receive(message(0x5B, 0x00, 6, 0x10, 0, 1, 0x01, 0x01, 0x90, 0x02, 0, 1, 0x01, 0x09, 0xC4, 0x01, 0x18, 0x9C, 0x02, 0, 16))
        s.receive(message(0x57, 0x00, held, 6, 10, 10, 10, 10, 10, 10))
        return s
    }

    @Test
    fun aSlotOfTheUsersOwnIsSelectedLikeAPreset() {
        val s = equalizer(listOf(0x10, 0xA0, 0xA1, 0xA2), held = 0x10)
        assertEquals(out(0x58, 0x00, 0xA2, 0), s.eqPreset(0xA2))
        assertEquals(0xA2, s.state.eqSlot)
    }

    @Test
    fun aSliderMovedOnAPresetWritesToTheSlotUsedLast() {
        val s = equalizer(listOf(0x10, 0xA0, 0xA1, 0xA2), held = 0xA2)
        s.eqPreset(0x10)
        assertEquals("still the slot from before", 0xA2, s.state.eqSlot)
        assertEquals(out(0x58, 0x00, 0xA2, 6, 10, 15, 10, 10, 10, 10), s.eqCurve(listOf(5, 0, 0, 0, 0)))
        s.eqPreset(0x10)
        assertEquals(out(0x58, 0x00, 0xA2, 6, 13, 15, 10, 10, 10, 10), s.eqClearBass(3))
        // Known from an earlier connection.
        val t = equalizer(listOf(0x10, 0xA0, 0xA1, 0xA2), held = 0x10, lastEqSlot = 0xA1)
        assertEquals(out(0x58, 0x00, 0xA1, 6, 10, 15, 10, 10, 10, 10), t.eqCurve(listOf(5, 0, 0, 0, 0)))
    }

    @Test
    fun onlySlotsTheHeadsetListsAreWrittenTo() {
        val s = equalizer(listOf(0x10, 0xA1), held = 0x10, lastEqSlot = 0xA5)
        assertEquals(0xA1, s.state.eqSlot)
        val none = equalizer(listOf(0x10), held = 0x10, lastEqSlot = 0xA1)
        assertNull(none.state.eqSlot)
        assertEquals("Custom, as before", out(0x58, 0x00, 0xA0, 6, 10, 15, 10, 10, 10, 10), none.eqCurve(listOf(5, 0, 0, 0, 0)))
    }

    @Test
    fun theThreeNoiseModes() {
        val s = set2(f.MODE_NC_ASM_NOISE_CANCELLING_DUAL_AMBIENT_SOUND_MODE_LEVEL_ADJUSTMENT)
        assertNull("nothing is sent before the headset said what it holds", s.setNoiseMode(SonyNoise.Mode.AMBIENT))
        s.receive(message(0x67, 0x17, 0x01, 0x01, 0x00, 0x00, 12))
        assertEquals(listOf(SonyNoise.Mode.NOISE_CANCELLING, SonyNoise.Mode.AMBIENT, SonyNoise.Mode.OFF), s.state.noiseModes)
        assertEquals(SonyNoise.Mode.NOISE_CANCELLING, s.state.noiseMode)
        assertEquals(out(0x68, 0x17, 0x01, 0x01, 0x01, 0x00, 12), s.setNoiseMode(SonyNoise.Mode.AMBIENT))
        assertEquals(SonyNoise.Mode.AMBIENT, s.state.noiseMode)
        assertEquals(false, s.state.noiseCancelling)
        assertEquals(out(0x68, 0x17, 0x01, 0x00, 0x01, 0x00, 12), s.setNoiseMode(SonyNoise.Mode.OFF))
        assertEquals(SonyNoise.Mode.OFF, s.state.noiseMode)
    }

    @Test
    fun aHeadsetWithoutAmbientSoundHasTwoModes() {
        val s = set2(f.NOISE_CANCELLING_ONOFF)
        s.receive(message(0x67, 0x01, 0x01, 0x01, 0x01))
        assertEquals(listOf(SonyNoise.Mode.NOISE_CANCELLING, SonyNoise.Mode.OFF), s.state.noiseModes)
        assertNull(s.setNoiseMode(SonyNoise.Mode.AMBIENT))
    }

    @Test
    fun framesAreAcknowledgedAndResendsHandledOnce() {
        val s = set2(f.SMART_TALKING_MODE_TYPE2)
        val frame = SonyFrame.build(SonyWire.TABLE1, 0, hex("f7 0c 00 01"))
        val fed = s.feed(frame)
        assertTrue(fed.changed)
        assertEquals(1, fed.replies.size)
        val again = s.feed(frame)
        assertFalse("a resend changes nothing", again.changed)
        assertEquals("but is acknowledged", 1, again.replies.size)
        assertEquals(listOf(true), s.takeSpeakToChatReadings())
        // Their ACK answers the message waiting.
        s.bytes(out(0xF6, 0x0C))
        assertTrue(s.feed(SonyFrame.build(SonyWire.ACK, 1, ByteArray(0))).acked)
    }

    @Test
    fun generalSettingsAreSwitches() {
        // From PairFree's generalSettings case: two general settings, described in English, then their values.
        val s = set2(f.GENERAL_SETTING_1, f.GENERAL_SETTING_2)
        assertEquals(listOf(out(0xD0, 0xD1, 0x01), out(0xD0, 0xD2, 0x01)), s.takeOutbox())
        val multipoint = "MULTIPOINT_SETTING".encodeToByteArray().map { it.toInt() }
        s.receive(message(0xD1, 0xD1, 0x00, 0x01, multipoint.size, *multipoint.toIntArray(), 0x00))
        assertEquals(listOf(out(0xD6, 0xD1)), s.takeOutbox())
        val touch = "TOUCH_PANEL_SETTING".encodeToByteArray().map { it.toInt() }
        s.receive(message(0xD1, 0xD2, 0x00, 0x01, touch.size, *touch.toIntArray(), 0x00))
        assertEquals(listOf(out(0xD6, 0xD2)), s.takeOutbox())
        val key = Xm5Session.GS_KEY + "TOUCH_PANEL_SETTING"
        assertNull(s.setting(key))
        s.receive(message(0xD7, 0xD2, 0x00, 0x00))
        assertEquals("0 is on", true, (s.setting(key) as Setting.Toggle).on)
        assertEquals(listOf(out(0xD8, 0xD2, 0x00, 0x01)), s.change(SettingChange.Toggle(key, false)))
        assertEquals(false, (s.setting(key) as Setting.Toggle).on)
        s.receive(message(0xD9, 0xD2, 0x00, 0x00))
        assertEquals("the headset's notification", true, (s.setting(key) as Setting.Toggle).on)
        s.receive(message(0xD7, 0xD1, 0x00, 0x01))
        assertEquals(false, (s.setting(Xm5Session.GS_KEY + "MULTIPOINT_SETTING") as Setting.Toggle).on)
    }

    @Test
    fun theNoiseModeIsAChoice() {
        val s = set2(f.MODE_NC_ASM_NOISE_CANCELLING_DUAL_AMBIENT_SOUND_MODE_LEVEL_ADJUSTMENT)
        s.takeOutbox()
        assertNull(s.change(SettingChange.Choice(Xm5Session.NOISE_MODE_KEY, "nonsense")))
    }

    @Test
    fun theLogNamesCommands() {
        val line = SonyNames.describe(2, 1, byteArrayOf(0x22, 0x00))
        assertTrue(line, line.isNotBlank() && line.contains("22 00", ignoreCase = true))
    }
}

class SpeakToChatWatchdogTest {
    private val turnOff = SpeakToChatWatchdog.Action.TurnOff(newIncident = true)
    private val again = SpeakToChatWatchdog.Action.TurnOff(newIncident = false)
    private val none = SpeakToChatWatchdog.Action.None

    @Test
    fun offIsLeftAlone() {
        val w = SpeakToChatWatchdog()
        assertEquals(none, w.onReading(on = false, enabled = true, nowMs = 0))
    }

    @Test
    fun onIsTurnedOffAndCountedOnce() {
        val w = SpeakToChatWatchdog(retryAfterMs = 3_000)
        assertEquals(turnOff, w.onReading(on = true, enabled = true, nowMs = 0))
        // The reply to our read and the headset's own notification come in before it is off: no second send.
        assertEquals(none, w.onReading(on = true, enabled = true, nowMs = 500))
        // Still on later: send again, but it is the same incident.
        assertEquals(again, w.onReading(on = true, enabled = true, nowMs = 3_000))
        // Off, then on again: a new incident.
        assertEquals(none, w.onReading(on = false, enabled = true, nowMs = 3_200))
        assertEquals(turnOff, w.onReading(on = true, enabled = true, nowMs = 3_300))
    }

    @Test
    fun disabledDoesNothing() {
        val w = SpeakToChatWatchdog()
        assertEquals(none, w.onReading(on = true, enabled = false, nowMs = 0))
        // Turned on while Speak-to-Chat is on: it acts at the next reading.
        assertEquals(turnOff, w.onReading(on = true, enabled = true, nowMs = 1))
    }

    @Test
    fun resetStartsOver() {
        val w = SpeakToChatWatchdog()
        assertEquals(turnOff, w.onReading(on = true, enabled = true, nowMs = 0))
        w.reset()
        assertEquals("a reconnect is a new incident", turnOff, w.onReading(on = true, enabled = true, nowMs = 10))
    }
}
