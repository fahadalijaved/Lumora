package com.fahadali.lumora.tv

import android.content.Context
import android.util.LruCache
import com.fahadali.lumora.app
import com.fahadali.lumora.data.AirDates
import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.FactsStore
import com.fahadali.lumora.data.TitleFacts
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.data.xtream.SeriesInfo
import com.fahadali.lumora.ui.common.Durations
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit

/**
 * What the big backdrop area shows for a title: artwork, clear logo, synopsis and a meta line.
 * Fetched on demand from the title's own source (Stremio addon meta, or the Xtream provider)
 * and kept in memory, so moving back over a poster is instant.
 *
 * Before any of that, [quick] already knows what the titles' facts (B5, app.facts) say: the
 * synopsis, years, genres, runtime, rating, age rating and air dates an import, a list or an
 * earlier meta wrote (T3), read from memory only ([FactsStore.peek]); [warm] reads a row's facts
 * into memory ahead, off the main thread. The facts store is the app's one ([attach]: every TV
 * screen that shows titles hands its context over once, TvRowsView and the grid do).
 */
object TvMeta {
    data class Info(
        val backdrop: String?,
        val logo: String?,
        val description: String?,
        val year: String?,
        val rating: String?,
        val genres: List<String>,
        val runtime: String?,
        val seasons: Int?,
        /**
         * A REAL wide backdrop, never a poster standing in (what a poster card widens into). Null
         * when the title has none; [backdrop] may then be the poster, washed into a backdrop.
         */
        val wide: String? = null,
        /** The age rating as the source writes it ("TV-MA", "PG-13", "16+"): the outlined box. */
        val certification: String? = null,
        /** A show's status as the addon says it ("Ended", "Continuing", "Returning Series"). */
        val status: String? = null,
        /** The awards line ("Won 3 Oscars. 159 wins & 220 nominations total"). */
        val awards: String? = null,
        /** When the next episode (a film: its release) comes out, if it isn't out yet. */
        val nextAirMs: Long? = null,
        /** When the newest episode out came out. */
        val lastAirMs: Long? = null,
        /** The title's IMDb id ("tt0944947"), when known. */
        val imdbId: String? = null,
    )

    private val cache = LruCache<String, Info>(400)

    /** Xtream series already fetched for their info: their episodes' own synopses (no network). */
    private val series = LruCache<String, SeriesInfo>(16)

    fun cached(ch: ChannelEntity): Info? = cache.get(key(ch))

    /** The app's facts store, once a screen handed its context over ([attach]). */
    @Volatile private var facts: FactsStore? = null

    /**
     * Hands the app's facts store to [quick] and [warm] (which have no context of their own). Cheap
     * and idempotent: every TV screen that shows titles calls it once (TvRowsView, the grid), and
     * [of] does too.
     */
    fun attach(context: Context) {
        if (facts == null) facts = context.app.facts
    }

    /**
     * What is known about a title the moment its card is focused, before any meta: its row's name
     * (the year in it), rating, for Stremio titles the logo and backdrop at their fixed MetaHub /
     * catalog addresses ([TitleArt]), and whatever its facts in memory say (the synopsis, years,
     * genres, runtime, age rating, air dates: T3, never the network, never blocking). Not cached:
     * [of] fills in the rest once focus rests.
     */
    fun quick(ch: ChannelEntity): Info {
        val wide = TitleArt.backdrop(ch.url)
        val f = if (ch.kind == Kind.LIVE || ch.url.isEmpty()) null else facts?.peek(ch.playlistId, ch.url)
        return Info(
            backdrop = wide, logo = TitleArt.logo(ch.url), description = f?.description,
            year = f?.let { years(it.year, it.yearEnd) } ?: Titles.year(ch.name),
            rating = f?.imdbRating ?: ch.rating,
            genres = f?.genres?.take(GENRES).orEmpty(),
            runtime = f?.runtimeMin?.let { Durations.pretty(it.toString()) },
            seasons = null,
            wide = wide,
            certification = f?.certification?.let(::certification),
            status = f?.status,
            awards = f?.awards,
            nextAirMs = f?.nextAirMs,
            lastAirMs = f?.lastAirMs,
            imdbId = f?.imdbId,
        )
    }

    /** [quick] with the facts store handed over first (for callers that have a context at hand). */
    fun quick(context: Context, ch: ChannelEntity): Info {
        attach(context)
        return quick(ch)
    }

