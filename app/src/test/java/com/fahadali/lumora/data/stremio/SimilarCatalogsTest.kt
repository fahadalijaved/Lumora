package com.fahadali.lumora.data.stremio

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which catalogs are an addon's own "More like this" ([SimilarCatalogs]), and which ids they are
 * asked with. The manifest is AIOMetadata's (ElfHosted, configured with a TMDB account), trimmed to
 * the shape it sends: a hidden `aiom.similar` catalog per type, `similar` required, with the id
 * prefixes it takes on the catalog itself.
 */
class SimilarCatalogsTest {

    private val prefixes = """["tt","tmdb:","tvdb:","mal:","kitsu:","anilist:","anidb:","tvmaze:"]"""

    private val aiometadataJson = """
        {"id":"org.aiometadata","name":"AIOMetadata","version":"1.12.0","types":["movie","series"],
         "idPrefixes":$prefixes,
         "resources":["catalog",{"name":"meta","types":["movie","series"],"idPrefixes":$prefixes}],
         "catalogs":[
           {"id":"tmdb.trending","type":"movie","name":"Trending","extra":[{"name":"genre","options":["Action","Science Fiction","Thriller"]},{"name":"skip"}],"showInHome":true},
           {"id":"aiom.similar","type":"movie","name":"More Like This","extra":[{"name":"similar","isRequired":true}],"showInHome":false,"idPrefixes":$prefixes},
           {"id":"aiom.similar","type":"series","name":"More Like This","extra":[{"name":"similar","isRequired":true}],"showInHome":false,"idPrefixes":$prefixes},
           {"id":"tmdb.search","type":"movie","name":"Search","extra":[{"name":"search","isRequired":true}],"showInHome":false}
         ]}
    """.trimIndent()

    /** Catalogs that look close but aren't one: an optional similar, and one that also needs a genre. */
    private val lookAlikesJson = """
        {"id":"org.example.lookalikes","name":"Look-alikes","version":"1.0.0","types":["movie"],"resources":["catalog"],
         "catalogs":[
           {"id":"maybe","type":"movie","name":"Maybe similar","extra":[{"name":"similar"},{"name":"skip"}]},
           {"id":"both","type":"movie","name":"Similar by genre","extra":[{"name":"similar","isRequired":true},{"name":"genre","isRequired":true,"options":["Action"]}]},
           {"id":"paged","type":"movie","name":"Similar, paged","extra":[{"name":"similar","isRequired":true},{"name":"skip"}],"idPrefixes":["tmdb:"]}
         ]}
    """.trimIndent()

    /** The older manifest shape: extraSupported / extraRequired. */
    private val oldStyleJson = """
        {"id":"org.example.old","name":"Old","version":"0.1.0","types":["series"],"resources":["catalog"],
         "catalogs":[{"id":"recs","type":"series","name":"Recommended","extraSupported":["similar"],"extraRequired":["similar"]}]}
    """.trimIndent()

    private val cinemetaJson = """
        {"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.14","types":["movie","series"],"idPrefixes":["tt"],
         "resources":["catalog","meta"],
         "catalogs":[
           {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Sci-Fi"]},{"name":"search"},{"name":"skip"}]},
           {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025","2024"],"isRequired":true},{"name":"skip"}],"extraRequired":["genre"]},
           {"type":"series","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025"],"isRequired":true}]},
           {"type":"movie","id":"imdbRating","name":"Featured","extra":[{"name":"genre","options":["Action","Sci-Fi"]},{"name":"skip"}]}
         ]}
    """.trimIndent()

    private fun addon(base: String, json: String, raw: Boolean = true) = Addon(
        "$base/manifest.json",
        StremioClient.parseManifest(JsonParser.parseString(json).asJsonObject),
        rawManifest = if (raw) json else null,
    )

