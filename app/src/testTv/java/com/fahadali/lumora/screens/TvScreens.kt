package com.fahadali.lumora.screens

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.tv.TvDetailsActivity
import com.fahadali.lumora.tv.TvGridActivity
import com.fahadali.lumora.tv.TvMainActivity
import com.fahadali.lumora.tv.player.TvPlayerActivity
import com.fahadali.lumora.ui.common.FocusRing
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowChoreographer

/**
 * The TV render harness (TV wave 1, W1-TOOLS): the TV app as the TCL sees it, for every TV render
 * test from wave 2 on. Keys go through [TvRemote].
 *
 * Running TV renders (slow, so only with -Pscreens; pictures go to app/build/screens):
 * ```
 * ./gradlew :app:testTvDebugUnitTest -Pscreens --tests 'com.fahadali.lumora.screens.Tv*'
 * ./gradlew :app:testTvDebugUnitTest -Pscreens --tests '*TvHarnessSelfTest*'
 * ```
 * A TV render test lives in package com.fahadali.lumora.screens (so plain testTvDebugUnitTest runs
 * skip it; it is always COMPILED, so never name a resource id another package may delete), its
 * class name starts with "Tv", and it is annotated
 * ```
 * @RunWith(AndroidJUnit4::class)
 * @GraphicsMode(GraphicsMode.Mode.NATIVE)
 * @Config(sdk = [36], application = ScreensApp::class, qualifiers = TvScreens.TV)
 * ```
 * Each test calls [tvSetup] first (leanback on, out of touch mode), then [kitHost] for a composable
 * or [main] / [details] / [grid] / [player] for an activity, drives it with [TvRemote], and saves
 * pictures with [capture] (1920 x 1080). [lit] lights every glow.
 *
 * The wave rule: wave-1 render tests host their composables privately (this harness lands in the
 * same wave). From wave 2, every TV render test uses TvScreens / TvRemote, and a helper they lack
 * is written privately in that test's own file: only W1-TOOLS edits these two files.
 */
object TvScreens {
    /**
     * A 1080p TV: 1920 x 1080 px at xhdpi, landscape, the television UI mode, dark (Android wants
     * the UI-mode type before night mode).
     */
    const val TV = "w960dp-h540dp-land-television-night-xhdpi"

