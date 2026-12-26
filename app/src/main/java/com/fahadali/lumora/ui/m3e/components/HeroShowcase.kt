@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.carousel.CarouselItemDrawInfo
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.CarouselState
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.m3e.wordmark
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One title in the hero showcase (Home, Movies, Series): what its card shows and says.
 *
 * - [key]: its identity (the title's url; the Now item's own "now:" key);
 * - [eyebrow]: the small line over the logo ("Continue watching", "#3 in Movies"), null: none;
 * - [meta] / [metaSpoken]: "Movie · 2016 · ★ 7.4" (read out "Movie, Released 2016, Rated 7.4");
 *   the Now item: "S2 E9 · The Winter Line";
 * - [timeLine]: the Now item's "38m left · ends 23:10";
 * - [backdrop] / [poster]: its art (a poster is only ever the blurred stand-in);
 * - [logos]: its logo candidates in order (the addon's, then MetaHub's); empty: the name;
 * - [paletteKey]: PaletteStore's key for it;
 * - [playLabel] / [playSpoken]: the main button ("Resume · 23m left": "Resume" when it can't fit);
 * - [playOpens]: the main button opens the title's page ("Episodes": the list glyph);
 * - [listed]: in My List (null: no My List button, a title with no row of its own);
 * - [print]: what print it can be watched in ("4K" / "HD", or a cam-grade warning), null: not known;
 * - [progress]: how far in a started title is (0..1; null: no bar).
 */
@Immutable
data class HeroItem(
    val key: String,
    val title: String,
    val eyebrow: String? = null,
    val meta: String? = null,
    val metaSpoken: String? = null,
    val timeLine: String? = null,
    val backdrop: String? = null,
    val poster: String? = null,
    val logos: List<String> = emptyList(),
    val paletteKey: String? = null,
    val playLabel: String,
    val playSpoken: String? = null,
    val playOpens: Boolean = false,
    val listed: Boolean? = false,
    val print: HeroPrint? = null,
    val progress: Float? = null,
    /** The streaming service whose row it comes from ([ServiceMark]'s code); null: none. */
    val service: String? = null,
)

/**
 * The print a title can be watched in, beside the hero's meta line: [label] as the sources name it
 * ("4K", "HD", "CAM", "HDTS"), [cam] for a cam-grade recording, which the card warns about. Shown
 * so a fresh release's "crap print" is seen BEFORE the title is tapped.
 */
@Immutable
data class HeroPrint(val label: String, val cam: Boolean)

/** What the showcase's taps and its focus do; the host routes them by [HeroItem.key]. */
interface HeroShowcaseActions {
    /** The focused card, or its Details button: the title's page. */
    fun onOpen(item: HeroItem)
    fun onPlay(item: HeroItem)
    fun onList(item: HeroItem)
    /** A long-press on the focused card: the host answers with [HeroShowcaseState.menu] (and a moment). */
    fun onLongPress(item: HeroItem)
    /**
     * The card in the middle changed, heard once the cards are at rest (W5-HERO: the page's
     * colours, the extras and the logos' warm-up never land mid-slide); the first (a new list, a
     * restore) at once. The dashes and the overlay follow the middle card live, half way through.
     */
    fun onFocused(item: HeroItem)

    /**
     * The card in the middle, live: half way through a swipe or a turn (as the dashes and the
     * overlay follow it), the first at once. Only for what must be ready before the overlay fades
     * back in at rest: the buttons' state (Play / Resume, the My List tick, the progress), looked
     * up while the overlay is faded out, so it never changes in front of the user (W5-HERO review).
     */
    fun onMiddle(item: HeroItem) {}
    /** [item]'s picture is on screen: its [backdrop] (null: the poster stand-in, or no picture). */
    fun onArtShown(item: HeroItem, backdrop: String?)
    /** [item]'s logo [url] is on screen: it sticks for this title. */
    fun onLogoShown(item: HeroItem, url: String)
    /** A swipe (or the turn's own move) began: a moment playing over the art stops. */
    fun onScrollStarted()

    /**
     * The cards came to rest after [onScrollStarted] (also when the carousel goes mid-slide: a new
     * list size, the page leaving), so whatever waited for the rest can land.
     */
    fun onScrollStopped() {}
}

/** The long-press menu: [actions] for the card [key] (an M3 dropdown under the card). */
class HeroMenu(val key: String, val actions: List<Pair<String, () -> Unit>>)

/** The showcase's measures, in dp ([HeroShowcaseSizes.of]). */
@Immutable
data class HeroSizes(
    val cardWidthDp: Float,
    val cardHeightDp: Float,
    /** How much of each neighbour peeks beside the card in the middle. */
    val peekDp: Float,
    val gapDp: Float,
    /** The page inset (the wordmark's start). */
    val insetDp: Float,
    /** Under the status bar, above the card: the chip line and the gap under it. */
    val headerDp: Float,
    /** Under the card: the turn's dashes (none in a short window). */
    val footerDp: Float,
    /** A short window (the cover screen sideways): smaller logo and buttons, no time line. */
    val compact: Boolean,
    /** A landscape card (unfolded): the text column keeps to the start, a shade behind it. */
    val wide: Boolean,
    /**
     * The carousel's own side margin (0: the peeks run to the page's edges, the cover screen). On a
     * wide page the carousel keeps to the page inset, so its left peek lines up with the wordmark
     * and the rows under it (round 4 critics: the carousel sat against the nav rail).
     */
    val edgeDp: Float = 0f,
    /**
     * What the header's type is multiplied by: 1 on a phone, [HeroShowcaseSizes.WIDE_HEADER_SCALE]
     * unfolded. A 13sp wordmark drawn on an 802dp screen reads as a caption, not as the app's name
     * (the owner, 2026-12-20: "Lumora in foldable seems so small the top title").
     */
    val headerScale: Float = 1f,
)

/**
 * The showcase's sizes from the page's width and the window's height (dp), the CineSizes way:
 *  - the card's neighbours peek [peekDp] (6.25% of the width, 20..64dp) with an 8dp gap: the card in
 *    the middle is the page less two peeks and two gaps (320dp on the 384dp cover screen);
 *  - the card is as tall as the old full-bleed hero's budget (CineSizes.heroHeightDp) less the
 *    status bar's reserve and the chip line: 447dp on the cover screen (384 x 896), 390dp unfolded;
 *    never taller than 1.45 x its width, never under [MIN_CARD_DP];
 *  - a short window (under CineSizes.SHORT_WINDOW_DP: the cover screen turned sideways) keeps the
 *    card above the tab bar (heroHeightDp's cap), compact, with no dashes under it.
 */
object HeroShowcaseSizes {
    /** The profile chip's line: 6dp under the status bar, 52dp tall; the card 10dp under it. */
    const val CHIP_GAP_DP = 6f
    const val CHIP_LINE_DP = 52f
    const val CARD_GAP_DP = 10f
    const val HEADER_DP = CHIP_GAP_DP + CHIP_LINE_DP + CARD_GAP_DP

    /** The dashes: 12dp under the card, 6dp tall, 10dp of air under them. */
    const val FOOTER_DP = 28f

    /** The status bar's height the card's budget assumes (the real inset only moves the header). */
    const val STATUS_RESERVE_DP = 40f
    const val MIN_CARD_DP = 180f
    const val GAP_DP = 8f
    const val MAX_ASPECT = 1.2f

    /** The card in the middle is never wider than this (unfolded: wider peeks instead). */
    const val MAX_CARD_DP = 620f

    /** A card wider than this is landscape: the text keeps to a start column. */
    const val WIDE_CARD_DP = 560f

    /** A card shorter than this is compact. */
    const val COMPACT_CARD_DP = 320f

    fun peekDp(widthDp: Int): Float = (widthDp * 0.0625f).coerceIn(20f, 64f)

    fun of(widthDp: Int, heightDp: Float, navDp: Float): HeroSizes {
        val short = heightDp < CineSizes.SHORT_WINDOW_DP
        val budget = CineSizes.heroHeightDp(widthDp, heightDp, CineSizes.SHORT_BOTTOM_DP + navDp)
        // Wide windows (unfolded): the card is capped at MAX_CARD_DP and the neighbours peek wider
        // (round 3: a ~720dp card held its text in the left third with a huge empty right half).
        val peek = max(peekDp(widthDp), (widthDp - MAX_CARD_DP) / 2f - GAP_DP)
        val cardW = max(0f, widthDp - 2f * (peek + GAP_DP))
        val cardH = min(budget - STATUS_RESERVE_DP - HEADER_DP, cardW * MAX_ASPECT).coerceAtLeast(MIN_CARD_DP)
        return HeroSizes(
            cardWidthDp = cardW,
            cardHeightDp = cardH,
            peekDp = peek,
            gapDp = GAP_DP,
            insetDp = CineSizes.insetDp(widthDp).toFloat(),
            headerDp = HEADER_DP,
            footerDp = if (short) 0f else FOOTER_DP,
            compact = short || cardH < COMPACT_CARD_DP,
            wide = cardW >= WIDE_CARD_DP,
            headerScale = if (widthDp >= CineSizes.UNFOLDED_MIN_DP) WIDE_HEADER_SCALE else 1f,
        )
    }

    /** From this page width (dp) the carousel keeps to the page inset ([HeroSizes.edgeDp]). */
    const val EDGE_FROM_DP = 600f

    /**
     * The header's type unfolded ([HeroSizes.headerScale]): the wordmark goes 18sp -> ~22sp and
     * Tonight's line with it. The chip line is 52dp, so the taller text still sits in it.
     */
    const val WIDE_HEADER_SCALE = 1.2f

    /**
     * [base]'s widths again for the page's REAL width [pageDp] (the showcase's own constraints):
     * the host guesses from the window, which unfolded includes the nav rail, so the carousel laid
     * out a 524dp card while the overlay took the guessed 620dp and sat over the left neighbour
     * (round 4 critics). The heights stay (the host lays the page out by them).
     */
    fun fit(base: HeroSizes, pageDp: Float): HeroSizes {
        if (pageDp <= 0f) return base
        val edge = if (pageDp >= EDGE_FROM_DP) base.insetDp else 0f
        val w = pageDp - 2f * edge
        val peek = max(peekDp(w.roundToInt()), (w - MAX_CARD_DP) / 2f - GAP_DP)
        val cardW = max(0f, w - 2f * (peek + GAP_DP))
        return base.copy(cardWidthDp = cardW, peekDp = peek, wide = cardW >= WIDE_CARD_DP, edgeDp = edge)
    }

    /** The whole showcase's height (dp) under a status bar [statusDp] tall. */
    fun totalDp(s: HeroSizes, statusDp: Float): Float = statusDp + s.headerDp + s.cardHeightDp + s.footerDp
}

/**
 * The showcase's state, written by its host (a View) and read by [HeroShowcase]. Everything the
 * cards draw comes from [items]; the host asks the carousel to go to a card with [anchor].
 */
@Stable
class HeroShowcaseState(
    /** The host's guess from the window (its heights are the page's). */
    val baseSizes: HeroSizes,
) {
    /**
     * The sizes the showcase lays out by: [baseSizes] refitted to the width it is really given
     * ([HeroShowcaseSizes.fit]), written by [HeroShowcase] before anything reads it.
     */
    var sizes by mutableStateOf(baseSizes)
        internal set

    var items by mutableStateOf<List<HeroItem>>(emptyList())

    /** The card the host asked for (a new list, a restore), each ask a new [anchorVersion]. */
    var anchorKey by mutableStateOf<String?>(null)
        private set
    var anchorVersion by mutableIntStateOf(0)
        private set

    fun anchor(key: String?) {
        anchorKey = key
        anchorVersion++
    }

    /** The turn may run (on screen, not covered, resumed, animations on): the host decides. */
    var autoAdvance by mutableStateOf(false)
    var topInsetPx by mutableIntStateOf(0)

    /** Tonight's line beside the wordmark ("You have 1h 40m"), null: none. */
    var tonightLine by mutableStateOf<String?>(null)

    /** The shell draws LUMORA for this page (ShellMark): the header keeps its room, not its letters. Read where it draws. */
    var markInShell: () -> Boolean = { false }
    var menu by mutableStateOf<HeroMenu?>(null)

    /** The pull at the top of the page (px): the card grows by it. */
    var stretchPx by mutableFloatStateOf(0f)

    /**
     * The overlay's height over the middle card (px; 0: not measured yet). The card's scrim is solid
     * behind it: a backdrop with the title printed on it never shows that title beside our logo.
     */
    var overlayPx by mutableFloatStateOf(0f)

    /**
     * The card in the middle's real width (px; 0: not drawn yet): its carousel mask at rest, the card
     * as drawn (not the item's layout width, which is wider). The overlay and the moment's art box take it: the carousel's keylines can make the card
     * narrower than [HeroSizes.cardWidthDp] (unfolded, round 1 critics: the logo, the lines and Resume
     * started ~20dp left of the card, over the gap and the left peek).
     */
    var cardWidthPx by mutableIntStateOf(0)

    /** A finger is on the showcase: the turn waits. */
    var held by mutableStateOf(false)

    /** The card in the middle, by its place in [items] (the dashes). */
    var focusedIndex by mutableIntStateOf(0)

    /**
     * The card in the middle, by key: what the overlay (logo, lines, buttons) shows. Set by the host
     * with each anchor (so the first frame and a restore show the right card) and by the carousel as
     * it moves.
     */
    var focusedKey by mutableStateOf<String?>(null)

    /** Cards whose picture has settled (or failed): only then does their turn start counting. */
    internal val artReady = mutableStateMapOf<String, Boolean>()

    /** The last few decoded backdrops, by url: a card made again (a swipe back) has its picture at once. */
    internal val art = HeroArtCache(ART_CACHE)

    private companion object {
        const val ART_CACHE = 5
    }
}

/** A source smaller than the requested card is already at its best for that request. */
@Immutable
internal class HeroBackdrop(val bitmap: ImageBitmap, val requested: IntSize) {
    fun covers(target: IntSize): Boolean =
        (bitmap.width >= target.width && bitmap.height >= target.height) ||
            (requested.width >= target.width && requested.height >= target.height)
}

/** One decode per URL, retained across resizes and replaced when a larger one arrives. */
internal class HeroArtCache(private val max: Int) {
    private val map = LinkedHashMap<String, HeroBackdrop>(8, 0.75f, true)
    operator fun get(url: String): HeroBackdrop? = map[url]
    operator fun set(url: String, b: HeroBackdrop) {
        map[url] = b
        while (map.size > max) map.remove(map.keys.first())
    }
}

/** The card's corners: M3E's extra-large (28dp); a narrow neighbour's mask rounds to a pill. */
val HeroCardRadius = 28.dp

/** How far the pressed card's bloom reaches in from its edge. */
private val HeroGlowReach = 20.dp

/** Play's halo: inside the card's 20dp padding. */
private val HeroPlayReach = 14.dp

/** One turn: 8 s from the moment the card's picture is up. */
private const val AUTO_MS = 8_000L

/** The endless strip: the list repeated this many times, starting in the middle. */
private const val LOOPS = 1_000

/**
 * Lumora's hero for the top of Home, Movies and Series (docs/M3E_MIGRATION.md 3): Material 3
 * Expressive's centred hero carousel.
 *
 * - The card in the middle is large (the page less two peeks); its neighbours peek as narrow pills
 *   either side, and a swipe morphs one into the other through the carousel's masks (28dp corners,
 *   so a narrow mask is a pill). The art stays put inside its mask while the mask slides and
 *   narrows over it (the M3 carousel's parallax).
 * - Each card: the backdrop (first good art wins; a poster only as a blurred stand-in) under a scrim
 *   into the theme's deepest surface. Over the card in the middle, ONE overlay ([HeroOverlay],
 *   driven by the focus, never by a page's own composition): an eyebrow, the logo (or the name),
 *   the meta line, the resume line and a still LinearWavyProgressIndicator, then an M3E
 *   ButtonGroup: Play / Resume / Episodes (filled) and My List and
 *   Details as tonal icon buttons. It steps back while the cards move and the next title's rise in.
 * - The theme is the page's (LumoraTheme follows the activity's LumenHost): the host points the
 *   page at the card in the middle, so its buttons, eyebrow and dashes take that title's colours.
 * - The turn: the next card every [AUTO_MS] once the picture is up, only while the host allows
 *   ([HeroShowcaseState.autoAdvance]), never while a finger is on it, a menu is open or the page is
 *   pulled. A timer, not a frame loop: nothing runs per frame while it waits. The move is the
 *   default spatial spring settled at a pixel ([HeroMotionRules.turnSpec], ~0.5 s), and the host
 *   hears the new card ([HeroShowcaseActions.onFocused]) once the cards are at rest (W5-HERO);
 *   only its buttons' state follows the card half way ([HeroShowcaseActions.onMiddle]), so it is
 *   known before the overlay fades back in.
 * - Tap: the card in the middle opens its title (a neighbour comes to the middle); long-press: the
 *   host's M3 dropdown under the card. TalkBack reads each card with its place ("Slide 2 of 10").
 */
@Composable
fun HeroShowcase(state: HeroShowcaseState, actions: HeroShowcaseActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The widths from the page's real width (unfolded, the window's width includes the rail).
        val pageDp = if (constraints.hasBoundedWidth) maxWidth.value else 0f
        val fitted = remember(pageDp, state.baseSizes) { HeroShowcaseSizes.fit(state.baseSizes, pageDp) }
        // Written before anything below reads it (no backwards write): the overlay, the cards and
        // the host's art box take the card the carousel actually lays out.
        if (state.sizes != fitted) state.sizes = fitted
        HeroShowcaseContent(state, actions)
    }
}

