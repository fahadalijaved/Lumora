package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.fahadali.lumora.data.stremio.GenreCatalogs
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import java.io.IOException

/**
 * The decisions of a Stremio refresh and of the Library sync, kept apart from the database and
 * the network so they can be tested (R1-10). PlaylistRepository does the fetching and the writing.
 */

/** What one catalog gave a refresh. A [Failed] catalog is NOT an empty one: its old rows stay. */
sealed interface CatalogFetch {
    data class Ok(val items: List<MetaPreview>) : CatalogFetch
    data class Failed(val message: String) : CatalogFetch
}

/**
 * One catalog of a refresh, at its place in the new order: the group its rows go under, what it
 * gave, and the rows it showed before (only read for a failed catalog).
 */
data class CatalogSlot(
    val group: String,
    val fetch: CatalogFetch,
    val previous: List<ChannelEntity> = emptyList(),
)

/** No catalog answered: the refresh changes nothing (the transaction rolls back). */
class CatalogsFailedException(message: String, val failures: List<String>) : IOException(message)

object CatalogMerge {

    /**
     * Each slot's rows, in slot order (B8). An [CatalogFetch.Ok] catalog gets its titles (one per
     * id, placeholders dropped) made into rows by [toRow] at position `index * stride + i`. A
     * [CatalogFetch.Failed] one gets back the rows it had, at its NEW index and under its current
     * group name, with id 0 so they are inserted afresh. An Ok catalog that came back empty has no
     * rows: it answered, and it has nothing. Throws [CatalogsFailedException] when not one catalog
     * answered (offline): then nothing is to change at all.
     */
    fun mergeCatalogRows(
        slots: List<CatalogSlot>,
        stride: Int,
        /** What the user reads when nothing answered: the caller's string resource (no English default). */
        unreachableMessage: String,
        toRow: (m: MetaPreview, group: String, position: Int) -> ChannelEntity,
    ): List<List<ChannelEntity>> {
        if (slots.isNotEmpty() && slots.none { it.fetch is CatalogFetch.Ok }) {
            throw CatalogsFailedException(unreachableMessage, slots.mapNotNull { (it.fetch as? CatalogFetch.Failed)?.message })
        }
        return slots.mapIndexed { ci, slot ->
            when (val f = slot.fetch) {
                is CatalogFetch.Ok -> usable(f.items).take(stride).mapIndexed { i, m -> toRow(m, slot.group, ci * stride + i) }
                is CatalogFetch.Failed -> slot.previous.take(stride).mapIndexed { i, r ->
                    r.copy(id = 0, position = ci * stride + i, groupTitle = slot.group)
                }
            }
        }
    }

    /** A catalog's titles as rows are made of them: one per id, the addons' "error" stand-ins left out. */
    fun usable(items: List<MetaPreview>): List<MetaPreview> = items.distinctBy { it.id }.filterNot { Stremio.isPlaceholder(it) }

    // ── "New" (a catalog asked for a year) ──

    private val LEADING_YEAR = Regex("""^\s*(\d{4})""")

