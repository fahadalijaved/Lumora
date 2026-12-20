package com.fahadali.lumora.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.fahadali.lumora.R
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.main.MainActivity

/**
 * "On now": the favourite live channels of the IPTV playlist in use, each with what's on (a thin
 * progress line) and what's next, from the guide. A row plays that channel (the favourites as the
 * zapping list). Rows change when programmes do (OnNowWidgetWorker).
 */
class OnNowWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context, it)) }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        OnNowWidgetWorker.schedule(context)
    }

    override fun onEnabled(context: Context) = OnNowWidgetWorker.schedule(context)

    override fun onDisabled(context: Context) = OnNowWidgetWorker.cancel(context)

    companion object {
        private fun views(context: Context, id: Int) = RemoteViews(context.packageName, R.layout.widget_on_now).apply {
            val service = Intent(context, OnNowWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                // A data uri of its own per widget: otherwise every widget shares one factory.
                .setData(android.net.Uri.parse("lumora://widget/on-now/$id"))
            @Suppress("DEPRECATION")
            setRemoteAdapter(R.id.widget_list, service)
            setEmptyView(R.id.widget_list, R.id.widget_empty)
            // Each row fills this in with its channel (PlayerActivity's own extras).
            val template = PendingIntent.getActivity(
                context, 0, Intent(context, PlayerActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            setPendingIntentTemplate(R.id.widget_list, template)
            val app = PendingIntent.getActivity(
                context, 1, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            setOnClickPendingIntent(R.id.widget_title, app)
            setOnClickPendingIntent(R.id.widget_empty, app)
        }

        /** Every On now widget again (the data changed: a programme ended, favourites changed). */
        fun refreshAll(context: Context) {
            // Null where the device has no widgets at all (TVs).
            val manager = runCatching { AppWidgetManager.getInstance(context) }.getOrNull() ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, OnNowWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }
}
