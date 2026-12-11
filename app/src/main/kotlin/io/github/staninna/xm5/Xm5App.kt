// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5

import android.app.Application
import android.content.Context
import io.github.staninna.xm5.data.HeadsetRepository
import io.github.staninna.xm5.data.Pairing
import io.github.staninna.xm5.data.Settings

/** Holds the app's few singletons, wired by hand. */
class Xm5App : Application() {
    val settings: Settings by lazy { Settings(this) }
    val repository: HeadsetRepository by lazy { HeadsetRepository() }
    val pairing: Pairing by lazy { Pairing(this) }
}

/**
 * The app's singletons. During a backup or restore the process runs a plain Application, so this can be null
 * there; callers that may run then (receivers, services) skip their work.
 */
val Context.xm5: Xm5App? get() = applicationContext as? Xm5App
