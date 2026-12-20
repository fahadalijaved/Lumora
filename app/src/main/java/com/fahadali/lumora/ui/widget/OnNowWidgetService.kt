package com.fahadali.lumora.ui.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.player.PlayerActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** The On now widget's rows (see [OnNowWidget]). */
class OnNowWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Rows(applicationContext)

    private class Row(val channel: ChannelEntity, val now: ProgrammeEntity?, val next: ProgrammeEntity?, val logo: Bitmap?)

    private class Rows(private val context: Context) : RemoteViewsFactory {
        private var rows: List<Row> = emptyList()

        override fun onCreate() = Unit
        override fun onDestroy() = Unit
        override fun getCount() = rows.size
        override fun getViewTypeCount() = 1
        override fun hasStableIds() = true
        override fun getItemId(position: Int) = rows.getOrNull(position)?.channel?.id ?: position.toLong()
        override fun getLoadingView(): RemoteViews? = null

        /** Called on a binder thread: blocking is fine here (and the widget host waits for it). */
        override fun onDataSetChanged() {
            rows = runBlocking { load() }
        }

        private suspend fun load(): List<Row> {
            val app = context.app
            val playlistId = OnNowWidgetWorker.playlistId(context).takeIf { it > 0 } ?: return emptyList()
            val hideAdult = app.settings.hideAdult
            val favourites = app.repository.observeFavoriteRow(playlistId, Kind.LIVE).first()
                // Anyone can see a home screen: "Hide adult" counts here, favourites or not.
                .filterNot { hideAdult && adult(it.groupTitle) }
                .take(MAX_ROWS)
            if (favourites.isEmpty()) return emptyList()
            val now = System.currentTimeMillis()
            val keys = favourites.mapNotNull { it.tvgId?.takeIf { k -> k.isNotBlank() } }.distinct()
            val programmes = if (keys.isEmpty()) emptyList() else runCatching {
                app.epg.programmesFor(playlistId, keys, now, now + NEXT_WINDOW_MS)
            }.getOrDefault(emptyList())
            val byKey = programmes.groupBy { it.channelKey }
            return favourites.map { ch ->
                val list = ch.tvgId?.let { byKey[it] }.orEmpty().sortedBy { it.startMs }
                val on = list.firstOrNull { now in it.startMs until it.endMs }
                val next = list.firstOrNull { it.startMs >= (on?.endMs ?: now) }
                Row(ch, on, next, logo(ch.logo))
            }
        }

        /** The same groups the channel queries leave out for "Hide adult" (ChannelDao). */
        private fun adult(group: String?): Boolean {
            val g = group?.lowercase() ?: return false
            return "adult" in g || "xxx" in g || "18+" in g || "porn" in g
        }

        /** A small copy of the channel's logo (widgets take bitmaps), from Coil's cache when it's there. */
        private suspend fun logo(url: String?): Bitmap? {
            url ?: return null
            val size = (36 * context.resources.displayMetrics.density).toInt()
            val request = ImageRequest.Builder(context).data(url).size(size).allowHardware(false).build()
            return (runCatching { context.imageLoader.execute(request) }.getOrNull() as? SuccessResult)?.image?.toBitmap()
        }

        override fun getViewAt(position: Int): RemoteViews {
            val row = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_on_now_row)
            val now = System.currentTimeMillis()
            return RemoteViews(context.packageName, R.layout.widget_on_now_row).apply {
                setTextViewText(R.id.widget_channel, row.channel.name)
                if (row.logo != null) setImageViewBitmap(R.id.widget_logo, row.logo) else setImageViewResource(R.id.widget_logo, R.drawable.ic_widget_live)
                val on = row.now
                setTextViewText(R.id.widget_now, on?.title ?: context.getString(R.string.widget_no_guide))
                if (on != null && on.endMs > on.startMs) {
                    setViewVisibility(R.id.widget_progress, android.view.View.VISIBLE)
                    setProgressBar(R.id.widget_progress, 1000, ((now - on.startMs) * 1000 / (on.endMs - on.startMs)).toInt().coerceIn(0, 1000), false)
                } else setViewVisibility(R.id.widget_progress, android.view.View.GONE)
                val next = row.next
                if (next != null) {
                    setViewVisibility(R.id.widget_next, android.view.View.VISIBLE)
                    val at = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(next.startMs))
                    setTextViewText(R.id.widget_next, context.getString(R.string.widget_next, at, next.title))
                } else setViewVisibility(R.id.widget_next, android.view.View.GONE)
                // The favourites as the zapping list, from this one.
                val play = PlayerActivity.intent(context, row.channel.playlistId, row.channel.id, Kind.LIVE, null, true)
                setOnClickFillInIntent(R.id.widget_row, Intent().putExtras(play))
            }
        }

        companion object {
            private const val MAX_ROWS = 12
            /** "Next" looked for this far ahead. */
            private const val NEXT_WINDOW_MS = 6 * 60 * 60 * 1000L
        }
    }
}
