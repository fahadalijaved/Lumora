package com.fahadali.lumora.data.stremio

import androidx.paging.PagingSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Collections

/**
 * Discover's endless catalog ([CatalogPagingSource]) against fake pages shaped like Cinemeta's:
 * positional skip, pages that come back short (50 / 48 / 49), neighbouring pages that share a title,
 * and a loose genre filter. Pins what made See all stop early or show titles twice.
 */
class CatalogPagingSourceTest {

    private fun meta(id: String, genres: List<String> = emptyList(), name: String = "Title $id", type: String = "movie") =
        MetaPreview(
            id = id, type = type, name = name, poster = null, background = null, logo = null,
            description = null, releaseInfo = null, imdbRating = null, genres = genres,
        )

    private fun ids(from: Int, count: Int) = (from until from + count).map { "tt$it" }

    private fun page(ids: List<String>, hasMore: Boolean? = true, raw: Int = ids.size) =
        CatalogPage(ids.map { meta(it) }, hasMore, raw)

    private fun source(
        pages: Map<Int, CatalogPage>,
        asked: MutableList<Int> = mutableListOf(),
        genre: String? = null,
        pageable: Boolean = true,
    ) = CatalogPagingSource(genre, pageable) { skip ->
        asked += skip
        pages[skip] ?: error("asked for skip=$skip")
    }

    private suspend fun CatalogPagingSource.first() = load(PagingSource.LoadParams.Refresh(null, 50, false))
    private suspend fun CatalogPagingSource.at(key: Int) = load(PagingSource.LoadParams.Append(key, 50, false))

    private fun PagingSource.LoadResult<Int, MetaPreview>.page() = this as PagingSource.LoadResult.Page<Int, MetaPreview>

    @Test fun aShortPageIsNotTheEnd() = runBlocking<Unit> {
        // Cinemeta's second page holds 48 items and still says hasMore: the list goes on, from
        // where the addon's count says (50 + 48), not from how many we kept.
        val s = source(mapOf(0 to page(ids(0, 50)), 50 to page(ids(50, 48)), 98 to page(ids(98, 49))))
        val p0 = s.first().page()
        assertEquals(50, p0.data.size)
        assertEquals(50, p0.nextKey)
        val p1 = s.at(50).page()
        assertEquals(48, p1.data.size)
        assertEquals(98, p1.nextKey)
        val p2 = s.at(98).page()
        assertEquals(49, p2.data.size)
        assertEquals(147, p2.nextKey)
        assertNull(p0.prevKey)
    }

    @Test fun aTitleOnTwoPagesIsShownOnce() = runBlocking<Unit> {
        // skip=49 repeats the last title of the first page.
        val s = source(mapOf(0 to page(ids(0, 50)), 50 to page(listOf("tt49") + ids(50, 49))))
        s.first()
        val p1 = s.at(50).page()
        assertEquals(49, p1.data.size)
        assertTrue(p1.data.none { it.id == "tt49" })
        // The next skip still follows everything the addon sent (50 items), repeat included.
        assertEquals(100, p1.nextKey)
    }

    @Test fun aPageOfOnlyTitlesAlreadyShownIsTheEnd() = runBlocking<Unit> {
        val s = source(mapOf(0 to page(ids(0, 50)), 50 to page(ids(0, 50))))
        s.first()
        val p1 = s.at(50).page()
        assertTrue(p1.data.isEmpty())
        assertNull(p1.nextKey)
    }

    @Test fun hasMoreFalseOrAnEmptyPageIsTheEnd() = runBlocking<Unit> {
        val done = source(mapOf(0 to page(ids(0, 30), hasMore = false))).first().page()
        assertEquals(30, done.data.size)
        assertNull(done.nextKey)

        val s = source(mapOf(0 to page(ids(0, 50), hasMore = null), 50 to page(emptyList(), hasMore = null)))
        assertEquals(50, s.first().page().nextKey)
        val empty = s.at(50).page()
        assertTrue(empty.data.isEmpty())
        assertNull(empty.nextKey)
    }

