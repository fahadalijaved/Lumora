package com.fahadali.lumora.ui.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.PlaylistHost
import com.fahadali.lumora.ui.playlists.PlaylistDialogs
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost
import com.fahadali.lumora.ui.playlists.PlaylistsScreen
import com.fahadali.lumora.ui.stremio.AddonsScreen
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Settings: every page is its own activity, so the system's page transition moves the whole page
 * and Back / predictive back just work. The pages are Material 3 Expressive in Compose
 * ([SettingsScreen], docs/M3E_MIGRATION.md), edge to edge; their state (scroll, the collapsed bar,
 * an open dialog and what was typed in it) is saved state, so a fold or a theme change keeps it.
 *
 * Playlists and Addons are Compose pages of their own ([PlaylistsScreen], [AddonsScreen]) on the
 * same kit. Notices from the shared dialogs (an addon installed, a login checked) go to the page's
 * snackbar ([M3eNoticeHost]).
 */
class SettingsActivity : AppCompatActivity(), PlaylistHost, M3eNoticeHost {

    /** A settings page: its title. Passed by name (stable across updates). */
    enum class Page(val title: Int) {
        MAIN(R.string.settings),
        SOURCES(R.string.settings_sources),
        APPEARANCE(R.string.pref_cat_appearance),
        PLAYBACK(R.string.pref_cat_playback),
        SUBTITLES(R.string.settings_subtitles),
        DOWNLOADS(R.string.downloads),
        PARENTAL(R.string.pref_cat_parental),
        ABOUT(R.string.settings_about),
        SUBTITLE_STYLE(R.string.subs_style),
        PLAYLISTS(R.string.playlists),
        ADDONS(R.string.stremio_addons),
        LICENCES(R.string.licences),
        SOURCE_FILTERS(R.string.sources_filters),
        PLUGINS(R.string.plugins),
        SERVICES(R.string.services),
        DEVICES(R.string.devices),
        CHANGES(R.string.changes),
    }

    private val page: Page
        // An unknown name (the old Liquid glass page, gone in W3) opens the main list.
        get() = Page.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) } ?: Page.MAIN

    // ── PlaylistHost: the same playlist state the main screen has ──
    private val repo get() = app.repository
    private val raw by lazy { repo.observePlaylists().stateIn(lifecycleScope, SharingStarted.Eagerly, null) }
    override val playlists: StateFlow<List<PlaylistEntity>> by lazy {
        raw.map { it.orEmpty() }.stateIn(lifecycleScope, SharingStarted.Eagerly, emptyList())
    }
    override val activePlaylist: StateFlow<PlaylistEntity?> by lazy {
        // The same rule as MainActivity: a fallback stays in the source the user was in.
        combine(playlists, app.settings.activePlaylistFlow()) { list, id ->
            com.fahadali.lumora.data.ActivePlaylistResolver.resolve(
                list = list,
                storedId = id,
                lastProfileId = app.stremioProfiles.lastProfile,
                lastIptvId = app.settings.prefs.getLong("last_iptv_playlist", -1),
                wasStremio = id == app.stremioProfiles.lastProfile,
            )
        }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
    }
    override val refreshing: StateFlow<Set<Long>> by lazy {
        RefreshScheduler.observeRefreshing(this).stateIn(lifecycleScope, SharingStarted.Eagerly, emptySet())
    }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            dialogs.showM3u(fileUri = uri)
        }
    }
    override val dialogs: PlaylistDialogs by lazy { PlaylistDialogs(this) { pickFile.launch(arrayOf("*/*")) } }
    override val listsReady: Boolean get() = raw.value != null
    override val playlistsOrNull: StateFlow<List<PlaylistEntity>?>? get() = raw
    override val floatingBar: View? get() = null
    override fun isHeaderCollapsed(): Boolean = false
    override fun goHome() {
        startActivity(MainActivity.homeIntent(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Start the playlist state now, so pages see it as soon as they draw; the dialogs listen for
        // the add sheet's "M3U file" (it can come back after a fold).
        activePlaylist; refreshing; dialogs
        val shown = page
        val back = { onBackPressedDispatcher.onBackPressed() }
        setContent {
            LumoraTheme {
                when (shown) {
                    Page.PLAYLISTS -> PlaylistsScreen(this, back)
                    Page.ADDONS -> AddonsScreen(this, back)
                    else -> SettingsScreen(shown, this)
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_INVITE = "invite"

        /** A TV's QR code was scanned (data/sync): the page asks before it pairs. */
        fun pairIntent(context: android.content.Context, link: String): Intent = intent(context, Page.DEVICES).putExtra(EXTRA_INVITE, link)

        internal fun inviteOf(intent: Intent) = intent.getStringExtra(EXTRA_INVITE)?.let(com.fahadali.lumora.data.sync.SyncInvite::of)

        /** A Context, not an Activity: the update notice opens About from the app's own context. */
        fun intent(context: android.content.Context, page: Page): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page.name)

        /** Opens [page] with the system's page transition. */
        fun open(activity: Activity, page: Page) = activity.startActivity(intent(activity, page))

        /** The page for a main-list entry (Settings › Sources, Appearance, …). */
        fun pageForNav(navId: Int): Page? = when (navId) {
            R.id.nav_settings -> Page.MAIN
            R.id.nav_set_sources -> Page.SOURCES
            R.id.nav_set_appearance -> Page.APPEARANCE
            R.id.nav_set_playback -> Page.PLAYBACK
            R.id.nav_set_subtitles -> Page.SUBTITLES
            R.id.nav_set_downloads -> Page.DOWNLOADS
            R.id.nav_set_parental -> Page.PARENTAL
            R.id.nav_set_about -> Page.ABOUT
            R.id.nav_playlists -> Page.PLAYLISTS
            R.id.nav_addons -> Page.ADDONS
            else -> null
        }
    }
}
