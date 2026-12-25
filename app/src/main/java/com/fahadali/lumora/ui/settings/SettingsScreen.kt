@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.foundation.layout.height
import com.fahadali.lumora.ui.m3e.settings.SettingsTile
import com.fahadali.lumora.ui.m3e.settings.SettingsSection
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.fahadali.lumora.ui.lumen.DeskMetrics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.findActivity
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsNotices
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.settings.entry
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.PlaylistHost
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * One Settings page in Material 3 Expressive ([SettingsActivity.Page]). Every page rebuilds when a
 * saved value, the playlist in use, the playlist table or a tracking account changes, and when the
 * page comes back to the front (a PIN or another page changed something meanwhile). The Liquid
 * glass page and its settings are gone (no iOS glass; W3).
 */
@Composable
fun SettingsScreen(page: SettingsActivity.Page, shell: PlaylistHost) {
    // Unfolded (the Fold's inner screen and wider): the main list and the page side by side.
    val wide = LocalConfiguration.current.screenWidthDp >= DeskMetrics.UNFOLDED_DP
    // The section open over the main list on a narrow screen; unfolding shows it beside the list.
    val grown = rememberSaveable { mutableStateOf<String?>(null) }
    if (page == SettingsActivity.Page.MAIN) {
        if (wide) SettingsTwoPane(shell, grown.value ?: SettingsActivity.Page.SOURCES.name) else SettingsInPlace(shell, grown)
        return
    }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as FragmentActivity }
    val env = remember(activity, shell) { SettingsEnv(activity, shell) }
    val host = rememberSettingsHost(onBack = { activity.onBackPressedDispatcher.onBackPressed() })
    SettingsPageContent(page, env, host)
}

/** The pages that open beside the main list on a wide screen; the rest still open on their own. */
private val PanePages = listOf(
    SettingsActivity.Page.SOURCES, SettingsActivity.Page.APPEARANCE, SettingsActivity.Page.PLAYBACK,
    SettingsActivity.Page.SUBTITLES, SettingsActivity.Page.DOWNLOADS, SettingsActivity.Page.PARENTAL,
    SettingsActivity.Page.ABOUT,
)

/** The main list's width beside the page (the Fold's inner screen: 802dp, the page gets the rest). */
private val ListPaneWidth = 360.dp

/**
 * Settings on an unfolded screen, as the system's own: the main list on the start side (the shown
 * page's row selected), the page beside it with no back arrow. The shown page is saved, so a
 * rotation keeps it; folding shows the plain main list.
 */
@Composable
private fun SettingsTwoPane(shell: PlaylistHost, start: String) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as FragmentActivity }
    val shown = rememberSaveable { mutableStateOf(start) }
    val selected = SettingsActivity.Page.entries.firstOrNull { it.name == shown.value } ?: SettingsActivity.Page.SOURCES
    val listEnv = remember(activity, shell) {
        SettingsEnv(activity, shell) { p -> (p in PanePages).also { if (it) shown.value = p.name } }
    }
    val pageEnv = remember(activity, shell) { SettingsEnv(activity, shell) }
    val listHost = rememberSettingsHost(onBack = { activity.onBackPressedDispatcher.onBackPressed() })
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(ListPaneWidth).fillMaxHeight()) {
            SettingsPageContent(SettingsActivity.Page.MAIN, listEnv, listHost, selected)
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            key(selected) {
                val pageHost = rememberSettingsHost(onBack = null)
                SettingsPageContent(selected, pageEnv, pageHost)
            }
        }
    }
}

