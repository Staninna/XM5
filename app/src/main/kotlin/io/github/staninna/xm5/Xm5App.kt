// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5

import android.app.Application
import android.content.Context
import io.github.staninna.xm5.bluetooth.AndroidHeadset
import io.github.staninna.xm5.bluetooth.HeadsetAccess
import io.github.staninna.xm5.bluetooth.awaitWithPhone
import io.github.staninna.xm5.data.HeadsetRepository
import io.github.staninna.xm5.data.Pairing
import io.github.staninna.xm5.data.Settings
import io.github.staninna.xm5.service.Connector
import io.github.staninna.xm5.service.HeadsetService
import io.github.staninna.xm5.service.NoiseWidget
import io.github.staninna.xm5.service.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Holds the app's few singletons, wired by hand. Open for the debug build, which can put a fake headset in. */
open class Xm5App : Application() {
    val settings: Settings by lazy { Settings(this) }
    val repository: HeadsetRepository by lazy { HeadsetRepository() }
    val pairing: Pairing by lazy { Pairing(this) }
    open val headset: HeadsetAccess by lazy { AndroidHeadset(this, pairing) }

    val scope: CoroutineScope = MainScope()
    private var look: Job? = null

    override fun onCreate() {
        super.onCreate()
        // The widget keeps what it was last told, also after XM5 is gone, so it hears the first state as well.
        scope.launch { repository.state.map(Notifications.Content::of).distinctUntilChanged().collect { NoiseWidget.update(this@Xm5App, it) } }
    }

    /**
     * Starts the connection service once Android has the headset connected to this phone, and does nothing when it has
     * not within a few seconds: no notification for a headset that is off or with another device.
     */
    fun connectWhenWithPhone(): Job {
        look?.cancel()
        return scope.launch {
            if (headset.usable && headset.awaitWithPhone(Connector.LOOK_MS)) HeadsetService.start(this@Xm5App)
        }.also { look = it }
    }
}

/**
 * The app's singletons. During a backup or restore the process runs a plain Application, so this can be null
 * there; callers that may run then (receivers, services) skip their work.
 */
val Context.xm5: Xm5App? get() = applicationContext as? Xm5App
