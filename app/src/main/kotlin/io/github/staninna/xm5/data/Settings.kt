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

    companion object {
        const val FILE = "xm5_settings"
        private const val KEEP_STC_OFF = "keep_speak_to_chat_off"
        private const val TURNED_OFF_COUNT = "speak_to_chat_turned_off_count"
    }
}
