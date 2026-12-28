// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.staninna.xm5.R
import io.github.staninna.xm5.data.Link
import io.github.staninna.xm5.sony.SonyNoise
import io.github.staninna.xm5.ui.MainActivity
import io.github.staninna.xm5.xm5

/**
 * The home screen widget: the battery, and the notification's noise buttons. It shows what the last state said, so
 * Xm5App calls [update] with each new one, and once when the process starts.
 */
class NoiseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val state = context.xm5?.repository?.state?.value ?: return
        manager.updateAppWidget(ids, build(context, Notifications.Content.of(state)))
    }

    companion object {
        fun update(context: Context, c: Notifications.Content) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, NoiseWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, build(context, c))
        }

        private fun build(context: Context, c: Notifications.Content): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget)
            val on = c.link == Link.CONNECTED
            val number = c.battery?.takeIf { on }
            v.setViewVisibility(R.id.widget_number, if (number != null) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_icon, if (on) View.GONE else View.VISIBLE)
            number?.let { v.setTextViewText(R.id.widget_number, context.getString(R.string.percent, it)) }
            v.setTextViewText(R.id.widget_label, context.getString(label(c)))
            for ((mode, view) in BUTTONS) {
                v.setViewVisibility(view, if (on && mode in c.modes) View.VISIBLE else View.GONE)
                v.setInt(view, "setBackgroundResource", if (mode == c.mode) R.drawable.widget_button_on else R.drawable.widget_button)
                // By its resource, so the launcher picks the shade for day or night itself.
                v.setColor(view, "setColorFilter", if (mode == c.mode) R.color.widget_on_text else R.color.widget_button_text)
                v.setContentDescription(view, context.getString(mode.label))
                v.setOnClickPendingIntent(view, HeadsetService.noiseIntent(context, mode))
            }
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            return v
        }

        private fun label(c: Notifications.Content): Int = when (c.link) {
            Link.DISCONNECTED -> R.string.state_disconnected
            Link.CONNECTING -> R.string.state_connecting
            Link.CONNECTED -> if (c.charging == true) R.string.charging else c.mode?.status ?: R.string.state_connected
        }

        private val BUTTONS = listOf(
            SonyNoise.Mode.NOISE_CANCELLING to R.id.widget_nc,
            SonyNoise.Mode.AMBIENT to R.id.widget_ambient,
            SonyNoise.Mode.OFF to R.id.widget_off,
        )
    }
}
