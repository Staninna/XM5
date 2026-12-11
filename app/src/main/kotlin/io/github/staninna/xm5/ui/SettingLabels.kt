// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.CodecInUse
import io.github.staninna.xm5.sony.Xm5Session

/**
 * The words for the settings list: each group, row and option the session names by key. A key with no words here
 * (a setting a future firmware adds) is shown by its key, made readable, so nothing the headset offers is hidden.
 */
object SettingLabels {
    private val GROUPS = mapOf(
        "noise" to R.string.group_noise,
        "sound" to R.string.group_sound,
        "touch" to R.string.group_controls,
        "ult_button" to R.string.group_ult_button,
        "connection" to R.string.group_connection,
        "device" to R.string.group_device,
        "power" to R.string.group_power,
    )

    private val TITLES = mapOf(
        Xm5Session.NOISE_MODE_KEY to R.string.setting_noise_mode,
        "ambient_sound" to R.string.setting_ambient_sound,
        "wind_reduction" to R.string.setting_wind_reduction,
        "ambient_volume" to R.string.setting_ambient_volume,
        "voice_focus" to R.string.setting_voice_focus,
        Xm5Session.OPTIMIZER_KEY to R.string.setting_nc_optimizer,
        Xm5Session.ULT_KEY to R.string.setting_ult,
        Xm5Session.UPMIX_KEY to R.string.setting_upmix,
        Xm5Session.EBB_KEY to R.string.setting_ebb,
        Xm5Session.EFFECT_KEY to R.string.setting_sound_effect,
        "dsee" to R.string.setting_dsee,
        Xm5Session.BGM_KEY to R.string.setting_bgm,
        "sound_leakage_reduction" to R.string.setting_sound_leakage_reduction,
        "voice_contents" to R.string.setting_voice_contents,
        "upmix_cinema" to R.string.setting_upmix_cinema,
        "adaptive_volume" to R.string.setting_adaptive_volume,
        "auto_volume_optimizer" to R.string.setting_auto_volume_optimizer,
        "auto_volume_limited" to R.string.setting_auto_volume_limited,
        "lr_balance_correction" to R.string.setting_lr_balance,
        "assign_left" to R.string.setting_assign_left,
        "assign_right" to R.string.setting_assign_right,
        "assign_custom" to R.string.setting_assign_custom,
        "assign_c" to R.string.setting_assign_c,
        "assign_nc_amb" to R.string.setting_assign_nc_amb,
        "pause_taken_off" to R.string.setting_pause_taken_off,
        CodecInUse.KEY to R.string.setting_codec,
        Xm5Session.CONNECTION_KEY to R.string.setting_connection_priority,
        "le_audio" to R.string.setting_le_audio,
        Xm5Session.LE_MODE_KEY to R.string.setting_le_audio_mode,
        "auto_off" to R.string.setting_auto_off,
        "voice_guidance" to R.string.setting_voice_guidance,
        Xm5Session.GUIDANCE_VOLUME_KEY to R.string.setting_voice_guidance_volume,
        Xm5Session.MAX_VOLUME_KEY to R.string.setting_max_volume,
        "power_saving" to R.string.setting_power_saving,
        "vibrator" to R.string.setting_vibrator,
        "battery_voice" to R.string.setting_battery_voice,
        "power_sound" to R.string.setting_power_sound,
        "ult_beep" to R.string.setting_ult_beep,
        "auto_standby" to R.string.setting_auto_standby,
        "caring_charge_threshold" to R.string.setting_caring_charge_threshold,
        "caring_charge" to R.string.setting_caring_charge,
        "battery_safe_mode" to R.string.setting_battery_safe_mode,
        "stamina" to R.string.setting_stamina,
        "touch_panel_backlight_off" to R.string.setting_touch_panel_backlight_off,
        "auto_play" to R.string.setting_auto_play,
        "power_off" to R.string.setting_power_off,
    )

    /** Sony's names for its general settings (GsTitleTitle). */
    private val GENERAL = mapOf(
        "MULTIPOINT_SETTING" to R.string.setting_multipoint,
        "TOUCH_PANEL_SETTING" to R.string.setting_touch_panel,
        "SIDETONE_SETTING" to R.string.setting_sidetone,
        "TAP_SENSITIVITY_SETTING" to R.string.setting_tap_sensitivity,
        "TWS_ONE_SIDE_USE_NCASM_SETTING" to R.string.setting_one_side_ncasm,
    )

