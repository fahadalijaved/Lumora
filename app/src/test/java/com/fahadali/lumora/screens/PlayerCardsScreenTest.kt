package com.fahadali.lumora.screens

import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.player.ChannelDrawer
import com.fahadali.lumora.player.PostPlayCard
import com.fahadali.lumora.player.UpNextCard
import com.fahadali.lumora.ui.common.NowPlaying
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDebug
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.InputDeviceBuilder
import org.robolectric.shadows.ShadowInputManager
import java.io.File
import kotlin.math.min

/**
 * The player's cards in Material 3 Expressive (W1-PLAYER-CARDS): Up next, post-play and the channel
 * drawer, each in a host activity built like the player (a padded root with the picture inside it, the
 * panel slot as its last child, the tabletop deck's slot under the padded half), placed and sized
 * the way PlayerActivity does it (placeUpNext, placePostPlay), on the cover screen and unfolded:
 *  - Up next with the countdown halfway, its still sharp and behind Hide spoilers' blur;
 *  - post-play loading (the kit's tile slots) and loaded (posters, ratings, a watched tick; lit),
 *    a poster's tap handing over a view at the poster's spot; on the portrait cover there is no room
 *    for posters (fit says so) and the card offers only "Back to details";
 *  - the channel drawer with a search typed, and docked in a deck-sized slot (group switch and search
 *    come along);
 *  - D-pad inside the drawer: the playing row takes focus, Down / Up move row by row, Up past the
 *    first row reaches the header, and focus never leaves the drawer.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class PlayerCardsScreenTest {

    // ── Up next ──

    @Test fun upNextCover() = upNext("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun upNextUnfolded() = upNext("unfolded")

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun upNextSideways() = upNext("sideways")

    private fun upNext(size: String) {
        Screens.watchdog("player_cards_upnext_$size", 240)
        Screens.seedStremioProfile()
        host { a ->
            val art = palette(a)
            val card = UpNextCard(a)
            card.setPalette(art.art)
            val d = a.resources.displayMetrics.density
            a.root.addView(card, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END,
            ).apply { bottomMargin = (24 * d).toInt(); marginEnd = (24 * d).toInt() })
            Screens.settle(300)
            card.bind(NEXT_KEY, STILL, blur = false, label = "Up next · S1 E4", title = "Cancer Man")
            val width = placeUpNext(a, card)
            card.hold(0.5f)
            card.show()
            assertTrue("showing once shown", card.showing)
            // The enter runs on frames of app time (16 ms a step): the first frames of a fresh
            // composition are slow under Robolectric, so a fixed wait could capture the card before
            // it had come in (round 2 critics: an empty capture). Wait for the enter to finish.
            assertTrue("the card came in", await(15_000) { card.entered })
            Screens.settle(800)
            val compose = card.getChildAt(0) as ComposeView
            assertEquals("sized from the padded root", width, compose.width.toFloat(), 2f)
            Screens.captureNow(a, "player_cards_upnext_half_${size}_dark")

            // Hide spoilers: the same episode's still, blurred (Android 12+).
            card.bind(NEXT_KEY, STILL, blur = true, label = "Up next · S1 E4", title = "Cancer Man")
            Screens.settle(800)
            Screens.captureNow(a, "player_cards_upnext_half_spoiler_${size}_dark")

            // The halo and the still's glow lit (focus / press), the countdown nearly done.
            card.hold(0.85f)
            LumoraGlowDebug.lit = true
            Screens.settle(600)
            Screens.captureNow(a, "player_cards_upnext_lit_${size}_dark")
            LumoraGlowDebug.lit = false

            // Away at once, and back; then away with its exit, the slot gone after it.
            card.hide(animate = false)
            assertEquals(View.GONE, card.visibility)
            assertFalse(card.showing)
            card.show()
            assertTrue(card.showing)
            card.hide()
            assertFalse("not showing while it leaves", card.showing)
            Screens.settle(800)
            assertEquals("gone once its exit is over", View.GONE, card.visibility)
        }
    }

    /** PlayerActivity.placeUpNext's arithmetic (the padded root, beside the centre row). Returns the width (px). */
    private fun placeUpNext(a: PlayerCardsHost, card: UpNextCard): Float {
        val d = a.resources.displayMetrics.density
        val root = a.root
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height - root.paddingTop - root.paddingBottom
        val end = 24 * d
        val beside = (w - 304 * d) / 2f - end - 12 * d
        val most = UpNextCard.DEFAULT_W_DP * d
        val width = if (beside >= 240 * d) min(most, beside) else min(most, (w - 2f * end).coerceAtLeast(0f))
        card.setCardWidth(width.toInt())
        card.setCompact(h - 2f * end < 150 * d)
        return width.toInt().toFloat()
    }

    // ── Post-play ──

    @Test @Config(qualifiers = COVER_LAND)
    fun postPlayCover() = postPlay("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun postPlayUnfolded() = postPlay("unfolded")

    private fun postPlay(size: String) {
        Screens.watchdog("player_cards_postplay_$size", 240)
        Screens.seedStremioProfile()
        host { a ->
            val art = palette(a)
            val card = PostPlayCard(a)
            card.setPalette(art.art)
            a.root.addView(card, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ))
            Screens.settle(300)
            card.bind("Breaking Bad", null)
            card.loading()
            assertTrue("room for the posters", placePostPlay(a, card))
            card.show()
            Screens.settle(1500)
            Screens.captureNow(a, "player_cards_postplay_loading_${size}_dark")
            // The loading slots keep the posters' room (the rating line too): no jump when they land.
            val loadingH = card.height
            assertTrue("the card is laid out", loadingH > 0)

            val picks = PICKS.mapIndexed { i, (id, name) ->
                PostPlayCard.Pick("stremio:movie:$id", name, "https://images.metahub.space/poster/medium/$id/img", "8.${i + 1}", watched = i == 2)
            }
            card.setPicks(picks)
            assertTrue(placePostPlay(a, card))
            Screens.settle(3000)
            Screens.captureNow(a, "player_cards_postplay_loaded_${size}_dark")
            assertEquals("loading and loaded are one height", loadingH, card.height)
            LumoraGlowDebug.lit = true
            Screens.settle(600)
            Screens.captureNow(a, "player_cards_postplay_loaded_lit_${size}_dark")
            LumoraGlowDebug.lit = false

            card.setRating(com.fahadali.lumora.data.taste.Rating.LOVED)
            Screens.settle(600)
            Screens.captureNow(a, "player_cards_postplay_loved_${size}_dark")

            // A poster's tap: a view at that poster's spot (the zoom-out), its place in the list.
            var picked: Pair<Int, View>? = null
            card.onPick = { i, v -> picked = i to v }
            val poster = nodes(a).firstOrNull { picks[1].name in texts(it) && SemanticsActions.OnClick in it.config }
            assertNotNull("the second poster", poster)
            poster!!.config[SemanticsActions.OnClick].action!!.invoke()
            val (i, v) = picked ?: error("no pick")
            assertEquals(1, i)
            assertTrue("a view of its own, not the card", v !== card)
            val at = IntArray(2).also { v.getLocationInWindow(it) }
            val bounds = poster.boundsInWindow
            assertEquals("at the poster (x)", bounds.left, at[0].toFloat(), 2f)
            assertEquals("at the poster (y)", bounds.top, at[1].toFloat(), 2f)
            assertEquals("the poster's width", bounds.width, v.width.toFloat(), 2f)
        }
    }

    /** The portrait cover: no room for six posters (the player keeps the card away); with none, it fits. */
    @Test fun postPlayPortraitCover() {
        Screens.watchdog("player_cards_postplay_portrait", 240)
        Screens.seedStremioProfile()
        host { a ->
            palette(a)
            val card = PostPlayCard(a)
            a.root.addView(card, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ))
            Screens.settle(300)
            card.bind("Breaking Bad", "S6 · E1 comes out Mon 26 Oct")
            card.loading()
            assertFalse("no room for the posters on the portrait cover", placePostPlay(a, card))
            card.setPicks(emptyList())
            assertTrue("only Back to details: always fits", placePostPlay(a, card))
            card.show()
            Screens.settle(1500)
            Screens.captureNow(a, "player_cards_postplay_nopicks_cover_dark")
        }
    }

    /** PlayerActivity.placePostPlay: the padded root minus 16dp margins. */
    private fun placePostPlay(a: PlayerCardsHost, card: PostPlayCard): Boolean {
        val d = a.resources.displayMetrics.density
        val root = a.root
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height - root.paddingTop - root.paddingBottom
        val margin = (16 * d).toInt()
        if (!card.fit(w - 2 * margin, h - 2 * margin)) return false
        val lp = card.layoutParams as FrameLayout.LayoutParams
        lp.bottomMargin = margin
        card.layoutParams = lp
        return true
    }

    // ── The channel drawer ──

    @Test fun drawerSearchCover() = drawerSearch("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun drawerSearchUnfolded() = drawerSearch("unfolded")

    @Test @Config(qualifiers = Screens.SIDEWAYS)
    fun drawerSearchSideways() = drawerSearch("sideways")

    private fun drawerSearch(size: String) {
        Screens.watchdog("player_cards_drawer_$size", 240)
        val pid = Screens.seedIptvPlaylist()
        host { a ->
            palette(a)
            val drawer = drawer(a, pid)
            val list = allChannels(pid)
            drawer.open(list, 3, ChannelDrawer.ListKey.ALL)
            assertTrue(drawer.isOpen)
            // Frames, not wall time, decide when the card is in: on a cold JVM the first composition
            // alone can eat a 2.5 s settle, and the capture then caught the transition at its very
            // start (no dim, the card still off the edge). Wait for the slide-in to be over and the
            // rows to be laid out, then capture.
            assertTrue("the card slid in", await { drawer.isSettled })
            assertTrue("rows in the card", await { nodes(a).any(::isRow) })
            Screens.settle(300)
            Screens.captureNow(a, "player_cards_drawer_${size}_dark")
            assertTrue("a search here", drawer.type("sky"))
            Screens.settle(1500)
            val rows = nodes(a).filter(::isRow)
            assertTrue("rows for the search", rows.isNotEmpty())
            assertTrue("only Sky channels: ${rows.map { texts(it) }}", rows.all { n -> texts(n).any { "Sky" in it } })
            Screens.captureNow(a, "player_cards_drawer_search_${size}_dark")
        }
    }

    @Test fun drawerDockedCover() = drawerDocked("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun drawerDockedUnfolded() = drawerDocked("unfolded")

    private fun drawerDocked(size: String) {
        Screens.watchdog("player_cards_docked_$size", 240)
        val pid = Screens.seedIptvPlaylist()
        host { a ->
            palette(a)
            a.tabletop(true)
            Screens.settle(300)
            val drawer = drawer(a, pid)
            val list = allChannels(pid)
            drawer.dock(a.deck)
            drawer.setList(list, 3, ChannelDrawer.ListKey.ALL)
            Screens.settle(2500)
            assertTrue("the list is on the deck", (0 until a.deck.childCount).any { a.deck.getChildAt(it) is ComposeView })
            val inDeck = nodes(a).filter(::isRow)
            assertTrue("rows on the deck", inDeck.isNotEmpty())
            Screens.captureNow(a, "player_cards_drawer_docked_${size}_dark")
            // Its search came along (and the group switch: the header is the drawer's).
            assertTrue(drawer.type("bbc"))
            Screens.settle(1500)
            Screens.captureNow(a, "player_cards_drawer_docked_search_${size}_dark")
            // Opening it while docked keeps it on the deck.
            drawer.open(list, 3, ChannelDrawer.ListKey.ALL)
            Screens.settle(300)
            assertFalse("no card over the picture while docked", drawer.isOpen)
        }
    }

    @Test fun drawerKeysCover() {
        Screens.watchdog("player_cards_drawer_keys", 240)
        val pid = Screens.seedIptvPlaylist()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Keys, not a finger (a keyboard, a remote, DeX): rows take focus only then.
        instrumentation.setInTouchMode(false)
        // A Bluetooth remote: a real (not virtual) device with a D-pad. Compose's text fields hand
        // its arrows on as focus moves (a virtual keyboard's move the cursor instead).
        val input = Screens.app().getSystemService(InputManager::class.java)
        Shadow.extract<ShadowInputManager>(input).addInputDevice(
            InputDeviceBuilder.newBuilder()
                .setId(REMOTE)
                .setName("Remote")
                .setDescriptor("remote")
                .setExternal(true)
                .setSources(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD)
                .setKeyboardType(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
                .build(),
        )
        try {
            host { a ->
                palette(a)
                assertFalse("keys in use", a.window.decorView.isInTouchMode)
                val drawer = drawer(a, pid)
                val list = allChannels(pid)
                drawer.open(list, 3, ChannelDrawer.ListKey.ALL)
                // Frames, not wall time, decide when the rows are laid out: wait for them (a cold JVM is slow).
                fun focusOn(name: String) = focusedTexts(a).any { name in it }
                assertTrue("the playing row took focus: ${focusedTexts(a)}", await { focusOn(list[3].name) })
                key(a, KeyEvent.KEYCODE_DPAD_DOWN)
                assertTrue("down a row: ${focusedTexts(a)}", await { focusOn(list[4].name) })
                key(a, KeyEvent.KEYCODE_DPAD_UP)
                key(a, KeyEvent.KEYCODE_DPAD_UP)
                assertTrue("up two rows: ${focusedTexts(a)}", await { focusOn(list[2].name) })
                Screens.captureNow(a, "player_cards_drawer_keys_cover_dark")
                // Up past the first row: the header (the search field or the group switch).
                // One key at a time, each waited on: in a long, cold run a frame can be slow enough that
                // a burst of Ups lands while the list is still scrolling to its top (it stayed on row 1).
                fun inHeader() = focusedTexts(a).none { t -> ROW.containsMatchIn(t) }
                repeat(6) {
                    if (!inHeader()) {
                        key(a, KeyEvent.KEYCODE_DPAD_UP)
                        await(2000) { inHeader() }
                    }
                }
                assertTrue("still inside the drawer", drawer.hasFocus)
                assertTrue("in the header, not a row: ${focusedTexts(a)}", await { inHeader() })
                // Trapped: more Up, Left and Right never leave it (the player's controls stay out of reach).
                repeat(3) { key(a, KeyEvent.KEYCODE_DPAD_UP) }
                assertTrue("focus never leaves the drawer (up)", drawer.hasFocus)
                repeat(3) { key(a, KeyEvent.KEYCODE_DPAD_LEFT) }
                assertTrue("focus never leaves the drawer (left)", drawer.hasFocus)
                repeat(2) { key(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
                assertTrue("focus never leaves the drawer (right)", drawer.hasFocus)
                Screens.captureNow(a, "player_cards_drawer_keys_header_cover_dark")
            }
        } finally {
            instrumentation.setInTouchMode(true)
        }
    }

    // ── Helpers ──

    /** Frames until [done] holds (at most [ms] of app time); its answer then. */
    private fun await(ms: Long = 8000, done: () -> Boolean): Boolean {
        var waited = 0L
        while (waited < ms) {
            if (done()) return true
            Screens.settle(100)
            waited += 100
        }
        return done()
    }

    /** One press of [code] on a remote's D-pad (its source is the D-pad, as a Bluetooth remote's is). */
    private fun key(a: PlayerCardsHost, code: Int) {
        val t = SystemClock.uptimeMillis()
        a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, REMOTE, 0, 0, InputDevice.SOURCE_DPAD))
        a.dispatchKeyEvent(KeyEvent(t, t + 40, KeyEvent.ACTION_UP, code, 0, 0, REMOTE, 0, 0, InputDevice.SOURCE_DPAD))
        Screens.settle(250)
    }

    /** A drawer in the host's panel slot, its lists from the seeded playlist (as PlayerActivity's catalog). */
    private fun drawer(a: PlayerCardsHost, pid: Long): ChannelDrawer {
        val app = Screens.app()
        val repo = app.repository
        var ref: ChannelDrawer? = null
        val now = NowPlaying(a.lifecycleScope, app.epg, { pid }) { ref?.refresh() }
        val catalog = object : ChannelDrawer.Catalog {
            override suspend fun groups(): ChannelDrawer.Groups {
                val hide = app.settings.hideAdult
                val groups = repo.observeGroups(pid, Kind.LIVE, hide).first()
                val favorites = repo.observeFavoriteCount(pid, Kind.LIVE).first()
                val all = repo.observeAllGroups(pid, Kind.LIVE, hide).first().sumOf { it.count }
                return ChannelDrawer.Groups(groups, favorites, all)
            }

            override suspend fun channels(key: ChannelDrawer.ListKey): List<ChannelEntity> =
                repo.channelsForZapping(pid, Kind.LIVE, key.group, key.favoritesOnly)
        }
        return ChannelDrawer(a.panelSlot, a.lifecycleScope, now, catalog, onPick = { }).also { ref = it }
    }

    private fun allChannels(pid: Long): List<ChannelEntity> = runBlocking {
        Screens.app().repository.channelsForZapping(pid, Kind.LIVE, null, false)
    }

    /** The title's colours on the host (LumoraTheme seeds the M3 scheme from them, as in the player). */
    private fun palette(a: PlayerCardsHost): ArtPalette {
        val p = ArtPalette.fromSeed(NEXT_KEY, 0xFF2F8F6A.toInt(), ArtPalette.Source.BACKDROP)
        LumenHost.of(a).show(p, a, animate = false)
        return p
    }

    /** Every merged Compose node on screen in [a]'s window. */
    private fun nodes(a: PlayerCardsHost): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is ViewRootForTest) out += v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView)
        return out
    }

    /** A channel row ("Channel 4, Channel 4 HD, …"), not the group switch ("Channel group, …"). */
    private fun isRow(n: SemanticsNode): Boolean = texts(n).any { ROW.containsMatchIn(it) }

    private fun texts(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)

    /** What the focused node says (a row's "Channel 4, Channel 4 HD, …", the field's text). */
    private fun focusedTexts(a: PlayerCardsHost): List<String> =
        nodes(a).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.flatMap(::texts)

    /** The host, up and settled. */
    private fun host(block: (PlayerCardsHost) -> Unit) {
        register()
        val c = Robolectric.buildActivity(PlayerCardsHost::class.java).setup()
        try {
            Screens.settle(1200)
            block(c.get())
        } finally {
            LumoraGlowDebug.lit = false
            runCatching { c.pause().stop().destroy() }
            Screens.settle(300)
        }
    }

    /** [PlayerCardsHost] is the test's own: the package manager learns of it (with the player's theme). */
    private fun register() {
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                name = PlayerCardsHost::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora_Player
            },
        )
    }

    private companion object {
        /** The cover screen turned sideways (the player's usual way round). */
        const val COVER_LAND = "w896dp-h384dp-land-night-450dpi"
        const val NEXT_KEY = "stremio:series:tt0903747:1:4"
        /** The remote's input device id. */
        const val REMOTE = 7
        /** A row's description starts "Channel <number>, ". */
        val ROW = Regex("^Channel \\d+, ")
        const val STILL = "https://images.metahub.space/background/medium/tt0903747/img"
        val PICKS = listOf(
            "tt0133093" to "The Matrix",
            "tt1375666" to "Inception",
            "tt0468569" to "The Dark Knight",
            "tt0110912" to "Pulp Fiction",
            "tt0137523" to "Fight Club",
            "tt0111161" to "The Shawshank Redemption",
        )
    }
}

