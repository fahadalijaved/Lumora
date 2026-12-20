package com.fahadali.lumora.data.stremio

/**
 * A title's artwork beyond the poster: its logo (the title drawn as a picture, Stremio / Nuvio style)
 * and its backdrop. Stremio addons send them in the meta; for IMDb titles MetaHub (the image CDN
 * Stremio's own catalogs use) has them at fixed addresses, so they're known before any meta loads.
 * Not every title has a logo: a missing one 404s, and callers fall back to the text title.
 */
object TitleArt {
    private const val METAHUB = "https://images.metahub.space"

    /** The IMDb id behind a Stremio key ("stremio:series:tt123:1:2" -> "tt123"), else null. */
    fun imdbId(url: String?): String? {
        val (_, id) = Stremio.parseKey(url ?: return null) ?: return null
        return id.substringBefore(':').takeIf { it.startsWith("tt") }
    }

    /**
     * The logo for a title / episode url: the addon's own when given, else MetaHub's (IMDb ids),
     * else the one its catalog or meta told us about ([TitleLogos], for TMDB-keyed titles). Null
     * for IPTV.
     */
    fun logo(url: String?, metaLogo: String? = null): String? =
        metaLogo?.takeIf { it.isNotBlank() }
            ?: imdbId(url)?.let(::metahubLogo)
            ?: TitleLogos.get(url)

    /** MetaHub's logo for an IMDb id (e.g. from a TMDB title's meta that has no logo of its own). */
    fun metahubLogo(imdbId: String): String = "$METAHUB/logo/medium/$imdbId/img"

    /**
     * The wide backdrop for a title / episode url: the addon's own when given, else MetaHub's (IMDb
     * ids), else the one its catalog or meta told us about ([TitleBackdrops], TMDB-keyed titles -
     * whose page used to open on the sharp poster and then swap to the backdrop).
     */
    fun backdrop(url: String?, metaBackground: String? = null): String? =
        metaBackground?.takeIf { it.isNotBlank() }
            ?: imdbId(url)?.let(::metahubBackdrop)
            ?: TitleBackdrops.get(url)

    /** MetaHub's backdrop for an IMDb id. */
    fun metahubBackdrop(imdbId: String): String = "$METAHUB/background/medium/$imdbId/img"
}