/** Settings on a phone's screen: a section's page grows out of its tile and goes back into it ([SettingsGrow]). */
@Composable
private fun SettingsInPlace(shell: PlaylistHost, grown: androidx.compose.runtime.MutableState<String?>) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() as FragmentActivity }
    val listEnv = remember(activity, shell) {
        SettingsEnv(activity, shell) { p -> (p in PanePages).also { if (it) grown.value = p.name } }
    }
    val pageEnv = remember(activity, shell) { SettingsEnv(activity, shell) }
    val open = PanePages.firstOrNull { it.name == grown.value }?.let(::sectionOf)
    com.fahadali.lumora.ui.m3e.settings.SettingsGrow(
        open = open,
        onClose = { grown.value = null },
        list = {
            SettingsPageContent(SettingsActivity.Page.MAIN, listEnv, rememberSettingsHost(onBack = { activity.onBackPressedDispatcher.onBackPressed() }))
        },
        page = { section ->
            SettingsPageContent(PanePages.first { sectionOf(it) == section }, pageEnv, rememberSettingsHost(onBack = { grown.value = null }))
        },
    )
}

/** One page with its host: rebuilt on any change it shows, its saved defaults written once. */
@Composable
private fun SettingsPageContent(
    page: SettingsActivity.Page,
    env: SettingsEnv,
    host: SettingsHost,
    selected: SettingsActivity.Page? = null,
) {
    val shell = env.shell
    val active by shell.activePlaylist.collectAsStateWithLifecycle()
    val tableFlow = remember(shell) { shell.playlistsOrNull ?: MutableStateFlow(null) }
    val table by tableFlow.collectAsStateWithLifecycle()
    val trackers by env.app.trackers.version.collectAsStateWithLifecycle()
    LaunchedEffect(active, table, trackers) { host.changed() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { host.changed() }
    // As androidx.preference did when a page was shown: the defaults of what it saves, written once.
    remember(page) {
        SettingsKeys.ensureDefaults(
            env.prefs,
            when (page) {
                SettingsActivity.Page.SOURCES -> SettingsKeys.SOURCES
                SettingsActivity.Page.APPEARANCE -> SettingsKeys.APPEARANCE
                SettingsActivity.Page.PLAYBACK -> SettingsKeys.PLAYBACK
                SettingsActivity.Page.SUBTITLES -> SettingsKeys.SUBTITLES
                SettingsActivity.Page.DOWNLOADS -> SettingsKeys.DOWNLOADS
                SettingsActivity.Page.PARENTAL -> SettingsKeys.PARENTAL
                SettingsActivity.Page.SOURCE_FILTERS -> SettingsKeys.SOURCE_FILTERS
                else -> emptyList()
            },
        )
    }
    CompositionLocalProvider(LocalSettingsHost provides host, com.fahadali.lumora.ui.m3e.settings.LocalSettingsSection provides sectionOf(page)) {
        when (page) {
            SettingsActivity.Page.MAIN -> MainPage(env, host, selected)
            SettingsActivity.Page.SOURCES -> SourcesPage(env, host)
            SettingsActivity.Page.APPEARANCE -> AppearancePage(env, host)
            SettingsActivity.Page.PLAYBACK -> PlaybackPage(env, host)
            SettingsActivity.Page.SUBTITLES -> SubtitlesPage(env, host)
            SettingsActivity.Page.DOWNLOADS -> DownloadsPage(env, host)
            SettingsActivity.Page.PARENTAL -> ParentalPage(env, host)
            SettingsActivity.Page.ABOUT -> AboutPage(env, host)
            SettingsActivity.Page.SOURCE_FILTERS -> SourceFiltersPage(env, host)
            SettingsActivity.Page.PLUGINS -> PluginsPage(env, host)
            SettingsActivity.Page.SERVICES -> ServicesPage(env, host)
            SettingsActivity.Page.SUBTITLE_STYLE -> SubtitleStylePage()
            SettingsActivity.Page.LICENCES -> LicencesPage()
            // View pages (SettingsActivity keeps their shell).
            SettingsActivity.Page.PLAYLISTS, SettingsActivity.Page.ADDONS -> Unit
        }
    }
}

// ── Main: whose settings these are, then a row per page ──

@Composable
private fun MainPage(env: SettingsEnv, host: SettingsHost, selected: SettingsActivity.Page? = null) {
    host.version
    val last = remember { arrayOfNulls<SettingsEnv.Card>(1) }
    val card = env.card(last[0]).also { last[0] = it }
    val stremio = env.isStremioNow()
    SettingsPage(title = stringResource(R.string.settings)) {
        item("tiles") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileCard(card) { env.openProfiles() }
                SectionTiles(env, stremio, selected)
            }
        }
    }
}

