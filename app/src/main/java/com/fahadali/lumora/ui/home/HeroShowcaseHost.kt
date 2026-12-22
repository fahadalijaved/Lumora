package com.fahadali.lumora.ui.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.fahadali.lumora.R
import com.fahadali.lumora.data.HeroExtra
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.PrintCheck
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.cine.CineSizes
import com.fahadali.lumora.ui.common.ArtPrefetch
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Navigator
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.common.ratingLabel
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.lumen.moments.Moments
import com.fahadali.lumora.ui.m3e.components.HeroCardRadius
import com.fahadali.lumora.ui.m3e.components.HeroItem
import com.fahadali.lumora.ui.m3e.components.HeroMenu
import com.fahadali.lumora.ui.m3e.components.HeroPrint
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseSizes
import com.fahadali.lumora.ui.m3e.components.HeroShowcaseState
import com.fahadali.lumora.ui.m3e.components.HeroSizes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The top of Home, Movies and Series: the M3E hero showcase ([HeroShowcase], a Compose centred hero
 * carousel) and the data work the old HeroCarousel did. The page's LazyColumn composes
 * [HeroShowcase] with [state] and [actions] as its first item (W2-HOME: no View host any more):
 *
 * - [submit]: the day's picks (by url: a refresh gives every row a new id). The title on show never
 *   vanishes from under the user ([HeroShowcaseRules.keepShown]); a new list stays on it, or moves
 *   on to the next of the old order that is still there, never back to the first.
 * - [setNow]: Home's first card, what you're watching (Continue watching, Tonight's pick). A new one
 *   takes the lead while the carousel still sits on its first card.
 * - Extras (the addon's backdrop, the year, its logo) for the card in the middle and its
 *   neighbours only; their logos are warmed into memory, the others' to the disk cache. Backdrops are
 *   never prefetched: a card fetches its own when it is composed (the middle and the two peeks).
 *   The card in the middle is heard once the cards are at rest, and an extra that arrives while
 *   they move waits for the rest (HeroShowcaseActions.onScrollStopped): no new list of cards
 *   mid-slide (W5-HERO).
 * - The card in the middle at rest ([focusedKey]) leads the page's colours: Home calls
 *   [currentArt] (HomeLumenRules), and hears [onPalette] once a card's palette is extracted from
 *   the picture now on screen (PaletteStore, Coil's cache only, once per title).
 * - Its buttons' state follows the card in the middle LIVE ([current], half way through a swipe or
 *   a turn): Home's lookup (My List, the resume point) lands while the overlay is faded out, so the
 *   overlay never fades in with Play and "+" and then turns into Resume and the tick (W5-HERO
 *   review). A lookup that lands mid-slide changes that card's buttons only ([showActions]): the
 *   extras still wait for the rest.
 * - The turn runs only while it may ([HeroShowcaseState.autoAdvance]): started by the page, at
 *   least a third of it on screen ([onScreen]), the page resumed ([resumed]), not [covered],
 *   animations on.
 * - [artBox]: an empty FrameLayout the page lays over the card in the middle's top 16:9 (an
 *   AndroidView), where a moment plays (Moments.playInCard): nothing of ours is drawn over the video.
 *
 * Holds no state the page doesn't give it again: after a fold or a restore it is submitted afresh,
 * with [startOnUrl] the card that was in the middle.
 */
class HeroShowcaseHost(
    context: Context,
    private val scope: CoroutineScope,
    private val loadExtra: suspend (ChannelEntity) -> HeroExtra?,
    /**
     * What print the title can be watched in (PlaylistRepository.heroPrint): a sources search, so
     * only the card in the middle and its neighbours are asked, once per title. Null: no prints.
     */
    private val loadPrint: (suspend (ChannelEntity) -> PrintCheck.Print?)? = null,
) {
    /** The cards' taps: a pick by its row, the Now card by itself (the page knows what it is). */
    interface Listener {
        fun onOpen(ch: ChannelEntity)
        fun onPrimary(ch: ChannelEntity)
        fun onList(ch: ChannelEntity)
        fun onLongPress(ch: ChannelEntity)
        fun onNowOpen()
        fun onNowPlay()
        fun onNowList()
        fun onNowLongPress()
    }

    var listener: Listener? = null

    /** The card in the middle changed: the page follows it. */
    var onFocus: (() -> Unit)? = null

    /** A card's palette arrived (its key): the page follows it if it is the card in the middle. */
    var onPalette: ((String) -> Unit)? = null

    /** The list of cards came or went (empty / not): the page lays itself out again. */
    var onItemsChanged: (() -> Unit)? = null

    /** Living art (Settings › Appearance): the cards' palettes are extracted only when it is on. */
    var livingArt: Boolean = true

    private val ctx = context
    private val d = ctx.resources.displayMetrics.density
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** The page's own width (DeskMetrics) and the window's height, read once: a fold recreates the page. */
    val sizes: HeroSizes = run {
        val windowHDp = ctx.resources.configuration.screenHeightDp.takeIf { it > 0 }?.toFloat()
            ?: (ctx.resources.displayMetrics.heightPixels / d)
        val screenHDp = if (windowHDp < CineSizes.SHORT_WINDOW_DP) windowHDp else ctx.resources.displayMetrics.heightPixels / d
        HeroShowcaseSizes.of(DeskMetrics.widthDp(ctx), screenHDp, NAV_GUESS_DP)
    }

    /** What [HeroShowcase] draws. */
    val state = HeroShowcaseState(sizes)

    /** Where a moment plays: over the card in the middle's top 16:9, rounded like the card. */
    val artBox: FrameLayout = FrameLayout(ctx)

    /** The art box's size (px): the card's width, its top 16:9 (never taller than the card). */
    val artBoxWidthPx: Int = (sizes.cardWidthDp * d).roundToInt()
    val artBoxHeightPx: Int = min(artBoxWidthPx * 9 / 16, (sizes.cardHeightDp * d).roundToInt())

    /**
     * The card in the middle's width as the carousel laid it out (px), else the sizes' guess: the
     * keylines can make it narrower than [HeroSizes.cardWidthDp] (unfolded), and the art box and the
     * menu's still spot must sit on the card, not hang over the gap and the peek.
     */
    val cardWidthPx: Int get() = state.cardWidthPx.takeIf { it > 0 }
        // The sizes refitted to the showcase's real width (unfolded, the window's width counts the
        // nav rail, so the first guess was ~100dp too wide: round 4 critics).
        ?: (state.sizes.cardWidthDp * d).roundToInt()

    /** The art box's height for the card's real width (its top 16:9, never taller than the card). */
    val cardArtHeightPx: Int get() = min(cardWidthPx * 9 / 16, (sizes.cardHeightDp * d).roundToInt())

    // ── What it shows ──

    /** The picks as shown (with a kept title, [HeroShowcaseRules.keepShown]). */
    private var picks: List<ChannelEntity> = emptyList()
    private var now: HeroItem? = null
    private var nowUrl: String? = null
    /** setNow has been called once: a restored Now key that isn't there any more is let go. */
    private var nowDecided = false
    private val extras = HashMap<String, HeroExtra>()
    private val requested = HashSet<String>()

    /** The print each title was found to have (a miss is kept as null), and the ones already asked. */
    private val prints = HashMap<String, PrintCheck.Print?>()
    private val printsAsked = HashSet<String>()
    /** The backdrop / logo each title settled on: a later answer (the addon's own) doesn't swap it. */
    private val backdropShown = HashMap<String, String>()
    private val logoShown = HashMap<String, String>()
    /** The buttons' state per pick url, once looked up (Play / Resume, My List, how far in). */
    private val acts = HashMap<String, Acts>()
    private var rankLabels: Map<String, String> = emptyMap()
    private val paletteAsked = HashSet<String>()

    private data class Acts(val label: String, val spoken: String?, val play: Boolean, val listed: Boolean?, val progress: Float?)

    /**
     * The card in the middle at rest, by key (a pick's url, or the Now card's [NOW_PREFIX] key):
     * the page's colours, the extras, the logos' warm-up, the long-press menu.
     */
    val focusedKey = MutableStateFlow<String?>(null)

    /**
     * The pick in the middle, LIVE (half way through a swipe or a turn; null: the Now card, or
     * nothing): Home follows its buttons' state, looked up while the overlay is faded out.
     */
    val current = MutableStateFlow<ChannelEntity?>(null)

    /**
     * The card in the middle as the carousel shows it now (live, like [current]; [focusedKey] waits
     * for the rest): the title on show that a new list keeps and starts on.
     */
    private var middleKey: String? = null

    /** Go to this card (by key) when the list that has it arrives (a fold, a restore). */
    var startOnUrl: String? = null

    /** The card in the middle's key (kept across a fold / restore). */
    val shownItemUrl: String? get() = focusedKey.value

    /** Nothing to show up top. */
    val isEmpty: Boolean get() = state.items.isEmpty()

    /** The status bar's height above the wordmark (px). */
    var topInset: Int = 0
        set(value) {
            if (field == value) return
            field = value
            state.topInsetPx = value
        }

    /** Tonight's line beside the wordmark ("You have 1h 40m"); null: none. */
    var tonightLine: String?
        get() = state.tonightLine
        set(value) {
            if (state.tonightLine != value) state.tonightLine = value
        }

    /** The showcase's height (px) as laid out: the status bar, the chip line, the card and its dashes. */
    val heightPx: Int get() = if (isEmpty) 0 else topInset + ((sizes.headerDp + sizes.cardHeightDp + sizes.footerDp) * d).roundToInt()

    /** The card's top inside the showcase (px): under the status bar and the chip line. */
    val cardTopPx: Int get() = topInset + (sizes.headerDp * d).roundToInt()

    /** The card's height (px). */
    val cardHeightPx: Int get() = (sizes.cardHeightDp * d).roundToInt()

    init {
        artBox.apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
            val radius = HeroCardRadius.value * d
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    if (v.width > 0 && v.height > 0) outline.setRoundRect(0, 0, v.width, v.height, radius)
                }
            }
            clipToOutline = true
        }
    }

    // ── The cards' taps ──

    /** The showcase's taps and focus, for [HeroShowcase]. */
    val actions: com.fahadali.lumora.ui.m3e.components.HeroShowcaseActions = object : com.fahadali.lumora.ui.m3e.components.HeroShowcaseActions {
        override fun onOpen(item: HeroItem) {
            anchorView?.let { Navigator.from(it) }
            if (item.key == now?.key) listener?.onNowOpen() else pickOf(item)?.let { listener?.onOpen(it) }
        }

        override fun onPlay(item: HeroItem) {
            anchorView?.let { Motion.confirm(it); Navigator.from(it) }
            if (item.key == now?.key) listener?.onNowPlay() else pickOf(item)?.let { listener?.onPrimary(it) }
        }

        override fun onList(item: HeroItem) {
            anchorView?.let { Motion.confirm(it) }
            if (item.key == now?.key) listener?.onNowList() else pickOf(item)?.let { listener?.onList(it) }
        }

        override fun onLongPress(item: HeroItem) {
            if (item.key == now?.key) listener?.onNowLongPress() else pickOf(item)?.let { listener?.onLongPress(it) }
        }

        override fun onFocused(item: HeroItem) = focus(item)

        override fun onMiddle(item: HeroItem) = follow(item.key)

        override fun onArtShown(item: HeroItem, backdrop: String?) {
            if (backdrop != null) backdropShown[item.key] = backdrop
            notePalette(item, backdrop)
        }

        override fun onLogoShown(item: HeroItem, url: String) {
            logoShown[item.key] = url
        }

        override fun onScrollStarted() {
            moving = true
            Moments.stopMoment()
        }

        override fun onScrollStopped() {
            moving = false
            if (extrasPending) main.post { applyExtras() }
        }
    }

    /** The cards are moving (a swipe, the turn): extras that arrive wait for the rest. */
    private var moving = false

    /** Extras arrived that the cards don't show yet: one rebuild for them all, at rest. */
    private var extrasPending = false

    private fun applyExtras() {
        if (!extrasPending || moving) return
        rebuild()
    }

    private fun pickOf(item: HeroItem): ChannelEntity? = picks.firstOrNull { it.url == item.key }

    // ── The lists ──

    fun submit(incoming: List<ChannelEntity>) {
        picks = HeroShowcaseRules.keepShown(picks, shownKey, incoming)
        // The same titles under new ids: the buttons act on the row as it is now.
        current.value = picks.firstOrNull { it.url == shownKey }
        rebuild()
    }

    /** The card on show: the one in the middle as the carousel shows it now (else at rest). */
    private val shownKey: String? get() = middleKey ?: focusedKey.value

    /** Home's first card ([item], about the title [url]; null: none). A pick of the same title steps aside. */
    fun setNow(item: HeroItem?, url: String?) {
        nowDecided = true
        if (item == now && url == nowUrl) {
            // A restored Now key that never came back is let go.
            if (startOnUrl?.startsWith(NOW_PREFIX) == true && state.items.none { it.key == startOnUrl }) startOnUrl = null
            return
        }
        now = item
        nowUrl = url
        rebuild()
    }

    /**
     * The buttons for the pick [url], once looked up: the main button's [label] ([play] false: it
     * opens the page, "Episodes"), whether it is in My List ([listed]; null: unchanged), what the
     * label reads out ([spoken]) and how far in it is ([progress]). [keepLabel]: only My List.
     *
     * Only that card changes (the other cards keep their very items): the lookup follows the card
     * in the middle live ([current]), so it usually lands mid-slide, and a whole [rebuild] there
     * would bring in the extras that wait for the rest (a backdrop changing under the finger).
     */
    fun showActions(
        url: String,
        label: String?,
        play: Boolean,
        listed: Boolean?,
        keepLabel: Boolean = false,
        spoken: String? = null,
        progress: Float? = null,
    ) {
        val ch = picks.firstOrNull { it.url == url } ?: return
        val was = acts[url]
        val next = if (keepLabel || label == null) {
            (was ?: defaultActs(ch)).copy(listed = listed ?: was?.listed)
        } else Acts(label, spoken, play, listed ?: was?.listed, progress)
        if (next == was) return
        acts[url] = next
        // Not in the list (a pick of the Now card's title steps aside): kept for the next rebuild.
        val list = state.items
        val patched = HeroShowcaseRules.replace(list, url) { it.withActs(ch, next) }
        if (patched !== list) state.items = patched
    }

    /** "#3 in Movies" by title url (P2): the cards' eyebrow. */
    fun setRanks(labels: Map<String, String>) {
        if (labels == rankLabels) return
        rankLabels = labels
        rebuild()
    }

    /** The long-press menu for the card [key] (an M3 dropdown under it); empty: none. */
    fun showMenu(key: String, actions: List<Pair<String, () -> Unit>>) {
        state.menu = if (actions.isEmpty()) null else HeroMenu(key, actions)
    }

    private fun defaultActs(ch: ChannelEntity): Acts {
        val series = ch.kind == Kind.SERIES
        return Acts(ctx.getString(if (series) R.string.episodes else R.string.play), null, !series, false, null)
    }

    private fun rebuild() {
        // Every extra known so far goes into this list.
        extrasPending = false
        val before = state.items
        val wasEmpty = before.isEmpty()
        val list = ArrayList<HeroItem>(picks.size + 1)
        now?.let { list += it }
        val nu = nowUrl
        for (ch in picks) if (now == null || nu == null || !HomeLumenRules.sameTitle(ch.url, nu)) list += pickItem(ch)
        val keysChanged = list.map { it.key } != before.map { it.key }
        state.items = list
        if (keysChanged && list.isNotEmpty()) {
            val key = anchorFor(before, list)
            state.anchor(key)
            // The overlay shows this card from the first frame (a new list, a fold, a restore).
            state.focusedKey = key
            state.focusedIndex = list.indexOfFirst { it.key == key }.coerceAtLeast(0)
            // The buttons follow the card the list starts on, even when the card at rest stays the
            // same: the carousel hears no new middle when the anchored card sits at the old index
            // (the card in the middle went, another took its place), so [current] would keep the gone one.
            follow(key)
            if (focusedKey.value != key) {
                list.firstOrNull { it.key == key }?.let { focus(it) }
            }
            warmLogos(list, list.indexOfFirst { it.key == key }.coerceAtLeast(0))
        }
        if (list.isEmpty()) {
            focusedKey.value = null
            middleKey = null
            current.value = null
        }
        if (wasEmpty != list.isEmpty()) onItemsChanged?.invoke()
    }

    /**
     * Where a new list starts: the restored card; the first card while the carousel still sat on the
     * first one (a Now card that just arrived leads); the card in the middle (as shown now: a list
     * that lands mid-slide never pulls the carousel back to the card it left); the next of the old
     * order that is still there; else the first.
     */
    private fun anchorFor(before: List<HeroItem>, list: List<HeroItem>): String {
        startOnUrl?.let { k ->
            if (list.any { it.key == k }) {
                startOnUrl = null
                return k
            }
            // A Now card comes after the picks: its key waits for setNow.
            if (!k.startsWith(NOW_PREFIX) || nowDecided) startOnUrl = null
        }
        return HeroShowcaseRules.anchor(before.map { it.key }, list.map { it.key }, shownKey)
    }

    private fun pickItem(ch: ChannelEntity): HeroItem {
        val extra = extras[ch.url]
        val a = acts[ch.url] ?: defaultActs(ch)
        val (meta, spoken) = metaFor(ch, extra)
        return HeroItem(
            key = ch.url,
            title = Titles.clean(ch.name),
            eyebrow = rankLabels[ch.url],
            meta = meta,
            metaSpoken = spoken,
            backdrop = backdropShown[ch.url] ?: extra?.backdrop ?: TitleArt.backdrop(ch.url),
            poster = ch.logo,
            logos = logoShown[ch.url]?.let { listOf(it) }
                ?: listOfNotNull(TitleArt.logo(ch.url, extra?.logo), TitleArt.logo(ch.url)).distinct(),
            paletteKey = PaletteStore.keyFor(ch.url),
            print = prints[ch.url]?.let { HeroPrint(it.label, it.cam) },
            service = com.fahadali.lumora.data.stremio.StreamingServices.codeOf(ch.groupTitle),
            playLabel = a.label,
        ).withActs(ch, a)
    }

    /** [ch]'s card with the buttons [a] (a whole card, or only its buttons: [showActions]). */
    private fun HeroItem.withActs(ch: ChannelEntity, a: Acts): HeroItem = copy(
        playLabel = a.label,
        playSpoken = a.spoken,
        playOpens = !a.play,
        // A row with no id of its own can't be in My List.
        listed = if (ch.id > 0) a.listed ?: false else null,
        progress = a.progress,
    )

    /**
     * The meta line (docs/DESIGN_ONE_SYSTEM.md 2), plain text joined by " · ": Series / Movie, the
     * year, the rating ("★ 8.1"); read out "Movie, Released 2025, Rated 8.1".
     */
    private fun metaFor(ch: ChannelEntity, extra: HeroExtra?): Pair<String, String> {
        val shown = ArrayList<String>(3)
        val spoken = ArrayList<String>(3)
        val kind = ctx.getString(if (ch.kind == Kind.SERIES) R.string.series_label else R.string.movie_label)
        shown += kind
        spoken += kind
        (extra?.year?.trim()?.takeIf { it.isNotEmpty() } ?: Titles.year(ch.name))?.let { year ->
            shown += year
            spoken += ctx.getString(R.string.cine_hero_released, year)
        }
        ratingLabel(ch.rating)?.removePrefix("★")?.trim()?.takeIf { it.isNotEmpty() }?.let { score ->
            shown += "★ $score"
            spoken += ctx.getString(R.string.cine_hero_rated, score)
        }
        return shown.joinToString(" · ") to spoken.joinToString(", ")
    }

    // ── The card in the middle ──

    /**
     * The card in the middle as the carousel shows it now (live, half way through a swipe or a
     * turn): only its buttons' state follows it here ([current]); the rest waits for [focus].
     */
    private fun follow(key: String) {
        middleKey = key
        val ch = picks.firstOrNull { it.url == key }
        if (current.value != ch) current.value = ch
    }

    private fun focus(item: HeroItem) {
        if (focusedKey.value == item.key) return
        focusedKey.value = item.key
        // At rest the live middle is this card too (a new list's first card: at once).
        follow(item.key)
        state.menu = null
        val list = state.items
        val at = list.indexOfFirst { it.key == item.key }
        if (at >= 0) {
            // Its extras and its neighbours' (their art is composed beside it).
            for (i in HeroShowcaseRules.nearby(list.size, at)) list[i].let { near ->
                picks.firstOrNull { it.url == near.key }?.let { ch ->
                    requestExtra(ch)
                    // The card in the middle's print is searched for first; its neighbours' follow
                    // after a longer wait, so their chip is already there when they are swiped to.
                    requestPrint(ch, focused = ch.url == item.key)
                }
            }
            warmLogos(list, at)
        }
        onFocus?.invoke()
    }

    private fun requestExtra(ch: ChannelEntity) {
        if (ch.url in extras || !requested.add(ch.url)) return
        scope.launch {
            val extra = try {
                loadExtra(ch)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            extras[ch.url] = extra
            if (picks.none { it.url == ch.url }) return@launch
            // Cached extras come back at once: applied on the next frame, and never while the cards
            // move (a new list mid-slide recomposed every card on screen and could change a backdrop
            // under the finger): then at rest (onScrollStopped).
            extrasPending = true
            main.post { applyExtras() }
        }
    }

    /**
     * The card in the middle's print, once per title. It arrives like an extra (at rest, one
     * rebuild), and a title whose sources say nothing is remembered as "none" so it is asked once.
     */
    private fun requestPrint(ch: ChannelEntity, focused: Boolean) {
        val load = loadPrint ?: return
        if (ch.url in prints || !printsAsked.add(ch.url)) return
        scope.launch {
            // A card only flicked past is never searched: the wait is dropped if it has moved on.
            kotlinx.coroutines.delay(if (focused) PRINT_WAIT_MS else PRINT_NEAR_WAIT_MS)
            val gone = if (focused) focusedKey.value != ch.url else picks.none { it.url == ch.url }
            if (gone) {
                printsAsked -= ch.url
                return@launch
            }
            com.fahadali.lumora.data.PerfLog.log("print asking " + ch.name)
            val print = try {
                load(ch)
            } catch (e: CancellationException) {
                // Asked again next time: a cancelled search found nothing, it only stopped.
                printsAsked -= ch.url
                throw e
            } catch (_: Exception) {
                null
            }
            // No answer is not an answer: the card asks again when it comes round (a real "no
            // print" is remembered by the repository, so that re-ask costs nothing).
            if (print == null) {
                printsAsked -= ch.url
                return@launch
            }
            prints[ch.url] = print
            if (picks.none { it.url == ch.url }) return@launch
            extrasPending = true
            main.post { applyExtras() }
        }
    }

    /**
     * Title LOGOS ahead of their turn, never backdrops (CLAUDE.md: a backdrop is ~200 KB): the card
     * in the middle's and its neighbours' into memory, urgently; the others' to the disk cache only.
     */
    private fun warmLogos(list: List<HeroItem>, at: Int) {
        val near = HeroShowcaseRules.nearby(list.size, at)
        list.forEachIndexed { i, item ->
            if (i in near) ArtPrefetch.logo(ctx, item.logos.firstOrNull(), urgent = true)
            else if (item.key.startsWith("stremio:")) ArtPrefetch.cardLogo(ctx, item.key)
        }
    }

    /** The logos the curtain may wait for (the card in the middle and its neighbours'). */
    val logoUrls: List<String>
        get() {
            val list = state.items
            val at = list.indexOfFirst { it.key == focusedKey.value }.coerceAtLeast(0)
            return HeroShowcaseRules.nearby(list.size, at).mapNotNull { list.getOrNull(it)?.logos?.firstOrNull() }
        }

    /** The card in the middle as the field and the palette read it (its key, backdrop, poster). */
    internal fun currentArt(): HomeLumenRules.Art? {
        val list = state.items
        val item = list.firstOrNull { it.key == focusedKey.value } ?: list.firstOrNull() ?: return null
        val key = item.paletteKey ?: return null
        return HomeLumenRules.Art(key, backdropShown[item.key] ?: item.backdrop, item.poster)
    }

    /** The palette of the card in the middle, when known (Living art on). */
    fun currentPalette(): ArtPalette? {
        if (!livingArt) return null
        return currentArt()?.let { PaletteStore.cached(it.key) }
    }

    /**
     * [item]'s picture is on screen: its palette, from Coil's cache only, once per title (B.2);
     * already known: at once. Off the image's own callback.
     */
    private fun notePalette(item: HeroItem, backdrop: String?) {
        if (!livingArt) return
        val key = item.paletteKey ?: return
        if (PaletteStore.cached(key) != null) {
            main.post { onPalette?.invoke(item.key) }
            return
        }
        if (!paletteAsked.add(key)) return
        scope.launch {
            val p = try {
                PaletteStore.of(ctx, key, backdrop, item.poster)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // Not cached after all: asked again the next time its picture loads.
            if (p == null) {
                paletteAsked.remove(key)
                return@launch
            }
            main.post { onPalette?.invoke(item.key) }
        }
    }

    // ── The page around it ──

    /** The page's view (haptics, the open-from-here zoom); set by the page while it is shown. */
    var anchorView: View? = null

    /**
     * The long-press menu for the card [key] is open on the page (a StillMenu at the card's still
     * spot): the turn holds while it is ([HeroShowcaseState.menu] with no rows of its own).
     */
    fun holdForMenu(key: String?) {
        state.menu = key?.let { HeroMenu(it, emptyList()) }
    }

    /**
     * Scrolled up under the top bar: the showcase fades out as its card's bottom (where the buttons
     * are) comes up to [bandBottomPx], the end of the strip's protection (window px), and is gone
     * once it reaches it. [topInWindowPx]: the showcase's top in the window now. The page applies the
     * answer as a graphicsLayer alpha (no relayout).
     */
    fun fadeUnder(bandBottomPx: Int, topInWindowPx: Int): Float {
        if (isEmpty || bandBottomPx <= 0) return 1f
        val cardBottom = topInWindowPx + cardTopPx + cardHeightPx
        return ((cardBottom - bandBottomPx) / (FADE_RAMP_DP * d)).coerceIn(0f, 1f)
    }

    // ── The turn ──

    private var wanted = false

    /** Something covers the page (an overlay, a sheet, the player's curtain): the turn holds. */
    var covered: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            sync()
        }

    /** The page is RESUMED (a page on top isn't): the page tells it. */
    var resumed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            sync()
        }

    /** At least a third of the showcase is on screen and the page is shown (the page's scroll says). */
    var onScreen: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            sync()
        }

    fun start() {
        wanted = true
        sync()
    }

    fun stop() {
        wanted = false
        sync()
    }

    /**
     * The turn may run: wanted, not covered, on screen (a third of it, the page shown), the page
     * resumed, and animations on (with "Remove animations" nothing moves by itself).
     */
    private fun sync() {
        val run = wanted && !covered && onScreen && resumed && ValueAnimator.areAnimatorsEnabled() &&
            com.fahadali.lumora.ui.lumen.LumoraPrefs.breathing(ctx)
        if (state.autoAdvance != run) state.autoAdvance = run
    }

    /** The page's view is going: nothing may call back into it. */
    fun release() {
        stop()
        main.removeCallbacksAndMessages(null)
        listener = null
        onFocus = null
        onPalette = null
        onItemsChanged = null
        anchorView = null
        (artBox.parent as? ViewGroup)?.removeView(artBox)
    }

    companion object {
        /** The Now card's key prefix (its key is "now:" + the title's url). */
        const val NOW_PREFIX = "now:"

        /** How far above the top bar's band the showcase fades out ([fadeUnder]). */
        const val FADE_RAMP_DP = 72f

        /** The gesture bar's height before the insets are known. */
        const val NAV_GUESS_DP = 16f

        /** How long a card must stay in the middle before its print is searched for. */
        private const val PRINT_WAIT_MS = 900L

        /** A neighbour's print comes after the middle card's, so the middle one is never held up. */
        private const val PRINT_NEAR_WAIT_MS = 2_600L
    }
}

