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
import io.github.staninna.xm5.ui.MainActivity

/** The ongoing notification: the headset's noise cancelling and battery, with a switch for noise cancelling. */
object Notifications {
    const val ID = 1
    private const val CHANNEL = "headset"

    /** What the notification shows; equal contents need no update. */
    data class Content(val link: Link, val noiseCancelling: Boolean?, val battery: Int?, val charging: Boolean?) {
        companion object {
            fun of(s: LiveState) = Content(s.link, s.headset?.noiseCancelling, s.headset?.battery, s.headset?.charging)
        }
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_headset), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.channel_headset_description)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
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
        if (c.link == Link.CONNECTED && c.noiseCancelling != null) {
            val toggle = PendingIntent.getService(
                context, 1, Intent(context, HeadsetService::class.java).setAction(HeadsetService.ACTION_TOGGLE_NC),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val label = if (c.noiseCancelling) R.string.action_nc_off else R.string.action_nc_on
            b.addAction(R.drawable.ic_noise, context.getString(label), toggle)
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
            c.noiseCancelling?.let { context.getString(if (it) R.string.nc_is_on else R.string.nc_is_off) },
            c.battery?.let { batteryText(context, it, c.charging == true) },
        ).joinToString(" · ").ifEmpty { context.getString(R.string.state_connected) }
    }

    fun batteryText(context: Context, level: Int, charging: Boolean): String =
        context.getString(if (charging) R.string.battery_charging else R.string.battery_level, level)
}