@Composable
private fun HeroShowcaseContent(state: HeroShowcaseState, actions: HeroShowcaseActions) {
    val items = state.items
    Column(Modifier.fillMaxWidth()) {
        HeroHeader(state)
        if (items.isEmpty()) return@Column
        // One carousel per list size: the endless strip's length changes with it.
        key(items.size) { HeroCarouselOf(state, items, actions) }
        val s = state.sizes
        if (s.footerDp > 0f) {
            Box(Modifier.fillMaxWidth().height(s.footerDp.dp), contentAlignment = Alignment.TopCenter) {
                if (items.size > 1) HeroDashes(items.size, state, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** The status bar, then the chip line with the wordmark (and Tonight's line) at the page inset. */
@Composable
private fun HeroHeader(state: HeroShowcaseState) {
    val s = state.sizes
    val top = with(LocalDensity.current) { state.topInsetPx.toDp() }
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(top + (s.headerDp - HeroShowcaseSizes.CARD_GAP_DP).dp)
            // Room for the profile chip at the end of the line.
            .padding(top = top + HeroShowcaseSizes.CHIP_GAP_DP.dp, start = s.insetDp.dp, end = s.insetDp.dp + 64.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Unfolded the whole line is drawn larger ([HeroSizes.headerScale]): 13sp of tracked caps
        // on an 802dp screen read as a caption, not as the app's name.
        fun TextStyle.scaled(): TextStyle =
            if (s.headerScale == 1f) this
            else copy(
                fontSize = if (fontSize.isSpecified) fontSize * s.headerScale else fontSize,
                lineHeight = if (lineHeight.isSpecified) lineHeight * s.headerScale else lineHeight,
            )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.lumora_home_wordmark),
                // Lumora's header face, tracked caps (W4-FONT's wordmark style; Home's no-hero line too).
                style = MaterialTheme.typography.wordmark.scaled(),
                color = scheme.onSurface,
                maxLines = 1,
                modifier = Modifier.graphicsLayer { alpha = if (state.markInShell()) 0f else 1f }.clearAndSetSemantics { },
            )
            state.tonightLine?.let { line ->
                Text(
                    "·",
                    style = MaterialTheme.typography.labelLarge.scaled(),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp).clearAndSetSemantics { },
                )
                Text(
                    line,
                    style = MaterialTheme.typography.labelLarge.scaled(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Spacer(Modifier.height(HeroShowcaseSizes.CARD_GAP_DP.dp))
}

@Composable
private fun HeroCarouselOf(state: HeroShowcaseState, items: List<HeroItem>, actions: HeroShowcaseActions) {
    val n = items.size
    val s = state.sizes
    val loops = n > 1
    val count = if (loops) n * LOOPS else n
    val base = if (loops) n * (LOOPS / 2) else 0
    val start = remember { base + anchorIndex(state.anchorKey, items) }
    val carousel = rememberCarouselState(initialItem = start) { count }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    // The turn and a peek's tap: the default spatial spring, settled at a pixel (W5-HERO).
    val turnSpec = remember(motion) { HeroMotionRules.turnSpec(motion) }
    val latest by rememberUpdatedState(items)
    val act by rememberUpdatedState(actions)

    // The cards move under a finger, not by themselves or for the host.
    val byHand = remember { booleanArrayOf(false) }

    // The host asked for a card (a new list of the same size, a restore): the nearest copy of it.
    LaunchedEffect(state.anchorVersion) {
        val i = anchorIndex(state.anchorKey, latest)
        val cur = carousel.currentItem
        if (cur.mod(n) != i) {
            byHand[0] = false
            carousel.scrollToItem(nearestPage(cur, i, n, count))
        }
    }
    // The card in the middle, live (half way through a swipe): the dashes, the overlay and the
    // host's lookup of its buttons' state (onMiddle: it lands while the overlay is faded out, so
    // the overlay fades back in at rest with the right Play / Resume, My List and progress).
    // A card that comes to the middle under a finger, dragged or flung, is felt (the owner, 2026-12-26) and has its note
    // (SoftSounds); one that turns by itself is neither.
    val feltOn = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(carousel) {
        HeroMotionRules.middlePages(snapshotFlow { carousel.currentItem })
            .collect { page ->
                val list = latest
                if (list.size != n) return@collect
                val i = page.mod(n)
                state.focusedIndex = i
                state.focusedKey = list[i].key
                act.onMiddle(list[i])
                if (byHand[0]) {
                    com.fahadali.lumora.ui.common.BarHaptics.over(feltOn)
                    com.fahadali.lumora.ui.common.SoftSounds.card(feltOn.context, i)
                }
            }
    }
    // ... and for the host only once the cards are at rest (W5-HERO): the page's palette change,
    // the extras and the logos' warm-up ran half way through every swipe and turn, on the frames
    // the cards were moving. The first one (the list's arrival, a restore) is at once: at rest.
    LaunchedEffect(carousel) {
        HeroMotionRules.restingPages(snapshotFlow { HeroMotionRules.atRest(carousel.isScrollInProgress, carousel.currentItem) })
            .collect { page ->
                val list = latest
                if (list.size != n) return@collect
                act.onFocused(list[page.mod(n)])
            }
    }
    LaunchedEffect(carousel) {
        var moved = false
        try {
            snapshotFlow { carousel.isScrollInProgress }.distinctUntilChanged().collect { now ->
                if (now) {
                    moved = true
                    act.onScrollStarted()
                } else if (moved) {
                    moved = false
                    act.onScrollStopped()
                }
            }
        } finally {
            // Gone mid-slide (a new list size makes the carousel again, the page went): it never
            // reports its rest, so it says so now.
            if (moved) act.onScrollStopped()
        }
    }

    // The turn: a timer from the moment the card in the middle has its picture (no frame loop).
    val page = carousel.currentItem
    val focusedKey = items[page.mod(n)].key
    val scrolling = carousel.isScrollInProgress
    val pulled by remember { derivedStateOf { state.stretchPx > 0f } }
    val manager = LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
    var exploring by remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    val canRun = !com.fahadali.lumora.ui.lumen.moments.Moments.showing && loops && !exploring && state.autoAdvance && !state.held && !scrolling && !pulled &&
        state.menu == null && state.artReady[focusedKey] == true
    LaunchedEffect(canRun, page) {
        if (!canRun) return@LaunchedEffect
        delay(AUTO_MS)
        byHand[0] = false
        // Its own scope: the move changes the page half way, which restarts this effect.
        scope.launch { carousel.animateScrollToItem(carousel.currentItem + 1, turnSpec) }
    }
    // Hours of turns (or swipes) one way: back to the middle of the strip, on the same card.
    LaunchedEffect(page, scrolling) {
        if (loops && !scrolling && (page < n || page >= count - n)) {
            byHand[0] = false
            carousel.scrollToItem(base + page.mod(n))
        }
    }

    val peek = s.peekDp.dp
    val gap = s.gapDp.dp
    val edge = s.edgeDp.dp
    val density = LocalDensity.current
    val cardPx = with(density) { s.cardHeightDp.dp.roundToPx() }
    // The overlay is exactly as wide as the card the carousel laid out (its sizes' width until then).
    val cardW = with(density) { if (state.cardWidthPx > 0) state.cardWidthPx.toDp() else s.cardWidthDp.dp }
    val bloom = remember { HeroBloom() }
    Box(Modifier.fillMaxWidth().heroBloom(bloom, peek, items)) {
        HorizontalCenteredHeroCarousel(
            state = carousel,
            modifier = Modifier
                .fillMaxWidth()
                // A wide page: the carousel keeps to the page inset (its peeks line up with the
                // wordmark and the rows). A single card has no neighbours: it keeps the size it has
                // among them.
                .padding(horizontal = if (loops) edge else edge + peek + gap)
                // The pull at the top grows the card (layout only: nothing recomposes per frame).
                .layout { m, c ->
                    val h = cardPx + state.stretchPx.roundToInt().coerceAtLeast(0)
                    val p = m.measure(Constraints.fixed(c.maxWidth, h))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
                // A finger on it holds the turn (watched, never consumed).
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        state.held = true
                        // Here, not in an effect a frame later: a quick swipe is over the next card by then.
                        byHand[0] = true
                        try {
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.changes.none { it.pressed }) break
                            }
                        } finally {
                            state.held = false
                        }
                    }
                },
            // The card in the middle at the sizes' width: left to its default, the hero strategy
            // laid out a narrower card than the sizes say on the wide screen (round 1 critics).
            preferredItemWidth = s.cardWidthDp.dp,
            itemSpacing = gap,
            minSmallItemWidth = peek,
            maxSmallItemWidth = peek,
        ) { p ->
            HeroCard(
                item = items[p.mod(n)],
                page = p,
                bloom = bloom,
                index = p.mod(n),
                n = n,
                state = state,
                carousel = carousel,
                actions = actions,
                onPeekTap = { scope.launch { carousel.animateScrollToItem(p, turnSpec) } },
            )
        }
        // The card in the middle's logo, lines and buttons: ONE overlay over the middle card, driven
        // by the focus (as the dashes are), never by a page's own composition. It steps back while
        // the cards move and the next title's rise in once they settle.
        HeroOverlay(
            state = state,
            items = items,
            moving = scrolling,
            actions = actions,
            cardW = cardW,
            modifier = Modifier
                .align(Alignment.BottomStart)
                // Exactly over the card in the middle as the carousel shows it: its mask's width,
                // centred in the showcase's box. At rest the centred hero carousel always has its
                // middle card in the middle (the strip loops, so it never rests at an end; a lone
                // card is padded by a peek and a gap on both sides). Round 4 critics: the mask's
                // measured left (item position + mask.left) came out ~48dp short unfolded, and the
                // title, meta line and Play spilled out of the card onto the left peek.
                .layout { m, c ->
                    val full = c.maxWidth
                    val w = cardW.roundToPx().coerceIn(0, full)
                    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                    val left = ((full - w) / 2).coerceAtLeast(0)
                    layout(full, p.height) { p.place(left, 0) }
                }
                .onSizeChanged { if (state.overlayPx != it.height.toFloat()) state.overlayPx = it.height.toFloat() },
        )
    }
}

/**
 * Material clips each carousel item to its rectangular mask. Paint outside that clip on the
 * carousel host, but let each mounted card own its light, including its live mask and position.
 * Reading both at draw time follows the item's layer translation even during a reversed drag.
 */
private class HeroBloom {
    var host by mutableStateOf<LayoutCoordinates?>(null)
    val cards = mutableStateMapOf<Int, Card>()

    class Card(val info: CarouselItemDrawInfo) {
        var coordinates by mutableStateOf<LayoutCoordinates?>(null)
    }
}

@Composable
private fun Modifier.heroBloom(bloom: HeroBloom, peek: Dp, items: List<HeroItem>): Modifier {
    val ctx = LocalContext.current
    if (!com.fahadali.lumora.ui.lumen.LumoraPrefs.glow(ctx)) return this
    val living = remember(ctx) { com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(ctx) }
    val page = LocalLumoraGlow.current.takeIf { it.isSpecified } ?: MaterialTheme.colorScheme.primary
    val paint = remember { android.graphics.Paint() }
    val dst = remember { android.graphics.RectF() }
    return onPlaced { bloom.host = it }.drawBehind {
        val host = bloom.host?.takeIf { it.isAttached } ?: return@drawBehind
        val radius = HeroCardRadius.toPx()
        val reach = HeroBloomReach.toPx()
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            for ((pageIndex, card) in bloom.cards) {
                val coords = card.coordinates?.takeIf { it.isAttached } ?: continue
                val mask = card.info.maskRect.visibleIn(coords.size.width.toFloat(), coords.size.height.toFloat())
                if (mask.isEmpty) continue
                val strength = if (items.size == 1) 1f else heroBloomFraction(mask.width, peek.toPx(), card.info.maxSize)
                if (strength <= 0f) continue
                val origin = host.localPositionOf(coords, mask.topLeft)
                val key = if (living) items[pageIndex.mod(items.size)].paletteKey else null
                val color = bloomColor(key, page.toArgb())
                canvas.save()
                canvas.translate(origin.x, origin.y)
                drawLumoraHalo(canvas, mask.width, mask.height, radius, reach, color, BLOOM_LEVEL * strength, paint, dst)
                canvas.restore()
            }
        }
    }
}

/** Whether [w] can be the middle card's width at rest: the keylines take a little off [full], a swipe takes much more. */
internal fun heroRestingWidth(w: Int, full: Int): Boolean = w > 0 && w * 4 >= full * 3

/** A peek is unlit. The two moving cards trade light as their visible widths change. */
internal fun heroBloomFraction(width: Float, peek: Float, full: Float): Float =
    if (full <= peek) 0f else ((width - peek) / (full - peek)).coerceIn(0f, 1f)

/** A title's glow (its cached palette), else the page's [fallback]. */
private fun bloomColor(key: String?, fallback: Int): Int =
    key?.let { com.fahadali.lumora.ui.lumen.PaletteStore.cached(it)?.art?.glow } ?: fallback

/** How far the bloom reaches out of the card. */
private val HeroBloomReach = 30.dp

/** The bloom's strength (a share of the glow's peak): a soft light, under a selected poster's. */
private const val BLOOM_LEVEL = 0.16f

/** [key]'s place in [items] (0: not there, or none asked for). */
private fun anchorIndex(key: String?, items: List<HeroItem>): Int =
    key?.let { k -> items.indexOfFirst { it.key == k } }?.takeIf { it >= 0 } ?: 0

/** The page nearest [cur] that shows item [i] of [n] (the strip repeats every [n] pages). */
private fun nearestPage(cur: Int, i: Int, n: Int, count: Int): Int {
    val start = cur - cur.mod(n)
    val candidates = listOf(start + i - n, start + i, start + i + n).filter { it in 0 until count }
    return candidates.minByOrNull { kotlin.math.abs(it - cur) } ?: i
}

/**
 * One card: its picture under the scrim, the glow on press, and its touch. The card in the middle
 * opens its title on a tap (a neighbour comes to the middle) and gives its menu on a long-press;
 * which one is in the middle is read at the moment of the touch, and the title from the list as it
 * is then. Its lines and buttons are the overlay's ([HeroOverlay]).
 */
@Composable
private fun CarouselItemScope.HeroCard(
    item: HeroItem,
    page: Int,
    bloom: HeroBloom,
    index: Int,
    n: Int,
    state: HeroShowcaseState,
    carousel: CarouselState,
    actions: HeroShowcaseActions,
    onPeekTap: () -> Unit,
) {
    val s = state.sizes
    // The card's BASE and its scrim are dark whatever the app's theme, for the same reason the
    // overlay over them is ([HeroOverlay]'s wrap): a hero card is artwork with white text and a
    // white MetaHub logo on it. The overlay alone was made dark on 2026-12-21 and the art box was
    // missed, so in light mode the base came out surfaceContainerHighest near-white and
    // [HeroScrim]'s surfaceContainerLowest came out WHITE: the picture washed into a white card
    // and the white eyebrow, meta line and Resume pill over it went with it (the owner's Home,
    // 2026-12-21). Read inside the dark theme, never from the page around it.
    val shape = RoundedCornerShape(HeroCardRadius)
    val press = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val wPx = with(density) { s.cardWidthDp.dp.roundToPx() }
    val hPx = with(density) { s.cardHeightDp.dp.roundToPx() }
    val art = rememberHeroArt(item, wPx, hPx, state.art) { backdrop ->
        state.artReady[item.key] = true
        actions.onArtShown(item, backdrop)
    }
    val centered = page == carousel.currentItem
    val openLabel = if (centered) stringResource(R.string.action_details) else stringResource(R.string.hero_show_title, item.title)
    val moreLabel = stringResource(R.string.m3e_hero_more)
    val slide = if (n > 1) stringResource(R.string.cine_hero_slide, index + 1, n) else null
    val print = item.print?.let { stringResource(if (it.cam) R.string.hero_print_cam_spoken else R.string.hero_print_spoken, it.label) }
    val described = listOfNotNull(item.eyebrow, item.title, item.metaSpoken ?: item.meta, print, item.timeLine, slide).joinToString(", ")
    // The title on this page as the list is now (a touch never acts on an older list's title).
    fun now(): HeroItem = state.items.takeIf { it.size == n }?.getOrNull(index) ?: item
    // The carousel's mask with the card's corners (what maskClip does), re-read also when the
    // carousel changes card or comes to rest: the mask's rect is written while the carousel draws,
    // and a card that just settled must never keep a mid-swipe mask (a narrow pill in the middle).
    //
    // The rect is read INSIDE the layer block and the shape is keyed by it ([HeroMaskShape] is a
    // data class): a layer only rebuilds its outline when its shape changes, and one remembered
    // shape that read the rect lazily kept the last mid-swipe mask after the cards settled (the
    // middle card a narrow strip with its logo and buttons floating over the field, a neighbour
    // wider than a peek; 2026-10-30).
    //
    // W5-HERO: the mask is an analytic round rect ([HeroMaskShape]: Outline.Rounded, the layer's
    // fast round-rect clip), never a Path, and one shape per mask rect ([HeroMaskShapes]).
    val info = carouselItemDrawInfo
    val light = remember(info) { HeroBloom.Card(info) }
    DisposableEffect(bloom, page, light) {
        bloom.cards[page] = light
        onDispose { bloom.cards.remove(page) }
    }
    val radius = with(density) { HeroCardRadius.toPx() }
    val currentMask = remember(info, radius) { HeroMaskShapes(info, radius) }
    HeroCardTheme(item) {
        val scheme = MaterialTheme.colorScheme
        Box(
            Modifier
                .fillMaxSize()
                .onPlaced { light.coordinates = it }
                .graphicsLayer {
                    val current = carousel.currentItem
                    val moving = carousel.isScrollInProgress
                    val mask = currentMask()
                    this.shape = mask
                    clip = true
                    // The overlay's width: the card in the middle's MASK at rest, the card actually
                    // drawn. Every item is laid out wider than that (the large keyline's size before
                    // the mask narrows it), so the item's own width put the title and Play ~45px
                    // outside the card, over the gap and the left peek, unfolded (round 3 critics).
                    // Written only when it changes (at rest, never per frame of a swipe).
                    if (page == current && !moving) {
                        val w = mask.rect.width.coerceAtMost(size.width).roundToInt()
                        // Between the finger's lift and the settle the carousel says "at rest" for a moment, with the
                        // card still half way: that width is nobody's (Play was laid out in it and crashed the app).
                        if (heroRestingWidth(w, wPx) && state.cardWidthPx != w) state.cardWidthPx = w
                    }
                }
                // Lumora's glow, inward from the edge (the mask clips anything outside it).
                .lumoraGlow(shape, press, halo = HeroGlowReach, inner = true, currentShape = currentMask)
                .background(scheme.surfaceContainerHighest)
                .combinedClickable(
                    interactionSource = press,
                    indication = ripple(),
                    onClickLabel = openLabel,
                    onLongClickLabel = moreLabel.takeIf { centered },
                    onClick = { if (page == carousel.currentItem) actions.onOpen(now()) else onPeekTap() },
                    onLongClick = if (centered) ({ actions.onLongPress(now()) }) else null,
                )
                .semantics { contentDescription = described },
        ) {
            HeroArtLayer(art)
            if (art.backdrop == null && item.poster != null) {
                // A tiny wash can appear immediately. Keep a full poster legible if the backdrop fails.
                val ctx = LocalContext.current
                var cover by remember(item.poster, wPx, hPx) { mutableStateOf<ImageBitmap?>(null) }
                LaunchedEffect(item.poster, wPx, hPx) {
                    if (!item.backdrop.isNullOrBlank()) delay(500)
                    cover = loadHeroArt(ctx, item.poster ?: return@LaunchedEffect, wPx / 2, hPx * 2 / 3)
                }
                cover?.let {
                    Image(it, null, contentScale = ContentScale.Fit, alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxWidth().height((s.cardHeightDp * 0.6f).dp).padding(top = 8.dp))
                }
            }
            HeroScrim(s.wide, state, info, s.peekDp.dp)
        }
    }
}

/**
 * A card's picture as decoded: [backdrop] (null until it arrives), and the poster's blurred
 * [standIn] under it meanwhile (or for good, a title with no backdrop). [instant]: the backdrop came
 * from the cache (no fade).
 */
@Immutable
private class HeroArt(val backdrop: HeroBackdrop?, val standIn: ImageBitmap?, val instant: Boolean)

/** A backdrop slower than this gets the poster's blurred stand-in under it meanwhile. */
private const val STAND_IN_AFTER_MS = 250L

/**
 * [item]'s picture: its backdrop decoded at the card's size (Coil, the app's image pool), from
 * [cache] at once when it was on screen a moment ago. While a slow backdrop is on its way, and for
 * a title with none (or one that failed), the poster at 32 x 48 scaled up into a soft blur under it
 * (CLAUDE.md "Artwork": a poster is only ever the stand-in). [onDone] once the backdrop is up, or
 * known to be missing, with the backdrop that is shown (null: none).
 */
@Composable
private fun rememberHeroArt(item: HeroItem, wPx: Int, hPx: Int, cache: HeroArtCache, onDone: (String?) -> Unit): HeroArt {
    val ctx = LocalContext.current
    val backdrop = item.backdrop?.takeIf { it.isNotBlank() }
    val poster = item.poster?.takeIf { it.isNotBlank() }
    val target = IntSize(wPx.coerceAtLeast(1), hPx.coerceAtLeast(1))
    // Keep the current picture on screen through a resize, even if the upgrade fails.
    var art by remember(backdrop, poster, cache) {
        mutableStateOf(HeroArt(backdrop?.let { cache[it] }, standIn = null, instant = true))
    }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(backdrop, poster, cache, target) {
        val previous = art.backdrop
        if (previous?.covers(target) == true) {
            done(backdrop)
            return@LaunchedEffect
        }
        coroutineScope {
            val standIn = poster?.takeIf { previous == null && art.standIn == null }?.let { url ->
                launch {
                    delay(STAND_IN_AFTER_MS)
                    val p = loadHeroArt(ctx, url, 32, 48)
                    if (p != null && art.backdrop == null) art = HeroArt(null, p, instant = false)
                }
            }
            val bitmap = backdrop?.let { loadHeroArt(ctx, it, target.width, target.height) }
            standIn?.cancel()
            if (bitmap != null) {
                val loaded = HeroBackdrop(bitmap, target)
                cache[backdrop] = loaded
                art = HeroArt(loaded, art.standIn, instant = previous != null)
                done(backdrop)
            } else if (previous != null) {
                done(backdrop)
            } else {
                if (art.standIn == null && poster != null) {
                    loadHeroArt(ctx, poster, 32, 48)?.let { art = HeroArt(null, it, instant = false) }
                }
                done(null)
            }
        }
    }
    return art
}

private suspend fun loadHeroArt(ctx: Context, url: String, w: Int, h: Int): ImageBitmap? {
    val req = ImageRequest.Builder(ctx).data(url)
        .size(w.coerceAtLeast(1), h.coerceAtLeast(1))
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .build()
    return try {
        (ctx.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
}

/** The picture: the blurred stand-in, then the backdrop fading in over it once. */
@Composable
private fun HeroArtLayer(art: HeroArt) {
    art.standIn?.let { p ->
        Image(p, contentDescription = null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low, modifier = Modifier.fillMaxSize())
        // The stand-in sits back: it is only a wash of the title's colours.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
    }
    val bmp = art.backdrop?.bitmap ?: return
    val motion = MaterialTheme.motionScheme
    val alpha = remember(bmp) { Animatable(if (art.instant) 1f else 0f) }
    val fade = motion.slowEffectsSpec<Float>()
    LaunchedEffect(bmp) { alpha.animateTo(1f, fade) }
    Image(
        bmp,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.Medium,
        // One image: its alpha on the draw itself, no offscreen layer for the fade (W5).
        modifier = Modifier.fillMaxSize().graphicsLayer {
            this.alpha = alpha.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    )
}

/**
 * The scrim into the theme's deepest surface (the title's dark), and from the start on a wide card.
 * Behind the overlay (eyebrow, logo, lines, buttons: [HeroShowcaseState.overlayPx]) it is all but
 * solid, ramping in over [ScrimRamp] above it: many backdrops carry the title (and a studio mark)
 * printed on them, and it read twice, the eyebrow running into the printed letters.
 *
 * Round 2 critics (Home): the art is the colour, so the ramp never climbs into the top
 * [SCRIM_CLEAR_TOP] of the card (the cover screen's overlay plus a 220dp ramp were taller than the
 * 447dp card: the whole backdrop a murky slab), unless the overlay leaves less than [ScrimRampMin]
 * under it. On a wide card the ramp and the part behind the overlay keep to the text column and
 * fade out [ScrimColumnFade] past it (one composed shader, no offscreen layer; API 28+, where the
 * GPU composes two gradients), so the right of the picture stays bright.
 *
 * W5-HERO: the brushes are built once per card size and colour; the overlay's height is read in
 * DRAW and only moves them (the ramp translated and scaled, the solid part under it scaled), so a
 * logo that lands (the overlay growing on a spring) or a new title redraws three rects and never
 * rebuilds the cache of every card on screen per frame.
 */
@Composable
private fun HeroScrim(wide: Boolean, state: HeroShowcaseState, info: CarouselItemDrawInfo, peek: Dp) {
    // The text block's height, HELD: while the cards move the overlay steps back and re-measures,
    // and a scrim that followed it switched from one geometry to the other in a frame as the card
    // settled. The last real height is used until a new one lands.
    val held = remember { floatArrayOf(0f) }
    // Near-black: BOTH halves of the card compose in a dark scheme whatever the app's theme is
    // (the art box in [HeroCard], the overlay over it in [HeroOverlay]). Read here, inside that
    // theme: in a light scheme surfaceContainerLowest is WHITE, and a white scrim is no scrim.
    val deep = MaterialTheme.colorScheme.surfaceContainerLowest
    Box(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val h = size.height
                val w = size.width
                // No overlay measured yet: the plain fade.
                val plain = if (wide) {
                    Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 0.8f to deep.copy(alpha = 0.55f), 1f to deep.copy(alpha = 0.88f))
                } else {
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.3f to Color.Transparent,
                        0.5f to deep.copy(alpha = 0.62f),
                        0.7f to deep.copy(alpha = 0.9f),
                        1f to deep.copy(alpha = 0.97f),
                    )
                }
                // Round 3: the ramp's lower half is already near solid, so a title printed just
                // above our logo (MetaHub's "SPIDER-MAN" + "MARVEL STUDIOS") sinks into the dark
                // instead of reading a second time; the top of the picture stays clear.
                val solid = if (wide) 0.86f else 0.98f
                val bottom = if (wide) 0.92f else 0.98f
                val rampMax = ScrimRamp.toPx()
                val rampMin = ScrimRampMin.toPx()
                val clear = h * SCRIM_CLEAR_TOP
                // A wide card: the text column as an alpha mask (null: the whole width).
                val column = if (wide && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) heroColumnMask(state, w) else null
                // A vertical gradient over a unit height (scaled in draw), kept to the column on a wide card.
                fun vertical(colors: List<Color>, stops: List<Float>): Brush {
                    val v = LinearGradientShader(Offset.Zero, Offset(0f, 1f), colors, stops)
                    return ShaderBrush(if (column == null) v else android.graphics.ComposeShader(v, column, android.graphics.PorterDuff.Mode.DST_IN))
                }
                // The ramp above the overlay's top (its length set in draw).
                val ramp = vertical(
                    listOf(Color.Transparent, deep.copy(alpha = solid * 0.5f), deep.copy(alpha = solid * 0.86f), deep.copy(alpha = solid * 0.97f), deep.copy(alpha = solid)),
                    listOf(0f, 0.3f, 0.58f, 0.85f, 1f),
                )
                // Behind the overlay: solid at its top to the bottom's strength at the card's
                // bottom, over a unit height (scaled to the overlay's in draw).
                val tail = if (bottom != solid || column != null) vertical(listOf(deep.copy(alpha = solid), deep.copy(alpha = bottom)), listOf(0f, 1f)) else null
                val tailColor = deep.copy(alpha = solid)
                val start = if (wide) {
                    val ltr = layoutDirection == LayoutDirection.Ltr
                    val stops = arrayOf(0f to deep.copy(alpha = 0.8f), 0.38f to deep.copy(alpha = 0.42f), 0.66f to Color.Transparent)
                    if (ltr) Brush.horizontalGradient(*stops) else Brush.horizontalGradient(*stops, startX = size.width, endX = 0f)
                } else null
                // A side card's own scrim: just enough at the bottom to sit on the page, so its
                // picture shows end to end (it carries no text). The full scrim below is for the
                // text block of the card in the middle.
                val side = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.55f to deep.copy(alpha = 0.18f),
                    1f to deep.copy(alpha = 0.55f),
                )
                onDrawBehind {
                    // How far this card is in the middle, read per frame from its own mask (the
                    // glow's measure, heroBloomFraction): 0 a peek, 1 the card in the middle. Every
                    // card used to wear the MIDDLE card's text scrim, peeks included (black slabs
                    // with their art hidden), and it switched in one frame as a card settled (the
                    // owner, 2026-12-21: the edge card "glitches" and is "not even end to end").
                    // Now it builds with the swipe and leaves with it.
                    val mask = info.maskRect.visibleIn(w, h)
                    val k = if (mask.isEmpty) 0f else heroBloomFraction(mask.width, peek.toPx(), info.maxSize)
                    drawRect(side, alpha = 1f - k)
                    if (k <= 0f) return@onDrawBehind
                    // Read here: a new overlay height redraws (no rebuild, no recomposition).
                    val measured = state.overlayPx
                    if (measured > 0f) held[0] = measured
                    val overlay = held[0].coerceIn(0f, h)
                    if (overlay <= 0f) {
                        drawRect(plain, alpha = k)
                    } else {
                        val top = h - overlay
                        // From [ScrimRamp] above the overlay, never into the card's clear top
                        // (unless that leaves the ramp under [ScrimRampMin]), never above the card.
                        val from = min(max(top - rampMax, clear), top - rampMin).coerceAtLeast(0f)
                        val len = top - from
                        if (len > 0f) translate(top = from) { scale(1f, len, pivot = Offset.Zero) { drawRect(ramp, size = Size(w, 1f), alpha = k) } }
                        if (tail == null) {
                            drawRect(tailColor, topLeft = Offset(0f, top), size = Size(w, overlay), alpha = k)
                        } else {
                            translate(top = top) { scale(1f, overlay, pivot = Offset.Zero) { drawRect(tail, size = Size(w, 1f), alpha = k) } }
                        }
                    }
                    start?.let { drawRect(it, alpha = k) }
                }
            },
    )
}

/** Leave the top of a compact backdrop visible above the title and controls. */
private val ScrimRamp = 148.dp

/** The top share of the card the ramp never climbs into (round 2 critics: artwork-first). */
private const val SCRIM_CLEAR_TOP = 0.4f

/** The ramp is never shorter than this (an overlay that takes most of the card): no hard edge. */
private val ScrimRampMin = 64.dp

/** On a wide card, how far past the text column's end the scrim fades out. */
private val ScrimColumnFade = 128.dp

/**
 * A wide card's text column ([heroColumnDp] less its end padding: where the logo, the lines and
 * the buttons end) as a horizontal alpha mask in the card item's x: opaque behind the text, gone
 * [ScrimColumnFade] past it. The carousel centres its mask (the card as drawn) in the item.
 */
private fun CacheDrawScope.heroColumnMask(state: HeroShowcaseState, w: Float): android.graphics.Shader {
    val s = state.sizes
    // Read here: the card's real width landing rebuilds the cache once (never per frame).
    val cardW = state.cardWidthPx.takeIf { it > 0 }?.toFloat()?.coerceAtMost(w) ?: min(w, s.cardWidthDp.dp.toPx())
    val left = (w - cardW) / 2f
    val text = (heroColumnDp(s, cardW.toDp().value).dp - heroPad(s)).toPx().coerceIn(0f, cardW)
    val fade = ScrimColumnFade.toPx()
    val ltr = layoutDirection == LayoutDirection.Ltr
    val from = if (ltr) left + text else left + cardW - text
    val to = if (ltr) from + fade else from - fade
    return LinearGradientShader(Offset(from, 0f), Offset(to, 0f), listOf(Color.Black, Color.Transparent))
}

/** The overlay's side padding on a card of [s]. */
private fun heroPad(s: HeroSizes): Dp = when {
    s.compact -> 14.dp
    s.wide -> 28.dp
    else -> 20.dp
}

/** The overlay's text column (dp) on a card [cardWDp] wide: a wide card keeps it to the start. */
private fun heroColumnDp(s: HeroSizes, cardWDp: Float): Float = if (s.wide) min(cardWDp * 0.6f, 420f) else cardWDp

/**
 * The card in the middle's eyebrow, logo, lines, wavy progress and buttons, over the middle card.
 * While the cards move it steps back (fast fade); once they settle, the new title's rise in (the
 * expressive spatial spring). The same title updating (Play becoming Resume, My List) changes in
 * place. Its padding is inside every fading layer: Play's halo lies there.
 *
 * A fade-through, never a cross-fade (round 2 critics: on a change with the overlay up, e.g. a
 * restore's anchor, two eyebrows, two names and two Play pills stood on one another at 120 ms):
 * the old title fades out on the fast effects spring and the new one's fade starts only once every
 * title on its way out is under [FADE_THROUGH_GATE] ([leaving]: their fades, read in a snapshotFlow
 * only while a change runs, never in composition).
 *
 * W5-HERO, nothing per frame in composition: the step back is a State read in the layer
 * (ModulateAlpha: no offscreen copy of the overlay while it fades), the size SNAPS to the new
 * title's (bottom-anchored and unclipped, so nothing jumps; a size spring rewrote
 * [HeroShowcaseState.overlayPx] every frame), and each title's fade is the content's own
 * ([HeroCardContent]: the lines on ModulateAlpha, the buttons on a layer of their own).
 */
@Composable
private fun HeroOverlay(state: HeroShowcaseState, items: List<HeroItem>, moving: Boolean, actions: HeroShowcaseActions, cardW: Dp, modifier: Modifier) {
    val item = items.firstOrNull { it.key == state.focusedKey } ?: items.getOrNull(state.focusedIndex) ?: items.first()
    val motion = MaterialTheme.motionScheme
    val shown = animateFloatAsState(
        if (moving) 0f else 1f,
        if (moving) motion.fastEffectsSpec() else motion.defaultEffectsSpec(),
        label = "heroOverlay",
    )
    val enterFade = motion.defaultEffectsSpec<Float>()
    val enterRise = motion.slowSpatialSpec<IntOffset>()
    val exitFade = motion.fastEffectsSpec<Float>()
    // The titles on their way out, by key: how strong each still is.
    val leaving = remember { mutableStateMapOf<String, State<Float>>() }
    AnimatedContent(
        targetState = item,
        contentKey = { it.key },
        transitionSpec = {
            slideInVertically(enterRise) { it / 10 } togetherWith ExitTransition.None using SizeTransform(clip = false) { _, _ -> snap() }
        },
        contentAlignment = Alignment.BottomStart,
        label = "heroCard",
        modifier = modifier.graphicsLayer {
            alpha = shown.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    ) { shownItem ->
        // Out with the title (kept composed until its fade-out ends); a title coming back while it
        // fades out comes back up. A new title's own fade in is [fadeIn]'s (gated), so here it snaps.
        val out = transition.animateFloat(
            transitionSpec = {
                when {
                    targetState != EnterExitState.Visible -> exitFade
                    initialState == EnterExitState.PreEnter -> snap()
                    else -> enterFade
                }
            },
            label = "heroCardFade",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        // A new title waits, invisible, until every title on its way out is under the gate; the
        // first one (and one there before) is up at once. One sent away while it waits stays out
        // (the wait is cancelled); if it comes back, it waits for the gate again.
        val fadeIn = remember { Animatable(if (transition.currentState == EnterExitState.PreEnter) 0f else 1f) }
        val going = transition.targetState != EnterExitState.Visible
        LaunchedEffect(going) {
            if (going || fadeIn.value >= 1f) return@LaunchedEffect
            // A frame first: the leaving titles' registrations (this same apply) are in by then.
            withFrameNanos { }
            snapshotFlow { leaving.values.maxOfOrNull { it.value } ?: 0f }.first { it < FADE_THROUGH_GATE }
            fadeIn.animateTo(1f, enterFade)
        }
        val fade = remember(out) { derivedStateOf { out.value * fadeIn.value } }
        val key = shownItem.key
        DisposableEffect(going, key) {
            if (going) leaving[key] = fade
            onDispose { if (leaving[key] === fade) leaving.remove(key) }
        }
        // The card draws the NEWEST copy of this title, not the one AnimatedContent was composed
        // with: with an unchanged contentKey it keeps handing the content the value it started
        // with, so anything that lands after the card is up (an extra, a print) never showed.
        val live = items.firstOrNull { it.key == shownItem.key } ?: shownItem
        // The card is ALWAYS dark, whatever the app's theme (2026-12-21). Everything on it is drawn
        // over artwork: a title's logo is white with a transparent background (MetaHub's are, and
        // they are not ours to change), and the title, meta line and progress are white over the
        // picture. In a light scheme the scrim went pale and took all of them with it. The same
        // door the player uses over video - LumoraTheme(dark = true) - keeps the scrim, the text
        // and the buttons agreeing with each other; the page around the hero stays light.
        HeroCardTheme(live) {
            HeroCardContent(live, state, cardW, active = !moving, actions = actions, fade = fade)
        }
    }
}

/**
 * A hero card's theme: DARK whatever the app's theme (white logos and white text over artwork need
 * a dark ground), and seeded from the card's OWN title, never the page's.
 *
 * Plain `LumoraTheme(dark = true)` followed the activity's palette, which is the title in the
 * middle: every card, the peeks and the one sliding in included, wore the CURRENT title's dark
 * ground, so a card arrived in the last title's colour and snapped to its own once the page caught
 * up (X-Men's lower half Tulsa King's brown for two frames, then teal; the peeks as brown slabs;
 * the owner, 2026-12-21: "the side hero card glitches a bit"). Each card now takes its own palette
 * from PaletteStore (cache only, never a fetch), so it arrives already right.
 *
 * A title's scheme is built OFF the main thread the first time (a few ms of HCT work, which on a
 * swipe would be a dropped frame): until it is ready the card keeps the page's dark scheme, then
 * cross-fades into its own on the theme's spring. A title with no palette yet (never shown, Living
 * art off) simply keeps the page's, as before.
 */
@Composable
private fun HeroCardTheme(item: HeroItem, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val living = remember(ctx) { com.fahadali.lumora.ui.lumen.LumoraPrefs.livingArt(ctx) }
    val seed = item.paletteKey
        ?.takeIf { living }
        ?.let { com.fahadali.lumora.ui.lumen.PaletteStore.cached(it) }
        ?.takeIf { it.source != com.fahadali.lumora.ui.lumen.ArtPalette.Source.SYSTEM }
        ?.let { Color(it.art.accent) }
    val key = remember(seed) { seed?.let { com.fahadali.lumora.ui.m3e.LumoraSchemes.keyFor(it, dark = true) } }
    val ready by produceState(key != null && com.fahadali.lumora.ui.m3e.LumoraSchemes.peek(key) != null, key) {
        if (key == null || value) return@produceState
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.fahadali.lumora.ui.m3e.LumoraSchemes.scheme(key)
        }
        value = true
    }
    LumoraTheme(seed = if (ready) seed else null, dark = true, content = content)
}

/** A new title's fade starts once every title on its way out is under this (a fade-through). */
private const val FADE_THROUGH_GATE = 0.1f

@Composable
private fun HeroCardContent(item: HeroItem, state: HeroShowcaseState, cardW: Dp, active: Boolean, actions: HeroShowcaseActions, fade: State<Float>) {
    val s = state.sizes
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val pad = heroPad(s)
    // The scrim keeps to this column on a wide card ([heroColumnMask]).
    val columnW = heroColumnDp(s, cardW.value).dp
    // The overlay hands its content the card's exact width: without wrapContentWidth the wide
    // card's start column was stretched to the whole card (round 3: the progress ran edge to edge
    // while the logo and buttons kept to the left third).
    Column(Modifier.fillMaxWidth().wrapContentWidth(Alignment.Start).width(columnW)) {
        // The lines are the card's own description (read once, with the card): not read again.
        // Their fade is on each draw (ModulateAlpha): they don't overlap one another (the logo's
        // crossfade over the name has layers of its own).
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = fade.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .padding(horizontal = pad)
                .clearAndSetSemantics { },
        ) {
            if (!s.compact) item.eyebrow?.let { eyebrow ->
                Text(
                    eyebrow.uppercase(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]),
                    style = type.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.12.em,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            HeroTitle(item, s, actions)
            val metaLine = heroMetaWithoutTitle(item.meta, item.title)
            if (metaLine != null || item.print != null || item.service != null) {
                // The meta line and the print chip on one row: the chip never pushes the line out
                // (the text gives way first, as it did when it stood alone).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = if (s.compact) 6.dp else 10.dp),
                ) {
                    item.service?.let {
                        ServiceMark(it, 20.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (metaLine != null) Text(
                        metaLine,
                        style = if (item.timeLine != null) type.titleSmall else type.bodyMedium,
                        fontWeight = if (item.timeLine != null) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (item.timeLine != null) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    item.print?.let { print ->
                        Spacer(Modifier.width(if (metaLine != null) 8.dp else 0.dp))
                        PrintChip(print)
                    }
                }
            }
            if (!s.compact) item.timeLine?.let { line ->
                Text(
                    line,
                    style = type.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            item.progress?.let { p ->
                Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(12.dp), contentAlignment = Alignment.CenterStart) {
                    LinearWavyProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = scheme.primary,
                        trackColor = scheme.onSurface.copy(alpha = 0.22f),
                        // Still: a moving wave would draw every frame on an idle Home.
                        waveSpeed = 0.dp,
                        wavelength = WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                    )
                }
            }
        }
        // The buttons' parts overlap (the pill and its label, Play's halo and the pill): their fade
        // is a layer of its own, with the side and bottom padding and room above inside it, so an
        // offscreen fade never cuts Play's halo.
        Column(
            Modifier
                .fillMaxWidth()
                .layerRoom(above = HeroPlayReach)
                .graphicsLayer { alpha = fade.value }
                .padding(top = HeroPlayReach, start = pad, end = pad, bottom = pad),
        ) {
            HeroButtons(item, s, active, actions)
            // The long-press menu, under the card and start-aligned: it never covers the art (a
            // moment may play there).
            HeroMenuAnchor(item, state)
        }
    }
}

/**
 * Lays its content out [above] higher than its own place, as tall again: the next modifier (a
 * layer) gets that room above its place, and the page's layout doesn't change.
 */
private fun Modifier.layerRoom(above: Dp): Modifier = layout { m, c ->
    val e = above.roundToPx()
    val p = m.measure(c.offset(vertical = e))
    layout(p.width, (p.height - e).coerceAtLeast(0)) { p.place(0, -e) }
}

/** The card's own M3 dropdown (rows only from [HeroShowcaseState.menu] with actions). */
@Composable
private fun HeroMenuAnchor(item: HeroItem, state: HeroShowcaseState) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(1.dp)) {
        val menu = state.menu
        DropdownMenu(
            // The page shows the long-press menu at the card's still spot (a StillMenu) and only
            // holds the turn through [HeroShowcaseState.menu] (no rows of its own): nothing here.
            expanded = menu?.key == item.key && menu.actions.isNotEmpty(),
            onDismissRequest = { state.menu = null },
            shape = MaterialTheme.shapes.large,
            containerColor = scheme.surfaceContainerHigh,
        ) {
            menu?.takeIf { it.key == item.key }?.actions?.forEach { (label, run) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { state.menu = null; run() })
            }
        }
    }
}

/**
 * The title's logo (bounded, start-aligned) or, when it has none, its name. While the logo is on its
 * way the name holds its place at full strength ([NAME_WAITING_ALPHA]), and the logo crossfades in over it
 * when it lands (round 1 critics: the slot stayed empty for seconds on a slow network, the card had
 * no title at all). A logo that fails leaves the name at full strength.
 */
@Composable
private fun HeroTitle(item: HeroItem, s: HeroSizes, actions: HeroShowcaseActions) {
    val logo = rememberLogoOf(item.logos) { url -> actions.onLogoShown(item, url) }
    val box = when {
        s.compact -> 44.dp
        s.wide -> 84.dp
        else -> 64.dp
    }
    val bmp = logo.bitmap
    // The logo's ink, without the transparent margin many logo files carry: a padded file sat
    // ~30dp in from the meta line and Play (The Big Bang Theory, Breaking Bad).
    val ink = rememberLogoInk(bmp)
    val logoUp = bmp != null && ink != null
    val motion = MaterialTheme.motionScheme
    // A logo already in memory is up on the first frame (no fade); one that arrives fades in.
    val logoAlpha = remember(item.key) { Animatable(if (logoUp) 1f else 0f) }
    LaunchedEffect(logoUp) { logoAlpha.animateTo(if (logoUp) 1f else 0f, motion.defaultEffectsSpec()) }
    // A State read in the layer (W5-HERO): the crossfade redraws; only its end recomposes.
    val nameAlpha = animateFloatAsState(
        when {
            logoUp -> 0f
            logo.failed -> 1f
            else -> NAME_WAITING_ALPHA
        },
        motion.defaultEffectsSpec(),
        label = "heroName",
    )
    val nameGone by remember { derivedStateOf { nameAlpha.value <= 0.01f } }
    // The slot is the logo's height only while a logo is up; the name alone is its own height, so it
    // sits right under the eyebrow (round 4 critics: a kept 64dp slot left ~45dp between "CONTINUE
    // WATCHING" and a logo-less name). The overlay is bottom-anchored: a logo that lands grows the
    // slot upward (the buttons never move), with the spatial spring. Not animateContentSize (round 1
    // critics, the Now card): it clips and pins its content to the top, so a landing logo wiped in
    // top-down and a frame caught "Breaking" with "Bad" sliced off. Here the slot's foot stays on the
    // meta line, nothing is clipped, and the logo is scaled to the height shown (below), so it is
    // whole at every frame of the grow and never reaches over the eyebrow.
    val scope = rememberCoroutineScope()
    val slot = remember { TitleSlot() }
    val spatial = motion.defaultSpatialSpec<Float>()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val p = measurable.measure(constraints)
            // First measure: up at its height at once (a logo already in memory doesn't grow in).
            val shown = slot.shown ?: Animatable(p.height.toFloat()).also {
                slot.shown = it
                slot.target = p.height
            }
            if (p.height != slot.target) {
                slot.target = p.height
                scope.launch { shown.animateTo(p.height.toFloat(), spatial) }
            }
            // A State read in layout: only the grow re-lays out, frame by frame; idle, nothing runs.
            val h = constraints.constrainHeight(shown.value.roundToInt().coerceAtLeast(0))
            layout(p.width, h) { p.place(0, h - p.height) }
        },
        contentAlignment = Alignment.BottomStart,
    ) {
        // The name: the title while there is no logo (waiting, failed or none), gone under the logo.
        if (!nameGone) {
            Text(
                item.title,
                style = when {
                    s.compact -> MaterialTheme.typography.headlineSmall
                    s.wide -> MaterialTheme.typography.displaySmall
                    else -> MaterialTheme.typography.headlineMedium
                },
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                // One line while a logo may still come (it fits under the logo's slot); two once it
                // is known there is none.
                maxLines = if (logo.failed) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer { alpha = nameAlpha.value }.clearAndSetSemantics { },
            )
        }
        if (bmp != null && ink != null) {
            Image(
                remember(bmp, ink) { BitmapPainter(bmp, ink.topLeft, ink.size) },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier
                    .fillMaxWidth(if (s.wide) 0.9f else 0.82f)
                    .height(box)
                    .graphicsLayer {
                        alpha = logoAlpha.value
                        // Fits the slot's shown height from its foot (start corner): while the slot
                        // grows from the name's line to the logo's box the logo grows with it, whole.
                        // Up (or never grown), the scale is 1.
                        val shown = slot.shown?.value ?: size.height
                        val k = if (size.height > 0f) (shown / size.height).coerceIn(0f, 1f) else 1f
                        scaleX = k
                        scaleY = k
                        transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 1f)
                    },
            )
        }
    }
}

