package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * "More like this" without any key: titles related to one title. First an installed addon's own
 * similar list ([SimilarCatalogs]: the owner's AIOMetadata answers TMDB's recommendations), else the
 * genre catalogs of the user's own addons (Cinemeta by default, see [GenreCatalogs]) ranked by what
 * the titles are about ([ContentRank]).
 *
 * Data only. The rows that show it (phone and TV title pages, Home's "Because you watched", the
 * player's post-play card) load it lazily, below the fold, and never on a loading curtain. Nothing
 * here fetches artwork.
 */
object Related {
    private val engines = ConcurrentHashMap<Long, RelatedEngine>()

    /**
     * The engine of one Stremio profile, kept for the life of the process: each profile has its own
     * addons, so its own catalog pages and results, and two profiles' caches never mix.
     */
    fun engine(app: LumoraApp, profileId: Long): RelatedEngine {
        engines[profileId]?.let { return it }
        val made = RelatedEngine(
            profileId = profileId,
            addons = { app.stremioFor(profileId).addons.value },
            http = app.http,
            dir = File(app.cacheDir, "related/$profileId"),
            sameLanguage = { id, series, light -> app.sameLanguage.like(id, series, light) },
        )
        return engines.putIfAbsent(profileId, made) ?: made
    }

    /**
     * What a profile has no use for in a related row: the titles it watched and the ones in its
     * Continue watching, as title keys ("stremio:series:tt0944947", an episode cut to its show).
     * [playlistId] is the profile's own (resume points and ticks are per profile).
     */
    suspend fun defaultExclude(app: LumoraApp, playlistId: Long): Set<String> = withContext(Dispatchers.IO) {
        val watched = app.watchedFor(playlistId).keys.value
        val resuming = try {
            app.repository.observeContinueWatching(playlistId).first().map { it.url }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Only means a less thorough exclusion this once; the ticks still apply.
            emptyList()
        }
        titleKeys(watched + resuming)
    }

    /** [keys] as title keys; anything that isn't a Stremio key (IPTV urls) is left out. */
    internal fun titleKeys(keys: Collection<String>): Set<String> = keys.mapNotNullTo(HashSet()) { titleKey(it) }

    /**
     * A title or episode key cut to its title: "stremio:series:tt1:2:3" -> "stremio:series:tt1",
     * "stremio:series:tmdb:1399:1:2" -> "stremio:series:tmdb:1399". Null for non-Stremio urls.
     */
    internal fun titleKey(key: String): String? {
        val (type, id) = Stremio.parseKey(key) ?: return null
        val title = if (id.startsWith("tt")) id.substringBefore(':') else Stremio.splitForImdb(id)?.first ?: id
        return Stremio.key(type, title)
    }
}

/** Where a related row came from. */
enum class RelatedVia {
    /** An installed addon's own similar list ([SimilarCatalogs]), in its order. */
    SIMILAR,
    /** Not in English: titles made in its language, the same people first ([SameLanguage]). */
    LANGUAGE,
    /** The keyless fallback: genre pages ranked by plot, franchise, people, genre and year. */
    CONTENT,
}

/**
 * One "More like this" answer ([RelatedEngine.forTitleResult]). [via]: where its first titles came
 * from, [sourceName] that addon's name (both null when there are no titles). [failed]: nothing
 * answered at all (offline, every addon down), so say so and offer Try again. [items] empty with
 * [failed] false: there truly is nothing related.
 */
data class RelatedResult(
    val items: List<MetaPreview>,
    val via: RelatedVia?,
    val sourceName: String?,
    val failed: Boolean,
)

/**
 * One profile's related-titles engine ([Related.engine]).
 *
 * How a title's related row is made ([forTitleResult]):
 *  0. The similar catalogs of the profile's addons ([SimilarCatalogs]), in the user's order, asked
 *     with the title's IMDb id first. Their order is kept; only what can't be in the row is taken
 *     out: the title itself, what was excluded (watched, Continue watching), placeholders,
 *     poster-less items, and kinds of title it isn't (a cartoon for a live-action film, a
 *     documentary or a talk show for a drama). An addon that fails is skipped for 15 minutes.
 *  1. When none of them gives at least [MIN_SIMILAR] titles: a wider pool from the genre catalogs
 *     (Popular and Featured for the 2-3 most telling genres, Popular's second page, the year's
 *     page; strictly budgeted, fewer on mobile data), ranked by plot text (BM25), the same
 *     franchise first, shared director / writer / cast, genre overlap, year, rating, and less
 *     weight for plain popularity. It tops up a short similar list, or is the row by itself.
 *
 * Pages are kept for the session (opening ten crime shows asks for Crime once) and finished rows
 * for a day on disk, so a row can be on screen at once on the next start ([cached]).
 */
class RelatedEngine internal constructor(
    val profileId: Long,
    private val addons: () -> List<Addon>,
    /** A catalog page's text; null for an HTTP error. Throws IOException when the network fails. */
    private val fetchText: suspend (url: String) -> String?,
    /** Where finished rows are kept between runs (null: memory only). */
    private val dir: File?,
    private val now: () -> Long = System::currentTimeMillis,
    /** How long one page may take (6 s; tests shorten it). */
    private val pageTimeoutMs: Long = 6_000L,
    /** Titles in the seed's own language (IMDb id, series, light); null: not asked. */
    private val sameLanguage: (suspend (String, Boolean, Boolean) -> List<SameLanguage.Title>)? = null,
) {
    internal constructor(
        profileId: Long,
        addons: () -> List<Addon>,
        http: OkHttpClient,
        dir: File?,
        now: () -> Long = System::currentTimeMillis,
        sameLanguage: (suspend (String, Boolean, Boolean) -> List<SameLanguage.Title>)? = null,
    ) : this(profileId, addons, { url: String -> httpText(http, url) }, dir, now, sameLanguage = sameLanguage)

    /** One page at a time per three: the shared client allows 5 per host and meta() uses it too. */
    private val gate = Semaphore(PARALLEL)

    /** Session cache of catalog pages (genre pages by skip too, similar answers by id). Real answers only. */
    private val pages: MutableMap<String, CatalogMetas> = lru(PAGES_KEPT)
    private val pageLocks = ConcurrentHashMap<String, Mutex>()

    /** Finished rows by seed key: the last complete answer, or the day-old copy read back. */
    private val results: MutableMap<String, Saved> = lru(RESULTS_KEPT)
    private val pruned = AtomicBoolean(false)

    /**
     * A finished row. [noSimilar]: no similar list answered for it (none was installed, or it failed),
     * so the row is the fallback's alone: [cached] lets a similar list be asked once there is one up.
     */
    private class Saved(
        val at: Long,
        val bases: List<String>,
        val items: List<MetaPreview>,
        val via: RelatedVia?,
        val noSimilar: Boolean,
    )

    /**
     * Titles like [seed], best first, at most [limit], and where they came from. [RelatedResult.failed]
     * when nothing answered (offline: try again later); empty and not failed when there is nothing
     * related (no similar list and no genre catalog that knows its genres, or nothing qualified).
     * [exclude] holds title keys (see [Related.defaultExclude]). [metered]: on mobile data, ask
     * for fewer pages. [retry]: the user's Try again, so the addons resting after a failure
     * ([isDown]) are asked again now (otherwise it failed at once, asking nobody, for 15 minutes).
     * Works on Dispatchers.Default; nothing should wait for it on a curtain.
     */
    suspend fun forTitleResult(
        seed: Meta,
        exclude: Set<String>,
        limit: Int = 20,
        metered: Boolean = false,
        retry: Boolean = false,
    ): RelatedResult = withContext(Dispatchers.Default) {
        if (retry) forgive(seed.preview.type)
        related(seed, exclude, limit, metered)
    }

    /** [forTitleResult]'s titles; null when nothing answered (the TV and Home read it this way). */
    suspend fun forTitle(
        seed: Meta,
        exclude: Set<String>,
        limit: Int = 20,
        metered: Boolean = false,
    ): List<MetaPreview>? = forTitleResult(seed, exclude, limit, metered).let { if (it.failed) null else it.items }

    /**
     * The row last made for [seedKey] (`Stremio.key(type, id)`): from memory, else the copy kept on
     * disk for a day. Never the network. Null when there is none, it is older than a day, the addons
     * it came from were removed since, or it was made without a similar list (it failed, or none was
     * installed) and one can be asked now. It reads a small file the first time: call it off the main
     * thread where that's easy.
     */
    fun cached(seedKey: String): List<MetaPreview>? {
        val saved = results[seedKey] ?: readSaved(seedKey)?.also {
            results[seedKey] = it
            PerfLog.log("related $seedKey: ${it.items.size} titles from the saved copy")
        } ?: return null
        if (now() - saved.at !in 0L..TTL_MS) {
            results.remove(seedKey)
            return null
        }
        val installed = addons()
        if (saved.bases.isNotEmpty()) {
            // The public Cinemeta is never installed, but the fallback can always ask it: a row
            // made from it stays good (it was thrown away on every visit).
            val bases = installed.mapTo(HashSet()) { it.base }.apply { add(PUBLIC_CINEMETA_BASE) }
            if (saved.bases.none { it in bases }) return null
        }
        if (saved.noSimilar) {
            val type = Stremio.parseKey(seedKey)?.first
            if (type != null && SimilarCatalogs.sources(installed, type).any { !isDown(it.addon.base) }) return null
        }
        return saved.items
    }

    /**
     * The first page of [genre]'s most popular titles of [type] ("Popular in Crime"), from the first
     * genre catalog that knows the genre (Cinemeta's Popular). Re-checked, minus [exclude],
     * placeholders and poster-less items. Empty when no installed catalog knows the genre (it is
     * then never asked for); null when the addon didn't answer.
     */
    suspend fun popularIn(
        type: String,
        genre: String,
        exclude: Set<String>,
        limit: Int = 20,
    ): List<MetaPreview>? = withContext(Dispatchers.Default) {
        val t = PerfLog.now()
        var known = false
        var answer: Pair<String, List<Meta>>? = null
        val failed = ArrayList<String>()
        val resting = ArrayList<GenreCatalogs.Source>()
        suspend fun tryAll(sources: List<GenreCatalogs.Source>, rested: Boolean = true) {
            for (src in sources) {
                if (answer != null) return
                val name = GenreCatalogs.match(genre, src.options) ?: continue
                known = true
                if (rested && isDown(src.addon.base)) {
                    resting += src
                    continue
                }
                val page = genrePage(src, type, name)
                if (page != null) {
                    answer = name to page.metas
                } else {
                    markDown(src.addon.base)
                    failed += src.addon.base
                }
            }
        }
        // The profile's own catalogs first; the public Cinemeta only when they can't do it.
        val own = GenreCatalogs.sources(addons(), type)
        tryAll(own)
        if (answer == null && own.none { it.addon.manifest.id == GenreCatalogs.CINEMETA_ID }) {
            publicCinemeta()?.let { tryAll(GenreCatalogs.sources(listOf(it), type)) }
        }
        // Only sources that are resting after a failure are left: asked after all. Without this one lost request
        // failed every mood for 15 minutes, Try again included, on a connection that was long back.
        if (answer == null && resting.isNotEmpty()) tryAll(resting.toList(), rested = false)
        // Nobody answered: most likely offline, so don't hold it against them.
        if (answer == null) failed.forEach { down.remove(it) } else resting.filter { it.addon.base !in failed }.forEach { down.remove(it.addon.base) }
        // answer is written by tryAll (a closure), so no smart cast: take it into a val.
        val got = answer ?: return@withContext if (known) null else emptyList()
        val (name, page) = got
        val ex = withTitleKeys(exclude)
        page.asSequence()
            .filter { m ->
                m.preview.type == type && GenreCatalogs.has(m.preview.genres, name) &&
                    !excluded(m, type, ex) && usable(m.preview)
            }
            .distinctBy { titleId(it) }
            .take(limit.coerceAtLeast(0))
            .map { it.preview }
            .toList()
            .also { PerfLog.log("related popular $type/$name: ${it.size} titles, +${PerfLog.now() - t}ms") }
    }

    // ── Making a row ──

    /** What one run asked and heard, across both steps. */
    private class Tally {
        var asked = false
        var answered = false
        /** Something wasn't asked because it failed lately: nothing answering then is a failure too. */
        var skipped = false
        /** Addons marked down in this run: forgiven when nothing answered at all (offline). */
        val down = ArrayList<String>()
    }

    private suspend fun related(seed: Meta, exclude: Set<String>, limit: Int, metered: Boolean): RelatedResult {
        val p = seed.preview
        val seedKey = Stremio.key(p.type, p.id)
        val t0 = PerfLog.now()
        if (limit <= 0) return RelatedResult(emptyList(), null, null, failed = false)
        val filter = Filter(seed, withTitleKeys(exclude))
        val tally = Tally()

        // Not in English: its own language's titles, or the row is the whole world's favourites of its genre.
        val spoken = inItsLanguage(seed, filter, limit, metered, seedKey)
        if (spoken != null && spoken.size >= MIN_SIMILAR) {
            rememberArt(spoken)
            val saved = Saved(now(), emptyList(), spoken.map { it.preview }, RelatedVia.LANGUAGE, noSimilar = false)
            results[seedKey] = saved
            withContext(Dispatchers.IO) { persist(seedKey, saved, spoken) }
            PerfLog.log("related $seedKey: ${spoken.size} titles in its language, +${PerfLog.now() - t0}ms")
            return RelatedResult(saved.items, RelatedVia.LANGUAGE, null, failed = false)
        }

        // 0. The addons' own similar lists. 1. The content fallback, only for what they couldn't fill.
        val similar = similarLists(seed, filter, seedKey, tally)
        val content = if (similar.kept.size >= MIN_SIMILAR) null else contentRow(seed, filter, metered, similar.kept, seedKey, tally, t0)

        if ((tally.asked || tally.skipped) && !tally.answered) {
            // Nobody answered: most likely offline, so don't hold it against them.
            tally.down.forEach { down.remove(it) }
            PerfLog.log("related $seedKey: nothing answered, +${PerfLog.now() - t0}ms")
            return RelatedResult(emptyList(), null, null, failed = true)
        }
        val kept = similar.kept
        val row = (if (content == null) kept else (kept + content.items).distinctBy { titleId(it) }).take(limit)
        val via = when {
            row.isEmpty() -> null
            kept.isNotEmpty() -> RelatedVia.SIMILAR
            else -> RelatedVia.CONTENT
        }
        val sourceName = when (via) {
            RelatedVia.SIMILAR -> similar.source?.addon?.manifest?.name
            RelatedVia.CONTENT -> content?.sourceName
            RelatedVia.LANGUAGE, null -> null
        }
        rememberArt(row)
        // Only a complete row is kept: one the fallback had to fill and couldn't (it failed) is
        // asked again next time.
        // Nor one made without its language's titles because nobody answered for them.
        if (row.isNotEmpty() && spoken != null && (content == null || content.complete)) {
            val bases = (listOfNotNull(similar.source?.addon?.base) + content?.bases.orEmpty()).distinct()
            val saved = Saved(now(), bases, row.map { it.preview }, via, noSimilar = !similar.answered)
            results[seedKey] = saved
            withContext(Dispatchers.IO) { persist(seedKey, saved, row) }
        }
        PerfLog.log("related $seedKey: ${row.size} titles via ${via?.name?.lowercase() ?: "nothing"}, +${PerfLog.now() - t0}ms")
        return RelatedResult(row.map { it.preview }, via, sourceName, failed = false)
    }

    /**
     * [SameLanguage]'s titles for [seed], each as Cinemeta knows it (Wikidata's names are translated: "Sometimes Happiness Sometimes
     * Sadness"), less what [filter] leaves out. Empty: in English, or none known; null: nobody answered.
     */
    private suspend fun inItsLanguage(seed: Meta, filter: Filter, limit: Int, light: Boolean, seedKey: String): List<Meta>? {
        val find = sameLanguage ?: return emptyList()
        val id = (seed.imdbId ?: seed.preview.imdbId ?: seed.preview.id).takeIf { it.startsWith("tt") } ?: return emptyList()
        if (SameLanguage.surelyEnglish(seed.country)) return emptyList()
        val type = seed.preview.type
        val found = try {
            withTimeoutOrNull(LANGUAGE_MS) { find(id, type == Stremio.TYPE_SERIES, light) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PerfLog.log("related $seedKey: its language didn't answer (${e.message})")
            null
        } ?: return null
        val known = coroutineScope {
            found.take(limit + SPARE).map { t ->
                async {
                    val full = try {
                        gate.withPermit { withTimeoutOrNull(pageTimeoutMs) { fetchText("$PUBLIC_CINEMETA_BASE/meta/$type/${t.imdb}.json") } }
                            ?.let { text -> (JsonParser.parseString(text) as? JsonObject)?.get("meta") as? JsonObject }
                            ?.let { StremioClient.parsePreview(it, type) }
                            // Cinemeta gives a film shown again its new year (Dilwale Dulhania Le Jayenge: 2025).
                            ?.let { if (type == Stremio.TYPE_MOVIE && t.year != null) it.copy(releaseInfo = t.year.toString()) else it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    val p = full ?: MetaPreview(
                        id = t.imdb, type = type, name = t.name, poster = "https://images.metahub.space/poster/small/${t.imdb}/img", background = null,
                        logo = null, description = null, releaseInfo = t.year?.toString(), imdbRating = null, genres = emptyList(), imdbId = t.imdb,
                    )
                    Meta(p, null, emptyList(), emptyList(), emptyList(), imdbId = t.imdb)
                }
            }.awaitAll()
        }
        return known.filter { filter.basic(it) && (it.preview.genres.isEmpty() || filter.genres.isEmpty() || filter.kind(it.preview.genres)) }
            .distinctBy { titleId(it) }.take(limit)
    }

    /**
     * The seed's identity, the exclusions and the kind guards: what may never be in its row,
     * whichever source the title came from.
     */
    private class Filter(seed: Meta, private val exclude: Set<String>) {
        val type = seed.preview.type
        val genres = seed.preview.genres
        private val ids = setOfNotNull(seed.preview.id, seed.imdbId, seed.preview.imdbId)
        private val year = year(seed.preview.releaseInfo) ?: year(seed.released)
        private val name = plain(seed.preview.name)
        private val mustShare = MUST_SHARE.filter { GenreCatalogs.has(genres, it) }
        private val notTheSeeds = EXCLUSIVE.filterNot { GenreCatalogs.has(genres, it) }

        /**
         * A real title of the seed's type with a poster, not excluded, and not the seed: same id,
         * the same title under its other id (a TMDB-keyed seed must not come back as its tt id), or
         * the same name and year (a seed whose meta has no IMDb id to go on).
         */
        fun basic(m: Meta): Boolean {
            val mp = m.preview
            if (mp.type != type || !usable(mp)) return false
            if (mp.id in ids || m.imdbId?.let { it in ids } == true || mp.imdbId?.let { it in ids } == true) return false
            if (year != null && year(mp.releaseInfo) == year && plain(mp.name) == name) return false
            return !excluded(m, type, exclude)
        }

        /**
         * A kind of title the seed is: a family film or a cartoon gets family films or cartoons, and
         * a title of a kind the seed isn't (an animated film for a live-action one, a talk show) goes.
         */
        fun kind(itsGenres: List<String>): Boolean {
            if (mustShare.isNotEmpty() && mustShare.none { GenreCatalogs.has(itsGenres, it) }) return false
            return notTheSeeds.none { GenreCatalogs.has(itsGenres, it) }
        }

        /** For a similar list: its order is the addon's, only these come out (kinds when the seed has genres). */
        fun similar(m: Meta): Boolean = basic(m) && (genres.isEmpty() || kind(m.preview.genres))
    }

    // ── 0. The addons' own similar lists ──

    /** [answered]: some similar list answered (even with nothing usable); false when none is installed or all failed. */
    private class SimilarFound(val kept: List<Meta>, val source: SimilarCatalogs.Source?, val answered: Boolean)

    private suspend fun similarLists(seed: Meta, filter: Filter, seedKey: String, tally: Tally): SimilarFound {
        val type = seed.preview.type
        val sources = SimilarCatalogs.sources(addons(), type)
        val kept = LinkedHashMap<String, Meta>()
        var from: SimilarCatalogs.Source? = null
        var answered = false
        sources@ for ((i, src) in sources.withIndex()) {
            if (kept.size >= MIN_SIMILAR) break
            val base = src.addon.base
            if (isDown(base)) {
                tally.skipped = true
                continue
            }
            for (id in SimilarCatalogs.idsToTry(src, seed)) {
                if (kept.size >= MIN_SIMILAR) break@sources
                tally.asked = true
                val t = PerfLog.now()
                val got = similarPage(src, type, id)
                if (got == null) {
                    markDown(base)
                    tally.down += base
                    val next = if (i == sources.lastIndex) ", content fallback" else ""
                    PerfLog.log("related $seedKey: similar ${src.addon.manifest.name} failed$next")
                    continue@sources
                }
                answered = true
                tally.answered = true
                val before = kept.size
                for (m in got.metas) if (filter.similar(m)) kept.putIfAbsent(titleId(m), m)
                if (from == null && kept.size > before) from = src
                PerfLog.log(
                    "related $seedKey: similar ${src.addon.manifest.name} ${got.metas.size} -> ${kept.size - before} kept, " +
                        "+${PerfLog.now() - t}ms",
                )
            }
        }
        return SimilarFound(kept.values.toList(), from, answered)
    }

    // ── 1. The keyless fallback ──

    /** [complete]: it answered, or had nothing to ask; false when it was needed and failed. */
    private class ContentFound(val items: List<Meta>, val sourceName: String?, val bases: List<String>, val complete: Boolean)

    private enum class PageKind { TOP, FEATURED, YEAR }

    /** A page to ask: [thenSkip] asks the next page of the same list after it (Popular's second page). */
    private class Planned(val source: GenreCatalogs.Source, val genre: String, val kind: PageKind, val thenSkip: Boolean = false)

    /** A page that answered; [offset] is where it starts in its list (the skip it was asked with). */
    private class Got(val source: GenreCatalogs.Source, val genre: String, val kind: PageKind, val offset: Int, val page: CatalogMetas)

    /** One addon's answered pages for a seed, and the seed's genres in that addon's spelling. */
    private class Pool(val gots: List<Got>, val seedGenres: List<String>, val addon: Addon)

    private suspend fun contentRow(
        seed: Meta,
        filter: Filter,
        metered: Boolean,
        kept: List<Meta>,
        seedKey: String,
        tally: Tally,
        t0: Long,
    ): ContentFound {
        val p = seed.preview
        val type = p.type
        val nothing = ContentFound(emptyList(), null, emptyList(), complete = true)
        if (p.genres.isEmpty()) return nothing
        fun knows(group: List<GenreCatalogs.Source>) =
            group.any { s -> p.genres.any { g -> GenreCatalogs.match(g, s.options) != null } }
        var failed = false
        // A group not asked because it is resting: the row isn't what it would be, so it isn't kept.
        var skipped = false

        /** The ranked row from one addon's pages; null when it had nothing to ask or didn't answer. */
        suspend fun from(group: List<GenreCatalogs.Source>): ContentFound? {
            if (isDown(group.first().addon.base)) {
                tally.skipped = true
                skipped = true
                return null
            }
            val pool = askPool(seed, group, metered, tally)
            if (pool == null) {
                failed = true
                return null
            }
            if (pool.gots.isEmpty()) return null
            val keptIds = kept.flatMapTo(HashSet()) { listOfNotNull(it.preview.id, it.imdbId) }
            val ranked = rankPool(seed, filter, pool, keptIds, seedKey, t0)
            return ContentFound(ranked, pool.addon.manifest.name, listOf(pool.addon.base), complete = true)
        }

        // The profile's own addons whose genre lists know one of the seed's genres, Cinemeta first.
        // One that doesn't answer (the public TMDB addon answers genre pages with a 504 after ~13 s)
        // doesn't sink the row: the next one is asked, and the public Cinemeta is the last resort.
        val all = GenreCatalogs.sources(addons(), type)
        for (group in all.groupBy { it.addon.base }.values.filter(::knows)) {
            from(group)?.let { return it }
        }
        // The profile's own Cinemeta (even one that doesn't know these genres) settles it.
        if (all.none { it.addon.manifest.id == GenreCatalogs.CINEMETA_ID }) {
            val fallback = publicCinemeta()
            if (fallback == null) {
                // Unreachable is a failed ask; a manifest that isn't Cinemeta's is just nothing to ask.
                if (cinemetaUnreachable) {
                    tally.asked = true
                    failed = true
                }
            } else {
                val group = GenreCatalogs.sources(listOf(fallback), type).takeIf { it.isNotEmpty() && knows(it) }
                if (group != null) from(group)?.let { return it }
            }
        }
        if (!tally.asked && !skipped) PerfLog.log("related $seedKey: no genre catalog knows ${p.genres.joinToString()}")
        return ContentFound(emptyList(), null, emptyList(), complete = !failed && !skipped)
    }

    /**
     * One addon's pages for [seed], within the budget (pages already in the session cache cost
     * nothing):
     *  - films: Popular and Featured for each of up to 3 genres, Popular's second page for the
     *    first, and the year's page when the addon has one for the seed's year (8 at most);
     *  - series (a series page is ~600 KB): Popular for 2 genres, Featured and Popular's second page
     *    for the first (4 at most);
     *  - on mobile data: films Popular for 2 genres and Featured for the first, series Popular for 2.
     * Null when none of them answered (the addon is skipped for a while); no pages when there was
     * nothing to ask.
     */
    private suspend fun askPool(seed: Meta, group: List<GenreCatalogs.Source>, metered: Boolean, tally: Tally): Pool? {
        val p = seed.preview
        val type = p.type
        val isMovie = type == Stremio.TYPE_MOVIE
        val addon = group.first().addon
        val primary = group[0]
        val secondary = group.getOrNull(1)
        val known = listOfNotNull(primary, secondary).flatMap { it.options }.distinctBy { it.lowercase() }
        val seedGenres = spell(p.genres, known)
        val wanted = chooseGenres(seedGenres, known, if (isMovie) MOVIE_GENRES else SERIES_GENRES)
        val skips = !metered && "skip" in primary.catalog.extras
        fun top(g: String?, thenSkip: Boolean = false) =
            g?.let { GenreCatalogs.match(it, primary.options) }?.let { Planned(primary, it, PageKind.TOP, thenSkip && skips) }
        fun featured(g: String?) =
            if (g == null || secondary == null) null
            else GenreCatalogs.match(g, secondary.options)?.let { Planned(secondary, it, PageKind.FEATURED) }

        val g1 = wanted.getOrNull(0)
        val g2 = wanted.getOrNull(1)
        val plan = ArrayList<Planned>()
        if (isMovie && !metered) {
            wanted.forEachIndexed { i, g -> listOfNotNull(top(g, thenSkip = i == 0), featured(g)).forEach(plan::add) }
            val seedYear = year(p.releaseInfo) ?: year(seed.released)
            if (seedYear != null) {
                GenreCatalogs.yearSources(listOf(addon), type).firstNotNullOfOrNull { s ->
                    s.options.firstOrNull { it == seedYear.toString() }?.let { Planned(s, it, PageKind.YEAR) }
                }?.let(plan::add)
            }
        } else {
            listOfNotNull(top(g1, thenSkip = true), top(g2), if (isMovie || !metered) featured(g1) else null).forEach(plan::add)
        }
        val asks = plan.distinctBy { "${it.source.catalog.id}\u0000${it.genre}" }
        if (asks.isEmpty()) return Pool(emptyList(), seedGenres, addon)
        tally.asked = true
        PerfLog.log(
            "related ${Stremio.key(type, p.id)}: asked ${addon.manifest.name} for ${wanted.joinToString()} " +
                "(${asks.size + asks.count { it.thenSkip }} pages at most)",
        )
        val answers = coroutineScope {
            asks.map { a ->
                async {
                    val first = genrePage(a.source, type, a.genre) ?: return@async null
                    val out = arrayListOf(Got(a.source, a.genre, a.kind, 0, first))
                    if (a.thenSkip && first.rawCount > 0) {
                        genrePage(a.source, type, a.genre, skip = first.rawCount)?.let {
                            out += Got(a.source, a.genre, a.kind, first.rawCount, it)
                        }
                    }
                    out
                }
            }.awaitAll()
        }
        val answered = answers.filterNotNull()
        if (answered.isEmpty()) {
            markDown(addon.base)
            tally.down += addon.base
            return null
        }
        tally.answered = true
        return Pool(answered.flatten(), seedGenres, addon)
    }

    /**
     * The seed's genres in the catalog's spelling ("Science Fiction" -> "Sci-Fi", "Sci-Fi & Fantasy"
     * -> "Sci-Fi" and "Fantasy"); one the catalog doesn't know is kept as it is (it still scores
     * against items that carry it).
     */
    private fun spell(genres: List<String>, options: List<String>): List<String> {
        val out = ArrayList<String>()
        for (g in genres) {
            val names = GenreCatalogs.alias(g)
            if (names.isEmpty()) continue
            val own = options.firstOrNull { it.trim().equals(names[0], ignoreCase = true) }
            val spelled = if (own != null) listOf(own)
            else names.drop(1).mapNotNull { a -> options.firstOrNull { it.trim().equals(a, ignoreCase = true) } }
            out += spelled.ifEmpty { listOf(names[0]) }
        }
        return out.distinctBy { it.lowercase() }
    }

    /**
     * Which genres to ask for, at most [max]. Those every result must share or that set a title
     * apart (Family, Animation, Documentary...) first, then the specific ones; Drama, Comedy and
     * Action only when the seed has nothing more telling (their pages are mostly noise).
     */
    private fun chooseGenres(seedGenres: List<String>, options: List<String>, max: Int): List<String> {
        val mapped = seedGenres.filter { g -> options.any { it.trim().equals(g, ignoreCase = true) } }
        val first = mapped.filter { g -> (MUST_SHARE + EXCLUSIVE).any { GenreCatalogs.has(listOf(g), it) } }
        val rest = mapped.filterNot { it in first }
        val specific = rest.filterNot { g -> BROAD.any { GenreCatalogs.has(listOf(g), it) } }
        val chosen = if (first.isEmpty() && specific.isEmpty()) rest else first + specific
        return chosen.take(max)
    }

    private class Candidate(val meta: Meta) {
        /** Its best place in any page's list (for ties). */
        var rank = Int.MAX_VALUE
        /** 1 at the top of a Popular list, towards 0 at its end; 0 when it was in none. */
        var pop = 0.0
        /** The genre pages it came from ("catalog|genre") and their genres. */
        val pages = HashSet<String>()
        val pageGenres = LinkedHashSet<String>()
    }

    private class Scored(
        val meta: Meta,
        val score: Double,
        val yearGap: Int,
        val rank: Int,
        val franchise: Boolean,
        val strict: Boolean,
        val shared: Int,
    )

    /**
     * The pool ranked for [seed]: the same franchise first (closest year first; it must share a
     * genre too), then the titles
     * that clearly belong (shared people, or shared genres with a plot that matches or two shared
     * genres) by score, then, when that leaves fewer than [RELAX_BELOW], the ones sharing a genre.
     *
     * Score, each part 0..1: 0.45 plot (BM25 over the pool, relative to its best) + 0.20 people
     * (director for films, writer for series, 0.35 per shared top-3 cast name) + 0.15 genre overlap
     * + 0.08 year closeness + 0.04 rating - 0.12 popularity x (1 - plot): fame alone doesn't win,
     * and a famous title whose story really matches isn't held back.
     */
    private fun rankPool(seed: Meta, filter: Filter, pool: Pool, keptIds: Set<String>, seedKey: String, t0: Long): List<Meta> {
        val p = seed.preview
        val isMovie = p.type == Stremio.TYPE_MOVIE
        val seedGenres = pool.seedGenres
        val seedYear = year(p.releaseInfo) ?: year(seed.released)
        val director = names(seed.director)
        val writers = names(seed.writers)
        val cast = names(seed.cast.take(TOP_CAST))

        // How long each genre's Popular list is, so "how high in it" is relative to what was asked.
        val topLength = HashMap<String, Int>()
        for (g in pool.gots) {
            if (g.kind == PageKind.TOP) topLength[g.genre] = maxOf(topLength[g.genre] ?: 0, g.offset + g.page.rawCount)
        }
        // The pages' union, one entry per title (by IMDb id: two catalogs can key it differently;
        // Cinemeta's pages overlap by one item at a skip).
        val pool2 = LinkedHashMap<String, Candidate>()
        for (g in pool.gots) {
            g.page.metas.forEachIndexed { i, m ->
                val c = pool2.getOrPut(titleId(m)) { Candidate(m) }
                val at = g.offset + i
                c.rank = minOf(c.rank, at)
                if (g.kind != PageKind.YEAR) {
                    c.pages += "${g.source.catalog.id}|${g.genre}"
                    c.pageGenres += g.genre
                }
                if (g.kind == PageKind.TOP) {
                    val n = topLength[g.genre] ?: 0
                    if (n > 0) c.pop = maxOf(c.pop, 1.0 - at.toDouble() / n)
                }
            }
        }

        class Entry(val c: Candidate, val genres: List<String>, val words: List<String>)
        val entries = pool2.values.mapNotNull { c ->
            val m = c.meta
            if (m.preview.id in keptIds || m.imdbId?.let { it in keptIds } == true) return@mapNotNull null
            if (!filter.basic(m)) return@mapNotNull null
            val mp = m.preview
            // Re-checked: the addon's genre filter lets some others through. A title that lists no
            // genres at all is only trusted when two genre pages both had it.
            val genres = if (mp.genres.isNotEmpty()) {
                if (c.pageGenres.isNotEmpty() && c.pageGenres.none { GenreCatalogs.has(mp.genres, it) }) return@mapNotNull null
                mp.genres
            } else {
                if (c.pages.size < 2) return@mapNotNull null
                c.pageGenres.toList()
            }
            if (!filter.kind(genres)) return@mapNotNull null
            Entry(c, genres, ContentRank.tokens(mp.description))
        }

        val seedWords = ContentRank.tokens(p.description)
        val bm25 = ContentRank.Bm25(entries.map { it.words } + listOf(seedWords))
        val text = DoubleArray(entries.size) { i ->
            if (seedWords.isEmpty() || entries[i].words.isEmpty()) 0.0 else bm25.score(seedWords, i)
        }
        val best = text.maxOrNull() ?: 0.0
        // Without a plot to go on, the old rule: two shared genres when the seed has two or more.
        val need = if (seedGenres.size >= 2) 2 else 1

        val scored = entries.mapIndexed { i, e ->
            val m = e.c.meta
            val mp = m.preview
            val plot = if (best > 0.0) text[i] / best else 0.0
            var people = 0.0
            if (isMovie) {
                if (names(m.director).any { it in director }) people += 1.0
            } else if (names(m.writers).any { it in writers }) {
                people += 1.0
            }
            people = min(1.0, people + CAST_SHARE * names(m.cast.take(TOP_CAST)).count { it in cast })
            val shared = seedGenres.count { GenreCatalogs.has(e.genres, it) }
            val genre = if (seedGenres.isEmpty()) 0.0 else shared.toDouble() / seedGenres.size
            val itsYear = year(mp.releaseInfo)
            val gap = if (seedYear != null && itsYear != null) abs(itsYear - seedYear) else null
            val yearPart = gap?.let { exp(-it / YEAR_SCALE) } ?: 0.5
            val rating = mp.imdbRating?.toDoubleOrNull()?.coerceIn(0.0, 10.0)?.div(10.0) ?: 0.5
            val score = W_TEXT * plot + W_PEOPLE * people + W_GENRE * genre + W_YEAR * yearPart + W_RATING * rating -
                W_POP * e.c.pop * (1.0 - plot)
            // One shared genre too: "Rocky" isn't "The Rocky Horror Picture Show".
            val franchise = shared >= 1 && ContentRank.sameFranchise(p.name, mp.name)
            val strict = franchise || people > 0.0 ||
                (if (seedWords.isEmpty()) shared >= need else shared >= 1 && (plot >= TEXT_MIN || shared >= 2))
            Scored(m, score, gap ?: Int.MAX_VALUE, e.c.rank, franchise, strict, shared)
        }

        val byScore = compareByDescending<Scored> { it.score }.thenBy { it.yearGap }.thenBy { it.rank }
        val head = scored.filter { it.franchise }.sortedWith(compareBy<Scored> { it.yearGap }.thenBy { it.rank }) +
            scored.filter { !it.franchise && it.strict }.sortedWith(byScore)
        val tail = if (head.size >= RELAX_BELOW) emptyList()
        else scored.filter { !it.franchise && !it.strict && it.shared >= 1 }.sortedWith(byScore)
        PerfLog.log("related $seedKey: content pool ${pool2.size} from ${pool.gots.size} pages, +${PerfLog.now() - t0}ms")
        return (head + tail).map { it.meta }
    }

    /** A related title's artwork addresses, for titles MetaHub can't serve by id (nothing is fetched). */
    private fun rememberArt(row: List<Meta>) {
        for (m in row) {
            val p = m.preview
            if (p.id.startsWith("tt")) continue
            val key = Stremio.key(p.type, p.id)
            TitleLogos.put(key, p.logo?.takeIf { it.isNotBlank() })
            TitleBackdrops.put(key, p.background?.takeIf { it.isNotBlank() })
        }
    }

    // ── Which addons to ask ──

    /** Addons whose pages failed lately, until when (one bad addon then costs one wait, not one per title). */
    private val down = ConcurrentHashMap<String, Long>()

    private fun isDown(base: String): Boolean {
        val until = down[base] ?: return false
        if (now() < until) return true
        down.remove(base)
        return false
    }

    /** Try again: the addons this seed's row would ask (and the public Cinemeta) are no longer resting. */
    private fun forgive(type: String) {
        val installed = addons()
        SimilarCatalogs.sources(installed, type).forEach { down.remove(it.addon.base) }
        GenreCatalogs.sources(installed, type).forEach { down.remove(it.addon.base) }
        down.remove(PUBLIC_CINEMETA_BASE)
        cinemetaFailedAt = 0L
    }

    private fun markDown(base: String) {
        down[base] = now() + DOWN_MS
        PerfLog.log("related: $base didn't answer, skipped for ${DOWN_MS / 60_000} min")
    }

    private val cinemetaLock = Mutex()
    @Volatile private var cinemeta: Addon? = null
    @Volatile private var cinemetaFailedAt = 0L
    /** The last read of the public Cinemeta's manifest got no answer (not: an answer that wasn't Cinemeta's). */
    @Volatile private var cinemetaUnreachable = false

    /** Stremio's own Cinemeta, read once per session (a failed read is retried after a minute). */
    private suspend fun publicCinemeta(): Addon? {
        cinemeta?.let { return it }
        return cinemetaLock.withLock {
            cinemeta ?: run {
                if (cinemetaFailedAt != 0L && now() - cinemetaFailedAt < 60_000L) return@run null
                val body = try {
                    withTimeoutOrNull(pageTimeoutMs) { fetchText(CINEMETA_MANIFEST) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val addon = body?.let {
                    try {
                        val o = JsonParser.parseString(it).asJsonObject
                        Addon(CINEMETA_MANIFEST, StremioClient.parseManifest(o), rawManifest = o.toString())
                            .takeIf { a -> a.manifest.id == GenreCatalogs.CINEMETA_ID }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (addon == null) {
                    cinemetaFailedAt = now()
                    cinemetaUnreachable = body == null
                }
                cinemeta = addon
                addon
            }
        }
    }

    // ── Catalog pages ──

    /** One genre page (from [skip] on), from the session cache or the addon. Null when it didn't answer. */
    private suspend fun genrePage(src: GenreCatalogs.Source, type: String, genre: String, skip: Int = 0): CatalogMetas? {
        val key = listOf(src.addon.base, type, src.catalog.id, genre, skip.toString()).joinToString("\u0000")
        val extra = if (skip > 0) linkedMapOf("genre" to genre, "skip" to skip.toString()) else mapOf("genre" to genre)
        val label = "${src.addon.manifest.name} $type/${src.catalog.id}/$genre" + (if (skip > 0) " from $skip" else "")
        return page(key) { fetchPage(src.addon.url("catalog", type, src.catalog.id, extra), type, label) }
    }

    /** One similar answer for [id], from the session cache or the addon. Null when it didn't answer. */
    private suspend fun similarPage(src: SimilarCatalogs.Source, type: String, id: String): CatalogMetas? {
        val key = listOf(src.addon.base, type, src.catalog.id, SimilarCatalogs.EXTRA, id).joinToString("\u0000")
        val url = src.addon.url("catalog", type, src.catalog.id, mapOf(SimilarCatalogs.EXTRA to id))
        return page(key) { fetchPage(url, type, "${src.addon.manifest.name} $type/${src.catalog.id}/similar=$id") }
    }

    private suspend fun page(key: String, fetch: suspend () -> CatalogMetas?): CatalogMetas? {
        pages[key]?.let { return it }
        val lock = pageLocks.getOrPut(key) { Mutex() }
        // Two rows asking for the same page at once: the second waits for the first's answer.
        return lock.withLock {
            pages[key] ?: fetch()?.also { pages[key] = it }
        }
    }

    private suspend fun fetchPage(url: String, type: String, label: String): CatalogMetas? {
        val t = PerfLog.now()
        val got = gate.withPermit {
            try {
                withTimeoutOrNull(pageTimeoutMs) {
                    val body = fetchText(url)
                    if (body == null) null else withContext(Dispatchers.IO) { parseCatalogPage(body, type) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        PerfLog.log("related page $label: " + (got?.let { "${it.metas.size} titles" } ?: "no answer") + ", +${PerfLog.now() - t}ms")
        return got
    }

    // ── The day-old copy on disk ──

    private fun file(seedKey: String): File? = dir?.let { File(it, sha1(seedKey) + ".json") }

    /** [metas]: the row's titles in full, for the IMDb ids the previews may not carry. */
    private fun persist(seedKey: String, saved: Saved, metas: List<Meta>) {
        val f = file(seedKey) ?: return
        val d = f.parentFile ?: return
        try {
            d.mkdirs()
            val o = JsonObject().apply {
                addProperty("v", FORMAT)
                addProperty("seed", seedKey)
                addProperty("savedAt", saved.at)
                saved.via?.let { addProperty("via", it.name) }
                addProperty("noSimilar", saved.noSimilar)
                add("sources", JsonArray().also { a -> saved.bases.forEach { a.add(it) } })
                add("items", JsonArray().also { a -> metas.forEach { a.add(previewJson(it.preview, it.imdbId ?: it.preview.imdbId)) } })
            }
            // Its own temporary file, then moved over the old copy (renameTo won't replace a file everywhere).
            val tmp = File(d, "${f.name}.${System.nanoTime()}.tmp")
            tmp.writeText(o.toString())
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
            if (pruned.compareAndSet(false, true)) prune(d)
        } catch (_: Exception) {
            // Only the next start's head start is lost.
        }
    }

    /** Once a run: rows older than a day, writes that never finished, and past [FILES_KEPT]. */
    private fun prune(d: File) {
        // File times are the wall clock's.
        val wall = System.currentTimeMillis()
        val all = d.listFiles().orEmpty()
        all.filter { it.name.endsWith(".tmp") && wall - it.lastModified() > STALE_TMP_MS }.forEach { it.delete() }
        all.filter { it.name.endsWith(".json") }
            .sortedByDescending { it.lastModified() }
            .forEachIndexed { i, f -> if (i >= FILES_KEPT || wall - f.lastModified() > TTL_MS) f.delete() }
    }

    /**
     * The copy kept for [seedKey], in this format only: the rows written before it (v1, from genre
     * pages alone, the "popular this week" rows the owner found unrelated) never come back.
     */
    private fun readSaved(seedKey: String): Saved? {
        val f = file(seedKey) ?: return null
        return try {
            if (!f.isFile) return null
            val o = JsonParser.parseString(f.readText()).asJsonObject
            val version = o.get("v")?.takeIf { it.isJsonPrimitive }?.asInt
            if (version != FORMAT) return null
            if (o.get("seed")?.asString != seedKey) return null
            val type = Stremio.parseKey(seedKey)?.first ?: return null
            val at = o.get("savedAt")?.asLong ?: return null
            val bases = (o.get("sources") as? JsonArray)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()
            val via = o.get("via")?.takeIf { it.isJsonPrimitive }?.asString?.let { v -> RelatedVia.values().firstOrNull { it.name == v } }
            val noSimilar = o.get("noSimilar")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            // Read back through the addons' own parser, like the metas kept on disk.
            val items = (o.get("items") as? JsonArray)
                ?.mapNotNull { e -> (e as? JsonObject)?.let { StremioClient.parsePreview(it, type) } }
                .orEmpty()
            if (items.isEmpty()) null else Saved(at, bases, items, via, noSimilar)
        } catch (_: Exception) {
            null
        }
    }

    /** A preview in the addons' format, so [StremioClient.parsePreview] reads it back. */
    private fun previewJson(p: MetaPreview, imdbId: String?) = JsonObject().apply {
        addProperty("id", p.id)
        addProperty("imdb_id", imdbId)
        addProperty("type", p.type)
        addProperty("name", p.name)
        addProperty("poster", p.poster)
        addProperty("background", p.background)
        addProperty("logo", p.logo)
        addProperty("description", p.description)
        addProperty("releaseInfo", p.releaseInfo)
        addProperty("imdbRating", p.imdbRating)
        add("genres", JsonArray().also { a -> p.genres.forEach { a.add(it) } })
    }

    private companion object {
        /**
         * GET [url] as text, cancellable (a page nobody waits for any more stops downloading). Null for an
         * HTTP error; throws IOException when the network fails.
         */
        private suspend fun httpText(http: OkHttpClient, url: String): String? {
            val call = http.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
            return suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation {
                    try {
                        call.cancel()
                    } catch (_: Throwable) {
                    }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val text = try {
                            response.use { res -> if (res.isSuccessful) res.body?.string() else null }
                        } catch (e: IOException) {
                            if (cont.isActive) cont.resumeWithException(e)
                            return
                        }
                        if (cont.isActive) cont.resume(text)
                    }
                })
            }
        }

        private fun <K, V> lru(max: Int): MutableMap<K, V> = Collections.synchronizedMap(
            object : LinkedHashMap<K, V>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > max
            },
        )

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        private val YEAR = Regex("""\d{4}""")

        private fun year(s: String?): Int? = s?.let { YEAR.find(it)?.value?.toIntOrNull() }

        /** A name compared loosely: case, spaces and punctuation ignored. */
        private fun plain(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

        private val MARKS = Regex("\\p{M}+")

        /** People's names as compared: accents, case, dots and extra spaces ignored ("Timothée" is "Timothee"). */
        private fun names(list: List<String>): Set<String> = list.mapNotNullTo(HashSet()) { n ->
            MARKS.replace(Normalizer.normalize(n, Normalizer.Form.NFKD), "")
                .lowercase().replace(".", "").split(' ').filter { it.isNotEmpty() }.joinToString(" ")
                .ifEmpty { null }
        }

        /** One entry per title: by IMDb id when known (two catalogs can key it differently). */
        private fun titleId(m: Meta): String = m.imdbId ?: m.preview.imdbId ?: m.preview.id

        private fun usable(p: MetaPreview) = !Stremio.isPlaceholder(p) && !p.poster.isNullOrBlank()

        private fun excluded(m: Meta, type: String, ex: Set<String>): Boolean =
            Stremio.key(type, m.preview.id) in ex ||
                (m.imdbId ?: m.preview.imdbId)?.let { Stremio.key(type, it) in ex } == true

        /** [exclude] plus its keys cut to title keys (a caller may hand over episode keys). */
        private fun withTitleKeys(exclude: Set<String>): Set<String> =
            if (exclude.isEmpty()) exclude else exclude + Related.titleKeys(exclude)

        /** Pages in flight at once, per engine. */
        private const val PARALLEL = 3
        private const val DOWN_MS = 15L * 60 * 1000
        private const val CINEMETA_MANIFEST = "https://v3-cinemeta.strem.io/manifest.json"
        /** [CINEMETA_MANIFEST]'s [Addon.base]. */
        private const val PUBLIC_CINEMETA_BASE = "https://v3-cinemeta.strem.io"
        /** The disk copy's format: 2 = similar lists first. 1 (genre pages only) is never read. */
        private const val FORMAT = 3
        private const val LANGUAGE_MS = 14_000L
        /** Titles looked at beyond the ones wanted: some were watched, or are of another kind. */
        private const val SPARE = 6
        /** A finished row is kept on disk this long. */
        private const val TTL_MS = 24L * 60 * 60 * 1000
        private const val STALE_TMP_MS = 60_000L
        /** A similar list with fewer usable titles than this is topped up from the fallback. */
        private const val MIN_SIMILAR = 4
        private const val MOVIE_GENRES = 3
        private const val SERIES_GENRES = 2
        /** Below this many titles that clearly belong, the ones sharing one genre fill in. */
        private const val RELAX_BELOW = 6
        private const val PAGES_KEPT = 80
        private const val RESULTS_KEPT = 64
        private const val FILES_KEPT = 300
        private const val TOP_CAST = 3

        // The fallback's score (see rankPool).
        private const val W_TEXT = 0.45
        private const val W_PEOPLE = 0.20
        private const val W_GENRE = 0.15
        private const val W_YEAR = 0.08
        private const val W_RATING = 0.04
        private const val W_POP = 0.12
        private const val CAST_SHARE = 0.35
        /** A plot this close to the seed's (relative to the pool's best) makes one shared genre enough. */
        private const val TEXT_MIN = 0.08
        /** Years apart at which the year part has fallen to 1/e. */
        private const val YEAR_SCALE = 8.0

        /** Asked for only when the seed has nothing more telling. */
        private val BROAD = listOf("Drama", "Comedy", "Action")
        /** A seed with one of these only gets titles sharing one of them. */
        private val MUST_SHARE = listOf("Family", "Animation")
        /** Kinds of title: a result with one the seed lacks is dropped. */
        private val EXCLUSIVE = listOf("Animation", "Documentary", "Reality-TV", "Talk-Show", "Game-Show")
    }
}

/**
 * A related title as a row that isn't in the database (negative id, like addon search results), so
 * the existing cards, long-press menus and title pages open it.
 */
fun MetaPreview.toTransientRow(playlistId: Long, index: Int): ChannelEntity = ChannelEntity(
    id = -(index + 1L),
    playlistId = playlistId,
    position = index,
    name = name,
    groupTitle = "",
    logo = poster,
    url = Stremio.key(type, id),
    kind = if (type == Stremio.TYPE_SERIES) Kind.SERIES else Kind.MOVIE,
    rating = imdbRating,
)

/** A catalog answer: its metas, and how many items it held before unreadable ones were dropped (for skip). */
internal class CatalogMetas(val metas: List<Meta>, val rawCount: Int)

/**
 * A catalog answer's metas, read one item at a time with each item's `videos` skipped: Cinemeta's
 * series pages inline every episode (~600 KB a page), and none of it is needed here. An item that
 * carries its IMDb id only as `_imdbId` (AIOMetadata's similar answers) gets it as `imdb_id`. Null
 * when the text isn't a catalog answer.
 */
internal fun parseCatalogPage(body: String, type: String): CatalogMetas? =
    JsonReader(StringReader(body)).use { r ->
        if (r.peek() != JsonToken.BEGIN_OBJECT) return null
        var page: CatalogMetas? = null
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() != "metas" || r.peek() != JsonToken.BEGIN_ARRAY) {
                r.skipValue()
                continue
            }
            val list = ArrayList<Meta>()
            var raw = 0
            r.beginArray()
            while (r.hasNext()) {
                raw++
                if (r.peek() != JsonToken.BEGIN_OBJECT) {
                    r.skipValue()
                    continue
                }
                val o = JsonObject()
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    if (name == "videos") r.skipValue() else o.add(name, JsonParser.parseReader(r))
                }
                r.endObject()
                val known = listOf("imdb_id", "imdbId").any { k -> o.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.startsWith("tt") == true }
                if (!known) {
                    o.get("_imdbId")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.startsWith("tt") }?.let { o.addProperty("imdb_id", it) }
                }
                StremioClient.parseMeta(o, type)?.let { list += it }
            }
            r.endArray()
            page = CatalogMetas(list, raw)
        }
        r.endObject()
        page
    }

/** [parseCatalogPage]'s metas alone. */
internal fun parseCatalogMetas(body: String, type: String): List<Meta>? = parseCatalogPage(body, type)?.metas
