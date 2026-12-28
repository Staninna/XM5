// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import android.Manifest
import android.app.StatusBarManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.companion.CompanionDeviceManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.staninna.xm5.R
import io.github.staninna.xm5.Xm5App
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.service.HeadsetService
import io.github.staninna.xm5.service.NoiseTileService
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** What stands between the user and the headset, read again on every resume and when Bluetooth goes on or off. */
    private val setup = MutableStateFlow(Setup())

    /** Android refused the permission without asking the user: it will not ask again. */
    private var permissionBlocked = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionBlocked = !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)
        refresh()
    }

    private val turnOn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    private val pairDialog = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val app = xm5 ?: return@registerForActivityResult
        if (result.resultCode == RESULT_OK) {
            val device = result.data?.let {
                // Still sent on every version; EXTRA_ASSOCIATION's device needs API 34.
                @Suppress("DEPRECATION")
                IntentCompat.getParcelableExtra(it, CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)
            }
            app.pairing.finish(device)
        }
        refresh()
        connectIfNeeded()
    }

    private val bluetooth = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh()
            connectIfNeeded()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = xm5 ?: return finish()
        // Before the first frame, or it shows the first step to somebody who took it long ago.
        refresh()
        setContent {
            Xm5Theme {
                Xm5Screen(
                    setup = setup,
                    live = app.repository.state,
                    keepSpeakToChatOff = app.settings.keepSpeakToChatOff,
                    turnedOffCount = app.settings.turnedOffCount,
                    log = app.repository.log,
                    actions = actions,
                )
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                refresh()
                app.pairing.observe()
                connectIfNeeded()
                offerTile(app)
                ContextCompat.registerReceiver(this@MainActivity, bluetooth, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
                try {
                    awaitCancellation()
                } finally {
                    unregisterReceiver(bluetooth)
                }
            }
        }
    }

    private fun refresh() {
        val headset = xm5?.headset ?: return
        val allowed = headset.allowed()
        if (allowed) permissionBlocked = false
        setup.value = Setup(allowed, permissionBlocked, headset.paired(), headset.bluetoothOn())
    }

    /**
     * While the app is open it connects by itself when the headset is with this phone: it may have connected before
     * XM5 was set up.
     */
    private fun connectIfNeeded() {
        val app = xm5 ?: return
        if (app.repository.state.value.link == Link.DISCONNECTED) app.connectWhenWithPhone()
    }

    /** Offers the Quick Settings tile, once, as soon as XM5 has a headset. Android asks the user, or not when it is there already. */
    private fun offerTile(app: Xm5App) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || app.settings.tileOffered || !app.headset.allowed() || !app.headset.paired()) return
        app.settings.tileOffered = true
        getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(this, NoiseTileService::class.java), getString(R.string.tile_label), Icon.createWithResource(this, R.drawable.ic_mode_nc), mainExecutor,
        ) { Log.i("XM5", "the offer to add the tile ended with $it") }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w("XM5", "no such page on this phone", e)
        }
    }

    private val actions = object : Actions {
        override fun askPermissions() {
            val wanted = buildList {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissions.launch(wanted.toTypedArray())
        }

        override fun openPermissions() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

        override fun turnBluetoothOn() = turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))

        override fun openBluetoothSettings() = open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

        override fun pair(onFailure: (String) -> Unit) {
            xm5?.pairing?.request(
                onDialog = { pairDialog.launch(IntentSenderRequest.Builder(it).build()) },
                onFailure = onFailure,
            )
        }

        // Asked for, so the service starts even with no headset in sight: it shows that it looks, and what it found.
        override fun connect() {
            HeadsetService.start(this@MainActivity)
        }
        override fun setNoiseMode(mode: SonyNoise.Mode) { xm5?.repository?.control?.setNoiseMode(mode) }
        override fun setSpeakToChat(on: Boolean) { xm5?.repository?.control?.setSpeakToChat(on) }
        override fun change(change: SettingChange) { xm5?.repository?.control?.change(change) }
        override fun deviceAction(action: DeviceAction, address: String) { xm5?.repository?.control?.deviceAction(action, address) }
        override fun switchTo(address: String) { xm5?.repository?.control?.switchTo(address) }
        override fun setPairingMode(on: Boolean) { xm5?.repository?.control?.setPairingMode(on) }
        override fun refreshDevices() { xm5?.repository?.control?.refreshDevices() }
        override fun clearLog() { xm5?.repository?.clearLog() }

        override fun shareLog() {
            val lines = xm5?.repository?.log?.value ?: return
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_subject))
                putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n").ifEmpty { getString(R.string.log_empty) })
            }
            startActivity(Intent.createChooser(send, getString(R.string.share_log)))
        }
        override fun eqPreset(id: Int) { xm5?.repository?.control?.eqPreset(id) }
        override fun eqCurve(gains: List<Int>) { xm5?.repository?.control?.eqCurve(gains) }
        override fun eqClearBass(level: Int) { xm5?.repository?.control?.eqClearBass(level) }

        override fun setKeepSpeakToChatOff(on: Boolean) {
            val app = xm5 ?: return
            app.settings.setKeepSpeakToChatOff(on)
            if (on) app.repository.control?.recheckSpeakToChat()
        }
    }
}

/** What the screens can ask for. */
interface Actions {
    fun askPermissions()
    fun openPermissions()
    fun turnBluetoothOn()
    fun openBluetoothSettings()
    fun pair(onFailure: (String) -> Unit)
    fun connect()
    fun setNoiseMode(mode: SonyNoise.Mode)
    fun setSpeakToChat(on: Boolean)
    fun setKeepSpeakToChatOff(on: Boolean)
    fun change(change: SettingChange)
    fun deviceAction(action: DeviceAction, address: String)
    fun switchTo(address: String)
    fun setPairingMode(on: Boolean)
    fun refreshDevices()
    fun clearLog()
    fun shareLog()
    fun eqPreset(id: Int)
    fun eqCurve(gains: List<Int>)
    fun eqClearBass(level: Int)
}