/**
 * [HeroTitle]'s slot: the height it shows (px), sprung toward its content's. Plain fields: the
 * Animatable is made at the first measure (its value is the State layout and the logo's layer read).
 */
private class TitleSlot {
    var shown: Animatable<Float, AnimationVector1D>? = null
    var target = -1
}

/**
 * The name's strength while the logo is on its way: full (round 3 critics: at 55% the Now card's
 * "Breaking Bad" read as disabled next to a logo-less hero's full-strength name). The logo still
 * crossfades in over it when it lands.
 */
private const val NAME_WAITING_ALPHA = 1f

/**
 * The print chip beside the meta line: a cam-grade print is filled in the scheme's error container
 * so it reads as a warning at a glance; a real print (4K / HD) is a quiet outlined chip. Small
 * caps, never a glow (a chip is not art), and it holds its own width: the meta text gives way.
 */
@Composable
private fun PrintChip(print: HeroPrint) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val fill = if (print.cam) scheme.errorContainer else Color.Transparent
    val ink = if (print.cam) scheme.onErrorContainer else scheme.onSurface
    Box(
        Modifier
            .clip(PrintChipShape)
            .background(fill)
            .then(if (print.cam) Modifier else Modifier.border(1.dp, scheme.outlineVariant, PrintChipShape))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            print.label,
            style = type.labelSmall,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.06.em,
            color = ink,
            maxLines = 1,
        )
    }
}

