package com.fahadali.lumora.data.taste

import android.content.Context
import android.content.SharedPreferences
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.moods.MoodRank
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * "For you" for one Stremio profile: [Taste] over what it watched, and the titles that fit it best.
 *
 * Where they come from: the titles most like its [SEEDS] favourites (Related.engine: the profile's
 * own similar lists, else genre pages ranked by content), and the popular ones of the genres it leans
 * towards. Never one it watched, is watching, saved or turned down. Ranked by [ForYouRank].
 *
 * Kept for [MEMORY_TTL_MS] in memory and [DISK_TTL_MS] on disk, for as long as what it was made from
 * hasn't changed (a title finished, or a "Not for me", makes a new one). Data only, no artwork; works
 * off the main thread, and nothing may wait for it on a curtain.
 */
class ForYouEngine(private val app: LumoraApp, private val profileId: Long) {

    /** [picks] best first; [enough] false: too little watched for a taste yet. [failed]: nobody answered (offline). */
    class Result(val picks: List<Pick>, val enough: Boolean, val failed: Boolean)

    suspend fun picks(metered: Boolean): Result = locks.getOrPut(profileId) { Mutex() }.withLock {
        withContext(Dispatchers.Default) { load(metered) }
    }

    private suspend fun load(metered: Boolean): Result {
        val t0 = PerfLog.now()
        val now = System.currentTimeMillis()
        val bare = signals(now)
        val day = (now + TimeZone.getDefault().getOffset(now)) / DAY_MS
        // What the row is made from: the titles and which way they went. The day too: a new row each day.
        val sign = bare.filter { it.weight != 0.0 }.map { "${it.key}${if (it.weight == SignalRules.LOVED) '!' else if (it.weight > 0) '+' else '-'}" }.sorted().hashCode().toString() + "/$day"
        memory[profileId]?.takeIf { it.sign == sign && now - it.at in 0..MEMORY_TTL_MS }?.let { return Result(it.picks, enough = true, failed = false) }
        readDisk(sign, now)?.let {
            memory[profileId] = Kept(now, sign, it)
            return Result(it, enough = true, failed = false)
        }

        val signals = withFacts(bare, metered)
        val taste = Taste.of(signals)
        if (!taste.known) return Result(emptyList(), enough = false, failed = false)

        val engine = Related.engine(app, profileId)
        val exclude = Related.defaultExclude(app, profileId) + signals.map { it.key } + TasteStore.of(app).dismissed(profileId)
        val seeds = seeds(signals, if (metered) SEEDS_METERED else SEEDS)
        val types = listOf(Stremio.TYPE_MOVIE to 1 - taste.seriesShare, Stremio.TYPE_SERIES to taste.seriesShare)
            .filter { it.second >= 0.12 }.map { it.first }
        val genres = taste.topGenres(if (metered) 1 else 3).ifEmpty { listOf("Drama") }
        val (bySeed, popular) = coroutineScope {
            val similar = seeds.map { s -> async { s to quietly { similarTo(engine, s, exclude, metered) } } }
            val top = types.flatMap { t -> genres.map { g -> async { quietly { engine.popularIn(t, g, exclude, POPULAR_LIMIT) } } } }
            similar.awaitAll() to top.awaitAll()
        }
        if (bySeed.all { it.second == null } && popular.all { it == null }) return Result(emptyList(), enough = true, failed = true)
        val candidates = ForYouRank.candidates(bySeed.mapNotNull { (s, l) -> l?.let { s to it } }, popular.filterNotNull())
            .filter { it.key !in exclude && Stremio.key(it.preview.type, it.preview.id) !in exclude && !it.preview.poster.isNullOrBlank() }
        val picks = ForYouRank.order(taste, candidates, day, LIMIT)
        PerfLog.log(
            "for you: ${picks.size} of ${candidates.size} from ${taste.liked} liked, seeds ${seeds.map { it.name }}, " +
                "leans ${taste.topGenres(4)}, series ${"%.2f".format(java.util.Locale.ROOT, taste.seriesShare)}, +${PerfLog.now() - t0}ms",
        )
        if (picks.isNotEmpty()) {
            memory[profileId] = Kept(now, sign, picks)
            writeDisk(sign, now, picks)
        }
        return Result(picks, enough = true, failed = false)
    }

