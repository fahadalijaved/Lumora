package com.fahadali.lumora.ui.library

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.fahadali.lumora.app
import com.fahadali.lumora.data.WatchHistory
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost

/**
 * Watch history (R2-10, P41): what this profile watched to the end, newest first. The page is
 * Compose ([HistoryScreen], Material 3 Expressive); its rules are [HistoryRules], its taps
 * [HistoryActions] (shared with Library's Watched row). Netflix's "Watch it again" / viewing
 * activity is the reference (behaviour only). A fold keeps the search, what was typed and an open
 * confirm (the page's saved state).
 */
class HistoryActivity : AppCompatActivity(), M3eNoticeHost {

    private val playlistId by lazy { intent.getLongExtra(EXTRA_PLAYLIST_ID, -1) }
    private val history: WatchHistory by lazy { app.repository.history(playlistId) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            LumoraTheme { HistoryScreen(this, playlistId, history, HubTab.of(intent.getStringExtra(EXTRA_TAB))) { finish() } }
        }
    }

    companion object {
        private const val EXTRA_PLAYLIST_ID = "playlist_id"

        private const val EXTRA_TAB = "tab"

        fun intent(context: Context, playlistId: Long, tab: HubTab = HubTab.FINISHED): Intent =
            Intent(context, HistoryActivity::class.java).putExtra(EXTRA_PLAYLIST_ID, playlistId).putExtra(EXTRA_TAB, tab.name)
    }
}