    /**
     * Reads [chs]' facts into memory behind (the focused row's titles: R3-13 calls it when a row
     * gains focus), so [quick] has them when focus lands. Off the main thread, nothing awaited;
     * titles already in memory, or known to have none, cost nothing. Live channels are skipped.
     */
    fun warm(chs: List<ChannelEntity>) {
        val store = facts ?: return
        val byPlaylist = HashMap<Long, MutableList<String>>()
        for (ch in chs) {
            if (ch.kind == Kind.LIVE || ch.url.isEmpty()) continue
            byPlaylist.getOrPut(ch.playlistId) { ArrayList() } += ch.url
        }
        for ((playlistId, urls) in byPlaylist) store.warm(playlistId, urls)
    }

    /**
     * A title's years: "2016", a show that ran on "2016–2021"; a start without an end (still
     * running) is the start alone. Null without a start.
     */
    fun years(start: Int?, end: Int?): String? {
        start ?: return null
        return if (end != null && end > start) "$start–$end" else start.toString()
    }

    /** An age rating worth a box: trimmed, not blank / "N/A" / "0" / "Not Rated", and short. */
    fun certification(raw: String?): String? {
        val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (t.equals("N/A", ignoreCase = true) || t == "0" || t.equals("Not Rated", ignoreCase = true) ||
            t.equals("Unrated", ignoreCase = true)) return null
        return t.takeIf { it.length <= CERT_MAX }
    }

    private val prefetching = java.util.Collections.synchronizedSet(HashSet<String>())
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    /**
     * Fetches a title's info ahead (a network round trip for anything not kept). The TV pages no
     * longer call this for neighbours (they warm logos only, T3); kept for callers that want a
     * title's info ready before it is shown.
     */
    fun prefetch(context: Context, scope: kotlinx.coroutines.CoroutineScope, ch: ChannelEntity, then: (Info) -> Unit = {}) {
        if (ch.kind == Kind.LIVE) return
        val k = key(ch)
        cache.get(k)?.let { then(it); return }
        if (!prefetching.add(k)) return
        scope.launch {
            try {
                gate.withPermit { of(context, ch) }?.let(then)
            } finally {
                prefetching.remove(k)
            }
        }
    }

    private fun key(ch: ChannelEntity) = "${ch.playlistId}|${ch.url.ifEmpty { "s:${ch.streamId}" }}"