/** The showcase's list rules, pure (HeroShowcaseRulesTest). */
internal object HeroShowcaseRules {

    /**
     * The pick on show ([shownUrl]) never vanishes from under the user: one the new picks drop while
     * it is on show (just started from here, so now in Continue watching) stays in its place until
     * the carousel has moved on. Only within one profile (another profile's list replaces it all).
     */
    fun keepShown(old: List<ChannelEntity>, shownUrl: String?, incoming: List<ChannelEntity>): List<ChannelEntity> {
        val shown = old.firstOrNull { it.url == shownUrl } ?: return incoming
        if (incoming.isEmpty() || incoming.any { it.url == shown.url }) return incoming
        if (incoming[0].playlistId != shown.playlistId) return incoming
        val at = old.indexOf(shown).coerceIn(0, incoming.size)
        return incoming.toMutableList().apply { add(at, shown) }
    }

    /**
     * Where a new list ([now], keys) starts after [before] with [focused] in the middle: the first
     * card while the carousel sat on the old first one (or there was nothing); the focused card when
     * it is still there; else the next of the old order that is; else the first.
     */
    fun anchor(before: List<String>, now: List<String>, focused: String?): String {
        if (now.isEmpty()) return ""
        if (before.isEmpty() || focused == null || focused == before.first()) return now.first()
        if (focused in now) return focused
        val at = before.indexOf(focused).coerceAtLeast(0)
        for (step in before.indices) {
            val k = before[(at + step) % before.size]
            if (k in now) return k
        }
        return now.first()
    }

    /** Item [at] of [n] and its neighbours (the strip loops). */
    fun nearby(n: Int, at: Int): List<Int> =
        if (n <= 0) emptyList() else listOf(at, at + 1, at - 1).map { it.mod(n) }.distinct()

    /**
     * [items] with the card [key] changed by [change], every other card the very same item (they
     * skip their recomposition, even mid-slide). [items] itself when there is no such card or it
     * comes out equal: nothing to show again.
     */
    fun replace(items: List<HeroItem>, key: String, change: (HeroItem) -> HeroItem): List<HeroItem> {
        val at = items.indexOfFirst { it.key == key }
        if (at < 0) return items
        val next = change(items[at])
        if (next == items[at]) return items
        return items.toMutableList().also { it[at] = next }
    }
}
