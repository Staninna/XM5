// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.sony.DeviceAction
import io.github.staninna.xm5.sony.SettingChange
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.service.HeadsetService
import io.github.staninna.xm5.xm5
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** What the setup steps need: the permission and the association, read again on every resume. */
    private val setup = MutableStateFlow(Setup())

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = xm5 ?: return finish()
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
            }
        }
    }

    private fun refresh() {
        val headset = xm5?.headset ?: return
        setup.value = Setup(
            bluetoothAllowed = headset.allowed(),
            notificationsAllowed = granted(Manifest.permission.POST_NOTIFICATIONS),
            paired = headset.paired(),
        )
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /**
     * While the app is open it connects by itself when the headset is with this phone: it may have connected before
     * XM5 was set up.
     */
    private fun connectIfNeeded() {
        val app = xm5 ?: return
        if (app.repository.state.value.link == Link.DISCONNECTED) app.connectWhenWithPhone()
    }

    private val actions = object : Actions {
        override fun askPermissions() {
            val wanted = buildList {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissions.launch(wanted.toTypedArray())
        }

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
        override fun setPairingMode(on: Boolean) { xm5?.repository?.control?.setPairingMode(on) }
        override fun refreshDevices() { xm5?.repository?.control?.refreshDevices() }
        override fun clearLog() { xm5?.repository?.clearLog() }

        override fun shareLog() {
            val lines = xm5?.repository?.log?.value ?: return
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_subject))
                putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
            }
            startActivity(Intent.createChooser(send, getString(R.string.log_share)))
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

/** Where setup stands. */
data class Setup(val bluetoothAllowed: Boolean = false, val notificationsAllowed: Boolean = false, val paired: Boolean = false)

/** What the screens can ask for. */
interface Actions {
    fun askPermissions()
    fun pair(onFailure: (String) -> Unit)
    fun connect()
    fun setNoiseMode(mode: SonyNoise.Mode)
    fun setSpeakToChat(on: Boolean)
    fun setKeepSpeakToChatOff(on: Boolean)
    fun change(change: SettingChange)
    fun deviceAction(action: DeviceAction, address: String)
    fun setPairingMode(on: Boolean)
    fun refreshDevices()
    fun clearLog()
    fun shareLog()
    fun eqPreset(id: Int)
    fun eqCurve(gains: List<Int>)
    fun eqClearBass(level: Int)
}