    suspend fun of(context: Context, ch: ChannelEntity): Info? {
        if (ch.kind == Kind.LIVE) return null
        attach(context)
        cache.get(key(ch))?.let { return it }
        val info = try {
            load(context, ch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("TvMeta", "no info for ${ch.name}", e)
            null
        } ?: return null.also { android.util.Log.i("TvMeta", "no info for ${ch.name} (${ch.url})") }
        cache.put(key(ch), info)
        return info
    }

    /**
     * An Xtream episode's own synopsis ([episodeUrl]: its stream link, ".../series/u/p/<id>.mkv"),
     * from its series' info when [of] already fetched it for [seriesRow]. Never the network.
     */
    fun episodePlot(seriesRow: ChannelEntity, episodeUrl: String): String? {
        val s = series.get(key(seriesRow)) ?: return null
        val id = episodeUrl.substringBefore('?').substringAfterLast('/').substringBefore('.').toLongOrNull() ?: return null
        return s.episodes.values.asSequence().flatten().firstOrNull { it.id == id }?.plot?.takeIf { it.isNotBlank() }
    }

    private suspend fun load(context: Context, ch: ChannelEntity): Info? {
        val app = context.app
        Stremio.parseKey(ch.url)?.let { (type, id) ->
            // A copy kept from an earlier run answers at once (refreshed behind it): the hero's
            // synopsis, runtime and seasons don't wait a round trip to the addon.
            val m = app.stremioFor(ch.playlistId).meta(type, id, saved = true) ?: return null
            val p = m.preview
            // The addon's own art first, then MetaHub's (IMDb ids, also a TMDB-keyed title's imdb_id).
            val wide = TitleArt.backdrop(ch.url, p.background) ?: m.imdbId?.let(TitleArt::metahubBackdrop)
            // The same reading of the meta the facts get (B5): years, air dates (specials left out
            // when the show has regular seasons), the age rating.
            val now = System.currentTimeMillis()
            val f = Facts.fromMeta(m, now)
            val show = type == Stremio.TYPE_SERIES || ch.kind == Kind.SERIES
            return Info(
                // Last resort: the poster, which TvBackdrop washes into a soft backdrop.
                backdrop = wide ?: p.poster?.takeIf { it.isNotBlank() } ?: ch.logo,
                logo = TitleArt.logo(ch.url, p.logo) ?: m.imdbId?.let(TitleArt::metahubLogo),
                description = p.description,
                year = years(f.year, f.yearEnd)
                    ?: p.releaseInfo?.take(4)?.takeIf { y -> y.all(Char::isDigit) } ?: Titles.year(ch.name),
                rating = p.imdbRating ?: ch.rating,
                genres = p.genres.take(GENRES),
                runtime = Durations.pretty(m.runtime),
                seasons = m.videos.map { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 && ch.kind == Kind.SERIES },
                wide = wide,
                certification = certification(m.certification),
                status = m.status?.trim()?.takeIf { it.isNotEmpty() },
                awards = m.awards?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) },
                // A show's next episode; a film's release when it isn't out yet.
                nextAirMs = if (show) f.nextAirMs else f.releasedMs?.takeIf { AirDates.upcoming(it, now) },
                lastAirMs = if (show) f.lastAirMs else null,
                imdbId = f.imdbId,
            )
        }
        val id = ch.streamId ?: return null
        val playlist = app.repository.getPlaylist(ch.playlistId) ?: return null
        val client = app.repository.xtreamClient(playlist) ?: return null
        val now = System.currentTimeMillis()
        return if (ch.kind == Kind.SERIES) {
            val s = client.seriesInfo(id)
            series.put(key(ch), s)
            val wide = s.backdrop?.takeIf { it.isNotBlank() }
            val aired = s.episodes.values.flatten().mapNotNull { it.airDate }
            val next = aired.filter { AirDates.upcoming(it, now) }.minOrNull()
            val last = aired.filter { !AirDates.upcoming(it, now) }.maxOrNull()
            // Its answer is the show's facts too (B5): the next time its card is focused, the hero
            // has the synopsis at once, without the provider.
            remember(app.facts, xtreamFacts(ch, s.plot, s.genre, s.releaseDate, s.rating, s.cast, s.director, null, s.ageRating, s.country, now)
                ?.copy(nextAirMs = next, lastAirMs = last))
            Info(
                backdrop = wide ?: s.poster ?: ch.logo, logo = null, description = s.plot,
                year = s.releaseDate?.take(4)?.takeIf { y -> y.all(Char::isDigit) } ?: Titles.year(ch.name),
                rating = s.rating ?: ch.rating, genres = s.genre?.split(',', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(GENRES).orEmpty(),
                runtime = null, seasons = s.episodes.keys.count { it > 0 }.takeIf { it > 0 },
                wide = wide,
                certification = certification(s.ageRating),
                nextAirMs = next,
                lastAirMs = last,
            )
        } else {
            val v = client.vodInfo(id)
            val wide = v.backdrop?.takeIf { it.isNotBlank() }
            remember(app.facts, xtreamFacts(ch, v.plot, v.genre, v.releaseDate, v.rating, v.cast, v.director, v.duration, v.ageRating, v.country, now))
            Info(
                backdrop = wide ?: v.poster ?: ch.logo, logo = null, description = v.plot,
                year = v.releaseDate?.take(4)?.takeIf { y -> y.all(Char::isDigit) } ?: Titles.year(ch.name),
                rating = v.rating ?: ch.rating, genres = v.genre?.split(',', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(GENRES).orEmpty(),
                runtime = Durations.pretty(v.duration), seasons = null,
                wide = wide,
                certification = certification(v.ageRating),
                nextAirMs = AirDates.parse(v.releaseDate)?.takeIf { AirDates.upcoming(it, now) },
            )
        }
    }

    /** An Xtream info answer as the title's facts ([Facts.DEPTH_META]); null for a row without a url. */
    private fun xtreamFacts(
        ch: ChannelEntity,
        plot: String?,
        genre: String?,
        releaseDate: String?,
        rating: String?,
        cast: String?,
        director: String?,
        duration: String?,
        ageRating: String?,
        country: String?,
        now: Long,
    ): TitleFacts? {
        if (ch.url.isEmpty()) return null
        return Facts.fromXtream(ch.playlistId, ch.url, plot, genre, releaseDate, rating, cast, director, duration, Facts.DEPTH_META, now)
            .copy(
                certification = ageRating?.trim()?.ifEmpty { null },
                country = country?.trim()?.ifEmpty { null },
            )
    }

    /** Stored behind (merged with what is kept: a shallower source never overwrites it). */
    private fun remember(store: FactsStore, f: TitleFacts?) {
        if (f != null) store.putLater(listOf(f))
    }

    /** Genres shown on the hero's meta line. */
    private const val GENRES = 3

    /** A longer "age rating" is a provider's sentence, not a rating. */
    private const val CERT_MAX = 12
}