/**
 * A player-like host: the picture inside a padded root (the tabletop split is its bottom padding),
 * the panel slot as the root's last child, and the tabletop deck's slot under the padded half.
 */
class PlayerCardsHost : AppCompatActivity() {
    lateinit var root: FrameLayout
        private set
    lateinit var panelSlot: FrameLayout
        private set
    lateinit var deck: FrameLayout
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora_Player)
        super.onCreate(savedInstanceState)
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root = FrameLayout(this)
        root.addView(
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                picture()?.let(::setImageBitmap)
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        panelSlot = FrameLayout(this)
        root.addView(panelSlot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        deck = FrameLayout(this).apply {
            setBackgroundColor(0xFF0E0E12.toInt())
            visibility = View.GONE
        }
        frame.addView(deck, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
        setContentView(frame)
    }

    /** Half-folded on a table: the picture in the top half (the root's padding), the deck below. */
    fun tabletop(on: Boolean) {
        val h = window.decorView.height
        val split = if (on) (h * 0.48f).toInt() else 0
        root.setPadding(0, 0, 0, split)
        deck.layoutParams = (deck.layoutParams as FrameLayout.LayoutParams).apply { height = split }
        deck.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** A film's frame as "the video" (the recorded backdrop), else plain black. */
    private fun picture() = System.getProperty("screens.fixtures")
        ?.let { File(it, "http/images.metahub.space_background_medium_tt0133093_img") }
        ?.takeIf { it.isFile }
        ?.let { BitmapFactory.decodeFile(it.path) }
}
