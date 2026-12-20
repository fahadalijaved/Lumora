package com.fahadali.lumora.ui.details

import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.stremio.Meta
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Related
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "More like this" on the phone's title page (P16, R2-01): where its titles come from. The page
 * ([DetailsActivity]) asks once, after its own info is drawn, and shows the answer as a poster
 * grid ([PosterGridRow]): the loading indicator while it is asked, the failure line with Try again
 * when every source failed, a quiet line (a series' tab) or nothing (a film) when there are fewer
 * than [MIN_ITEMS]. Posters only, and only for the titles shown: nothing here warms a backdrop.
 */
object RelatedSection {
    /**
     * A title for the grid, with its line under the name ("2021 · Crime") and, for a Stremio
     * title, the preview it was made from (the quick look shows it without asking again).
     */
    class Pick(val row: ChannelEntity, val subtitle: String?, val preview: MetaPreview? = null)

    /** Titles asked for and shown at most. */
    const val LIMIT = 12
    /** Fewer than this is no row (films: no section; series: the tab's quiet line). */
    const val MIN_ITEMS = 3

    private val DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}.*")

    /**
     * A Stremio title's related titles ([Related]: the addon's own similar list first, else the
     * content-ranked fallback), minus what this profile watched or is watching. Null when every
     * source failed. The row made on an earlier visit (a day at most) is used when it still has
     * enough titles: it spares the catalog pages (a series' are ~600 KB each). [retry]: Try
     * again ([RelatedEngine.forTitleResult]).
     */
    suspend fun stremioPicks(app: LumoraApp, playlistId: Long, meta: Meta, retry: Boolean = false): List<Pick>? {
        val engine = Related.engine(app, playlistId)
        val exclude = Related.defaultExclude(app, playlistId)
        val seed = meta.preview
        val saved = withContext(Dispatchers.IO) { engine.cached(Stremio.key(seed.type, seed.id)) }
            ?.filterNot { excluded(it, exclude) }
        val found: List<MetaPreview> = if (saved != null && saved.size >= MIN_ITEMS) {
            saved
        } else {
            val result = engine.forTitleResult(meta, exclude, LIMIT, app.isMetered(), retry = retry)
            if (result.failed) return null
            result.items
        }
        return found.take(LIMIT).mapIndexed { i, m -> Pick(m.toTransientRow(playlistId, i), line(m), m) }
    }

    /** IPTV: the best rated other titles of the same category ("More in <category>"). */
    suspend fun groupPicks(app: LumoraApp, ch: ChannelEntity): List<Pick> {
        val group = ch.groupTitle.takeIf { it.isNotBlank() } ?: return emptyList()
        return app.repository.relatedInGroup(ch.playlistId, ch.kind, group, ch.url, LIMIT)
            .filter { it.url != ch.url && it.id != ch.id }
            .map { Pick(it, Titles.year(it.name)) }
    }

    /** Watched or in Continue watching since the saved row was made ([Related.defaultExclude] keys). */
    private fun excluded(m: MetaPreview, exclude: Set<String>): Boolean =
        Stremio.key(m.type, m.id) in exclude || m.imdbId?.let { Stremio.key(m.type, it) in exclude } == true

    /** "2021 · Crime": the year and the first genre (Discover's line). */
    internal fun line(m: MetaPreview): String? {
        val year = m.releaseInfo?.trim()?.let { r -> if (DATE.matches(r)) r.take(4) else r }?.takeIf { it.isNotEmpty() }
        val genre = m.genres.firstOrNull { it.isNotBlank() }
        return listOfNotNull(year, genre).joinToString(" · ").ifEmpty { null }
    }
}
