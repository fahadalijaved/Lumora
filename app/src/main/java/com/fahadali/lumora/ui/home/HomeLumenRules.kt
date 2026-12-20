package com.fahadali.lumora.ui.home

/**
 * Lumora on Home (docs/DESIGN_IDENTITY.md "As built" D.5, F.8, G.4): which title (or mood) paints
 * the page, what the cover remote shows and in which order, and where its Now card comes from.
 * Pure Kotlin (no Android): unit-tested in HomeLumenRulesTest. HomeFragment does the drawing.
 *
 * What the palette follows (D.5):
 *  1. a mood the user picked, until a card settles AFTER the pick, or the mood is cleared (G.4);
 *  2. while the hero is at least [HERO_SHARE] on screen, its title (the remote has no hero: its
 *     Now card is passed with a share of 0, so it is where the page starts and any settled row
 *     takes over from it);
 *  3. else the settled card of the last row scrolled sideways ([SETTLE_MS] after it stopped, the
 *     first card fully inside the row's start inset: [settledIndex]);
 *  4. else whatever was followed last.
 *
 * The bold pass ("As built" O.4): a vertical scroll that comes to rest ([SETTLE_MS] after IDLE)
 * with the hero under [HERO_SHARE] also settles a card: the FOCUSED row's ([focusedRow]: the first
 * row whose cards are whole on screen under the top band) first card inside its start inset. So the
 * page cross-fades to the row you stopped on; while the scroll moves nothing changes (no flicker),
 * and a mood pick is kept until a row is scrolled sideways.
 */
internal object HomeLumenRules {

    /** The hero leads while at least this much of it is on screen. */
    const val HERO_SHARE = 0.4f

    /** A row scrolled sideways has settled this long after SCROLL_STATE_IDLE. */
    const val SETTLE_MS = 350L

    /** A card counts as inside the start inset with this much slack (px): rounding, a 1px nudge. */
    const val INSET_SLACK_PX = 2

    /** A title's art, as the palette store and the field read it: its key, backdrop and poster. */
    data class Art(val key: String, val backdrop: String?, val poster: String?)

    /** A card that settled at [at] (uptime ms). */
    data class Settled(val art: Art, val at: Long)

    /** A mood the user picked at [at] (uptime ms). [key] is the mood's key ("tense"). */
    data class MoodPick(val key: String, val at: Long)

    /** What paints the page. [key] tells two targets apart (the palette store's key, or "mood:<key>"). */
    sealed interface Target {
        val key: String

        data class Hero(val art: Art) : Target {
            override val key: String get() = art.key
        }

        data class Card(val art: Art) : Target {
            override val key: String get() = art.key
        }

        data class Mood(val moodKey: String) : Target {
            override val key: String get() = "mood:$moodKey"
        }

        /** Nothing to follow yet (no hero, no card, no mood): the system palette. */
        object None : Target {
            override val key: String get() = ""
        }
    }

    /**
     * What the page follows now. [heroShare]: how much of the hero (or the remote's Now card) is on
     * screen, 0..1; [hero]: its title's art (null: no hero, or nothing on it yet); [settled]: the
     * last row's settled card; [mood]: the user's mood pick; [last]: what was followed until now.
     */
    fun followTarget(heroShare: Float, hero: Art?, settled: Settled?, mood: MoodPick?, last: Target?): Target {
        if (mood != null && (settled == null || settled.at < mood.at)) return Target.Mood(mood.key)
        if (hero != null && heroShare >= HERO_SHARE) return Target.Hero(hero)
        if (settled != null) return Target.Card(settled.art)
        // A mood that was followed has been cleared (it would have returned above): not kept.
        if (last != null && last !is Target.Mood && last != Target.None) return last
        return hero?.let { Target.Hero(it) } ?: Target.None
    }

    /**
     * A palette change the scroll held back (W5-HOME): whether it is made at once when the page's
     * scroll stops. Only when the vertical settle ([SETTLE_MS] later) won't pick a card: the hero
     * leads ([heroLeads]: at least [HERO_SHARE] on screen), or a mood the user picked is kept
     * ([moodPicked]). Otherwise the settle picks the row the page stopped on and makes the change
     * then: the settled card known at the stop may be a row the page has left (scrolled back to
     * the hero, then flung down to another row), and fading to it, then to the row stopped on,
     * would be two palette changes at rest.
     */
    fun changeAtStop(heroLeads: Boolean, moodPicked: Boolean): Boolean = heroLeads || moodPicked

    /**
     * The settled card of a row: the first card (in adapter order) whose start edge is inside the
     * row's start inset. [starts]: each laid-out card's start edge in the row (px from the row's
     * start side, so RTL rows pass their mirrored edges), in adapter order; [insetPx]: the row's start
     * padding. -1: none (an empty row).
     */
    fun settledIndex(starts: IntArray, insetPx: Int): Int {
        for (i in starts.indices) if (starts[i] >= insetPx - INSET_SLACK_PX) return i
        return -1
    }

