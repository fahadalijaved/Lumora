package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.ExploreAddon
import com.fahadali.lumora.data.stremio.Manifest
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.stremio.ExploreAddonsActivity
import com.fahadali.lumora.ui.stremio.ExploreList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Explore addons in Material 3 Expressive (W1-EXPLORE), cover screen and unfolded, dark, on a
 * Stremio profile with Cinemeta installed: the lists loading, then Official and Community with
 * their buttons (Cinemeta: Installed); the Sources filter; a search; a search that finds nothing
 * under a filter (Show all); a row's details sheet, then the page recreated from its saved state
 * (a fold): the filter, the search with its words and the open sheet are kept; and the error
 * (no list answered) with Try again.
 *
 * The addon catalogue is the recorded one (screens.fixtures) when there is one; the fixtures have
 * none today, so the page is handed a list seeded here (ExploreAddonsActivity.source), with
 * Stremio's real names and descriptions.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class ExploreAddonsScreenTest {

    // ── The list, a filter, a search ──

    @Test fun listCover() = list("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun listUnfolded() = list("unfolded")

    private fun list(size: String) {
        Screens.watchdog("explore_list_$size", 300)
        val pid = Screens.seedStremioProfile()
        // The seeded list answers only once the loading state has been shot: a fixed delay (2.5 s)
        // ran out before the first capture on a busy server, and the page skipped its loading state.
        val gate = CompletableDeferred<Unit>()
        val addons = catalogue(pid, answerAfterMs = 0, gate = gate)
        val source = addons.first(::installableSource)
        val notSource = addons.first { ExploreAddon.KIND_SOURCES !in it.kinds }
        explore(pid, settleMs = 600) { _, a ->
            // Still asking: the loading indicator.
            capture(a, "explore_loading_${size}_dark")
            assertTrue("loading: ${dump(a)}", has(a, a.getString(R.string.m3e_explore_loading)))
            gate.complete(Unit)

            waitFor(10_000) { has(a, name(source)) }
            Screens.settle(1500)
            capture(a, "explore_list_${size}_dark")
            assertTrue("the Official group: ${dump(a)}", has(a, a.getString(R.string.r2acc_group_official)))
            assertTrue("the Community group", has(a, a.getString(R.string.r2acc_group_community)))
            assertTrue("Cinemeta is installed on this profile: ${dump(a)}", hasAction(a, a.getString(R.string.r2acc_installed)))
            assertTrue("an Install button", hasAction(a, a.getString(R.string.addon_install)))

            // Sources only: what has no streams goes.
            click(a, a.getString(R.string.r2acc_filter_sources))
            Screens.settle(1200)
            capture(a, "explore_sources_${size}_dark")
            assertTrue("Sources is picked", selected(a, a.getString(R.string.r2acc_filter_sources)))
            assertTrue("a source stays: ${dump(a)}", has(a, name(source)))
            assertFalse("${name(notSource)} has no streams", has(a, name(notSource)))

            // The search: the bar's own field, the filter row still under it.
            click(a, a.getString(R.string.search))
            Screens.settle(800)
            val word = searchWord(source)
            type(a, word)
            Screens.settle(1200)
            capture(a, "explore_search_${size}_dark")
            assertEquals(word, fieldText(a))
            assertTrue("the search finds ${name(source)}: ${dump(a)}", has(a, name(source)))
            val others = ExploreList.split(addons, ExploreList.Filter.SOURCES, word)
            assertTrue("only what matches", others.official.size + others.community.size < addons.size)

            // Nothing like that under Sources: the kit's empty state, with Show all.
            type(a, "zzqx")
            Screens.settle(1200)
            capture(a, "explore_no_match_${size}_dark")
            assertTrue("no match: ${dump(a)}", has(a, a.getString(R.string.r2acc_no_match)))
            assertTrue("with Show all", has(a, a.getString(R.string.r2acc_show_all)))
        }
    }

    // ── The details sheet, and the page recreated (a fold) ──

    @Test fun detailsCover() = details("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun detailsUnfolded() = details("unfolded")

    private fun details(size: String) {
        Screens.watchdog("explore_details_$size", 400)
        val pid = Screens.seedStremioProfile()
        val addons = catalogue(pid, answerAfterMs = 0)
        val source = addons.first(::installableSource)
        val word = searchWord(source)
        explore(pid) { page, first ->
            waitFor(10_000) { has(first, name(source)) }
            Screens.settle(800)
            // A filter and a search first: the recreate has to keep them too.
            click(first, first.getString(R.string.r2acc_filter_sources))
            Screens.settle(600)
            click(first, first.getString(R.string.search))
            Screens.settle(600)
            type(first, word)
            Screens.settle(800)

            // A tap on the row: its details in a sheet.
            click(first, name(source))
            waitFor(5_000) { sheetUp(first, source) }
            Screens.settle(1200)
            capture(first, "explore_details_${size}_dark")
            assertTrue("the sheet is up: ${popupTexts(first)}", sheetUp(first, source))
            val install = first.getString(R.string.addon_install)
            assertTrue("with Install", if (sideBySide(first)) has(first, install) else install in popupTexts(first))

            // Recreated from its saved state (a fold): the filter, the words and the sheet are back.
            val second = recreate(page)
            Screens.settle(1500)
            assertTrue("a new activity", second !== first)
            waitFor(8_000) { sheetUp(second, source) }
            Screens.settle(1200)
            capture(second, "explore_details_recreated_${size}_dark")
            assertTrue("the sheet is open again: ${popupTexts(second)}", sheetUp(second, source))
            assertTrue("Sources is still picked", selected(second, second.getString(R.string.r2acc_filter_sources)))
            assertEquals("the words are kept", word, fieldText(second))
        }
    }

    // ── No list answered ──

    @Test fun errorCover() = error("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun errorUnfolded() = error("unfolded")

    private fun error(size: String) {
        Screens.watchdog("explore_error_$size", 300)
        val pid = Screens.seedStremioProfile()
        ExploreAddonsActivity.source = { _, _ -> null }
        explore(pid) { _, a ->
            waitFor(5_000) { has(a, a.getString(R.string.r2acc_load_failed)) }
            Screens.settle(800)
            capture(a, "explore_error_${size}_dark")
            assertTrue("the error: ${dump(a)}", has(a, a.getString(R.string.r2acc_load_failed)))
            assertTrue("with Try again", has(a, a.getString(R.string.r2acc_try_again)))
        }
    }

    // ── The catalogue ──

    /**
     * The addon lists the page shows: the recorded catalogue when the fixtures have one, else the
     * seeded list, handed to the page [answerAfterMs] after it asks, or once [gate] opens (at most
     * 30 s), the loading state meanwhile.
     */
    private fun catalogue(pid: Long, answerAfterMs: Long, gate: CompletableDeferred<Unit>? = null): List<ExploreAddon> {
        val recorded = FixtureInterceptor.fileFor("https://v3-cinemeta.strem.io/addon_catalog/all/official.json".toHttpUrl())
        if (recorded?.isFile == true) {
            runBlocking { Screens.app().stremioFor(pid).exploreAddons() }?.let { return it }
        }
        val list = seeded()
        ExploreAddonsActivity.source = { _, _ ->
            if (answerAfterMs > 0) delay(answerAfterMs)
            if (gate != null) withTimeoutOrNull(30_000) { gate.await() }
            list
        }
        return list
    }

    private fun seeded(): List<ExploreAddon> = listOf(
        addon("com.linvo.cinemeta", "Cinemeta", "The official addon for movie and series catalogs", official = true,
            kinds = setOf(ExploreAddon.KIND_CATALOGS, ExploreAddon.KIND_METADATA), url = "https://v3-cinemeta.strem.io/manifest.json"),
        addon("org.stremio.opensubtitlesv3", "OpenSubtitles v3", "OpenSubtitles v3 Addon for Stremio", official = true,
            kinds = setOf(ExploreAddon.KIND_SUBTITLES), url = "https://opensubtitles-v3.strem.io/manifest.json"),
        addon("org.stremio.local", "Local Files", "Local add-on to find playable files: .torrent, .mp4, .mkv and .avi", official = true,
            kinds = setOf(ExploreAddon.KIND_SOURCES, ExploreAddon.KIND_CATALOGS), version = "1.10.0"),
        addon("org.stremio.watchhub", "WatchHub", "Find where to stream or buy your favourite movies and series<br>Netflix, Hulu, Amazon and more",
            official = true, kinds = setOf(ExploreAddon.KIND_SOURCES), version = "0.4.0"),
        addon("com.stremio.torrentio.addon", "Torrentio", "Provides torrent streams from scraped torrent providers. Currently supports YTS(+), EZTV(+), RARBG(+), 1337x(+), ThePirateBay(+), KickassTorrents(+) and many more",
            kinds = setOf(ExploreAddon.KIND_SOURCES), configurable = true, version = "0.0.14"),
        addon("debrid.search", "Debrid Search", "Search your debrid&nbsp;cloud and its cached torrents", kinds = setOf(ExploreAddon.KIND_SOURCES),
            configurationRequired = true, version = "1.2.0"),
        addon("org.stremio.animekitsu", "Anime Kitsu", "Unofficial Kitsu.io anime catalog addon",
            kinds = setOf(ExploreAddon.KIND_CATALOGS, ExploreAddon.KIND_METADATA), version = "0.0.10"),
        addon("community.subsource", "Subsource", null, kinds = setOf(ExploreAddon.KIND_SUBTITLES), version = "1.0.3"),
        addon("ar.cinema", "سينما عربية", "أفلام ومسلسلات عربية", kinds = setOf(ExploreAddon.KIND_CATALOGS), version = "2.0.0"),
        addon("community.trakt", "Trakt Lists", "Your Trakt watchlist, collection and lists as catalogs",
            kinds = setOf(ExploreAddon.KIND_CATALOGS), configurationRequired = true, version = "3.1.0"),
        addon("community.youtube", "YouTube", "Watch YouTube channels you subscribe to", kinds = setOf(ExploreAddon.KIND_SOURCES, ExploreAddon.KIND_CATALOGS),
            version = "1.4.1"),
    )

    private fun addon(
        id: String,
        name: String,
        description: String?,
        official: Boolean = false,
        kinds: Set<String>,
        configurable: Boolean = false,
        configurationRequired: Boolean = false,
        version: String = "1.0.0",
        url: String = "https://${id.replace('.', '-')}.example.com/manifest.json",
    ) = ExploreAddon(
        addon = Addon(
            url,
            Manifest(
                id = id, name = name, version = version, description = description, logo = null,
                types = listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES), idPrefixes = null, catalogs = emptyList(),
                resources = emptyList(), configurable = configurable || configurationRequired,
            ),
        ),
        official = official,
        installed = false,
        configurationRequired = configurationRequired,
        configurable = configurable || configurationRequired,
        kinds = kinds,
    )

    /** A community source that installs as it is (Torrentio in the seeded list). */
    private fun installableSource(e: ExploreAddon): Boolean =
        !e.official && ExploreAddon.KIND_SOURCES in e.kinds && !e.configurationRequired

    private fun name(e: ExploreAddon): String = Stremio.decodeEntities(e.addon.manifest.name)

    /** A word only [e]'s name has at its start (its first five letters, lower case). */
    private fun searchWord(e: ExploreAddon): String = name(e).lowercase().take(5)

    /** The details sheet of [e] is up: its name and its "Version … · Community" line. */
    private fun sheetUp(a: Activity, e: ExploreAddon): Boolean {
        val texts = popupTexts(a)
        val meta = listOf(
            a.getString(R.string.r2acc_details_version, e.addon.manifest.version),
            a.getString(if (e.official) R.string.r2acc_details_official else R.string.r2acc_details_community),
        ).joinToString(" · ")
        // Side by side (the open Fold) the details stand in the page, not in a sheet over it.
        if (sideBySide(a)) return has(a, name(e)) && has(a, meta)
        return name(e) in texts && meta in texts
    }

    private fun sideBySide(a: Activity): Boolean =
        a.resources.configuration.screenWidthDp >= com.fahadali.lumora.ui.lumen.DeskMetrics.TWO_PANE_DP

    // ── Helpers ──

    /** A page and the controller that runs it (a recreate swaps the controller). */
    private class Page(val intent: Intent, var controller: ActivityController<ExploreAddonsActivity>)

    private fun explore(pid: Long, settleMs: Long = 2000, block: (Page, Activity) -> Unit) {
        val original = defaultSource
        // The page's one-ask-per-profile map is static and outlives a test (Robolectric keeps the
        // sandbox): an earlier test's ask for the same profile id still running was joined, and the
        // page skipped its loading state.
        runCatching {
            val f = ExploreAddonsActivity::class.java.getDeclaredField("loads").apply { isAccessible = true }
            val loads = f.get(null) as MutableMap<*, *>
            synchronized(loads) { loads.clear() }
        }
        val intent = ExploreAddonsActivity.intent(Screens.app(), pid)
        val page = Page(intent, Robolectric.buildActivity(ExploreAddonsActivity::class.java, intent).setup())
        try {
            Screens.settle(settleMs)
            block(page, page.controller.get())
        } finally {
            runCatching { page.controller.pause().stop().destroy() }
            Screens.settle(500)
            ExploreAddonsActivity.source = original
        }
    }

    /**
     * The page recreated from its saved state, as after a fold or a restore: the state saved, the
     * page gone, a new one made from that state (as DiscoverScreenTest does it).
     */
    private fun recreate(page: Page): Activity {
        val state = Bundle()
        val old = page.controller.get()
        page.controller.saveInstanceState(state)
        page.controller.pause().stop().destroy()
        // The system takes the old window away (Robolectric doesn't): its composition and the
        // sheet it opened go with it.
        runCatching { old.windowManager.removeViewImmediate(old.window.decorView) }
        Screens.settle(300)
        page.controller = Robolectric.buildActivity(ExploreAddonsActivity::class.java, page.intent).setup(state)
        return page.controller.get()
    }

    /** Every window laid out (Robolectric never draws one, Compose lays out in its draw), then the picture. */
    private fun capture(activity: Activity, name: String) {
        repeat(2) {
            for (r in roots()) nodesIn(r)
            Screens.settle(300)
        }
        // Every window: the sheet is a window of its own.
        Screens.captureWindows(activity, name)
    }

    /** Every window root of the app (the activity's, the sheet's). */
    private fun roots(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val global = wmg.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(global) as Array<String>
        return names.mapNotNull { wmg.getMethod("getRootView", String::class.java).invoke(global, it) as? View }
            .filter { it.isAttachedToWindow && it.width > 0 && it.height > 0 }
    }

    /** The Compose nodes under [root] (merged: a row or a chip is one node with its words), freshly laid out. */
    private fun nodesIn(root: View, merged: Boolean = true): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                v.updateSemanticsForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun popups(activity: Activity): List<View> = roots().filter { it !== activity.window.decorView }

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    /** Every text in the windows over the activity (the sheet). */
    private fun popupTexts(activity: Activity): List<String> =
        popups(activity).flatMap { nodesIn(it, merged = false) }.flatMap { texts(it) }

    /** What the page holds, for a failed check. */
    private fun dump(activity: Activity): String {
        val words = nodesIn(activity.window.decorView, merged = false).flatMap { texts(it) }.distinct().take(50)
        return "destroyed=${activity.isDestroyed} h=${activity.window.decorView.height} words=$words"
    }

    /** Whether the activity's own window says [text] (a node's text or description). */
    private fun has(activity: Activity, text: String): Boolean =
        nodesIn(activity.window.decorView, merged = false).any { n -> texts(n).any { it == text } }

    /** Whether a row's action icon reads out [label] (r2acc_action_cd: "<label> <addon name>"). */
    private fun hasAction(activity: Activity, label: String): Boolean =
        nodesIn(activity.window.decorView, merged = false).any { n -> texts(n).any { it.startsWith("$label ") } }

    /** Whether the chip that says [text] is selected. */
    private fun selected(activity: Activity, text: String): Boolean =
        nodesIn(activity.window.decorView).any { n -> texts(n).any { it == text } && n.config.getOrNull(SemanticsProperties.Selected) == true }

    /** Taps the node on the page that says [text] (a row, a chip, the bar's Search). */
    private fun click(activity: Activity, text: String) {
        val node = nodesIn(activity.window.decorView).firstOrNull { n -> SemanticsActions.OnClick in n.config && texts(n).any { it == text } }
        assertNotNull("nothing says \"$text\": ${dump(activity)}", node)
        node!!.config[SemanticsActions.OnClick].action?.invoke()
    }

    /** The search field (it takes text). */
    private fun field(activity: Activity): SemanticsNode? =
        nodesIn(activity.window.decorView, merged = false).firstOrNull { SemanticsActions.SetText in it.config }

    /** Types [text] into the search field (all of it, as a paste would). */
    private fun type(activity: Activity, text: String) {
        val f = field(activity)
        assertNotNull("the search field is up", f)
        f!!.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
    }

    private fun fieldText(activity: Activity): String? = field(activity)?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    private fun waitFor(ms: Long, done: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            Screens.settle(200)
            if (done()) return
        }
    }

    private companion object {
        /** The page's own source (the profile's repository), put back after every render. */
        val defaultSource = ExploreAddonsActivity.source
    }
}