    private val aiom = addon("https://aiometadata.example/stremio/abc", aiometadataJson)
    private val lookAlikes = addon("https://lookalikes.example", lookAlikesJson)
    private val oldStyle = addon("https://old.example", oldStyleJson)
    private val cinemeta = addon("https://cinemeta.example", cinemetaJson)

    private fun seed(id: String, imdbId: String? = id.takeIf { it.startsWith("tt") }) = Meta(
        preview = MetaPreview(
            id = id, type = Stremio.TYPE_MOVIE, name = "The Matrix", poster = null, background = null, logo = null,
            description = null, releaseInfo = "1999", imdbRating = null, genres = listOf("Action", "Sci-Fi"),
        ),
        runtime = null,
        cast = emptyList(),
        director = emptyList(),
        videos = emptyList(),
        imdbId = imdbId,
    )

    @Test fun aiometadataHasOneSourcePerType() {
        val movies = SimilarCatalogs.sources(listOf(cinemeta, aiom), Stremio.TYPE_MOVIE)
        assertEquals(listOf("aiom.similar"), movies.map { it.catalog.id })
        assertEquals("AIOMetadata", movies[0].addon.manifest.name)
        assertEquals(listOf("tt", "tmdb:", "tvdb:", "mal:", "kitsu:", "anilist:", "anidb:", "tvmaze:"), movies[0].idPrefixes)
        val series = SimilarCatalogs.sources(listOf(aiom), Stremio.TYPE_SERIES)
        assertEquals(listOf(Stremio.TYPE_SERIES), series.map { it.catalog.type })
        assertTrue(SimilarCatalogs.sources(listOf(cinemeta), Stremio.TYPE_MOVIE).isEmpty())
        assertTrue(SimilarCatalogs.sources(emptyList(), Stremio.TYPE_MOVIE).isEmpty())
    }

    @Test fun anOptionalSimilarOrAnotherRequiredExtraIsNotOne() {
        // Only "paged": similar required, skip optional. Its prefixes come from the catalog.
        val found = SimilarCatalogs.sources(listOf(lookAlikes), Stremio.TYPE_MOVIE)
        assertEquals(listOf("paged"), found.map { it.catalog.id })
        assertEquals(listOf("tmdb:"), found[0].idPrefixes)
        // The older shape counts too; a catalog that says nothing about prefixes takes any id.
        val old = SimilarCatalogs.sources(listOf(oldStyle), Stremio.TYPE_SERIES)
        assertEquals(listOf("recs"), old.map { it.catalog.id })
        assertNull(old[0].idPrefixes)
    }

    @Test fun theUsersAddonOrderIsKept() {
        val both = SimilarCatalogs.sources(listOf(lookAlikes, aiom), Stremio.TYPE_MOVIE)
        assertEquals(listOf("paged", "aiom.similar"), both.map { it.catalog.id })
    }

    @Test fun withoutTheRawManifestTheParsedCatalogsDecide() {
        val bare = addon("https://aiometadata.example/stremio/abc", aiometadataJson, raw = false)
        val found = SimilarCatalogs.sources(listOf(bare), Stremio.TYPE_MOVIE)
        assertEquals(listOf("aiom.similar"), found.map { it.catalog.id })
        assertNull(found[0].idPrefixes)
        val notOne = addon("https://lookalikes.example", lookAlikesJson, raw = false)
        assertEquals(listOf("paged"), SimilarCatalogs.sources(listOf(notOne), Stremio.TYPE_MOVIE).map { it.catalog.id })
    }

    @Test fun isSimilarCatalogReadsTheRequiredExtras() {
        val byId = aiom.manifest.catalogs.associateBy { "${it.type}/${it.id}" }
        assertTrue(SimilarCatalogs.isSimilarCatalog(byId.getValue("movie/aiom.similar")))
        assertFalse(SimilarCatalogs.isSimilarCatalog(byId.getValue("movie/tmdb.trending")))
        assertFalse(SimilarCatalogs.isSimilarCatalog(byId.getValue("movie/tmdb.search")))
        assertFalse(SimilarCatalogs.isSimilarCatalog(lookAlikes.manifest.catalogs.first { it.id == "maybe" }))
    }