/** The sections as tiles: two to a line, the looks one tall beside two (it says what is on), the first and the last wide. */
@Composable
private fun SectionTiles(env: SettingsEnv, stremio: Boolean, selected: SettingsActivity.Page?) {
    val theme = env.array(SettingsKeys.THEME.entries).getOrNull(env.array(SettingsKeys.THEME.values).indexOf(SettingsKeys.THEME.get(env.prefs))).orEmpty()
    val colour = env.s(com.fahadali.lumora.ui.lumen.AppColour.of(SettingsKeys.APP_COLOUR.get(env.prefs)).label)
    @Composable
    fun tile(section: SettingsSection, page: SettingsActivity.Page, title: Int, line: String, modifier: Modifier, min: androidx.compose.ui.unit.Dp = 132.dp, fill: Boolean = false, tall: Boolean = false) =
        SettingsTile(section, env.s(title), line, modifier, min, fill, tall, selected = page == selected) { env.open(page) }
    val gap = Arrangement.spacedBy(10.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = gap) {
        tile(
            SettingsSection.SOURCES, SettingsActivity.Page.SOURCES, R.string.settings_sources,
            env.s(if (stremio) R.string.settings_sources_summary_stremio else R.string.settings_sources_summary), Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = gap) {
            tile(SettingsSection.APPEARANCE, SettingsActivity.Page.APPEARANCE, R.string.pref_cat_appearance, "$theme \u00b7 $colour", Modifier.weight(1f).fillMaxHeight(), fill = true, tall = true)
            Column(Modifier.weight(1f), verticalArrangement = gap) {
                tile(SettingsSection.PLAYBACK, SettingsActivity.Page.PLAYBACK, R.string.pref_cat_playback, env.s(R.string.settings_playback_summary), Modifier.fillMaxWidth())
                tile(SettingsSection.SUBTITLES, SettingsActivity.Page.SUBTITLES, R.string.settings_subtitles, env.s(R.string.settings_subtitles_summary), Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = gap) {
            tile(SettingsSection.DOWNLOADS, SettingsActivity.Page.DOWNLOADS, R.string.downloads, env.s(R.string.settings_downloads_summary), Modifier.weight(1f).fillMaxHeight(), fill = true)
            tile(
                SettingsSection.PARENTAL, SettingsActivity.Page.PARENTAL, R.string.pref_cat_parental,
                env.s(if (stremio) R.string.w3pa_parental_summary_stremio else R.string.settings_parental_summary), Modifier.weight(1f).fillMaxHeight(), fill = true,
            )
        }
        tile(SettingsSection.ABOUT, SettingsActivity.Page.ABOUT, R.string.settings_about, env.s(R.string.pref_version, BuildConfig.VERSION_NAME), Modifier.fillMaxWidth(), 112.dp)
    }
}

/** The part of Settings a page belongs to (its colour and shape behind the title). */
private fun sectionOf(page: SettingsActivity.Page): SettingsSection? = when (page) {
    SettingsActivity.Page.MAIN -> null
    SettingsActivity.Page.SOURCES, SettingsActivity.Page.PLUGINS, SettingsActivity.Page.SERVICES,
    SettingsActivity.Page.PLAYLISTS, SettingsActivity.Page.ADDONS -> SettingsSection.SOURCES
    SettingsActivity.Page.APPEARANCE -> SettingsSection.APPEARANCE
    SettingsActivity.Page.PLAYBACK, SettingsActivity.Page.SOURCE_FILTERS -> SettingsSection.PLAYBACK
    SettingsActivity.Page.SUBTITLES, SettingsActivity.Page.SUBTITLE_STYLE -> SettingsSection.SUBTITLES
    SettingsActivity.Page.DOWNLOADS -> SettingsSection.DOWNLOADS
    SettingsActivity.Page.PARENTAL -> SettingsSection.PARENTAL
    SettingsActivity.Page.ABOUT, SettingsActivity.Page.LICENCES -> SettingsSection.ABOUT
}

/**
 * The main page's first card (R3-08, P48): the profile (Stremio) or playlist (IPTV) in use, its
 * avatar filling its circle, its name and its account line. Both lines keep their room while the
 * profile loads, so the card never changes height. A tap switches (TalkBack says which).
 */
@Composable
private fun ProfileCard(card: SettingsEnv.Card, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    Surface(
        onClick = onTap,
        modifier = Modifier
            .fillMaxWidth()
            .background(com.fahadali.lumora.ui.m3e.settings.settingsCardColor(), shape)
            .semantics { onClick(label = card.tapLabel) { onTap(); true } },
        shape = shape,
        color = Color.Transparent,
    ) {
        Row(
            Modifier.heightIn(min = 104.dp).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The profile's own picture in its own colour (W4-PROFILE): its character on its tile,
            // the IPTV playlist's initial on the playlist's colour, a photo covering the circle
            // (SettingsEnv draws them). Only while it loads a quiet neutral fill shows. Lumora's 1dp
            // white-10% hairline ring (DESIGN_ONE_SYSTEM 4). In the profile's M3E 9-sided cookie, the
            // shape "Who's watching?", the editor and the top strip give it (a plain circle here was a
            // second avatar shape, round 1 critics); the round art fills the cookie to its scallops.
            Box(
                Modifier.size(64.dp),
            ) {
                card.avatar?.let {
                    Image(it, contentDescription = null, modifier = Modifier.size(64.dp), contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    card.title ?: " ",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    card.summary ?: " ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (card.expired) cs.error else cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ── Sources and accounts ──

@Composable
private fun SourcesPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val stremio = env.isStremioNow()
    val shell = env.shell
    val profileName = env.profileName
    SettingsPage(title = stringResource(R.string.settings_sources)) {
        group("main") {
            link(
                "switch_source",
                env.s(if (stremio) R.string.switch_to_iptv else R.string.switch_to_stremio),
                env.s(if (stremio) R.string.chooser_iptv_summary else R.string.chooser_stremio_summary),
            ) {
                val toStremio = shell.activePlaylist.value?.isStremio != true
                env.activity.startActivity(MainActivity.useSourceIntent(env.activity, toStremio))
            }
            if (!stremio) {
                pageLink("playlists", env.s(R.string.playlists), shell.activePlaylist.value?.name) { env.open(SettingsActivity.Page.PLAYLISTS) }
            }
            if (stremio) {
                pageLink(
                    "stremio_addons", env.s(R.string.stremio_addons),
                    profileName?.let { env.s(R.string.r3_lists_for, it) } ?: env.s(R.string.stremio_addons_summary),
                ) { env.open(SettingsActivity.Page.ADDONS) }
                // What is on Netflix, Prime... as rows on Home.
                pageLink("services", env.s(R.string.services), env.s(R.string.services_summary)) { env.open(SettingsActivity.Page.SERVICES) }
                // Nuvio-format scrapers: more sources for the same titles, next to the addons.
                pageLink("plugins", env.s(R.string.plugins), env.s(R.string.plugins_summary)) { env.open(SettingsActivity.Page.PLUGINS) }
            }
            switchPref(env, SettingsKeys.ASK_SOURCE_AT_START, R.string.ask_source_at_start)
        }
        header(env.s(R.string.pref_cat_updates), "updates")
        group("updates") {
            if (stremio) switchPref(env, SettingsKeys.STREMIO_SYNC_PROGRESS, R.string.pref_stremio_sync, R.string.pref_stremio_sync_summary)
            action(
                "refresh_now",
                env.s(if (stremio) R.string.addons_reload else R.string.pref_refresh_now),
                env.s(if (stremio) R.string.stremio_reload_summary else R.string.pref_refresh_now_summary),
            ) {
                shell.activePlaylist.value?.let {
                    RefreshScheduler.refreshNow(env.activity, it.id)
                    host.snack(env.s(R.string.updating))
                }
            }
            if (!stremio) {
                action("refresh_guide", env.s(R.string.pref_refresh_guide), env.s(R.string.pref_refresh_guide_summary)) {
                    shell.activePlaylist.value?.let {
                        if (env.app.epg.epgUrl(it) == null && !it.isStremio) {
                            // Nothing to download: say so, and offer the field where a guide address goes.
                            host.snack(env.s(R.string.guide_none), env.s(R.string.guide_add_one)) { shell.dialogs.showEdit(it) }
                        } else {
                            RefreshScheduler.refreshGuide(env.activity, it.id)
                            host.snack(env.s(R.string.updating))
                        }
                    }
                }
                // Automatic refresh updates IPTV playlists and guides only.
                listPref(env, host, SettingsKeys.AUTO_REFRESH_HOURS, R.string.pref_auto_refresh) {
                    SettingsKeys.AUTO_REFRESH_HOURS.set(env.prefs, it)
                    RefreshScheduler.schedulePeriodic(env.activity)
                }
                switchPref(env, SettingsKeys.REFRESH_WIFI_ONLY, R.string.pref_wifi_only) {
                    SettingsKeys.REFRESH_WIFI_ONLY.set(env.prefs, it)
                    RefreshScheduler.schedulePeriodic(env.activity)
                }
            }
        }
        // Only the trackers this build can sign in to: without their keys the page ended in two dead
        // accounts and four greyed switches, all "Not available yet".
        if (stremio && env.app.trackers.all.any { it.configured }) {
            // Tracking accounts, kept per profile: the header says whose.
            header(profileName?.let { env.s(R.string.r3_lists_accounts_for, it) } ?: env.s(R.string.pref_cat_accounts), "accounts")
            group("accounts") {
                trackerRows(env, host, "trakt", R.string.tracker_trakt, SettingsKeys.TRAKT_MARK_WATCHED, SettingsKeys.TRAKT_IMPORT_HISTORY)
                trackerRows(env, host, "simkl", R.string.tracker_simkl, SettingsKeys.SIMKL_MARK_WATCHED, SettingsKeys.SIMKL_IMPORT_HISTORY)
            }
        }
    }
}

/**
 * A Trakt / Simkl account (for the Stremio profile in use): "Not connected" / "Signed in as …", or
 * nothing at all in a build without that service's key (its row and switches were dead). A tap links it (a code to enter on the
 * service's site) or, once linked, offers to import again or sign out. Then its two switches.
 */
private fun com.fahadali.lumora.ui.m3e.settings.GroupScope.trackerRows(
    env: SettingsEnv,
    host: SettingsHost,
    id: String,
    title: Int,
    mark: SettingsKeys.Bool,
    import: SettingsKeys.Bool,
) {
    val sync = env.app.trackers
    val tracker = sync.all.firstOrNull { it.id == id && it.configured } ?: return
    val profile = env.stremioProfile?.id
    val summary = when {
        profile == null -> env.s(R.string.tracker_stremio_only)
        sync.isLinked(tracker, profile) -> sync.userName(tracker, profile)?.let { env.s(R.string.tracker_signed_in_as, it) }
            ?: env.s(R.string.tracker_signed_in)
        else -> env.s(R.string.tracker_not_connected)
    }
    val manageKey = "tracker|$id"
    link("account_$id", env.s(title), summary) {
        val p = profile ?: return@link
        when {
            !sync.isLinked(tracker, p) -> host.open("link|$id|$p")
            else -> host.open(manageKey)
        }
    }
    dialog(manageKey) {
        val p = profile ?: return@dialog
        MessageDialog(
            title = env.s(title),
            text = summary,
            confirm = env.s(R.string.tracker_import_now) to {
                val app = env.app
                app.appScope.launch {
                    val n = sync.importHistory(tracker, p)
                    SettingsNotices.post(app.getString(R.string.tracker_imported, n))
                }
                Unit
            },
            neutral = env.s(R.string.stremio_sign_out) to { sync.signOut(tracker, p) },
            dismissLabel = env.s(R.string.close),
        )
    }
    if (profile != null) dialog("link|$id|$profile") { TrackerLinkPrompt(id, profile) }
    switchPref(env, mark, R.string.pref_tracker_mark)
    switchPref(env, import, R.string.pref_tracker_import)
}

// ── Appearance ──

@Composable
private fun AppearancePage(env: SettingsEnv, host: SettingsHost) {
    host.version
    SettingsPage(title = stringResource(R.string.pref_cat_appearance)) {
        group("display") {
            languagePref(env, host)
            // In releases since 0.1.2: the owner signed light mode off on his Fold (2026-12-22). Dark is the default.
            themePref(env) { value ->
                com.fahadali.lumora.data.ThemePrefs.set(env.activity, com.fahadali.lumora.data.ThemePrefs.Mode.valueOf(value))
                host.changed()
            }
            // Dark mode only: a light page has nothing to make black. The theme is built once per
            // screen, so this one is made again now; the others when they come back (LumenHost).
            val night = (env.activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            if (night) {
                switchPref(env, SettingsKeys.PURE_BLACK, R.string.appearance_pure_black, R.string.appearance_pure_black_summary) { on ->
                    com.fahadali.lumora.data.ThemePrefs.setPureBlack(env.activity, on)
                    env.activity.recreate()
                }
            }
            listPref(env, host, SettingsKeys.FONT, R.string.appearance_font) { value ->
                SettingsKeys.FONT.set(env.prefs, value)
                com.fahadali.lumora.ui.cine.LumoraFonts.select(env.activity, value)
                host.changed()
            }
        }
        header(env.s(R.string.lumora_pref_cat), "lumora")
        group("lumora") {
            switchPref(env, SettingsKeys.LIVING_ART, R.string.lumora_pref_living_art, R.string.lumora_pref_living_art_summary)
            colourPref(env)
            switchPref(env, SettingsKeys.PROFILE_FOLLOWS, R.string.profile_follows, R.string.profile_follows_summary)
            switchPref(env, SettingsKeys.GLOW, R.string.appearance_glow) {
                com.fahadali.lumora.ui.lumen.LumoraPrefs.setGlow(env.activity, it)
            }
            switchPref(env, SettingsKeys.BREATHING, R.string.lumora_pref_breathing, R.string.appearance_motion_summary)
            listPref(env, host, SettingsKeys.TRAILERS, R.string.lumora_pref_trailers)
        }
        header(env.s(R.string.r2hp_pref_cat_home), "home")
        group("home") {
            listPref(env, host, SettingsKeys.COVER_HOME, R.string.lumora_pref_cover_home)
            switchPref(env, SettingsKeys.TONIGHT, R.string.lumora_pref_tonight)
            switchPref(env, SettingsKeys.HOME_POSTER_TITLES, R.string.r2hp_pref_poster_titles, R.string.r2hp_pref_poster_titles_summary)
        }
        header(env.s(R.string.pref_cat_navigation), "navigation")
        group("navigation") {
            // Lumora's own (the default) or the Material ones the bar had before; the bar follows at once.
            pickPref(env, SettingsKeys.TAB_ICONS, R.string.tab_icons)
            listPref(env, host, SettingsKeys.TAB_BAR_SCROLL, R.string.tab_bar_scroll)
            // Top: the avatar in the top strip. Bottom: an M3E FAB menu above the bar (W4-PROFILE);
            // MainActivity reads it again when it comes back from Settings.
            pickPref(env, SettingsKeys.PROFILE_BUTTON, R.string.w4p_profile_button)
            // No Liquid glass row any more: Lumora has no iOS glass (docs/M3E_MIGRATION.md).
        }
    }
}