private val PrintChipShape = RoundedCornerShape(6.dp)

/**
 * [meta] without a part that only repeats [title] (the logo or the name already says it above):
 * "S2 E3 · Breaking Bad" under the Breaking Bad logo is "S2 E3" (round 1 critics).
 */
internal fun heroMetaWithoutTitle(meta: String?, title: String): String? {
    if (meta == null) return null
    val name = title.trim()
    if (name.isEmpty()) return meta
    val parts = meta.split(" · ")
    val kept = parts.filterNot { it.trim().equals(name, ignoreCase = true) }
    return when {
        kept.size == parts.size -> meta
        kept.isEmpty() -> null
        else -> kept.joinToString(" · ")
    }
}

/** A logo's ink bounds, by bitmap (a logo seen again is not scanned again). */
private val logoInk = java.util.Collections.synchronizedMap(java.util.WeakHashMap<android.graphics.Bitmap, IntRect>())

/** Alpha at or under this counts as margin (anti-aliasing haze at a file's edge). */
private const val INK_ALPHA = 16

/**
 * [bmp]'s ink: the bounds of its non-transparent pixels, scanned once off the main thread (a
 * 1280 x 480 logo at most, ArtPrefetch.logoRequest). The whole bitmap when it can't be read (a
 * hardware bitmap) or has no ink. Null while the scan runs (the logo's place stays kept).
 */
