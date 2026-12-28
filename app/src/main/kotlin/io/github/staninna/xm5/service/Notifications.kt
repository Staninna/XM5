// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.data.LiveState
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.ui.MainActivity

/** The ongoing notification: the headset's noise mode and battery, with a button for each mode it has. */
object Notifications {
    const val ID = 1
    private const val CHANNEL = "controls"
    private const val OLD_CHANNEL = "headset"

    /** What the notification shows; equal contents need no update. */
    data class Content(val link: Link, val mode: SonyNoise.Mode?, val modes: List<SonyNoise.Mode>, val battery: Int?, val charging: Boolean?) {
        companion object {
            fun of(s: LiveState) = Content(s.link, s.headset?.noiseMode, s.headset?.noiseModes.orEmpty(), s.headset?.battery, s.headset?.charging)
        }
    }

    fun createChannel(context: Context) {
        // Android leaves channels of a low importance off the lock screen. This one is not, but makes no sound either.
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_headset), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_headset_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
        // An app cannot raise a channel's importance once it is there, so 0.4.0 took a new one.
        manager.deleteNotificationChannel(OLD_CHANNEL)
    }

    fun build(context: Context, c: Content): Notification {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_headphones)
            .setContentTitle(context.getString(R.string.headset_name))
            .setContentText(text(context, c))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // Nothing private in it, and the buttons are there to use without unlocking.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (c.link == Link.CONNECTED) {
            for (mode in c.modes) b.addAction(mode.icon, context.getString(mode.label), HeadsetService.noiseIntent(context, mode))
        }
        return b.build()
    }

    fun update(context: Context, c: Content) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(ID, build(context, c))
    }

    private fun text(context: Context, c: Content): String = when (c.link) {
        Link.DISCONNECTED -> context.getString(R.string.state_disconnected)
        Link.CONNECTING -> context.getString(R.string.state_connecting)
        Link.CONNECTED -> listOfNotNull(
            c.mode?.let { context.getString(it.status) },
            c.battery?.let { batteryText(context, it, c.charging == true) },
        ).joinToString(" · ").ifEmpty { context.getString(R.string.state_connected) }
    }

    fun batteryText(context: Context, level: Int, charging: Boolean): String =
        context.getString(if (charging) R.string.battery_charging else R.string.battery_level, level)
}