    // ── What the profile did ──

    /** One signal per title, the most telling thing first: turned down, finished, being watched, ticked, saved. */
    private suspend fun signals(now: Long): List<Signal> {
        val repo = app.repository
        val out = LinkedHashMap<String, Signal>()
        fun add(url: String, name: String?, weight: Double) {
            val key = Related.titleKey(url) ?: return
            if (key !in out) out[key] = Signal(key, name.orEmpty(), Stremio.parseKey(key)?.first == Stremio.TYPE_SERIES, weight)
        }
        for (k in TasteStore.of(app).dismissed(profileId)) add(k, null, SignalRules.DISMISSED)
        // What was said of a title goes before what finishing it suggests.
        for ((k, r) in TasteStore.of(app).ratings(profileId)) add(k, null, if (r == Rating.LOVED) SignalRules.LOVED else SignalRules.FINE)
        withTimeoutOrNull(FILE_WAIT_MS) { repo.history(profileId).loaded() }.orEmpty()
            .take(HISTORY_READ).forEach { add(it.key, it.name, SignalRules.finished(it.finishedAt, now)) }
        for (p in repo.observeContinueWatchingAll(profileId).first()) {
            val (type, id) = Stremio.parseKey(p.url) ?: continue
            val series = type == Stremio.TYPE_SERIES
            val first = series && id.endsWith(":1:1")
            // The show's name, not "Show · Season 1".
            val name = if (series) p.title?.substringBefore(" · ") else p.title
            add(p.url, name?.let(com.fahadali.lumora.ui.common.Titles::clean), SignalRules.watching(p.positionMs, p.durationMs, p.updatedAt, now, series, first))
        }
        app.watchedFor(profileId).keys.value.take(TICKS_READ).forEach { add(it, null, SignalRules.TICKED) }
        repo.observeFavoriteTitles(profileId, listOf(Kind.MOVIE, Kind.SERIES), SAVED_READ).first()
            .forEach { add(it.url, com.fahadali.lumora.ui.common.Titles.clean(it.name), SignalRules.SAVED) }
        return out.values.toList()
    }

    /** [bare] with each title's genres and people: from the facts kept, else its saved meta, else (the strongest few) an addon. */
    private suspend fun withFacts(bare: List<Signal>, metered: Boolean): List<Signal> {
        val said = bare.filter { it.weight != 0.0 }
        val facts = app.facts.getAll(profileId, said.map { it.key })
        val stremio = app.stremioFor(profileId)
        var asks = if (metered) 0 else META_ASKS
        val ordered = said.sortedByDescending { kotlin.math.abs(it.weight) }
        val out = ArrayList<Signal>(ordered.size)
        for (chunk in ordered.chunked(META_PARALLEL)) {
            out += coroutineScope {
                chunk.map { s ->
                    val f = facts[s.key]
                    if (f != null && f.genres.isNotEmpty() && s.name.isNotEmpty()) return@map async { s.copy(genres = f.genres, people = f.people) }
                    val (type, id) = Stremio.parseKey(s.key)!!
                    val ask = asks > 0 && s.weight >= SignalRules.TICKED && f?.genres.isNullOrEmpty()
                    if (ask) asks--
                    async(Dispatchers.IO) {
                        val p = quietly { stremio.savedMeta(type, id) ?: if (ask) stremio.meta(type, id) else null }?.preview
                        s.copy(
                            name = s.name.ifEmpty { p?.name.orEmpty() },
                            genres = f?.genres?.ifEmpty { null } ?: p?.genres.orEmpty(),
                            people = f?.people?.ifEmpty { null } ?: p?.let { it.cast + it.director }.orEmpty(),
                        )
                    }
                }.awaitAll()
            }
        }
        return out
    }

    /**
     * The favourites to look around: the [n] strongest with a name to say. No kind takes more than
     * two thirds while the other has some to give, so a run of films doesn't leave a show out.
     */
    private fun seeds(signals: List<Signal>, n: Int): List<Signal> {
        val able = signals.filter { it.weight >= SignalRules.SAVED && it.name.isNotEmpty() }.sortedByDescending { it.weight }
        val most = (n * 2 + 2) / 3
        val out = ArrayList<Signal>(n)
        for (s in able) if (out.size < n && out.count { it.series == s.series } < most) out += s
        for (s in able) if (out.size < n && s !in out) out += s
        return out
    }

