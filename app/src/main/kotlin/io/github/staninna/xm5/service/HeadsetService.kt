// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.staninna.xm5.bluetooth.Conversation
import io.github.staninna.xm5.bluetooth.SilentHeadsetException
import io.github.staninna.xm5.bluetooth.awaitWithPhone
import io.github.staninna.xm5.data.Ended
import io.github.staninna.xm5.data.HeadsetControl
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyNoise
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    /** When the user last told the headset to let go of this phone; the connection ends then, and stays ended. */
    private var sentAwayAt: Long? = null
    private val watchdog = SpeakToChatWatchdog()

    /** The number of the newest start, which stopSelfResult compares. */
    @Volatile
    private var lastStart = 0

    private val connector = Connector(
        usable = { xm5?.headset?.usable == true },
        awaitWithPhone = { ms -> xm5?.headset?.awaitWithPhone(ms) == true },
        talk = ::talk,
        show = { link, ended -> publish(link, null, ended) },
        log = { xm5?.repository?.log(it) },
    )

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
            ACTION_NOISE -> intent.getStringExtra(EXTRA_MODE)
                ?.let { name -> SonyNoise.Mode.entries.firstOrNull { it.name == name } }
                ?.let(control::setNoiseMode)
        }
        // Before lastStart: whoever sees the new number also finds the request.
        if (intent?.action == null) connector.request()
        lastStart = startId
        if (loop?.isActive != true) loop = scope.launch { serve() }
        return START_NOT_STICKY
    }

    private fun stopNow(): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    /**
     * Keeps the connection until the [connector] has nothing left to try, then stops the service. A start that comes
     * in just then counts: its request is waiting, or stopSelfResult refuses because its number is newer.
     */
    private suspend fun serve() {
        do {
            connector.run()
            val last = lastStart
        } while (connector.takeRequest() || !stopSelfResult(last))
    }

    /** Dials once, and talks until the connection ends. */
    private suspend fun talk(): Connector.Outcome {
        val app = xm5 ?: return Connector.Outcome(Ended.NO_CHANNEL, answered = false)
        var session: Xm5Session? = null
        val ended = try {
            val opened = app.headset.open {
                Log.i(TAG, it)
                app.repository.log(it)
            }
            app.repository.log("connected over ${opened.route}, table set ${opened.tableSet}")
            route = opened.route
            val s = Xm5Session(opened.tableSet, app.settings.eqSlot)
            session = s
            val c = Conversation(
                opened.link, s,
                onState = { publish(Link.CONNECTED, s) },
                onSpeakToChat = ::onSpeakToChat,
                log = app.repository::log,
            )
            conversation = c
            publish(Link.CONNECTED, s)
            c.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "connection ended: ${e.javaClass.simpleName}: ${e.message}")
            app.repository.log("connection ended: ${e.message ?: e.javaClass.simpleName}")
            when {
                session == null -> Ended.NO_CHANNEL
                e is SilentHeadsetException -> Ended.SILENT
                else -> Ended.LOST
            }
        }
        conversation = null
        route = null
        watchdog.reset()
        val sentAway = sentAwayAt?.let { SystemClock.elapsedRealtime() - it < SENT_AWAY_MS } == true
        sentAwayAt = null
        return Connector.Outcome(ended, answered = session?.state?.functionsKnown == true, sentAway)
    }

    private fun publish(link: Link, session: Xm5Session?, ended: Ended? = null) {
        val app = xm5 ?: return
        session?.state?.eqSlot?.let { app.settings.eqSlot = it }
        app.repository.publish(LiveState(link, session?.state, route.takeIf { session != null }, ended))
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

    /** The headset lists this phone by its Bluetooth name; Android does not tell apps the phone's own address. */
    private fun isThisPhone(session: Xm5Session, address: String): Boolean {
        val name = xm5?.headset?.phoneName() ?: return false
        return session.state.devices?.devices?.firstOrNull { it.address == address }?.name == name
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

        override fun setNoiseMode(mode: SonyNoise.Mode) = act { it.session.setNoiseMode(mode) }
        override fun setSpeakToChat(on: Boolean) = act { it.session.setSpeakToChat(on) }
        override fun change(change: SettingChange) {
            scope.launch {
                val c = conversation ?: return@launch
                c.session.change(change)?.forEach(c::enqueue)
                publish(Link.CONNECTED, c.session)
            }
        }
        override fun deviceAction(action: DeviceAction, address: String) = act { c ->
            val out = c.session.deviceAction(action, address)
            if (out != null && action in LETS_GO && isThisPhone(c.session, address)) sentAwayAt = SystemClock.elapsedRealtime()
            out
        }
        override fun switchTo(address: String) = act { it.session.switchTo(address, xm5?.headset?.phoneName()) }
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
            // The connector already said why it stopped; only a service Android ended is still connected here.
            if (it.state.value.link != Link.DISCONNECTED) it.publish(LiveState())
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "XM5"
        private const val ACTION_NOISE = "io.github.staninna.xm5.NOISE"
        private const val EXTRA_MODE = "mode"
        private const val SENT_AWAY_MS = 15_000L

        /** The actions after which the headset hangs up on the device. */
        private val LETS_GO = setOf(DeviceAction.DISCONNECT, DeviceAction.UNPAIR)

        /** What a button for [mode] in the notification or the widget does. */
        fun noiseIntent(context: Context, mode: SonyNoise.Mode): PendingIntent = PendingIntent.getForegroundService(
            context, mode.ordinal,
            Intent(context, HeadsetService::class.java).setAction(ACTION_NOISE).putExtra(EXTRA_MODE, mode.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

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