    /** The year a release starts with ("2025", "2019–2026", "2024-" -> 2024); null when there is none. */
    fun leadingYear(releaseInfo: String?): Int? = releaseInfo?.let { LEADING_YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /**
     * A year catalog's answer without what is older than last year (B2): Cinemeta's "New" can list a
     * show that started years ago. A title with no year is kept (nothing says it's old).
     */
    fun recentOnly(items: List<MetaPreview>, askedYear: Int): List<MetaPreview> =
        items.filter { m -> leadingYear(m.releaseInfo)?.let { it >= askedYear - 1 } ?: true }

    // ── Genre rows ("Popular in Crime") ──

    /** Rows of a genre the profile has no taste for yet: films. */
    val MOVIE_GENRES = listOf("Action", "Comedy", "Crime", "Sci-Fi", "Horror", "Animation")

    /** ...and series. */
    val SERIES_GENRES = listOf("Drama", "Crime", "Comedy", "Sci-Fi", "Animation", "Reality-TV")

    /** At most this many genre rows per kind. */
    const val GENRES_PER_KIND = 6

    /** A genre picked last time stays while it is still this close to the cut (no flip-flopping 6th row). */
    private const val STICKY = 2

    /**
     * Which genres get a row (B14), in the catalog's own spelling ([options]). The profile's taste
     * first ([taste]: genre -> how much, any spelling), then [defaults] to fill up, at most [max].
     * Stable: a genre picked [previous]ly keeps its place while it stays near the top, so the rows
     * don't reorder or swap on every refresh; newcomers go after. A genre [options] doesn't list is
     * never asked for (the addon would answer its unfiltered list).
     */
    fun pickGenres(
        taste: Map<String, Double>,
        options: List<String>,
        defaults: List<String>,
        previous: List<String> = emptyList(),
        max: Int = GENRES_PER_KIND,
    ): List<String> {
        if (max <= 0 || options.isEmpty()) return emptyList()
        // Taste in the catalog's spelling, two spellings of one genre added together.
        val scores = LinkedHashMap<String, Double>()
        for ((g, w) in taste) {
            if (w <= 0) continue
            val spelled = GenreCatalogs.match(g, options) ?: continue
            scores[spelled] = (scores[spelled] ?: 0.0) + w
        }
        val ranked = scores.entries
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key.lowercase() })
            .map { it.key }
        val candidates = (ranked + defaults.mapNotNull { GenreCatalogs.match(it, options) }).distinctBy { it.lowercase() }
        // A genre picked last time stays while it is in the top [max], or, when the profile has a
        // taste for it, a little below (so two close genres don't swap at every refresh). A mere
        // default never holds out a genre the profile actually watches.
        val kept = previous
            .mapNotNull { p ->
                val i = candidates.indexOfFirst { it.equals(p, ignoreCase = true) }
                val tasted = scores.keys.any { it.equals(p, ignoreCase = true) }
                i.takeIf { it in 0 until max || (tasted && it in 0 until max + STICKY) }
            }
            .distinct()
            .map { candidates[it] }
            .take(max)
        val out = kept.toMutableList()
        for (c in candidates) {
            if (out.size >= max) break
            if (out.none { it.equals(c, ignoreCase = true) }) out += c
        }
        return out
    }
}

// ── Stremio Library <-> My List (B13) ──

/** One title of the account's library, as the sync needs it. [key] is "stremio:<type>:<id>". */
data class AccountTitle(
    val key: String,
    val inLibrary: Boolean,
    val removed: Boolean,
    val mtimeMs: Long?,
    val ctimeMs: Long?,
)

/**
 * What a Library pull changes: favourites to [remove] here (taken out of the Library elsewhere),
 * favourites to [push] to the account (added here, missing there or newer than its removal), and
 * Library titles to [add] here with the date they were added (key -> addedAt).
 */
data class LibraryPlan(
    val remove: List<String>,
    val push: List<String>,
    val add: Map<String, Long>,
)

object LibraryMerge {

    /**
     * [local]: My List here (title key -> when it was added). [account]: the account's library,
     * removals included. [pending]: changes made here that haven't reached the account yet (key ->
     * in the Library). Rules:
     *  - an explicit removal there (a tombstone) that is newer than the local add removes it here;
     *  - a local favourite newer than the tombstone, or that the account doesn't have at all, is
     *    pushed (it never got there, or it was added back here since);
     *  - a Library title missing here is added, dated when it was added there;
     *  - a change still waiting to be sent wins over what the account says.
     * A removal is NEVER inferred from a title being missing: a reinstall would have emptied the
     * user's Stremio Library. A tombstone with no date can't be weighed, so it changes nothing.
     *
     * [confirmed]: the local favourites known to be the account's too (seen in its Library, or
     * added here while signed in); null = all of them (an install from before this was kept). The
     * account marks a title only WATCHED there (never in its Library) as removed as well, so a
     * favourite made here before signing in would have been "removed" by it: an unconfirmed
     * favourite is pushed to the account instead.
     */
    fun plan(
        local: Map<String, Long>,
        account: List<AccountTitle>,
        pending: Map<String, Boolean>,
        now: Long,
        confirmed: Set<String>? = null,
    ): LibraryPlan {
        // One entry per key: in the Library if any copy says so, else the latest removal.
        val byKey = LinkedHashMap<String, AccountTitle>()
        for (a in account) {
            val have = byKey[a.key]
            byKey[a.key] = when {
                have == null -> a
                have.inLibrary -> have
                a.inLibrary -> a
                (a.mtimeMs ?: Long.MIN_VALUE) > (have.mtimeMs ?: Long.MIN_VALUE) -> a
                else -> have
            }
        }
        val remove = ArrayList<String>()
        val push = ArrayList<String>()
        val add = LinkedHashMap<String, Long>()
        for ((key, addedAt) in local) {
            if (key in pending) continue
            val a = byKey[key]
            when {
                a == null -> push += key
                a.inLibrary -> Unit
                a.removed -> {
                    val theirs = confirmed == null || key in confirmed
                    val removedAt = a.mtimeMs
                    when {
                        !theirs -> push += key
                        removedAt == null -> Unit
                        removedAt > addedAt -> remove += key
                        else -> push += key
                    }
                }
                // Neither in the Library nor removed: nothing the account says about My List.
                else -> Unit
            }
        }
        for ((key, a) in byKey) {
            if (!a.inLibrary || key in local || pending[key] == false) continue
            add[key] = a.ctimeMs ?: a.mtimeMs ?: now
        }
        return LibraryPlan(remove, push, add)
    }
}