    private suspend fun similarTo(engine: com.fahadali.lumora.data.stremio.RelatedEngine, s: Signal, exclude: Set<String>, metered: Boolean): List<MetaPreview>? {
        withContext(Dispatchers.IO) { engine.cached(s.key) }?.let { return it }
        val (type, id) = Stremio.parseKey(s.key) ?: return null
        val meta = app.stremioFor(profileId).meta(type, id, saved = true) ?: return null
        return engine.forTitle(meta, exclude, SIMILAR_LIMIT, metered)
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // ── The copy on disk ──

    private class Kept(val at: Long, val sign: String, val picks: List<Pick>)

    private fun file() = File(app.cacheDir, "foryou/$profileId.json")

    private fun writeDisk(sign: String, at: Long, picks: List<Pick>) {
        val f = file()
        try {
            f.parentFile?.mkdirs()
            val o = JsonObject().apply {
                addProperty("v", FORMAT)
                addProperty("sign", sign)
                addProperty("savedAt", at)
                add("items", JsonArray().also { a -> for (p in picks) a.add(MoodRank.previewJson(p.preview).apply { reasonTo(this, p.reason) }) })
            }
            val tmp = File(f.parentFile, "${f.name}.${System.nanoTime()}.tmp")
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

    private fun readDisk(sign: String, now: Long): List<Pick>? = try {
        val o = file().takeIf { it.isFile }?.let { JsonParser.parseString(it.readText()) as? JsonObject }
        if (o == null || o.get("v")?.asInt != FORMAT || o.get("sign")?.asString != sign || now - (o.get("savedAt")?.asLong ?: 0) !in 0..DISK_TTL_MS) null
        else (o.get("items") as? JsonArray)?.mapNotNull { e ->
            (e as? JsonObject)?.let { StremioClient.parsePreview(it, Stremio.TYPE_MOVIE)?.let { p -> Pick(p, reasonFrom(it)) } }
        }?.ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60_000L
        const val MEMORY_TTL_MS = 3 * 60 * 60_000L
        const val DISK_TTL_MS = 12 * 60 * 60_000L
        /** Titles made: more than a row, for the picker. */
        const val LIMIT = 60
        private const val SEEDS = 6
        private const val SEEDS_METERED = 2
        private const val SIMILAR_LIMIT = 30
        private const val POPULAR_LIMIT = 40
        private const val HISTORY_READ = 120
        private const val TICKS_READ = 400
        private const val SAVED_READ = 60
        private const val META_ASKS = 10
        private const val META_PARALLEL = 5
        private const val FILE_WAIT_MS = 1_500L
        private const val FORMAT = 1

        private val memory = ConcurrentHashMap<Long, Kept>()
        private val locks = ConcurrentHashMap<Long, Mutex>()

        internal fun reasonTo(o: JsonObject, r: Reason?) {
            when (r) {
                is Reason.Seed -> o.addProperty("whySeed", r.name)
                is Reason.Person -> o.addProperty("whyPerson", r.name)
                is Reason.Genre -> o.addProperty("whyGenre", r.genre)
                null -> Unit
            }
        }

        internal fun reasonFrom(o: JsonObject): Reason? {
            fun s(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
            return s("whySeed")?.let { Reason.Seed(it) } ?: s("whyPerson")?.let { Reason.Person(it) } ?: s("whyGenre")?.let { Reason.Genre(it) }
        }
    }
}

/**
 * "Not for me", per profile: the titles turned down (their keys, the newest [CAP]), in a small prefs
 * file of its own. On the phone only.
 */
class TasteStore private constructor(private val prefs: SharedPreferences) {

    fun dismissed(profileId: Long): Set<String> =
        prefs.getString(KEY + profileId, null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    fun dismiss(profileId: Long, key: String) = write(profileId, listOf(key) + (dismissed(profileId) - key))

    fun undo(profileId: Long, key: String) = write(profileId, (dismissed(profileId) - key).toList())

    /** Loved or fine, as said when they ended ([rate]); newest first. */
    fun ratings(profileId: Long): Map<String, Rating> = RatingLines.read(prefs.getString(RATED + profileId, null))

    /** What was said of [key]: null when nothing was. */
    fun rating(profileId: Long, key: String): Rating? =
        if (key in dismissed(profileId)) Rating.NOT_FOR_ME else ratings(profileId)[key]

    /** One answer a title: the new one takes the old one's place; null takes it back. */
    fun rate(profileId: Long, key: String, rating: Rating?) {
        if (rating == Rating.NOT_FOR_ME) dismiss(profileId, key) else if (key in dismissed(profileId)) undo(profileId, key)
        val kept = rating.takeIf { it != Rating.NOT_FOR_ME }
        prefs.edit().putString(RATED + profileId, RatingLines.with(prefs.getString(RATED + profileId, null), key, kept, CAP)).apply()
    }

    private fun write(profileId: Long, keys: List<String>) =
        prefs.edit().putString(KEY + profileId, keys.take(CAP).joinToString("\n")).apply()

    companion object {
        private const val KEY = "not_for_me_"
        private const val RATED = "rated_"
        private const val CAP = 300

        @Volatile private var made: TasteStore? = null

        fun of(context: Context): TasteStore = made ?: synchronized(this) {
            made ?: TasteStore(context.applicationContext.getSharedPreferences("taste", Context.MODE_PRIVATE)).also { made = it }
        }
    }
}

/**
 * "For you" on an IPTV playlist: the provider's own library, led by the categories they watch from.
 * There are no similar lists there and few genres; what they watched says which shelves are theirs,
 * and the best rated they haven't seen come off those, a few from each in turn.
 */
object PlaylistForYou {

    suspend fun picks(app: LumoraApp, playlistId: Long, limit: Int = 24): List<ChannelEntity> = withContext(Dispatchers.IO) {
        val repo = app.repository
        val now = System.currentTimeMillis()
        val ticks = app.watchedFor(playlistId)
        val no = TasteStore.of(app).dismissed(playlistId)
        val weights = LinkedHashMap<Pair<String, String>, Double>()
        val seen = HashSet<String>()
        suspend fun add(url: String, detailsId: Long?, w: Double) {
            seen += url
            if (w <= 0) return
            val ch = detailsId?.takeIf { it > 0 }?.let { repo.getChannel(it) } ?: repo.channelByUrl(playlistId, url) ?: return
            if (ch.playlistId != playlistId || ch.kind == Kind.LIVE || ch.groupTitle.isBlank()) return
            seen += ch.url
            weights.merge(ch.kind to ch.groupTitle, w, Double::plus)
        }
        withTimeoutOrNull(1_500L) { repo.history(playlistId).loaded() }.orEmpty().take(40)
            .forEach { add(it.key, null, SignalRules.finished(it.finishedAt, now)) }
        repo.observeContinueWatchingAll(playlistId).first().take(24).forEach { p ->
            add(p.url, p.detailsChannelId, SignalRules.watching(p.positionMs, p.durationMs, p.updatedAt, now, series = false, firstEpisode = false).coerceAtLeast(0.0))
        }
        val shelves = weights.entries.sortedByDescending { it.value }.take(SHELVES)
        if (weights.values.sum() < 1.0) return@withContext emptyList()
        val stacks = shelves.map { (k, w) ->
            val n = (limit * w / shelves.sumOf { it.value }).toInt().coerceAtLeast(3)
            repo.relatedInGroup(playlistId, k.first, k.second, "", PER_SHELF).filter { it.url !in seen && it.url !in no && !ticks.isWatched(it.url) }.take(n)
        }
        // One from each shelf in turn, so the first screen isn't all from one.
        val out = LinkedHashMap<String, ChannelEntity>()
        for (i in 0 until (stacks.maxOfOrNull { it.size } ?: 0)) for (s in stacks) s.getOrNull(i)?.let { out.putIfAbsent(it.titleKey ?: it.url, it) }
        out.values.take(limit)
    }

    private const val SHELVES = 5
    private const val PER_SHELF = 40
}