@Composable
private fun rememberLogoInk(bmp: ImageBitmap?): IntRect? {
    val android = bmp?.asAndroidBitmap()
    var ink by remember(bmp) { mutableStateOf(android?.let { logoInk[it] }) }
    LaunchedEffect(bmp) {
        if (android == null || ink != null) return@LaunchedEffect
        ink = withContext(Dispatchers.Default) { inkBounds(android) }.also { logoInk[android] = it }
    }
    return ink
}

private fun inkBounds(b: android.graphics.Bitmap): IntRect {
    val w = b.width
    val h = b.height
    val whole = IntRect(0, 0, w, h)
    if (w <= 0 || h <= 0 || b.config == android.graphics.Bitmap.Config.HARDWARE || !b.hasAlpha()) return whole
    val px = IntArray(w * h)
    try {
        b.getPixels(px, 0, w, 0, 0, w, h)
    } catch (_: Throwable) {
        return whole
    }
    var l = w
    var t = h
    var r = -1
    var btm = -1
    for (y in 0 until h) {
        val row = y * w
        for (x in 0 until w) {
            if ((px[row + x] ushr 24) > INK_ALPHA) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                btm = y
            }
        }
    }
    if (r < 0) return whole
    return IntRect(l, t, r + 1, btm + 1)
}