    @Test fun idsToTryAskTheImdbIdFirst() {
        val src = SimilarCatalogs.sources(listOf(aiom), Stremio.TYPE_MOVIE).single()
        assertEquals(listOf("tt0133093"), SimilarCatalogs.idsToTry(src, seed("tt0133093")))
        // A TMDB-keyed seed whose meta knows its IMDb id: tt first, then its own id.
        assertEquals(listOf("tt0133093", "tmdb:603"), SimilarCatalogs.idsToTry(src, seed("tmdb:603", imdbId = "tt0133093")))
        // No IMDb id at all: its own id only.
        assertEquals(listOf("tmdb:603"), SimilarCatalogs.idsToTry(src, seed("tmdb:603", imdbId = null)))
    }

    @Test fun idsToTryFollowTheCatalogsPrefixes() {
        val tmdbOnly = SimilarCatalogs.sources(listOf(lookAlikes), Stremio.TYPE_MOVIE).single()
        assertEquals(listOf("tmdb:603"), SimilarCatalogs.idsToTry(tmdbOnly, seed("tmdb:603", imdbId = "tt0133093")))
        // An IMDb-keyed seed has nothing it takes.
        assertTrue(SimilarCatalogs.idsToTry(tmdbOnly, seed("tt0133093")).isEmpty())
        // Kitsu ids for an addon that only takes tt: the IMDb id it carries.
        val ttOnly = SimilarCatalogs.Source(aiom, aiom.manifest.catalogs.first { it.id == "aiom.similar" }, listOf("tt"))
        assertEquals(listOf("tt0409591"), SimilarCatalogs.idsToTry(ttOnly, seed("kitsu:11", imdbId = "tt0409591")))
    }

    @Test fun browsingNeverGetsASimilarCatalog() {
        // Home rows, the import and Discover read GenreCatalogs; a similar catalog must never be one.
        val all = listOf(cinemeta, aiom, lookAlikes, oldStyle)
        for (type in listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES)) {
            val genre = GenreCatalogs.sources(all, type)
            val years = GenreCatalogs.yearSources(all, type)
            assertTrue(genre.none { SimilarCatalogs.isSimilarCatalog(it.catalog) || "similar" in it.catalog.extras })
            assertTrue(years.none { SimilarCatalogs.isSimilarCatalog(it.catalog) || "similar" in it.catalog.extras })
        }
        // AIOMetadata's genre catalog is still a genre source.
        assertTrue(GenreCatalogs.sources(all, Stremio.TYPE_MOVIE).any { it.catalog.id == "tmdb.trending" })
    }

    @Test fun yearSourcesAreTheNewCatalogs() {
        val movies = GenreCatalogs.yearSources(listOf(aiom, cinemeta), Stremio.TYPE_MOVIE)
        assertEquals(listOf("cinemeta.example/year"), movies.map { it.addon.base.removePrefix("https://") + "/" + it.catalog.id })
        assertEquals(listOf("2026", "2025", "2024"), movies[0].options)
        // The series one only requires genre too (no extraRequired in its shape).
        assertEquals(listOf("2026", "2025"), GenreCatalogs.yearSources(listOf(cinemeta), Stremio.TYPE_SERIES).single().options)
        // Genre catalogs with names are not year catalogs, and year catalogs are not genre sources.
        assertTrue(GenreCatalogs.sources(listOf(cinemeta), Stremio.TYPE_MOVIE).none { it.catalog.id == "year" })
        assertTrue(GenreCatalogs.yearSources(listOf(addon("https://cinemeta.example", cinemetaJson, raw = false)), Stremio.TYPE_MOVIE).isEmpty())
    }
}
