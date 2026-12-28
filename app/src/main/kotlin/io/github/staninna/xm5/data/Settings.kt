// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app's own settings, in one SharedPreferences file that Seedvault backs up (res/xml/data_extraction_rules.xml).
 * The headset's settings live on the headset; the pairing (the companion device association) lives in Android and
 * does not survive a restore.
 */
class Settings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val _keepSpeakToChatOff = MutableStateFlow(prefs.getBoolean(KEEP_STC_OFF, true))
    val keepSpeakToChatOff: StateFlow<Boolean> = _keepSpeakToChatOff.asStateFlow()

    private val _turnedOffCount = MutableStateFlow(prefs.getInt(TURNED_OFF_COUNT, 0))
    val turnedOffCount: StateFlow<Int> = _turnedOffCount.asStateFlow()

    fun setKeepSpeakToChatOff(on: Boolean) {
        prefs.edit().putBoolean(KEEP_STC_OFF, on).apply()
        _keepSpeakToChatOff.value = on
    }

    fun countTurnOff() {
        val n = _turnedOffCount.value + 1
        prefs.edit().putInt(TURNED_OFF_COUNT, n).apply()
        _turnedOffCount.value = n
    }

    /** The equalizer slot of the user's own that was in use last, by the headset's number for it. */
    var eqSlot: Int?
        get() = prefs.getInt(EQ_SLOT, -1).takeIf { it >= 0 }
        set(value) {
            if (value != null && value != eqSlot) prefs.edit().putInt(EQ_SLOT, value).apply()
        }

    /** XM5 offered its Quick Settings tile. It asks once. */
    var tileOffered: Boolean
        get() = prefs.getBoolean(TILE_OFFERED, false)
        set(value) = prefs.edit().putBoolean(TILE_OFFERED, value).apply()

    companion object {
        const val FILE = "xm5_settings"
        private const val EQ_SLOT = "eq_slot"
        private const val TILE_OFFERED = "tile_offered"
        private const val KEEP_STC_OFF = "keep_speak_to_chat_off"
        private const val TURNED_OFF_COUNT = "speak_to_chat_turned_off_count"
    }
}