/** The first of [urls] that loads (the addon's logo, then MetaHub's); none: [LogoState.failed]. */
@Composable
private fun rememberLogoOf(urls: List<String>, onShown: (String) -> Unit): LogoState {
    var at by remember(urls) { mutableIntStateOf(0) }
    val url = urls.getOrNull(at)
    val logo = rememberLogo(url)
    val more = at < urls.size - 1
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(url, logo.bitmap, logo.failed) {
        when {
            logo.bitmap != null && url != null -> shown(url)
            logo.failed && more -> at++
        }
    }
    return if (logo.failed && more) LogoState(null, false) else logo
}

/** Play / Resume / Episodes (filled), My List and Details (tonal icons). */
@Composable
private fun HeroButtons(item: HeroItem, s: HeroSizes, active: Boolean, actions: HeroShowcaseActions) {
    val h = when {
        s.compact -> 44.dp
        s.wide -> 56.dp
        else -> 52.dp
    }
    // A tap while the cards move (the overlay stepping back) does nothing.
    val on by rememberUpdatedState(active)
    val details = stringResource(R.string.lumora_now_details)
    val list = stringResource(if (item.listed == true) R.string.r1_home_remove_my_list else R.string.r1_home_add_my_list)
    // A title with no hue (grey / black-and-white art: silver roles) seeds a grey scheme, and a
    // light-grey primary read as a disabled button. Then the main action is the white ink pill
    // with a near-black label (docs/DESIGN_ONE_SYSTEM.md 2) and the icons white on white 16%.
    val scheme = MaterialTheme.colorScheme
    val silver = heroIsSilver(scheme.primary)
    val playColors = if (silver) ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = HeroInkOnWhite) else ButtonDefaults.buttonColors()
    val iconColors = if (silver) IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.White.copy(alpha = 0.16f), contentColor = Color.White)
    else IconButtonDefaults.filledTonalIconButtonColors()
    val toggleColors = if (silver) IconButtonDefaults.filledTonalIconToggleButtonColors(
        containerColor = Color.White.copy(alpha = 0.16f),
        contentColor = Color.White,
        checkedContainerColor = Color.White,
        checkedContentColor = HeroInkOnWhite,
    ) else IconButtonDefaults.filledTonalIconToggleButtonColors()
    ButtonGroup(
        overflowIndicator = { menu -> ButtonGroupDefaults.OverflowIndicator(menu) },
        modifier = Modifier
            // Material's group throws when its fixed buttons alone don't fit ("Cannot coerce value to an empty range"):
            // it is never measured narrower than they need, whatever the card is doing.
            .requiredWidthIn(min = h * 2 + HeroButtonsGap * 3 + HeroPlayMinWidth)
            // A button, not a toolbar: the group never runs wider than HeroButtonsMaxWidth (the
            // unfolded screen's card stretched Play to ~400dp). The cap comes BEFORE fillMaxWidth:
            // after it, the fixed width fillMaxWidth sets wins and the cap did nothing.
            .widthIn(max = HeroButtonsMaxWidth)
            .fillMaxWidth()
            .padding(top = if (s.compact) 10.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(HeroButtonsGap),
    ) {
        customItem(
            buttonGroupContent = {
                val src = remember { MutableInteractionSource() }
                val shapes = ButtonDefaults.shapesFor(h)
                // Symmetric padding at the glyph side's (the smaller) inset: the content is centred
                // whether the glyph stays or goes ([FittedPlayContent] decides in its own measure).
                val iconPad = ButtonDefaults.contentPaddingFor(h, hasStartIcon = true)
                val side = iconPad.calculateStartPadding(LayoutDirection.Ltr)
                Button(
                    onClick = { if (on) actions.onPlay(item) },
                    shapes = shapes,
                    colors = playColors,
                    contentPadding = PaddingValues(horizontal = side, vertical = iconPad.calculateTopPadding()),
                    interactionSource = src,
                    modifier = Modifier
                        .weight(1f)
                        .height(h)
                        .animateWidth(src)
                        .lumoraGlow(shapes.shape, src, rest = 0f, halo = HeroPlayReach, rim = false),
                ) {
                    FittedPlayContent(
                        if (item.playOpens) Icons.AutoMirrored.Rounded.List else Icons.Rounded.PlayArrow,
                        item.playLabel,
                        item.playSpoken,
                        h,
                    )
                }
            },
            menuContent = { m -> DropdownMenuItem(text = { Text(item.playLabel) }, onClick = { m.dismiss(); actions.onPlay(item) }) },
        )
        if (item.listed != null) customItem(
            buttonGroupContent = {
                val src = remember { MutableInteractionSource() }
                FilledTonalIconToggleButton(
                    checked = item.listed,
                    onCheckedChange = { if (on) actions.onList(item) },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    colors = toggleColors,
                    interactionSource = src,
                    modifier = Modifier.size(h).animateWidth(src),
                ) {
                    Icon(if (item.listed) LumoraIcons.inMyList else LumoraIcons.myList, contentDescription = list)
                }
            },
            menuContent = { m -> DropdownMenuItem(text = { Text(list) }, onClick = { m.dismiss(); actions.onList(item) }) },
        )
        customItem(
            buttonGroupContent = {
                val src = remember { MutableInteractionSource() }
                FilledTonalIconButton(
                    onClick = { if (on) actions.onOpen(item) },
                    shapes = IconButtonDefaults.shapes(),
                    colors = iconColors,
                    interactionSource = src,
                    modifier = Modifier.size(h).animateWidth(src),
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = details)
                }
            },
            menuContent = { m -> DropdownMenuItem(text = { Text(details) }, onClick = { m.dismiss(); actions.onOpen(item) }) },
        )
    }
}