    /** A line under some rows: what the setting does, where it is not plain from its name. */
    private val NOTES = mapOf(
        Xm5Session.GS_KEY + "TOUCH_PANEL_SETTING" to R.string.note_touch_panel,
        Xm5Session.GS_KEY + "MULTIPOINT_SETTING" to R.string.note_multipoint,
        "pause_taken_off" to R.string.note_pause_taken_off,
        "dsee" to R.string.note_dsee,
        "voice_focus" to R.string.note_voice_focus,
        "ambient_volume" to R.string.note_ambient_volume,
        Xm5Session.OPTIMIZER_KEY to R.string.note_nc_optimizer,
        Xm5Session.CONNECTION_KEY to R.string.note_connection_priority,
        "power_off" to R.string.note_power_off,
    )

    private val OPTIONS = mapOf(
        "anc" to R.string.option_anc,
        "ambient" to R.string.option_ambient,
        "off" to R.string.option_off,
        "sound_quality" to R.string.option_sound_quality,
        "stable" to R.string.option_stable,
        "low_latency" to R.string.option_low_latency,
        "le_high_reliability" to R.string.option_le_high_reliability,
        "le_low_latency" to R.string.option_le_low_latency,
        "le_low_latency_eq" to R.string.option_le_low_latency_eq,
        "upmix_cinema" to R.string.option_upmix_cinema,
        "upmix_game" to R.string.option_upmix_game,
        "upmix_music" to R.string.option_upmix_music,
        "ult" to R.string.option_ult,
        "ult_1" to R.string.option_ult_1,
        "ult_2" to R.string.option_ult_2,
        "custom" to R.string.option_custom,
        "flat" to R.string.option_flat,
        "live" to R.string.option_live,
        "small" to R.string.option_small,
        "medium" to R.string.option_medium,
        "large" to R.string.option_large,
        "when_taken_off" to R.string.option_when_taken_off,
        "never" to R.string.option_never,
        "noise_control" to R.string.option_noise_control,
        "volume" to R.string.option_volume,
        "playback" to R.string.option_playback,
        "track" to R.string.option_track,
        "playback_limited" to R.string.option_playback_limited,
        "voice_assistant" to R.string.option_voice_assistant,
        "google_assistant" to R.string.option_google_assistant,
        "alexa" to R.string.option_alexa,
        "noise_control_quick_access" to R.string.option_noise_control_quick_access,
        "quick_access" to R.string.option_quick_access,
        "noise_control_mic" to R.string.option_noise_control_mic,
        "listening_mode_quick_access" to R.string.option_listening_mode_quick_access,
        "noise_control_listening_mode" to R.string.option_noise_control_listening_mode,
        "none" to R.string.option_none,
        CodecInUse.OTHER to R.string.option_other,
    )

    @Composable
    fun group(key: String): String = GROUPS[key]?.let { stringResource(it) } ?: readable(key)

    @Composable
    fun title(key: String): String {
        TITLES[key]?.let { return stringResource(it) }
        if (key.startsWith(Xm5Session.GS_KEY)) {
            val title = key.removePrefix(Xm5Session.GS_KEY)
            if (title.startsWith(Xm5Session.RAW_TITLE)) return title.removePrefix(Xm5Session.RAW_TITLE)
            return GENERAL[title]?.let { stringResource(it) } ?: readable(title.removeSuffix("_SETTING"))
        }
        if (key.startsWith(Xm5Session.ULT_BUTTON_KEY)) return stringResource(R.string.setting_ult_button, option(key.removePrefix(Xm5Session.ULT_BUTTON_KEY)))
        return readable(key)
    }

    @Composable
    fun note(key: String): String? = NOTES[key]?.let { stringResource(it) }

    @Composable
    fun option(option: String?): String {
        if (option == null) return stringResource(R.string.option_unknown)
        OPTIONS[option]?.let { return stringResource(it) }
        // Automatic power-off's times are minutes.
        option.toIntOrNull()?.let { return stringResource(R.string.option_minutes, it) }
        if (option.startsWith("other_")) return stringResource(R.string.option_other_id, option.removePrefix("other_"))
        return readable(option)
    }

    /** `SOME_KEY_NAME` or `some_key_name` as "Some key name". */
    private fun readable(key: String): String =
        key.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}
