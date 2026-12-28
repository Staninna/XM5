// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.staninna.xm5.R
import io.github.staninna.xm5.sony.SonyNoise

/** The name of the mode on its button, the same in the app, the notification, the sheet and the widget. */
@get:StringRes
val SonyNoise.Mode.label: Int
    get() = when (this) {
        SonyNoise.Mode.NOISE_CANCELLING -> R.string.mode_nc
        SonyNoise.Mode.AMBIENT -> R.string.mode_ambient
        SonyNoise.Mode.OFF -> R.string.mode_off
    }

/** What is on, where nothing else says that it is about noise. */
@get:StringRes
val SonyNoise.Mode.status: Int get() = if (this == SonyNoise.Mode.OFF) R.string.mode_off_status else label

@get:DrawableRes
val SonyNoise.Mode.icon: Int
    get() = when (this) {
        SonyNoise.Mode.NOISE_CANCELLING -> R.drawable.ic_mode_nc
        SonyNoise.Mode.AMBIENT -> R.drawable.ic_mode_ambient
        SonyNoise.Mode.OFF -> R.drawable.ic_mode_off
    }
