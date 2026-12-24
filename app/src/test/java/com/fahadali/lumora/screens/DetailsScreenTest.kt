package com.fahadali.lumora.screens

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.details.DetailsActivity
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The title page (Material 3 Expressive, Compose) of a series with 30 seasons (South Park), a
 * five-season one (Person of Interest) and a film (Inception), cover screen, dark: the top, then
 * scrolled with the tabs pinned, the episodes, the other sections. Play's halo shows at rest, Play's
 * episode still is lit (selected), and the film's More like this is shot once more with every
 * poster's glow lit (LumoraGlowDebug). More like this needs Cinemeta's genre pages: the fixtures
 * hold them for these titles' genres (movie Adventure / Sci-Fi / Thriller, series Animation /
 * Comedy / Action / Crime / Drama), made from the recorded catalog pages (their titles filtered by
 * genre; imdbRating ones sorted by rating), so the grid renders instead of its error line.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = "w384dp-h896dp-port-night-450dpi")
class DetailsScreenTest {

    private fun launch(type: String, id: String, name: String, shot: String, steps: (ActivityScenario<DetailsActivity>, (String) -> Unit) -> Unit) {
        Screens.watchdog(shot, 300)
        val pid = Screens.seedStremioProfile()
        val intent = Intent(Screens.app(), DetailsActivity::class.java)
            .putExtra("channel_id", -1L)
            .putExtra("playlist_id", pid)
            .putExtra("fallback_url", "stremio:$type:$id")
            .putExtra("fallback_name", name)
            .putExtra("fallback_poster", "https://images.metahub.space/poster/medium/$id/img")
        ActivityScenario.launch<DetailsActivity>(intent).use { scenario ->
            Screens.settle(6000)
            steps(scenario) { n ->
                scenario.onActivity {
                    println("DETAILS ${shot}_$n ${it.debugState()}")
                    Screens.capture(it, "${shot}_$n")
                }
            }
        }
    }

    private fun scroll(s: ActivityScenario<DetailsActivity>, screens: Float) {
        s.onActivity { a -> a.scrollPageBy(a.resources.displayMetrics.heightPixels * screens) }
        Screens.settle(1500)
    }

    @Test fun seriesCoverDark() = launch("series", "tt0121955", "South Park", "details_series_cover_dark") { s, shot ->
        shot("1")
        scroll(s, 0.75f)
        shot("2")
        scroll(s, 0.75f)
        shot("3")
        // A far season: the chips scroll to it.
        s.onActivity { it.pickSeasonAt(22) }
        Screens.settle(1500)
        shot("4_season23")
        s.onActivity { it.showSectionAt(1) }
        Screens.settle(4000)
        shot("5_more")
        s.onActivity { it.showSectionAt(2) }
        Screens.settle(2500)
        shot("6_details")
        // Landed on Details & cast's top with every row of it on screen (a short section can't go
        // further down), so the next shot goes back UP a little: the tabs leave the bar's foot and
        // the synopsis comes back above them.
        scroll(s, -0.25f)
        shot("7_details")
    }

    @Test fun seriesFewSeasons() = launch("series", "tt1839578", "Person of Interest", "details_poi_cover_dark") { s, shot ->
        shot("1")
        scroll(s, 0.9f)
        shot("2")
    }

    /** "Play the best source" on: Play and its other half, the sources (a film, and a show; one title a test). */
    private fun withPlayBest(run: () -> Unit) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(Screens.app())
        prefs.edit().putString(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_PLAY_MODE, com.fahadali.lumora.data.stremio.SourcePrefs.MODE_BEST).commit()
        try { run() } finally { prefs.edit().remove(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_PLAY_MODE).commit() }
    }

    @Test fun splitPlayMovie() = withPlayBest { launch("movie", "tt1375666", "Inception", "details_split_movie_cover_dark") { _, shot -> shot("1") } }

    @Test fun splitPlaySeries() = withPlayBest { launch("series", "tt1839578", "Person of Interest", "details_split_series_cover_dark") { _, shot -> shot("1") } }

    @Test fun movieCoverDark() = launch("movie", "tt1375666", "Inception", "details_movie_cover_dark") { s, shot ->
        shot("1")
        scroll(s, 0.75f)
        shot("2")
        s.onActivity { it.showSectionAt(1) }
        Screens.settle(4000)
        shot("3_more")
        // Every poster's glow lit (the selected look: rim and halo), then back to rest. Lit, each
        // tile looks its title's palette up (PaletteStore.of: a small decode of the poster Coil
        // holds on disk, two at a time; a few ms each on the phone), so the shot waits for them
        // (400 ms showed every glow in the page's teal). Under Robolectric those cache-only Coil
        // decodes, run from a background coroutine, often stall (seen 2026-11-05: two decodes held
        // the store's permits for the whole wait); the Perf lines below say which titles answered.
        s.onActivity { LumoraGlowDebug.lit = true }
        Screens.settle(3000)
        shot("4_more_glow")
        s.onActivity { LumoraGlowDebug.lit = false }
        // The palettes the lit tiles found ("lumen palette <key> <ms>ms memory|disk|decode").
        org.robolectric.shadows.ShadowLog.getLogsForTag("Lumora-Perf")
            .filter { "lumen palette" in it.msg }
            .forEach { println("DETAILS perf ${it.msg}") }
    }

    /**
     * No backdrop yet (MetaHub's held back past the shot): the poster's stand-in under the hero, a
     * tiny decode made soft once and drawn scaled up (W5: no RenderEffect blur, every API level).
     */
    @Test fun seriesStandInCoverDark() {
        FixtureInterceptor.delayFor = { url -> if ("/background/" in url.encodedPath) 12_000L else 0L }
        try {
            launch("series", "tt1839578", "Person of Interest", "details_standin_cover_dark") { _, shot -> shot("1") }
        } finally {
            FixtureInterceptor.delayFor = { 0L }
        }
    }

    @Test @Config(qualifiers = "w384dp-h896dp-port-notnight-450dpi")
    fun seriesCoverLight() = launch("series", "tt1839578", "Person of Interest", "details_poi_cover_light") { s, shot ->
        shot("1")
        scroll(s, 0.9f)
        shot("2")
    }

    @Test @Config(qualifiers = "w802dp-h890dp-land-night-450dpi")
    fun seriesUnfolded() = launch("series", "tt0121955", "South Park", "details_series_unfolded_dark") { s, shot ->
        shot("1")
        scroll(s, 0.7f)
        shot("2")
    }
}
