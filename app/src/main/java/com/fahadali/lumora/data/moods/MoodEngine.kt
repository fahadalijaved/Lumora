package com.fahadali.lumora.data.moods

import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.StremioClient
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Calendar
import java.util.Random
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** A mood's titles: [items] best first (at most 20); [failed]: every source failed (offline: Try again). */
data class MoodResult(val items: List<MetaPreview>, val failed: Boolean)

/**
 * A mood's titles over the profile's own catalogs (docs/DESIGN_IDENTITY.md "As built" G.2, G.3):
 *
 * 1. For each type (films and series, or the one asked), up to three of the recipe's genres, in its
 *    order, that the profile's genre catalogs know (one on mobile data; Short & sweet only its
 *    half-hour genres there), each asked through `Related.engine(...).popularIn(type, genre,
 *    exclude, 40)`: the profile's own catalogs, with the public Cinemeta as the fallback and a
 *    15-minute rest for an addon that failed. Exclude = the watched and Continue-watching titles.
 * 2. Merged by title, scored by [MoodRecipes.score]. A title in one of Home's Because-you-watched
 *    rows (read with `Related.engine(...).cached`, never fetched) gets the personal bonus.
 * 3. Short & sweet on Wi-Fi: at most 16 of the best are checked against their SAVED metas (no
 *    network), 4 at a time: a film over 100 minutes or a show with episodes over 32 is dropped; an
 *    unknown runtime stays, without the bonus.
 * 4. Ranked by [MoodRank]: films and series 2:1, films first; a daily shuffle within the top 30
 *    (the top 5 keep their order); 20 returned.
 *
 * Cached per (profile, mood, type): in memory for 30 minutes, on disk
 * (cacheDir/moods/<profileId>/<mood>-<type|all>.json) for 6 hours, written only from a real,
 * non-empty answer, atomically. A cancellation is rethrown and never cached. [MoodResult.failed]
 * only when every source failed and there is no copy on disk; an empty list is "nothing fits".
 *
 * Data only: nothing here fetches artwork. Works on Dispatchers.Default / IO; nothing should wait
 * for it on a loading curtain.
 */
class MoodEngine(private val app: LumoraApp, private val profileId: Long) {

    /**
     * [m]'s titles of [type] (Stremio.TYPE_MOVIE / TYPE_SERIES; null: both). [metered]: on mobile
     * data (one genre per type, no runtime checks). [personalSeeds]: the title keys of Home's
     * Because-you-watched seeds (`Stremio.key(type, id)`).
     */
    suspend fun titles(m: Mood, type: String?, metered: Boolean, personalSeeds: List<String>): MoodResult {
        val key = cacheKey(m, type)
        fresh(key, MEMORY_TTL_MS)?.let { return MoodResult(it, failed = false) }
        val lock = locks.getOrPut(key) { Mutex() }
        return lock.withLock {
            // Someone else's load finished while this one waited.
            fresh(key, MEMORY_TTL_MS)?.let { return@withLock MoodResult(it, failed = false) }
            withContext(Dispatchers.Default) { load(m, type, metered, personalSeeds) }
        }
    }

    /**
     * [m]'s titles of [type] made earlier: from memory (30 minutes), else the copy on disk (6 hours).
     * Never the network. Reads a small file the first time: call it off the main thread where that's
     * easy. Null: none.
     */
    fun cached(m: Mood, type: String?): List<MetaPreview>? {
        val key = cacheKey(m, type)
        fresh(key, MEMORY_TTL_MS)?.let { return it }
        val saved = readDisk(m, type) ?: return null
        // Its own time: titles() still asks again once it is older than 30 minutes.
        memory[key] = Entry(saved.first, saved.second)
        return saved.second
    }

    private fun cacheKey(m: Mood, type: String?) = "$profileId/${m.key}/${type ?: ALL}"

    private fun fresh(key: String, ttl: Long): List<MetaPreview>? {
        val e = memory[key] ?: return null
        val age = System.currentTimeMillis() - e.at
        return if (age in 0..ttl) e.items else null
    }

