package com.fahadali.lumora.data.stremio

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CancellationException

/**
 * One addon catalog as an endless list (Discover), a page per `skip`.
 *
 * The key is the addon's `skip` and the next one is skip + the number of items the addon SENT
 * ([CatalogPage.rawCount]), never the number kept: Cinemeta's skip is positional and its pages come
 * back short (50, 48, 49) because it filters items out on its side, so counting what we kept (after
 * dropping repeats and placeholders) fell further behind every page, asked for more and more of
 * the same titles and ended up with a page of nothing new that looked like the end.
 *
 * The end is: the addon says `hasMore: false`, an empty page, a page of nothing but titles already
 * shown, or a catalog that can't be paged at all ([pageable]: no "skip" extra). A short page is NOT
 * the end. Pages overlap by a title or so: each `type:id` is listed once. Placeholders ("No
 * results", "Error loading") are dropped. With a [genre], an item that lists genres without it is
 * dropped too (the addon's filter is loose); one that lists none is kept.
 *
 * A failed page is a [LoadResult.Error] (the grid's Try again asks for it again); cancellation is
 * never swallowed.
 */
class CatalogPagingSource(
    /** Re-check each item against this genre (null: no re-check, e.g. "All genres" or a year). */
    private val genre: String? = null,
    /** False when the catalog takes no "skip": its first page is all there is. */
    private val pageable: Boolean = true,
    /** The page at a `skip` (0 = the first page). */
    private val fetch: suspend (skip: Int) -> CatalogPage,
) : PagingSource<Int, MetaPreview>() {

    /**
     * [catalog] of [addon] through [client], asked with [extras] (a genre, the year a "New" catalog
     * needs) plus the skip. The first page is asked without a skip, the way the Home import asks
     * it, so the two share one cached answer.
     */
    constructor(
        client: StremioClient,
        addon: Addon,
        catalog: CatalogDef,
        extras: Map<String, String>,
        genre: String? = null,
    ) : this(
        genre = genre,
        pageable = SKIP in catalog.extras,
        fetch = { skip -> client.catalogPage(addon, catalog, if (skip > 0) extras + (SKIP to skip.toString()) else extras) },
    )

    /** Every `type:id` handed out so far (loads come one after another, never two at once). */
    private val seen = HashSet<String>()

    /** A refresh starts again from the top: a skip in the middle has no meaning for a new answer. */
    override fun getRefreshKey(state: PagingState<Int, MetaPreview>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MetaPreview> {
        val skip = params.key ?: 0
        val page = try {
            fetch(skip)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return LoadResult.Error(e)
        }
        val kept = ArrayList<MetaPreview>(page.items.size)
        var unseen = 0
        for (m in page.items) {
            if (!seen.add(m.type + ":" + m.id)) continue
            unseen++
            if (Stremio.isPlaceholder(m)) continue
            if (genre != null && m.genres.isNotEmpty() && !GenreCatalogs.has(m.genres, genre)) continue
            kept += m
        }
        val end = !pageable ||
            page.hasMore == false ||
            page.rawCount == 0 ||
            (page.items.isNotEmpty() && unseen == 0)
        return LoadResult.Page(
            data = kept,
            prevKey = null,
            nextKey = if (end) null else skip + page.rawCount,
        )
    }

    private companion object {
        const val SKIP = "skip"
    }
}
