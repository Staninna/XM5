// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.staninna.xm5.bluetooth.Conversation
import io.github.staninna.xm5.bluetooth.HeadsetLinks
import io.github.staninna.xm5.data.HeadsetControl
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyOut
import io.github.staninna.xm5.sony.SpeakToChatWatchdog
import io.github.staninna.xm5.sony.Xm5Session
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Holds the connection to the headset while it is connected, as a foreground service of type connectedDevice.
 * It is started by [Xm5CompanionService] when Android reports the headset connected (or by the app while it is
 * open), and stopped when Android reports it gone. It drives the notification, the tile and the Speak-to-Chat
 * watchdog.
 */
class HeadsetService : Service() {
    /** Everything that touches the session runs on this one thread. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var loop: Job? = null
    private var conversation: Conversation? = null
    private var route: String? = null
    private var ended: String? = null
    private val watchdog = SpeakToChatWatchdog()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = xm5 ?: return
        Notifications.createChannel(this)
        app.repository.attach(control)
        scope.launch {
            app.repository.state
                .map { Notifications.Content.of(it) }
                .distinctUntilChanged()
                .collect { Notifications.update(this@HeadsetService, it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = xm5 ?: return stopNow()
        // A service started with startForegroundService must call startForeground first, whatever it then does.
        try {
            ServiceCompat.startForeground(
                this, Notifications.ID, Notifications.build(this, Notifications.Content.of(app.repository.state.value)),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: Exception) {
            // Without BLUETOOTH_CONNECT, Android 14 refuses a connectedDevice service.
            Log.w(TAG, "could not start in the foreground", e)
            return stopNow()
        }
        when (intent?.action) {
            ACTION_TOGGLE_NC -> app.repository.state.value.headset?.noiseCancelling?.let { control.setNoiseCancelling(!it) }
        }
        if (loop?.isActive != true) loop = scope.launch { connectLoop() }
        return START_NOT_STICKY
    }

    private fun stopNow(): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    /** Connects, talks until the link drops, and tries again a few times before giving up (the headset is likely gone). */
    private suspend fun connectLoop() {
        val app = xm5 ?: return
        var failures = 0
        while (scope.isActive) {
            val address = app.pairing.address() ?: break
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) break
            val device = HeadsetLinks.device(this, address) ?: break
            publish(Link.CONNECTING, null)
            try {
                val opened = HeadsetLinks.open(this, device) {
                    Log.i(TAG, it)
                    app.repository.log(it)
                }
                app.repository.log("connected over ${opened.route}, table set ${opened.tableSet}")
                failures = 0
                route = opened.route
                val session = Xm5Session(opened.tableSet)
                val c = Conversation(
                    opened.link, session,
                    onState = { publish(Link.CONNECTED, session) },
                    onSpeakToChat = ::onSpeakToChat,
                    log = app.repository::log,
                )
                conversation = c
                publish(Link.CONNECTED, session)
                c.run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "connection ended: ${e.javaClass.simpleName}: ${e.message}")
                ended = e.message ?: e.javaClass.simpleName
                app.repository.log("connection ended: $ended")
            }
            conversation = null
            route = null
            watchdog.reset()
            publish(Link.DISCONNECTED, null)
            failures++
            if (failures >= MAX_FAILURES) break
            delay(RETRY_MS * failures)
        }
        stopSelf()
    }

    private fun publish(link: Link, session: Xm5Session?) {
        xm5?.repository?.publish(
            LiveState(link, session?.state, route.takeIf { session != null }, ended.takeIf { link == Link.DISCONNECTED }),
        )
    }

    /** The watchdog: each Speak-to-Chat reading from the headset. */
    private fun onSpeakToChat(on: Boolean) {
        val app = xm5 ?: return
        val c = conversation ?: return
        val action = watchdog.onReading(on, app.settings.keepSpeakToChatOff.value, SystemClock.elapsedRealtime())
        if (action is SpeakToChatWatchdog.Action.TurnOff) {
            Log.i(TAG, "Speak-to-Chat was on: turning it off")
            app.repository.log("Speak-to-Chat was on: the watchdog turns it off")
            send(c, c.session.setSpeakToChat(false))
            if (action.newIncident) app.settings.countTurnOff()
        }
    }

    private fun send(c: Conversation, out: SonyOut?) {
        c.enqueue(out)
        publish(Link.CONNECTED, c.session)
    }

    /** What the app, the notification and the tile do to the headset; each runs on the session's thread. */
    private val control = object : HeadsetControl {
        private fun act(block: (Conversation) -> SonyOut?) {
            scope.launch { conversation?.let { send(it, block(it)) } }
        }

        override fun setNoiseCancelling(on: Boolean) = act { it.session.setNoiseCancelling(on) }
        override fun setSpeakToChat(on: Boolean) = act { it.session.setSpeakToChat(on) }
        override fun change(change: SettingChange) {
            scope.launch {
                val c = conversation ?: return@launch
                c.session.change(change)?.forEach(c::enqueue)
                publish(Link.CONNECTED, c.session)
            }
        }
        override fun deviceAction(action: DeviceAction, address: String) = act { it.session.deviceAction(action, address) }
        override fun setPairingMode(on: Boolean) = act { it.session.setPairingMode(on) }
        override fun refreshDevices() = act { it.session.devicesRequest() }
        override fun eqPreset(id: Int) = act { it.session.eqPreset(id) }
        override fun eqCurve(gains: List<Int>) = act { it.session.eqCurve(gains) }
        override fun eqClearBass(level: Int) = act { it.session.eqClearBass(level) }
        override fun recheckSpeakToChat() {
            scope.launch {
                val c = conversation ?: return@launch
                if (c.session.state.speakToChat == true) onSpeakToChat(true)
                c.enqueue(c.session.speakToChatRequest())
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        conversation = null
        xm5?.repository?.let {
            if (it.control === control) it.attach(null)
            it.publish(LiveState(ended = ended))
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "XM5"
        const val ACTION_TOGGLE_NC = "io.github.staninna.xm5.TOGGLE_NC"
        private const val MAX_FAILURES = 4
        private const val RETRY_MS = 3_000L

        /** Starts the service; false when Android does not allow it now (from the background without an exemption). */
        fun start(context: Context): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, HeadsetService::class.java))
            true
        } catch (e: ForegroundServiceStartNotAllowedException) {
            Log.w(TAG, "not allowed to start the service now", e)
            false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "not allowed to start the service now", e)
            false
        }
    }
}
