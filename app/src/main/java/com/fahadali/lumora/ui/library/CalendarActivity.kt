package com.fahadali.lumora.ui.library

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.EpisodeFeed
import com.fahadali.lumora.data.stremio.EpisodeFeeds
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost

/**
 * "Coming up" (R2-04, P4): when the next episodes of the shows this Stremio profile follows come
 * out, as an agenda (a month grid doesn't fit the 384dp cover screen). The page is Compose
 * ([CalendarScreen], Material 3 Expressive); Stremio's own Calendar is the reference (behaviour only).
 *
 * Its data is the profile's EpisodeFeed (shared with New episodes, Home and the title page), so a
 * fold or a trip to the title page and back keeps the list as it was.
 */
class CalendarActivity : AppCompatActivity(), M3eNoticeHost {

    private val playlistId by lazy { intent.getLongExtra(EXTRA_PLAYLIST_ID, -1) }
    private val feed: EpisodeFeed by lazy { EpisodeFeeds.of(app, playlistId) }
    private val load by lazy { FeedLoad(this, feed) { it.upcoming.isNotEmpty() } }
    /** Settings › Playback › Hide spoilers, read again when the page comes back. */
    private var hideSpoilers by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSpoilers = app.settings.hideSpoilers
        setContent {
            LumoraTheme { CalendarScreen(this, playlistId, feed, load, hideSpoilers) { finish() } }
        }
        load.load(force = false)
    }

    override fun onResume() {
        super.onResume()
        // Settings › Playback › Hide spoilers may have changed while we were away.
        hideSpoilers = app.settings.hideSpoilers
    }

    companion object {
        /** The season the title page opens on (an Int, the season's number). R2-15 reads it. */
        const val EXTRA_DETAILS_SEASON = "details_season"
        private const val EXTRA_PLAYLIST_ID = "playlist_id"

        fun intent(context: Context, playlistId: Long): Intent =
            Intent(context, CalendarActivity::class.java).putExtra(EXTRA_PLAYLIST_ID, playlistId)
    }
}