private val HeroButtonsGap = 8.dp

/** Play is never thinner than this. */
private val HeroPlayMinWidth = 48.dp

/** The hero's button group at most this wide (Play takes what the icons leave). */
private val HeroButtonsMaxWidth = 360.dp

/** The label on the white pill (ArtPalette.NEAR_BLACK). */
private val HeroInkOnWhite = Color(0xFF0B0B0C)

/** A scheme colour with (next to) no hue: max - min channel under 10%. */
internal fun heroIsSilver(c: Color): Boolean = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 0.10f

/**
 * The main button's glyph and label, fitted to the width the button really has, in ONE measure
 * pass (no state stepping across frames): the whole label with the glyph; else only its first part
 * ("Resume" of "Resume · 23m left"); else without the glyph; else the type at 90%, then 80%
 * (ellipsised only as a last resort). Round 3 critics: the old step-down ran from onTextLayout
 * callbacks a frame at a time, and a first frame (or a group still settling its widths) showed
 * "Episod" cut mid-word beside the list glyph. Always read out whole ([spoken], else the label).
 */
@Composable
private fun FittedPlayContent(icon: ImageVector, label: String, spoken: String?, h: Dp) {
    val first = label.substringBefore('\u00b7').trim()
    val short = first.takeIf { it.isNotEmpty() && it != label.trim() }
    val base = ButtonDefaults.textStyleFor(h)
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val iconSize = ButtonDefaults.iconSizeFor(h)
    val spacing = ButtonDefaults.iconSpacingFor(h)
    BoxWithConstraints(
        Modifier.clearAndSetSemantics { contentDescription = spoken ?: label },
        contentAlignment = Alignment.Center,
    ) {
        val maxPx = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val glyphPx = with(LocalDensity.current) { (iconSize + spacing).roundToPx() }
        fun widthOf(text: String, scale: Float): Int {
            val style = if (scale == 1f) base else base.copy(fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
            return measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        }
        // The steps, most generous first: (text, glyph, type scale).
        val steps = buildList {
            add(Triple(label, true, 1f))
            short?.let { add(Triple(it, true, 1f)) }
            val word = short ?: label
            add(Triple(word, false, 1f))
            add(Triple(word, false, 0.9f))
            add(Triple(word, false, 0.8f))
        }
        val pick = steps.firstOrNull { (text, glyph, scale) ->
            widthOf(text, scale) + (if (glyph) glyphPx else 0) <= maxPx
        } ?: steps.last()
        val (text, glyph, scale) = pick
        val style = if (scale == 1f) base else base.copy(fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (glyph) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize))
                Spacer(Modifier.width(spacing))
            }
            Text(text, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The lit dash: the title's accent; a hueless title's is white, or on a light page the page's ink
 * (white on cream was no lit dash at all, 2026-12-22).
 */
internal fun heroDashInk(primary: Color, surface: Color, onSurface: Color): Color = when {
    !heroIsSilver(primary) -> primary
    surface.luminance() > 0.5f -> onSurface
    else -> Color.White
}

/**
 * The turn's dashes: the card in the middle a wide pill in the hero's accent (the Play pill's
 * colour), the rest dots.
 *
 * W5-HERO: ONE Canvas reading ONE Animatable, the focused place as a float index along the loop
 * ([HeroMotionRules.dashLit]): each dash's width and colour are lerped in draw, so a change redraws
 * the strip and nothing recomposes or lays out per frame (a Row of n boxes with two animate*AsState
 * each did both). The dash that comes on grows as the one going off shrinks: the strip's width
 * stays the same throughout.
 */
@Composable
private fun HeroDashes(n: Int, state: HeroShowcaseState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    // The same accent as the hero's main action: the title's primary, white for a hueless title
    // (the Play pill is the white ink pill then). The colour is the scheme's as it is NOW (only the
    // on-ness moves): animating the colour itself lagged on the previous title's hue (round 1
    // critics: a lemon dash under an orange hero).
    val accent = heroDashInk(scheme.primary, scheme.surface, scheme.onSurface)
    val off = scheme.onSurface.copy(alpha = 0.28f)
    val pos = remember { Animatable(state.focusedIndex.toFloat()) }
    LaunchedEffect(n) {
        // Latest: a new card while one moves goes on from where the light is now.
        snapshotFlow { state.focusedIndex }.collectLatest { to ->
            val from = pos.value.mod(n.toFloat())
            if (from != pos.value) pos.snapTo(from)
            val target = HeroMotionRules.dashTarget(from, to, n)
            if (target != from) pos.animateTo(target, spec)
        }
    }
    val width = DashOn + (DashOff + DashGap) * (n - 1)
    Canvas(modifier.size(width, DashOff).clearAndSetSemantics { }) {
        val h = size.height
        val corner = CornerRadius(h / 2f)
        val on = DashOn.toPx()
        val dot = DashOff.toPx()
        val gap = DashGap.toPx()
        val at = pos.value
        var total = gap * (n - 1)
        for (i in 0 until n) total += dot + (on - dot) * HeroMotionRules.dashLit(i, at, n)
        val rtl = layoutDirection == LayoutDirection.Rtl
        var x = (size.width - total) / 2f
        for (i in 0 until n) {
            val f = HeroMotionRules.dashLit(i, at, n)
            val w = dot + (on - dot) * f
            // Whole pixels, as a Row places its boxes (crisp ends).
            val l = (if (rtl) size.width - x - w else x).roundToInt().toFloat()
            val r = (if (rtl) size.width - x else x + w).roundToInt().toFloat()
            drawRoundRect(androidx.compose.ui.graphics.lerp(off, accent, f.coerceIn(0f, 1f)), Offset(l, 0f), Size(r - l, h), corner)
            x += w + gap
        }
    }
}

/** The dashes: the focused one this wide, the others dots this wide (and tall), this far apart. */
private val DashOn = 22.dp
private val DashOff = 6.dp
private val DashGap = 5.dp

/** The art and its outer light use the same bounds, including a mask wider than its item. */
private fun Rect.visibleIn(width: Float, height: Float): Rect =
    if (left >= 0f && top >= 0f && right <= width && bottom <= height) this else intersect(0f, 0f, width, height)

/**
 * A carousel card's mask: [rect] (the carousel's mask for the card, as it is now) with the card's
 * corners ([radiusPx], at most half the mask's shorter side: a narrow neighbour's mask is a pill, as
 * RoundedCornerShape clamps them), clipped to the card. An analytic round rect (Outline.Rounded:
 * the layer clips to it as a round rect, fast), never a Path (W5-HERO: a Path and an
 * Outline.Generic per frame of every swipe, clipped as a path). Equal by its rect, so a graphics
 * layer rebuilds its outline exactly when the mask moves.
 */
internal data class HeroMaskShape(val rect: Rect, val radiusPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val mask = rect.visibleIn(size.width, size.height)
        if (mask.isEmpty) return Outline.Rectangle(Rect.Zero)
        val radius = min(radiusPx, min(mask.width, mask.height) / 2f).coerceAtLeast(0f)
        return Outline.Rounded(RoundRect(mask.left, mask.top, mask.right, mask.bottom, CornerRadius(radius)))
    }
}

/** One card's mask shape, made again only when the mask's rect changes (nothing made at rest). */
private class HeroMaskShapes(
    private val info: CarouselItemDrawInfo,
    private val radiusPx: Float,
) : () -> HeroMaskShape {
    private var last: HeroMaskShape? = null

    override fun invoke(): HeroMaskShape {
        val rect = info.maskRect
        last?.let { if (it.rect == rect) return it }
        return HeroMaskShape(rect, radiusPx).also { last = it }
    }
}

/** The hero's motion rules, pure (HeroShowcaseRulesTest). */
internal object HeroMotionRules {
    /** The turn ends within a pixel of its card. */
    const val TURN_SETTLE_PX = 1f

    /**
     * The turn and a peek's tap (W5-HERO): the expressive DEFAULT spatial spring's damping and
     * stiffness ([motion], never a hand-tuned duration), settled at [TURN_SETTLE_PX]: about half a
     * second with a hair of overshoot. The slow spatial spring with Compose's 0.01 px threshold
     * moved for ~1.5 s, the last second sub-pixel: the cards looked still while the strip still
     * counted as scrolling (the overlay, the next turn and the page's colours waited for it).
     */
    fun turnSpec(motion: MotionScheme): AnimationSpec<Float> {
        val base = motion.defaultSpatialSpec<Float>()
        return if (base is SpringSpec<*>) spring(base.dampingRatio, base.stiffness, TURN_SETTLE_PX) else base
    }

    /** What the host may hear of the carousel this frame: its page at rest, nothing while it moves. */
    fun atRest(scrolling: Boolean, page: Int): Int? = if (scrolling) null else page

    /** Each page the carousel comes to rest on, once ([atRest] of each frame): onFocused's feed. */
    fun restingPages(frames: Flow<Int?>): Flow<Int> = frames.filterNotNull().distinctUntilChanged()

    /**
     * Each page that comes to the middle, live (half way through a swipe, moving or not): the
     * dashes', the overlay's and onMiddle's feed (the buttons' state is looked up while the overlay
     * is faded out, never after it is back).
     */
    fun middlePages(pages: Flow<Int>): Flow<Int> = pages.distinctUntilChanged()

    /** How lit dash [i] of [n] is (0..1) with the focus at [pos] (a float index; the strip loops). */
    fun dashLit(i: Int, pos: Float, n: Int): Float {
        if (n <= 0) return 0f
        val d = kotlin.math.abs(i - pos.mod(n.toFloat()))
        return (1f - min(d, n - d)).coerceIn(0f, 1f)
    }

    /** Where the focus goes from [from] to show dash [to] of [n]: the nearer way round the loop. */
    fun dashTarget(from: Float, to: Int, n: Int): Float {
        if (n <= 0) return to.toFloat()
        val delta = (to - from).mod(n.toFloat())
        return from + if (delta > n / 2f) delta - n else delta
    }
}