    @Test fun aCatalogWithoutSkipHasOnePage() = runBlocking<Unit> {
        val asked = mutableListOf<Int>()
        val p = source(mapOf(0 to page(ids(0, 50))), asked, pageable = false).first().page()
        assertEquals(50, p.data.size)
        assertNull(p.nextKey)
        assertEquals(listOf(0), asked)
    }

    @Test fun placeholdersAreDroppedAndTheSkipStillCountsThem() = runBlocking<Unit> {
        val items = listOf(meta("tt1"), meta("error", name = "Error loading"), meta("tt2", name = "No results found"), meta("tt3"))
        val s = CatalogPagingSource { CatalogPage(items, true, 4) }
        val p = s.first().page()
        assertEquals(listOf("tt1", "tt3"), p.data.map { it.id })
        assertEquals(4, p.nextKey)
    }

    @Test fun theGenreIsCheckedAgainButTitlesWithoutGenresStay() = runBlocking<Unit> {
        val items = listOf(
            meta("tt1", listOf("Sci-Fi", "Drama")),
            meta("tt2", listOf("Drama")),
            meta("tt3"),
            meta("tt4", listOf("Science Fiction")),
        )
        val p = CatalogPagingSource(genre = "Sci-Fi") { CatalogPage(items, true, 4) }.first().page()
        assertEquals(listOf("tt1", "tt3", "tt4"), p.data.map { it.id })
        assertEquals(4, p.nextKey)
    }

    @Test fun theSameIdInAnotherTypeIsAnotherTitle() = runBlocking<Unit> {
        val items = listOf(meta("tt1", type = "movie"), meta("tt1", type = "series"))
        val p = CatalogPagingSource { CatalogPage(items, true, 2) }.first().page()
        assertEquals(2, p.data.size)
    }

    @Test fun aFailedPageIsAnErrorAndCancellationIsNotSwallowed() = runBlocking<Unit> {
        val failed = CatalogPagingSource { throw IOException("offline") }.first()
        assertTrue(failed is PagingSource.LoadResult.Error<Int, MetaPreview>)
        assertTrue((failed as PagingSource.LoadResult.Error<Int, MetaPreview>).throwable is IOException)

        try {
            CatalogPagingSource { throw CancellationException("left the page") }.first()
            fail("cancellation was turned into a result")
        } catch (_: CancellationException) {
        }
    }

    @Test fun theFirstPageIsAskedWithoutASkipAndTheRestWithIt() = runBlocking<Unit> {
        val urls = Collections.synchronizedList(mutableListOf<String>())
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            urls += url
            val skip = Regex("skip=(\\d+)").find(url)?.groupValues?.get(1)?.toInt() ?: 0
            val metas = (skip until skip + 3).joinToString(",") { """{"id":"tt$it","type":"movie","name":"Film $it"}""" }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"metas":[$metas],"hasMore":true}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val catalog = CatalogDef("movie", "top", "Popular", extras = listOf("genre", "skip"), required = emptyList())
        val manifest = Manifest(
            id = "com.linvo.cinemeta", name = "Cinemeta", version = "1", description = null, logo = null,
            types = listOf("movie"), idPrefixes = listOf("tt"), catalogs = listOf(catalog),
            resources = listOf(ResourceDef("catalog", null, null)), configurable = false,
        )
        val addon = Addon("https://cinemeta.example/manifest.json", manifest)
        val s = CatalogPagingSource(StremioClient(http), addon, catalog, mapOf("genre" to "Sci-Fi"), genre = null)
        val p0 = s.first().page()
        assertEquals(3, p0.nextKey)
        s.at(3).page()
        assertEquals("https://cinemeta.example/catalog/movie/top/genre=Sci-Fi.json", urls[0])
        assertEquals("https://cinemeta.example/catalog/movie/top/genre=Sci-Fi&skip=3.json", urls[1])
    }
}
