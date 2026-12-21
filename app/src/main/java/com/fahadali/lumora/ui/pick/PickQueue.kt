package com.fahadali.lumora.ui.pick

import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.Facts
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.data.taste.ForYouEngine
import com.fahadali.lumora.data.taste.PlaylistForYou
import com.fahadali.lumora.data.taste.Reason
import com.fahadali.lumora.data.taste.TasteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** One title to put in front of someone, and why. [preview]: a Stremio title's; null on a playlist. */
class PickItem(val ch: ChannelEntity, val preview: MetaPreview?, val reason: Reason?) {
    val series: Boolean get() = ch.kind == Kind.SERIES
}

/** What the picks may be: any kind and length unless narrowed. */
data class PickFilter(val kind: String? = null, val short: Boolean = false) {
    /** [minutes] null: not known, so it can't be promised to be short. */
    fun allows(series: Boolean, minutes: Int?): Boolean = when {
        kind != null && (kind == Kind.SERIES) != series -> false
        !short -> true
        minutes == null -> false
        else -> minutes <= if (series) SHORT_EPISODE_MIN else SHORT_FILM_MIN
    }

    companion object {
        const val SHORT_FILM_MIN = 100
        const val SHORT_EPISODE_MIN = 32
    }
}

/**
 * The titles "Pick for me" goes through, one at a time, for one profile: what fits its taste
 * (data/taste), the best dozen in a different order each time it is opened, and never one it already
 * showed this session. A profile with no taste yet gets what is popular; a playlist, its own shelves.
 */
class PickQueue(private val app: LumoraApp, private val playlistId: Long, private val stremio: Boolean) {

    private var left: MutableList<PickItem>? = null
    /** Set when nothing could be asked (offline), rather than nothing being left. */
    var failed = false
        private set

    /** The next title that [filter] allows; null when there is none ([failed]: nobody answered). */
    suspend fun next(filter: PickFilter): PickItem? {
        val items = left ?: load().also { left = it }
        var asks = RUNTIME_ASKS
        val it = items.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (filter.kind != null && !filter.copy(short = false).allows(item.series, null)) continue
            if (filter.short) {
                val known = app.facts.get(playlistId, item.ch.url)?.runtimeMin
                val minutes = known ?: if (asks-- > 0) runtime(item) else null
                if (!filter.allows(item.series, minutes)) continue
            }
            it.remove()
            shown.getOrPut(playlistId) { ConcurrentHashMap.newKeySet() } += item.ch.url
            return item
        }
        return null
    }

    private suspend fun load(): MutableList<PickItem> {
        val all = if (stremio) stremioItems() else playlistItems()
        val seen = shown[playlistId].orEmpty()
        val fresh = all.filter { it.ch.url !in seen }.ifEmpty { shown.remove(playlistId); all }
        return (fresh.take(TOP).shuffled(Random(System.nanoTime())) + fresh.drop(TOP)).toMutableList()
    }

    private suspend fun stremioItems(): List<PickItem> {
        val mine = ForYouEngine(app, playlistId).picks(app.isMetered())
        if (mine.picks.isNotEmpty()) return mine.picks.mapIndexed { i, p -> PickItem(p.preview.toTransientRow(playlistId, i), p.preview, p.reason) }
        failed = mine.failed
        // Nothing watched yet: well-rated popular ones of a few broad genres.
        val engine = Related.engine(app, playlistId)
        val exclude = Related.defaultExclude(app, playlistId) + TasteStore.of(app).dismissed(playlistId)
        val lists = coroutineScope {
            listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES).flatMap { t -> START_GENRES.map { g -> async { quietly { engine.popularIn(t, g, exclude, 20) } } } }.awaitAll()
        }
        failed = lists.all { it == null }
        return lists.filterNotNull().flatten().distinctBy { it.id }
            .filter { (it.imdbRating?.toDoubleOrNull() ?: 0.0) >= START_RATING && !it.poster.isNullOrBlank() }
            .shuffled()
            .mapIndexed { i, p -> PickItem(p.toTransientRow(playlistId, i), p, null) }
    }

    private suspend fun playlistItems(): List<PickItem> {
        val mine = PlaylistForYou.picks(app, playlistId, limit = 60)
        val rows = mine.ifEmpty {
            val kinds = listOf(Kind.MOVIE, Kind.SERIES)
            (0 until RANDOM_ASKS).mapNotNull { app.repository.randomPick(playlistId, kinds) }.distinctBy { it.url }
        }
        return rows.map { ch -> PickItem(ch, null, if (mine.isEmpty()) null else Reason.Genre(ch.groupTitle)) }
    }

    /** A film's length, or an episode's, from its meta. */
    private suspend fun runtime(item: PickItem): Int? {
        val (type, id) = Stremio.parseKey(item.ch.url) ?: return null
        val meta = quietly { app.stremioFor(playlistId).meta(type, id, saved = true) } ?: return null
        return Facts.runtimeMin(meta.runtime) ?: meta.videos.firstNotNullOfOrNull { Facts.runtimeMin(it.runtime) }
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val TOP = 12
        const val RUNTIME_ASKS = 12
        const val RANDOM_ASKS = 12
        const val START_RATING = 7.0
        val START_GENRES = listOf("Comedy", "Thriller", "Adventure")

        /** What was put in front of each profile since the app started. */
        val shown = ConcurrentHashMap<Long, MutableSet<String>>()
    }
}