    /**
     * The focused row after a vertical scroll: the first row (top to bottom) whose card strip,
     * [tops] to [bottoms] (px in the list, one per row on screen, in order), is whole between
     * [topPx] (under the top band) and [bottomPx] (above the floating bar); else the row with the
     * most of its strip in there; -1 for none.
     */
    fun focusedRow(tops: IntArray, bottoms: IntArray, topPx: Int, bottomPx: Int): Int {
        if (bottomPx <= topPx) return -1
        for (i in tops.indices) if (tops[i] >= topPx - INSET_SLACK_PX && bottoms[i] <= bottomPx + INSET_SLACK_PX) return i
        var best = -1
        var bestShown = 0
        for (i in tops.indices) {
            val shown = minOf(bottoms[i], bottomPx) - maxOf(tops[i], topPx)
            if (shown > bestShown) {
                bestShown = shown
                best = i
            }
        }
        return best
    }

    /** How much of a view [height] tall whose top is at [top] shows in a list [listHeight] tall (0..1). */
    fun visibleShare(top: Int, height: Int, listHeight: Int): Float {
        if (height <= 0 || listHeight <= 0) return 0f
        val shown = minOf(top + height, listHeight) - maxOf(top, 0)
        return (shown.toFloat() / height).coerceIn(0f, 1f)
    }

    // ── The cover remote (F.8) ──

    /** Where the remote's Now card comes from (F.8 item 3, "What it shows"). */
    enum class NowFrom { CONTINUE, TONIGHT, HERO, NONE }

    /**
     * The Now card's source: the first Continue-watching title ([cw]); else Tonight's pick; else the
     * first hero pick ("Picked for you"); else none (the classic hero comes back). Returns which, and
     * the item itself.
     */
    fun <T : Any> nowSource(cw: T?, tonightPick: T?, heroFirst: T?): Pair<NowFrom, T?> = when {
        cw != null -> NowFrom.CONTINUE to cw
        tonightPick != null -> NowFrom.TONIGHT to tonightPick
        heroFirst != null -> NowFrom.HERO to heroFirst
        else -> NowFrom.NONE to null
    }

    /** The remote's parts, top to bottom (F.8). */
    enum class Part { WORDMARK, NOW, MOOD_DIAL, TONIGHT, CONTINUE, MOOD_ROW, REST }

    /**
     * The remote's order (F.8): the wordmark (with the Tonight line), the Now card ([hasNow]), the
     * mood dial, the Tonight card ([hasTonight], unless it is what the Now card shows:
     * [tonightUsedAsNow], or the Now card comes from Tonight: [nowFrom]), Continue watching (without
     * the Now card's title, see [continueWithoutNow]), the mood row, then the rest of the rows in the
     * user's order.
     */
    fun remoteOrder(hasNow: Boolean, nowFrom: NowFrom, hasTonight: Boolean, tonightUsedAsNow: Boolean): List<Part> {
        val out = ArrayList<Part>(7)
        out += Part.WORDMARK
        if (hasNow && nowFrom != NowFrom.NONE) out += Part.NOW
        out += Part.MOOD_DIAL
        if (hasTonight && !tonightUsedAsNow && !(hasNow && nowFrom == NowFrom.TONIGHT)) out += Part.TONIGHT
        out += Part.CONTINUE
        out += Part.MOOD_ROW
        out += Part.REST
        return out
    }

    /** Whether Tonight's card would only repeat the Now card: its first pick is the Now card's title. */
    fun tonightUsedAsNow(nowFrom: NowFrom, nowUrl: String?, tonightFirstUrl: String?): Boolean =
        nowFrom == NowFrom.TONIGHT || (nowUrl != null && tonightFirstUrl != null && sameTitle(nowUrl, tonightFirstUrl))

    /** Continue watching on the remote: [urls] without the Now card's title ([nowUrl]; null: all of them). */
    fun continueWithoutNow(urls: List<String>, nowUrl: String?): List<Int> =
        urls.indices.filter { nowUrl == null || urls[it] != nowUrl }

    /**
     * Two urls of the same title: equal, or two episodes / an episode and its show of one Stremio
     * series ("stremio:series:tt1:2:3" and "stremio:series:tt1").
     */
    fun sameTitle(a: String, b: String): Boolean {
        if (a == b) return true
        val pa = STREMIO.matchEntire(a) ?: return false
        val pb = STREMIO.matchEntire(b) ?: return false
        if (pa.groupValues[1] != pb.groupValues[1]) return false
        return showId(pa.groupValues[2]) == showId(pb.groupValues[2])
    }

    /** "tt1:2:3" -> "tt1"; "tmdb:1399:1:3" -> "tmdb:1399"; "kitsu:7:5" -> "kitsu:7". */
    private fun showId(id: String): String {
        if (id.startsWith("tt")) return id.substringBefore(':')
        val parts = id.split(':')
        return if (parts.size >= 2) parts[0] + ":" + parts[1] else id
    }

    private val STREMIO = Regex("""^stremio:([a-z]+):(.+)$""")

    /** The mood row's title: "<Mood> tonight" from 17:00 to 04:59 ([hour] of the local day), else "<Mood> picks". */
    fun moodRowTonight(hour: Int): Boolean = hour >= TONIGHT_FROM_HOUR || hour < NIGHT_ENDS_HOUR

    private const val TONIGHT_FROM_HOUR = 17
    private const val NIGHT_ENDS_HOUR = 5
}
