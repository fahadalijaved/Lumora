package com.fahadali.lumora.tv

import android.view.KeyEvent
import com.fahadali.lumora.tv.TvMapRules.Deeper
import com.fahadali.lumora.tv.TvMapRules.Press
import com.fahadali.lumora.tv.TvMapRules.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hold Back, then a direction is a place ([TvMap]). */
class TvMapRulesTest {
    private val stremio = TvMapRules.places(movies = true, series = true, live = false)
    private val iptv = TvMapRules.places(movies = true, series = true, live = true)
    private val channels = TvMapRules.places(movies = false, series = false, live = true)

    @Test
    fun aDirectionIsAPlace() {
        assertEquals(TvMainActivity.NAV_MOVIES, stremio[Spot.LEFT]!!.nav)
        assertEquals(TvMainActivity.NAV_SERIES, stremio[Spot.RIGHT]!!.nav)
        assertEquals(TvMainActivity.NAV_SEARCH, stremio[Spot.UP]!!.nav)
        assertEquals(TvMainActivity.NAV_LIBRARY, stremio[Spot.DOWN]!!.nav)
        assertEquals(TvMainActivity.NAV_HOME, stremio[Spot.MIDDLE]!!.nav)
        assertEquals(Press.Head(Spot.LEFT), TvMapRules.press(stremio, null, Spot.LEFT))
    }

    @Test
    fun moviesAndSeriesKeepTheirSides() {
        assertEquals(stremio[Spot.LEFT], iptv[Spot.LEFT])
        assertEquals(stremio[Spot.RIGHT], iptv[Spot.RIGHT])
        assertEquals("Live TV takes the place below", TvMainActivity.NAV_LIVE, iptv[Spot.DOWN]!!.nav)
    }

    @Test
    fun theSameKeyAgainGoesDeeper() {
        assertEquals(Press.Deep(Spot.LEFT), TvMapRules.press(stremio, Spot.LEFT, Spot.LEFT))
        assertEquals(Press.Deep(Spot.DOWN), TvMapRules.press(iptv, Spot.DOWN, Spot.DOWN))
        assertEquals("the library is two OKs away where Live TV has its place", Deeper.LIBRARY, iptv[Spot.MIDDLE]!!.deeper)
    }

    @Test
    fun anotherKeyChangesTheWay() {
        assertEquals(Press.Head(Spot.RIGHT), TvMapRules.press(stremio, Spot.LEFT, Spot.RIGHT))
    }

    @Test
    fun okGoesAtOnce() {
        assertEquals(Press.Go(Spot.RIGHT), TvMapRules.press(stremio, Spot.RIGHT, Spot.MIDDLE))
        assertEquals("nothing deeper to wait for", Press.Go(Spot.MIDDLE), TvMapRules.press(stremio, null, Spot.MIDDLE))
        assertEquals(Press.Go(Spot.DOWN), TvMapRules.press(stremio, null, Spot.DOWN))
    }

    @Test
    fun nothingLiesWhereTheProfileHasNothing() {
        assertEquals("an empty side is the library's", TvMainActivity.NAV_LIBRARY, channels[Spot.LEFT]!!.nav)
        assertEquals("which is then not behind OK too", null, channels[Spot.MIDDLE]!!.deeper)
        assertEquals(Press.Nothing, TvMapRules.press(channels, null, Spot.RIGHT))
        assertEquals(Press.Head(Spot.DOWN), TvMapRules.press(channels, null, Spot.DOWN))
    }

    @Test
    fun aShortBackIsBackAndAHeldOneOpensOnce() {
        var opened = 0
        val hold = TvBackHold { opened++; true }
        val back = KeyEvent.KEYCODE_BACK
        assertFalse(hold.key(back, KeyEvent.ACTION_DOWN, 0))
        assertFalse("let go at once: Back", hold.key(back, KeyEvent.ACTION_UP, 0))
        assertEquals(0, opened)
        hold.key(back, KeyEvent.ACTION_DOWN, 0)
        for (i in 1..9) assertTrue(hold.key(back, KeyEvent.ACTION_DOWN, i))
        assertTrue("and letting go of it is not Back", hold.key(back, KeyEvent.ACTION_UP, 0))
        assertEquals(1, opened)
        assertFalse(hold.key(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.ACTION_DOWN, 3))
    }

    @Test
    fun whereItCannotOpenAHeldBackIsStillBack() {
        val hold = TvBackHold { false }
        val back = KeyEvent.KEYCODE_BACK
        hold.key(back, KeyEvent.ACTION_DOWN, 0)
        for (i in 1..4) assertFalse(hold.key(back, KeyEvent.ACTION_DOWN, i))
        assertFalse(hold.key(back, KeyEvent.ACTION_UP, 0))
    }
}