    private suspend fun load(m: Mood, type: String?, metered: Boolean, personalSeeds: List<String>): MoodResult {
        val t0 = PerfLog.now()
        val recipe = MoodRecipes.of(m)
        val types = if (type == null) listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES) else listOf(type)
        val engine = Related.engine(app, profileId)
        val addons = app.stremioFor(profileId).addons.value
        val asks = types.flatMap { t ->
            MoodRank.genresFor(recipe, t, metered) { g -> knows(addons, t, g) }.map { t to it }
        }
        if (asks.isEmpty()) {
            PerfLog.log("mood ${m.key}/${type ?: ALL}: no catalog knows its genres")
            return MoodResult(emptyList(), failed = false)
        }
        val exclude = Related.defaultExclude(app, profileId)
        val answers = coroutineScope {
            asks.map { (t, g) -> async { engine.popularIn(t, g, exclude, PAGE_LIMIT) } }.awaitAll()
        }
        if (answers.all { it == null }) {
            // Every source failed (most likely offline): the copy on disk, else Try again.
            val saved = readDisk(m, type)
            PerfLog.log("mood ${m.key}/${type ?: ALL}: no answer, ${if (saved != null) "the saved copy" else "failed"}")
            return if (saved != null) MoodResult(saved.second, failed = false) else MoodResult(emptyList(), failed = true)
        }
        val merged = MoodRank.merge(answers.filterNotNull())
        val personal = withContext(Dispatchers.IO) { personalKeys(personalSeeds) }
        val year = Calendar.getInstance().get(Calendar.YEAR)
        var scored = merged.mapNotNull { p ->
            MoodRecipes.score(recipe, p, null, year, MoodRank.titleKey(p) in personal)?.let { MoodRank.Scored(p, it) }
        }
        if (m == Mood.SHORT && !metered) scored = checkRuntimes(recipe, scored, personal, year)
        val now = System.currentTimeMillis()
        val items = MoodRank.rank(scored, single = types.size == 1, seed = MoodRank.seed(MoodRank.dayKey(now, TimeZone.getDefault()), m, profileId))
        memory[cacheKey(m, type)] = Entry(now, items)
        if (items.isNotEmpty()) writeDisk(m, type, now, items)
        PerfLog.log("mood ${m.key}/${type ?: ALL}: ${items.size} of ${merged.size} titles, ${asks.size} genres, +${PerfLog.now() - t0}ms")
        return MoodResult(items, failed = false)
    }

    /** Whether [type]'s genre catalogs (or the public Cinemeta the engine falls back to) know [genre]. */
    private fun knows(addons: List<Addon>, type: String, genre: String): Boolean {
        val own = GenreCatalogs.sources(addons, type)
        if (own.any { GenreCatalogs.match(genre, it.options) != null }) return true
        val hasCinemeta = own.any { it.addon.manifest.id == GenreCatalogs.CINEMETA_ID }
        return !hasCinemeta && GenreCatalogs.match(genre, MoodRank.cinemetaGenres(type)) != null
    }

    /** The title keys in Home's Because-you-watched rows ([seeds]), from their saved copies only. */
    private fun personalKeys(seeds: List<String>): Set<String> {
        if (seeds.isEmpty()) return emptySet()
        val engine = Related.engine(app, profileId)
        val out = HashSet<String>()
        for (seed in seeds.distinct()) {
            val row = try {
                engine.cached(seed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: continue
            row.forEach { out += MoodRank.titleKey(it) }
        }
        return out
    }

    /**
     * Short & sweet on Wi-Fi: the best [RUNTIME_CHECKS] checked against their saved metas, [RUNTIME_PARALLEL]
     * at a time. Too long: dropped; fits: scored again with the runtime (its bonus); unknown: kept.
     */
    private suspend fun checkRuntimes(
        recipe: MoodRecipes.Recipe,
        scored: List<MoodRank.Scored>,
        personal: Set<String>,
        year: Int,
    ): List<MoodRank.Scored> {
        val repo = app.stremioFor(profileId)
        val sorted = MoodRank.sort(scored)
        val head = sorted.take(RUNTIME_CHECKS)
        val checked = HashMap<MetaPreview, Int?>()
        for (chunk in head.chunked(RUNTIME_PARALLEL)) {
            val got = coroutineScope {
                chunk.map { s ->
                    async(Dispatchers.IO) {
                        val meta = try {
                            repo.savedMeta(s.preview.type, s.preview.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        s.preview to meta?.let { mt ->
                            TonightPlanner.runtimeMinutes(mt.runtime)
                                ?: mt.videos.firstNotNullOfOrNull { v -> TonightPlanner.runtimeMinutes(v.runtime) }
                        }
                    }
                }.awaitAll()
            }
            got.forEach { (p, rt) -> checked[p] = rt }
        }
        return sorted.mapNotNull { s ->
            if (!checked.containsKey(s.preview)) return@mapNotNull s
            val rt = checked[s.preview] ?: return@mapNotNull s
            MoodRecipes.score(recipe, s.preview, rt, year, MoodRank.titleKey(s.preview) in personal)?.let { MoodRank.Scored(s.preview, it) }
        }
    }

    // ── The copy on disk ──

    private fun file(m: Mood, type: String?): File =
        File(app.cacheDir, "moods/$profileId/${m.key}-${type ?: ALL}.json")

    private fun writeDisk(m: Mood, type: String?, at: Long, items: List<MetaPreview>) {
        val f = file(m, type)
        val dir = f.parentFile ?: return
        try {
            dir.mkdirs()
            val o = JsonObject().apply {
                addProperty("v", FORMAT)
                addProperty("mood", m.key)
                addProperty("type", type ?: ALL)
                addProperty("savedAt", at)
                add("items", JsonArray().also { a -> items.forEach { a.add(MoodRank.previewJson(it)) } })
            }
            // Its own temporary file, then moved over the old copy (renameTo won't replace a file everywhere).
            val tmp = File(dir, "${f.name}.${System.nanoTime()}.tmp")
            tmp.writeText(o.toString())
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        } catch (_: Exception) {
            // Only the next start's head start is lost.
        }
    }

    /** The copy on disk and when it was made, when it is 6 hours old or less. */
    private fun readDisk(m: Mood, type: String?): Pair<Long, List<MetaPreview>>? {
        val f = file(m, type)
        return try {
            if (!f.isFile) return null
            MoodRank.parseSaved(f.readText(), m, type, System.currentTimeMillis(), DISK_TTL_MS)
        } catch (_: Exception) {
            null
        }
    }

    private class Entry(val at: Long, val items: List<MetaPreview>)

    companion object {
        const val MEMORY_TTL_MS = 30 * 60_000L
        const val DISK_TTL_MS = 6 * 60 * 60_000L
        const val PAGE_LIMIT = 40
        const val RUNTIME_CHECKS = 16
        const val RUNTIME_PARALLEL = 4
        private const val FORMAT = 1
        private const val ALL = "all"

        /** Per (profile, mood, type); shared by every engine of the process. */
        private val memory = ConcurrentHashMap<String, Entry>()
        private val locks = ConcurrentHashMap<String, Mutex>()
    }
}

/**
 * The engine's pure parts (unit-tested in MoodEngineRankTest): which genres to ask, merging,
 * ranking, the 2:1 interleave and the daily shuffle, and the copy-on-disk format.
 */
internal object MoodRank {

    /** A title and its [score]. */
    data class Scored(val preview: MetaPreview, val score: Double)

    /** The best this many keep their order through the daily shuffle... */
    const val KEEP_TOP = 5

    /** ...which reorders the rest of this many. */
    const val SHUFFLE_WINDOW = 30

    /** Titles returned. */
    const val LIMIT = 20

    /** Films per series in the interleave. */
    const val FILMS_PER_SERIES = 2

    /**
     * The genres to ask for [type]: the recipe's, in order, that [knows] says a catalog knows; three
     * at most (one when [metered]). Short & sweet on mobile data asks only its half-hour genres.
     */
    fun genresFor(recipe: MoodRecipes.Recipe, @Suppress("UNUSED_PARAMETER") type: String, metered: Boolean, knows: (String) -> Boolean): List<String> {
        val pool = if (recipe.mood == Mood.SHORT && metered) {
            recipe.genres.filter { g -> MoodRecipes.HALF_HOUR_GENRES.any { it.equals(g, ignoreCase = true) } }
        } else recipe.genres
        return pool.filter(knows).take(if (metered) 1 else 3)
    }

    /** Cinemeta's genre lists (its `top` catalogs): what the public fallback can be asked for. */
    fun cinemetaGenres(type: String): List<String> = if (type == Stremio.TYPE_SERIES) SERIES_GENRES else MOVIE_GENRES

    private val MOVIE_GENRES = listOf(
        "Action", "Adventure", "Animation", "Biography", "Comedy", "Crime", "Documentary", "Drama", "Family",
        "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport", "Thriller", "War", "Western",
    )
    private val SERIES_GENRES = MOVIE_GENRES + listOf("Game-Show", "Reality-TV", "Talk-Show")

    /** A title's key across addons: its type and IMDb id (else its own id). */
    fun titleKey(p: MetaPreview): String = Stremio.key(p.type, p.imdbId ?: p.id)

    /** [lists] as one list, each title once (the first time it appears). */
    fun merge(lists: List<List<MetaPreview>>): List<MetaPreview> {
        val seen = HashSet<String>()
        val out = ArrayList<MetaPreview>()
        for (l in lists) for (p in l) {
            val ids = listOfNotNull(Stremio.key(p.type, p.id), p.imdbId?.let { Stremio.key(p.type, it) })
            if (ids.any { it in seen }) continue
            seen += ids
            out += p
        }
        return out
    }

    /** Best first; equal scores keep their order. */
    fun sort(scored: List<Scored>): List<Scored> = scored.sortedByDescending { it.score }

    /**
     * The row: [scored] sorted; films and series interleaved 2:1, films first, unless [single]
     * (one type asked); the daily shuffle ([seed]); [LIMIT] titles.
     */
    fun rank(scored: List<Scored>, single: Boolean, seed: Long, limit: Int = LIMIT): List<MetaPreview> {
        val sorted = sort(scored).map { it.preview }
        val row = if (single) sorted else interleave(
            sorted.filter { it.type != Stremio.TYPE_SERIES },
            sorted.filter { it.type == Stremio.TYPE_SERIES },
        )
        return dailyShuffle(row, seed).take(limit)
    }

    /** Two films, one series, two films... films first; when one kind runs out, the rest of the other. */
    fun interleave(films: List<MetaPreview>, series: List<MetaPreview>): List<MetaPreview> {
        val out = ArrayList<MetaPreview>(films.size + series.size)
        var f = 0
        var s = 0
        while (f < films.size || s < series.size) {
            repeat(FILMS_PER_SERIES) { if (f < films.size) out += films[f++] }
            if (s < series.size) out += series[s++]
            if (f >= films.size) while (s < series.size) out += series[s++]
        }
        return out
    }

    /**
     * Today's order: the first [KEEP_TOP] stay; the rest of the top [SHUFFLE_WINDOW] are shuffled
     * with a Random seeded by [seed] (the same all day), each title only trading places with another
     * of its own type, so the 2:1 rhythm stays. The tail after the window is untouched.
     */
    fun dailyShuffle(row: List<MetaPreview>, seed: Long): List<MetaPreview> {
        val end = minOf(row.size, SHUFFLE_WINDOW)
        if (end - KEEP_TOP < 2) return row
        val out = row.toMutableList()
        val random = Random(seed)
        val byType = (KEEP_TOP until end).groupBy { out[it].type == Stremio.TYPE_SERIES }
        // Fixed order (films, then series) so the same seed always gives the same row.
        for (slots in listOf(byType[false].orEmpty(), byType[true].orEmpty())) {
            val items = slots.map { out[it] }.toMutableList()
            for (i in items.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val t = items[i]
                items[i] = items[j]
                items[j] = t
            }
            slots.forEachIndexed { k, at -> out[at] = items[k] }
        }
        return out
    }

    /** "2026-10-27" in [zone] at [now]: the shuffle's day. */
    fun dayKey(now: Long, zone: TimeZone): String {
        val c = Calendar.getInstance(zone).apply { timeInMillis = now }
        return "%04d-%02d-%02d".format(java.util.Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** The shuffle's seed: the day, the mood and the profile. */
    fun seed(day: String, m: Mood, profileId: Long): Long = "$day/${m.key}/$profileId".hashCode().toLong()

    /** A preview in the addons' format, so StremioClient.parsePreview reads it back. */
    fun previewJson(p: MetaPreview) = JsonObject().apply {
        addProperty("id", p.id)
        addProperty("imdb_id", p.imdbId)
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

    /**
     * A saved copy's time and titles, when [text] is this format, for [m] / [type], and at most
     * [ttl] old at [now]; else null (an empty list is never saved, so never read back either).
     */
    fun parseSaved(text: String, m: Mood, type: String?, now: Long, ttl: Long): Pair<Long, List<MetaPreview>>? {
        val o = JsonParser.parseString(text) as? JsonObject ?: return null
        if (o.get("v")?.takeIf { it.isJsonPrimitive }?.asInt != 1) return null
        if (o.get("mood")?.takeIf { it.isJsonPrimitive }?.asString != m.key) return null
        if (o.get("type")?.takeIf { it.isJsonPrimitive }?.asString != (type ?: "all")) return null
        val at = o.get("savedAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: return null
        if (now - at !in 0L..ttl) return null
        val fallbackType = type ?: Stremio.TYPE_MOVIE
        val items = (o.get("items") as? JsonArray)
            ?.mapNotNull { e -> (e as? JsonObject)?.let { StremioClient.parsePreview(it, fallbackType) } }
            .orEmpty()
        return if (items.isEmpty()) null else at to items
    }
}
