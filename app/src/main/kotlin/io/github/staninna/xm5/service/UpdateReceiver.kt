// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.staninna.xm5.xm5

/** An update stops the service. Android sends this to the new version, which connects again if the headset is there. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.xm5 ?: return
        val pending = goAsync()
        app.connectWhenWithPhone().invokeOnCompletion { pending.finish() }
    }
}
