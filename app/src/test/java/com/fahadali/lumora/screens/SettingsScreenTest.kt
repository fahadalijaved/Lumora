package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.settings.SettingsActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every Compose Settings page (Material 3 Expressive, Roboto Flex), cover screen, dark, with a
 * Stremio profile. Appearance has no Liquid glass row, and there is no Liquid glass page any more.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class SettingsScreenTest {
    private fun render(page: SettingsActivity.Page, mode: String = "dark") {
        Screens.watchdog("settings_${page.name.lowercase()}", 300)
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra("page", page.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2500)
            scenario.onActivity { Screens.capture(it, "settings_${page.name.lowercase()}_cover_$mode") }
        }
    }

    @Test fun main() = render(SettingsActivity.Page.MAIN)
    @Test fun plugins() = render(SettingsActivity.Page.PLUGINS)

    /** Each plugin says how it is doing, and the ones that keep failing can go at once. */
    @Test @Config(qualifiers = "w384dp-h1500dp-port-night-450dpi")
    fun pluginsHowTheyDo() {
        val url = "https://plugins.example/manifest.json"
        fun one(id: String, name: String) = "{\"id\":\"$id\",\"name\":\"$name\",\"version\":\"1\",\"filename\":\"$id.js\",\"supportedTypes\":[\"movie\",\"tv\"]}"
        val repo = com.fahadali.lumora.data.plugins.PluginManifests.parse(
            url, "{\"name\":\"Test plugins\",\"scrapers\":[${one("fox", "Quick Fox")},${one("owl", "Quiet Owl")},${one("bear", "Slow Bear")},${one("mole", "Dead Mole")}]}",
        ).copy(updatedAt = System.currentTimeMillis())
        val key = repo.scrapers.associate { it.id to it.key }
        val plugins = com.fahadali.lumora.data.plugins.Plugins
        val until = System.currentTimeMillis() + 10_000
        while (plugins.store == null && System.currentTimeMillis() < until) Thread.sleep(50)
        val state = com.fahadali.lumora.data.plugins.PluginStore::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (state.get(plugins.store!!) as kotlinx.coroutines.flow.MutableStateFlow<com.fahadali.lumora.data.plugins.PluginStore.State>).value =
            com.fahadali.lumora.data.plugins.PluginStore.State(loaded = true, repos = listOf(repo))
        // The engine outlives a test (one per process): the failures go in where it counts them.
        val made = plugins.javaClass.getDeclaredField("installed").apply { isAccessible = true }.get(plugins)!!
        val health = made.javaClass.getDeclaredField("health").apply { isAccessible = true }.get(made) as com.fahadali.lumora.data.plugins.PluginHealth
        repeat(7) { health.note(key.getValue("mole"), failed = true) }
        org.junit.Assert.assertEquals(7, plugins.failsOf(key.getValue("mole")))
        val found = com.fahadali.lumora.data.plugins.PluginStream.parseAll("[{\"url\":\"https://a.example/1.mp4\"},{\"url\":\"https://a.example/2.mp4\"}]")
        plugins.lastRun[key.getValue("fox")] = com.fahadali.lumora.data.plugins.PluginRuntime.Outcome(found, null, emptyList())
        plugins.lastRun[key.getValue("owl")] = com.fahadali.lumora.data.plugins.PluginRuntime.Outcome(emptyList(), null, emptyList())
        plugins.lastRun[key.getValue("bear")] = com.fahadali.lumora.data.plugins.PluginRuntime.Outcome(emptyList(), null, emptyList(), timedOut = true)
        plugins.lastRun[key.getValue("mole")] = com.fahadali.lumora.data.plugins.PluginRuntime.Outcome(emptyList(), "HTTP 403", emptyList())
        render(SettingsActivity.Page.PLUGINS, "doing_dark")
    }
    @Test fun services() = render(SettingsActivity.Page.SERVICES)
    @Test fun devices() = render(SettingsActivity.Page.DEVICES)

    /** The open Fold: the list with a page beside it. */
    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun mainUnfolded() {
        Screens.watchdog("settings_main_unfolded", 300)
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra("page", SettingsActivity.Page.APPEARANCE.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2500)
            scenario.onActivity { Screens.capture(it, "settings_two_pane_unfolded_dark") }
        }
    }
    /**
     * Settings > Appearance > App language: the page is made in the picked language, and says which. (AppCompat makes the
     * open page again on a pick; Robolectric can't follow that by itself, so here the pick comes first.)
     */
    @Test @Config(sdk = [32]) fun aPickedLanguageIsThePages() {
        val turkish = com.fahadali.lumora.data.AppLanguage.ALL.first { it.tag == "tr" }
        Screens.watchdog("language", 300)
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).putExtra("page", SettingsActivity.Page.APPEARANCE.name)
        com.fahadali.lumora.data.AppLanguage.set(turkish)
        try {
            ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
                Screens.settle(2500)
                scenario.onActivity { a ->
                    org.junit.Assert.assertEquals("tr", a.resources.configuration.locales[0].language)
                    org.junit.Assert.assertEquals("Uygulama dili", a.getString(com.fahadali.lumora.R.string.app_language))
                    org.junit.Assert.assertEquals(turkish, com.fahadali.lumora.data.AppLanguage.current())
                    Screens.capture(a, "settings_language_turkish_cover_dark")
                }
            }
        } finally {
            // The scenario is closed: nothing is left to be made again.
            com.fahadali.lumora.data.AppLanguage.set(null)
        }
    }

    @Test fun sources() = render(SettingsActivity.Page.SOURCES)
    @Test fun appearance() = render(SettingsActivity.Page.APPEARANCE)

    @Test fun appearanceLightGoogleSans() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fonts = com.fahadali.lumora.ui.cine.LumoraFonts
        val theme = com.fahadali.lumora.data.ThemePrefs
        try {
            theme.set(context, com.fahadali.lumora.data.ThemePrefs.Mode.LIGHT)
            com.fahadali.lumora.ui.settings.SettingsKeys.FONT.set(context.app.settings.prefs, fonts.GOOGLE)
            fonts.select(context, fonts.GOOGLE)
            render(SettingsActivity.Page.APPEARANCE, "light_google")
        } finally {
            fonts.select(context, fonts.DEFAULT)
            com.fahadali.lumora.ui.settings.SettingsKeys.FONT.set(context.app.settings.prefs, fonts.DEFAULT)
            theme.set(context, com.fahadali.lumora.data.ThemePrefs.Mode.DARK)
        }
    }
    @Test fun playback() = render(SettingsActivity.Page.PLAYBACK)
    @Test fun subtitles() = render(SettingsActivity.Page.SUBTITLES)
    @Test fun downloads() = render(SettingsActivity.Page.DOWNLOADS)
    @Test fun parental() = render(SettingsActivity.Page.PARENTAL)
    @Test fun about() = render(SettingsActivity.Page.ABOUT)
    /** What's new: this version's notes, the earlier ones below. */
    @Test fun changes() = render(SettingsActivity.Page.CHANGES)
    @Test fun subtitleStyle() = render(SettingsActivity.Page.SUBTITLE_STYLE)
    /**
     * Open-source licences: the top of the list (Libraries), further down (the rest of the libraries,
     * then Fonts), its end, and one library's notice (its licence text in full, reflowed).
     */
    @Test fun licences() {
        Screens.watchdog("settings_licences", 300)
        Screens.seedStremioProfile()
        val intent = Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java)
            .putExtra("page", SettingsActivity.Page.LICENCES.name)
        ActivityScenario.launch<SettingsActivity>(intent).use { scenario ->
            Screens.settle(2500)
            scenario.onActivity { Screens.capture(it, "settings_licences_cover_dark") }
            scenario.onActivity { scrollList(it, 0.75f) }
            Screens.settle(800)
            scenario.onActivity { Screens.captureNow(it, "settings_licences_cover_dark_2") }
            scenario.onActivity { scrollList(it, 10f) }
            Screens.settle(800)
            scenario.onActivity { Screens.captureNow(it, "settings_licences_cover_dark_3") }
            scenario.onActivity { a ->
                nodes(a).firstOrNull { n -> n.config.getOrNull(SemanticsActions.ScrollToIndex) != null }
                    ?.config?.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(0)
            }
            Screens.settle(800)
            scenario.onActivity { a ->
                val row = nodes(a).firstOrNull { n ->
                    n.config.getOrNull(SemanticsActions.OnClick) != null &&
                        n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "MaterialKolor" }
                }
                checkNotNull(row) { "no MaterialKolor row on the licences page" }
                row.config[SemanticsActions.OnClick].action?.invoke()
            }
            Screens.settle(1500)
            scenario.onActivity { Screens.captureWindows(it, "settings_licences_notice_cover_dark") }
        }
    }

    /** The page's list scrolled by [screens] screen heights (its biggest vertical scroller). */
    private fun scrollList(a: Activity, screens: Float) {
        val list = nodes(a, merged = false).filter { n ->
            n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null &&
                n.config.getOrNull(SemanticsActions.ScrollBy) != null
        }.maxByOrNull { it.boundsInWindow.width * it.boundsInWindow.height }
        checkNotNull(list) { "no list on the licences page" }
        list.config[SemanticsActions.ScrollBy].action?.invoke(0f, a.resources.displayMetrics.heightPixels * screens)
    }

    /** The Compose nodes of the activity's window (merged: a row is one node with its words). */
    private fun nodes(a: Activity, merged: Boolean = true): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) {
                v.measureAndLayoutForTest()
                out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    @Test fun sourceFilters() = render(SettingsActivity.Page.SOURCE_FILTERS)
}
