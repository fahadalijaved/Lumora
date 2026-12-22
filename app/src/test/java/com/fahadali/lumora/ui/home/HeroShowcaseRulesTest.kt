package com.fahadali.lumora.ui.home

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.ui.m3e.components.HeroItem
import com.fahadali.lumora.ui.m3e.components.HeroMaskShape
import com.fahadali.lumora.ui.m3e.components.HeroMotionRules
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseSizes
import com.fahadali.lumora.ui.m3e.components.heroBloomFraction
import com.fahadali.lumora.ui.m3e.components.heroRestingWidth
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hero showcase's list rules, sizes and motion rules (HeroShowcaseHost, HeroShowcase). */
class HeroShowcaseRulesTest {

    private fun ch(url: String, playlist: Long = 1L) =
        ChannelEntity(id = url.hashCode().toLong(), playlistId = playlist, position = 0, name = url, groupTitle = "", url = url, kind = Kind.MOVIE)

    // ── anchor ──

    @Test fun aFirstListStartsAtItsFirstCard() {
        assertEquals("a", HeroShowcaseRules.anchor(emptyList(), listOf("a", "b"), null))
    }

    @Test fun aNowCardThatArrivesLeadsWhileTheCarouselSitsOnItsFirstCard() {
        assertEquals("now:x", HeroShowcaseRules.anchor(listOf("a", "b"), listOf("now:x", "a", "b"), "a"))
    }

    @Test fun theCardInTheMiddleStaysWhenTheUserHasMovedOn() {
        assertEquals("b", HeroShowcaseRules.anchor(listOf("a", "b", "c"), listOf("now:x", "a", "b", "c"), "b"))
    }

    @Test fun aCardThatLeftHandsOverToTheNextOfTheOldOrder() {
        assertEquals("c", HeroShowcaseRules.anchor(listOf("a", "b", "c"), listOf("a", "c", "d"), "b"))
        assertEquals("d", HeroShowcaseRules.anchor(listOf("a", "b"), listOf("d"), "b"))
    }

    // ── the middle card's width ──

    @Test fun aHalfSwipedCardsWidthIsNeverTakenForTheRestingOne() {
        assertTrue("as laid out", heroRestingWidth(900, 900))
        assertTrue("the keylines' share off", heroRestingWidth(855, 900))
        assertFalse("half way", heroRestingWidth(450, 900))
        assertFalse("a peek", heroRestingWidth(261, 900))
        assertFalse("not drawn yet", heroRestingWidth(0, 900))
    }

    // ── keepShown ──

    @Test fun thePickOnShowNeverVanishes() {
        val old = listOf(ch("a"), ch("b"), ch("c"))
        val kept = HeroShowcaseRules.keepShown(old, "b", listOf(ch("a"), ch("c")))
        assertEquals(listOf("a", "b", "c"), kept.map { it.url })
    }

    @Test fun anotherProfilesListReplacesItAll() {
        val old = listOf(ch("a"), ch("b"))
        val kept = HeroShowcaseRules.keepShown(old, "b", listOf(ch("x", playlist = 2L)))
        assertEquals(listOf("x"), kept.map { it.url })
    }

    @Test fun nothingOnShowTakesTheNewListAsItIs() {
        assertEquals(listOf("x"), HeroShowcaseRules.keepShown(listOf(ch("a")), null, listOf(ch("x"))).map { it.url })
    }

    // ── nearby ──

    @Test fun theNeighboursLoop() {
        assertEquals(listOf(0, 1, 4), HeroShowcaseRules.nearby(5, 0))
        assertEquals(listOf(0), HeroShowcaseRules.nearby(1, 0))
        assertTrue(HeroShowcaseRules.nearby(0, 0).isEmpty())
    }

    // ── sizes ──

    @Test fun theCoverScreenCardIsThePageLessTwoPeeks() {
        val s = HeroShowcaseSizes.of(384, 896f, 16f)
        assertEquals(24f, s.peekDp, 0.01f)
        assertEquals(320f, s.cardWidthDp, 0.01f)
        // Leave room for the shelf below without entering compact mode.
        assertEquals(384f, s.cardHeightDp, 0.5f)
        assertFalse(s.compact)
        assertFalse(s.wide)
        assertTrue(s.footerDp > 0f)
    }