// ── Removed from Continue watching (B12) ──

/**
 * Titles taken out of Continue watching here, by title key -> when. The Library pull must not
 * bring one back from the account unless it was watched again since (on any device).
 */
object DismissLog {
    /** The account's clock and ours can differ a little; a pull within this of the removal is the same watch. */
    const val SLACK_MS = 5_000L
    private const val KEEP = 200
    private const val MAX_AGE_MS = 365L * 24 * 60 * 60 * 1000

    /** True when an account entry last watched at [lastWatched] is the one that was removed at [dismissedAt]. */
    fun skips(lastWatched: Long, dismissedAt: Long?): Boolean = dismissedAt != null && lastWatched <= dismissedAt + SLACK_MS

    /** Under this, a resume point is "barely started": none is kept (PlaylistRepository.saveProgress's rule too). */
    const val BARELY_STARTED_MS = 30_000L

    /**
     * B12, the other way round: the account's entry for a title is back at (or near) 0:00
     * ([offsetMs] under [BARELY_STARTED_MS]: Stremio's "remove from Continue watching" rewinds it,
     * finishing it there does too) and changed ([mtimeMs], the account's _mtime) after this
     * profile's resume points of it were last saved ([localUpdatedAt], the newest of them). Then
     * those are stale: it was dismissed or finished on another device. No mtime: nothing to weigh.
     */
    fun remoteDismissed(offsetMs: Long, mtimeMs: Long?, localUpdatedAt: Long): Boolean =
        offsetMs < BARELY_STARTED_MS && mtimeMs != null && mtimeMs > localUpdatedAt + SLACK_MS

    /**
     * Which of [rows] (this profile's resume points of ONE title: a film's, or every episode of a
     * show) a pull deletes for an account entry at [offsetMs], changed at [mtimeMs] and last
     * watched at [lastWatchedMs] (the account's state.lastWatched, 0 when it has none): the PLAYED
     * ones (positionMs > 0), when the account changed after every row of the title was saved.
     *
     * - An Up next row (0:00, durationMs 0) stays, and it counts as the title's newest activity:
     *   finishing an episode HERE pushes 0:00 and makes the next one's Up next row in the same
     *   moment, so that finish never takes the show's other resume points with it.
     * - A row saved here after the account's change keeps them all.
     * - The account must have heard of this profile's newest played row ([lastWatchedMs] at or
     *   after it): an account that never got it (watched signed out, with sync off, or offline)
     *   is at 0:00 because it never knew, and a Library add or any other change moves its _mtime.
     *   Those rows are newer than anything the account knows, and stay.
     */
    fun remoteDismissedRows(rows: List<WatchProgressEntity>, offsetMs: Long, mtimeMs: Long?, lastWatchedMs: Long): List<String> {
        val played = rows.filter { it.positionMs > 0 }
        if (played.isEmpty()) return emptyList()
        if (lastWatchedMs + SLACK_MS < played.maxOf { it.updatedAt }) return emptyList()
        val newest = rows.maxOf { it.updatedAt }
        return if (remoteDismissed(offsetMs, mtimeMs, newest)) played.map { it.url }.distinct() else emptyList()
    }

    /** At most [KEEP] entries, the newest, none older than a year. */
    fun prune(map: Map<String, Long>, now: Long): Map<String, Long> =
        map.entries.filter { now - it.value <= MAX_AGE_MS }
            .sortedByDescending { it.value }
            .take(KEEP)
            .associate { it.key to it.value }
}