    /**
     * Before anything starts: the TV's features (FEATURE_LEANBACK and FEATURE_TELEVISION) and a
     * remote's input (out of touch mode). Compose foundation reads leanback when it picks a list's
     * default BringIntoViewSpec (a pivot at 30% on TVs), so a test must see what the TCL sees.
     * [name]: a watchdog writes hang-<name>.txt if the test is still running after [seconds].
     */
    fun tvSetup(name: String? = null, seconds: Long = 240) {
        name?.let { Screens.watchdog(it, seconds) }
        // Not always the first test of its JVM (forkEvery = 1 forks per class, not per test).
        Screens.unstickCompose()
        val pm = shadowOf(Screens.app().packageManager)
        pm.setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        @Suppress("DEPRECATION")
        pm.setSystemFeature(PackageManager.FEATURE_TELEVISION, true)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    // ── Composables, hosted ──

    /**
     * [content] in a test-only AppCompatActivity themed Theme.Lumora.Tv ([TvKitHostActivity], built
     * with Robolectric.buildActivity and known to the package manager for the test), settled for
     * [settleMs]. Close it (`use { }`): the frames left run out before the next test.
     * ```
     * TvScreens.kitHost("tv_cards") { CardsRow() }.use { h ->
     *     TvRemote.press(h.activity, KeyEvent.KEYCODE_DPAD_RIGHT)
     *     h.capture("focused")   // build/screens/tv_cards_focused.png
     * }
     * ```
     */
    fun kitHost(name: String, settleMs: Long = 1500, content: @Composable () -> Unit): KitHost {
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                this.name = TvKitHostActivity::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora_Tv
                screenOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            },
        )
        TvKitHostActivity.pending = content
        // A launch needs free-running frames (Screens.settle pauses them, also across tests).
        ShadowChoreographer.setPaused(false)
        val controller = try {
            // As ActivityScenario launches the app's activities: resumed, visible, and its window
            // focused (what a TV's foreground window is; Compose reads it).
            Robolectric.buildActivity(TvKitHostActivity::class.java).setup().windowFocusChanged(true)
        } finally {
            TvKitHostActivity.pending = null
        }
        val host = KitHost(name, controller)
        Screens.settleCompose(settleMs)
        return host
    }

    /**
     * [content] in a ComposeView over [a]'s content (a launched TV activity: its key handling, the
     * held D-pad pacing included, runs before the composable sees a key). Remove it with
     * `(view.parent as ViewGroup).removeView(view)`.
     */
    fun overlay(a: Activity, settleMs: Long = 800, content: @Composable () -> Unit): ComposeView {
        val view = ComposeView(a).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent(content)
        }
        a.findViewById<ViewGroup>(android.R.id.content).addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        Screens.settleCompose(settleMs)
        return view
    }

    /** A hosted composable ([kitHost]). */
    class KitHost internal constructor(val name: String, private val controller: ActivityController<TvKitHostActivity>) : AutoCloseable {
        val activity: TvKitHostActivity get() = controller.get()

        /** build/screens/<name>[_suffix].png, every window (dialogs, popups) included. */
        fun capture(suffix: String? = null) = capture(activity, if (suffix == null) name else "${name}_$suffix")

        fun settle(ms: Long = 300) = Screens.settleCompose(ms)

        override fun close() {
            runCatching { if (!activity.isDestroyed) controller.pause().stop().destroy() }
            // Let the frames left run out: a Compose frame pending when the test ends is dropped with
            // the Choreographer, and the next test's Compose would never draw again.
            Screens.settle(500)
        }
    }

    // ── The TV activities ──

    /** What the app holds when an activity starts. */
    enum class Seed {
        /** Nothing: the first-launch question. */
        NONE,

        /** The Xtream playlist "Gold IPTV" in use (Screens.seedIptvPlaylist): Live, films, shows, guide. */
        IPTV,

        /** A Stremio profile "Me" in use, Cinemeta from the fixtures (Screens.seedStremioProfile). */
        STREMIO,
    }

    /** Seeds the app; the playlist / profile id (-1 for [Seed.NONE]). */
    fun seed(seed: Seed): Long = when (seed) {
        Seed.NONE -> -1L
        Seed.IPTV -> Screens.seedIptvPlaylist()
        Seed.STREMIO -> Screens.seedStremioProfile()
    }

    /**
     * Launches [intent]'s activity (declared in the TV manifest), settles [settleMs] of real time,
     * runs [block] on it (the main thread: settle, press and capture inside), and closes it.
     */
    fun <A : Activity> launch(intent: Intent, settleMs: Long = 4000, block: (A) -> Unit) {
        // A launch needs free-running frames (Screens.settle pauses them).
        ShadowChoreographer.setPaused(false)
        ActivityScenario.launch<A>(intent).use { scenario ->
            Screens.settle(settleMs)
            scenario.onActivity { a -> block(a) }
        }
    }

    /** TvMainActivity (Home first) after [seed]. */
    fun main(seed: Seed = Seed.IPTV, settleMs: Long = 4000, block: (TvMainActivity) -> Unit) {
        seed(seed)
        launch(Intent(Screens.app(), TvMainActivity::class.java), settleMs, block)
    }

    /** One title of the seeded IPTV playlist ([kind], [name]: Screens.seedIptvPlaylist's rows). */
    fun iptvTitle(kind: String, name: String, pid: Long = Screens.seedIptvPlaylist()): ChannelEntity =
        runBlocking { Screens.app().database.channels().byName(pid, kind, name) }
            ?: error("$kind \"$name\" is not in the IPTV seed")

    /** TvDetailsActivity for an IPTV title (The Matrix by default). */
    fun details(kind: String = Kind.MOVIE, name: String = "The Matrix", settleMs: Long = 4000, block: (TvDetailsActivity) -> Unit) {
        val title = iptvTitle(kind, name)
        launch(TvDetailsActivity.intent(Screens.app(), title), settleMs, block)
    }

    /** TvDetailsActivity for [ch] (seed first: a Stremio title, a resume point...). */
    fun details(ch: ChannelEntity, settleMs: Long = 4000, block: (TvDetailsActivity) -> Unit) =
        launch(TvDetailsActivity.intent(Screens.app(), ch), settleMs, block)

    /** A TvGridActivity of the IPTV seed: [kind]'s titles in [group] (null: all of them). */
    fun grid(
        kind: String = Kind.LIVE,
        group: String? = null,
        title: String = "Live TV",
        settleMs: Long = 3000,
        block: (TvGridActivity) -> Unit,
    ) {
        val pid = Screens.seedIptvPlaylist()
        launch(TvGridActivity.intent(Screens.app(), pid, kind, group, title), settleMs, block)
    }

    /**
     * TvPlayerActivity on an IPTV channel / title (offline: the stream never plays, the error or the
     * loading cover may be up; hide what you don't render).
     */
    fun player(kind: String = Kind.LIVE, name: String = "BBC One HD", settleMs: Long = 2500, block: (TvPlayerActivity) -> Unit) {
        val pid = Screens.seedIptvPlaylist()
        val ch = iptvTitle(kind, name, pid)
        launch(TvPlayerActivity.intent(Screens.app(), pid, ch.id, kind, null, false), settleMs, block)
    }

    // ── Pictures ──

    /** build/screens/<name>.png: [a]'s window and every window over it, settled (Screens.captureWindows). */
    fun capture(a: Activity, name: String) = Screens.captureWindows(a, name)

    /**
     * [block] with every Lumora glow lit at full strength (LumoraGlowDebug.lit), for renders that
     * must show the light without a focus or press; switched back afterwards.
     */
    fun <T> lit(block: () -> T): T {
        val was = LumoraGlowDebug.lit
        LumoraGlowDebug.lit = true
        Snapshot.sendApplyNotifications()
        try {
            return block()
        } finally {
            LumoraGlowDebug.lit = was
            Snapshot.sendApplyNotifications()
        }
    }
}

/**
 * The activity [TvScreens.kitHost] hosts a composable in: a TV activity like the app's (AppCompat,
 * Theme.Lumora.Tv, FocusRing.Exempt: TV screens draw their own focus). Test only.
 */
class TvKitHostActivity : AppCompatActivity(), FocusRing.Exempt {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora_Tv)
        super.onCreate(savedInstanceState)
        val content = pending ?: {}
        setContent { content() }
    }

    internal companion object {
        /** The composable the next host shows (set by [TvScreens.kitHost] around the build). */
        var pending: (@Composable () -> Unit)? = null
    }
}