    @Test fun unfoldedTheCardIsLandscape() {
        val s = HeroShowcaseSizes.of(802, 890f, 16f)
        assertTrue(s.wide)
        assertTrue(s.cardWidthDp > s.cardHeightDp)
        assertFalse(s.compact)
    }

    @Test fun aShortWindowKeepsTheCardAboveTheTabBar() {
        // The cover screen turned sideways: 896 x 384.
        val s = HeroShowcaseSizes.of(896, 384f, 16f)
        assertTrue(s.compact)
        assertEquals(0f, s.footerDp, 0f)
        val total = HeroShowcaseSizes.totalDp(s, 24f)
        assertTrue("$total", total <= 384f - 88f - 16f + HeroShowcaseSizes.STATUS_RESERVE_DP)
    }

    // ── motion (W5-HERO) ──

    @Test fun theHostHearsTheCardInTheMiddleOnlyAtRest() = runBlocking<Unit> {
        // (scrolling, the carousel's current page) frame by frame.
        val frames = listOf(
            false to 500, // the list arrives: heard at once
            true to 500, // a swipe begins
            true to 501, // half way: the page changes while the cards still move
            true to 501,
            false to 501, // at rest: heard now
            false to 501,
            true to 502, // a swipe that goes back where it was
            false to 501,
        ).map { (scrolling, page) -> HeroMotionRules.atRest(scrolling, page) }
        assertNull(HeroMotionRules.atRest(true, 3))
        assertEquals(listOf(500, 501), HeroMotionRules.restingPages(frames.asFlow()).toList())
    }

    @Test fun theButtonsFollowTheCardInTheMiddleHalfWayThePaletteAtRest() = runBlocking<Unit> {
        // W5-HERO review: with the buttons' lookup at rest too, the overlay faded in with Play and
        // "+" and then turned into Resume and the tick. Their lookup hears the card half way
        // (while the overlay is faded out); the page's colours and the extras still at rest.
        val frames = listOf(
            false to 500,
            true to 500, // a swipe begins
            true to 501, // half way
            true to 501,
            false to 501, // at rest
        )
        suspend fun heardAt(page: Int, feed: suspend (List<Pair<Boolean, Int>>) -> List<Int>): Int =
            (1..frames.size).first { page in feed(frames.take(it)) } - 1
        val live: suspend (List<Pair<Boolean, Int>>) -> List<Int> = { f ->
            HeroMotionRules.middlePages(f.map { it.second }.asFlow()).toList()
        }
        val rest: suspend (List<Pair<Boolean, Int>>) -> List<Int> = { f ->
            HeroMotionRules.restingPages(f.map { (scrolling, page) -> HeroMotionRules.atRest(scrolling, page) }.asFlow()).toList()
        }
        assertEquals(2, heardAt(501, live))
        assertEquals(4, heardAt(501, rest))
        assertEquals(listOf(500, 501), live(frames))
    }

    @Test fun aLookupMidSlideChangesThatCardOnly() {
        fun item(key: String) = HeroItem(key = key, title = key, playLabel = "Play")
        val items = listOf(item("a"), item("b"), item("c"))
        val next = HeroShowcaseRules.replace(items, "b") { it.copy(playLabel = "Resume", listed = true, progress = 0.4f) }
        assertNotSame(items, next)
        assertEquals("Resume", next[1].playLabel)
        assertEquals(true, next[1].listed)
        // The other cards are the very same items: they skip, the extras that wait stay waiting.
        assertSame(items[0], next[0])
        assertSame(items[2], next[2])
        // No such card (a pick of the Now card's title), or nothing new: the list as it is.
        assertSame(items, HeroShowcaseRules.replace(items, "x") { it.copy(playLabel = "Resume") })
        assertSame(items, HeroShowcaseRules.replace(items, "a") { it.copy(playLabel = "Play") })
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Test fun theTurnIsTheDefaultSpatialSpringSettledAtAPixel() {
        val motion = MotionScheme.expressive()
        val spec = HeroMotionRules.turnSpec(motion) as SpringSpec<Float>
        val base = motion.defaultSpatialSpec<Float>() as SpringSpec<Float>
        assertEquals(base.dampingRatio, spec.dampingRatio, 0f)
        assertEquals(base.stiffness, spec.stiffness, 0f)
        assertEquals(1f, spec.visibilityThreshold!!, 0f)
        // A card's width (~900 px on the cover screen) in about half a second; the slow spatial
        // spring the turn had took a second or more, most of it under a pixel.
        fun ms(s: SpringSpec<Float>) = s.vectorize(Float.VectorConverter)
            .getDurationNanos(AnimationVector1D(0f), AnimationVector1D(900f), AnimationVector1D(0f)) / 1_000_000
        assertTrue("${ms(spec)} ms", ms(spec) in 300L..650L)
        assertTrue("${ms(motion.slowSpatialSpec<Float>() as SpringSpec<Float>)} ms", ms(motion.slowSpatialSpec<Float>() as SpringSpec<Float>) > 900L)
    }

    @Test fun theDashesLightOneAtATimeAndLoop() {
        assertEquals(1f, HeroMotionRules.dashLit(2, 2f, 5), 0f)
        assertEquals(0f, HeroMotionRules.dashLit(3, 2f, 5), 0f)
        // Between two cards the two share the light: the strip's width never changes.
        for (pos in listOf(0.5f, 2.25f, 4.5f, 5.1f, -0.2f, 3.08f)) {
            val lit = (0 until 5).sumOf { HeroMotionRules.dashLit(it, pos, 5).toDouble() }
            assertEquals("$pos", 1.0, lit, 1e-4)
        }
        // The last card to the first (and back) goes the near way round.
        assertEquals(5f, HeroMotionRules.dashTarget(4f, 0, 5), 0f)
        assertEquals(-1f, HeroMotionRules.dashTarget(0f, 4, 5), 0f)
        assertEquals(3f, HeroMotionRules.dashTarget(1f, 3, 5), 0f)
        assertEquals(1f, HeroMotionRules.dashTarget(0f, 1, 2), 0f)
    }

    @Test fun theBloomFollowsTheVisibleWidthInEitherDirection() {
        // A 24px peek grows into a 320px card. Reversing the drag retraces the same levels.
        val widths = listOf(0f, 24f, 98f, 172f, 320f, 172f, 98f, 24f)
        assertEquals(listOf(0f, 0f, 0.25f, 0.5f, 1f, 0.5f, 0.25f, 0f),
            widths.map { heroBloomFraction(it, 24f, 320f) })
        assertEquals(0f, heroBloomFraction(0f, 0f, 0f), 0f)
    }

    @Test fun theMaskIsARoundRectNeverAPath() {
        val card = Size(200f, 400f)
        val mask = HeroMaskShape(Rect(10f, 0f, 110f, 400f), 28f).createOutline(card, LayoutDirection.Ltr, Density(1f))
        assertTrue(mask is Outline.Rounded)
        val rr = (mask as Outline.Rounded).roundRect
        assertEquals(Rect(10f, 0f, 110f, 400f), Rect(rr.left, rr.top, rr.right, rr.bottom))
        assertEquals(28f, rr.topLeftCornerRadius.x, 0f)
        assertEquals(28f, rr.bottomRightCornerRadius.y, 0f)
        // A narrow neighbour's mask is a pill (the corners at half its width, as RoundedCornerShape).
        val pill = HeroMaskShape(Rect(0f, 0f, 30f, 400f), 28f).createOutline(card, LayoutDirection.Ltr, Density(1f)) as Outline.Rounded
        assertEquals(15f, pill.roundRect.topLeftCornerRadius.x, 0f)
        // Clipped to the card.
        val wide = HeroMaskShape(Rect(-20f, 0f, 150f, 500f), 28f).createOutline(card, LayoutDirection.Ltr, Density(1f)) as Outline.Rounded
        assertEquals(0f, wide.roundRect.left, 0f)
        assertEquals(400f, wide.roundRect.bottom, 0f)
        // Equal by its rect: a layer rebuilds its outline exactly when the mask moves.
        assertEquals(HeroMaskShape(Rect(1f, 2f, 3f, 4f), 28f), HeroMaskShape(Rect(1f, 2f, 3f, 4f), 28f))
    }
}
