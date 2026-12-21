package com.fahadali.lumora.data.stremio

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StremioTest {
    private val manifestJson = """
        {
          "id": "org.example.addon", "name": "Example", "version": "1.2.0",
          "types": ["movie", "series"], "idPrefixes": ["tt"],
          "resources": ["catalog", {"name": "stream", "types": ["movie", "series"], "idPrefixes": ["tt", "kitsu"]}, "meta"],
          "catalogs": [
            {"type": "movie", "id": "top", "name": "Popular", "extra": [{"name": "skip"}, {"name": "genre"}]},
            {"type": "movie", "id": "search", "name": "Search", "extra": [{"name": "search", "isRequired": true}]},
            {"type": "series", "id": "old", "name": "Old style", "extraSupported": ["search"], "extraRequired": []}
          ],
          "behaviorHints": {"configurable": true}
        }
    """.trimIndent()

    private val manifest = StremioClient.parseManifest(JsonParser.parseString(manifestJson).asJsonObject)
    private val addon = Addon("https://addon.example.com/abc/manifest.json?x=1", manifest)

    @Test fun parsesManifest() {
        assertEquals("Example", manifest.name)
        assertEquals(3, manifest.catalogs.size)
        assertEquals(listOf("skip", "genre"), manifest.catalogs[0].extras)
        assertEquals(listOf("search"), manifest.catalogs[1].required)
        assertEquals(listOf("search"), manifest.catalogs[2].extras)
        assertTrue(manifest.configurable)
        // Every extra is described too, required or not.
        assertEquals(listOf(ExtraDef("skip", false, emptyList()), ExtraDef("genre", false, emptyList())), manifest.catalogs[0].extraDefs)
        assertEquals(listOf(ExtraDef("search", true, emptyList())), manifest.catalogs[1].extraDefs)
        assertEquals(listOf(ExtraDef("search", false, emptyList())), manifest.catalogs[2].extraDefs)
    }

    @Test fun `catalog extras keep their options`() {
        // Cinemeta's shape: genres on Popular, years on New (where a genre MUST be given).
        val m = StremioClient.parseManifest(JsonParser.parseString("""
            {"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.14","types":["movie"],"resources":["catalog"],
             "catalogs":[
               {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Sci-Fi"]},{"name":"search"},{"name":"skip"}]},
               {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","isRequired":true,"options":["2026","2025"]},{"name":"skip"}]},
               {"type":"series","id":"legacy","name":"Legacy","genres":["Drama","Comedy"],"extraSupported":["genre","skip"],"extraRequired":["genre"]}
             ]}
        """.trimIndent()).asJsonObject)
        val top = m.catalogs[0].extraDefs!!
        assertEquals(ExtraDef("genre", false, listOf("Action", "Sci-Fi")), top.first { it.name == "genre" })
        assertEquals(emptyList<String>(), top.first { it.name == "search" }.options)
        val year = m.catalogs[1]
        assertEquals(listOf("genre"), year.required)
        assertEquals(ExtraDef("genre", true, listOf("2026", "2025")), year.extraDefs!!.first { it.name == "genre" })
        // The old manifest style: the genres sit on the catalog itself.
        assertEquals(ExtraDef("genre", true, listOf("Drama", "Comedy")), m.catalogs[2].extraDefs!!.first { it.name == "genre" })
        assertEquals(ExtraDef("skip", false, emptyList()), m.catalogs[2].extraDefs!!.first { it.name == "skip" })
    }

    @Test fun `catalogs of two addons with one name are told apart`() {
        val other = Addon("https://other.example/manifest.json", manifest.copy(id = "other", name = "Other"))
        val popular = manifest.catalogs[0]
        val all = listOf(addon to popular, other to popular, addon to manifest.catalogs[2])
        assertEquals("Popular (Example)", Stremio.catalogGroupName(addon, popular, all))
        assertEquals("Popular (Other)", Stremio.catalogGroupName(other, popular, all))
        // Alone with its name (and against itself) it keeps it.
        assertEquals("Popular", Stremio.catalogGroupName(addon, popular, listOf(addon to popular, addon to manifest.catalogs[2])))
        assertEquals("Old style", Stremio.catalogGroupName(addon, manifest.catalogs[2], all))
        // Same name, different type: no clash.
        val series = popular.copy(type = "series")
        assertEquals("Popular", Stremio.catalogGroupName(other, series, all + (other to series)))
    }

    @Test fun `previews carry their IMDb id`() {
        fun preview(json: String) = StremioClient.parsePreview(JsonParser.parseString(json).asJsonObject, "movie")!!
        assertEquals("tt0133093", preview("""{"id":"tt0133093","name":"The Matrix"}""").imdbId)
        assertEquals("tt0133093", preview("""{"id":"tmdb:603","imdb_id":"tt0133093","name":"The Matrix"}""").imdbId)
        assertEquals("tt0133093", preview("""{"id":"tmdb:603","imdbId":"tt0133093","name":"The Matrix"}""").imdbId)
        assertNull(preview("""{"id":"tmdb:603","name":"The Matrix"}""").imdbId)
        assertNull(preview("""{"id":"kitsu:1","imdb_id":"","name":"Cowboy Bebop"}""").imdbId)
    }

    @Test fun resourceSupport() {
        assertTrue(addon.supports("stream", "movie", "tt0111161"))
        assertTrue(addon.supports("stream", "series", "kitsu:1:2"))
        assertFalse(addon.supports("meta", "movie", "kitsu:1"))
        assertFalse(addon.supports("subtitles", "movie", "tt1"))
        assertFalse(addon.supports("stream", "tv", "tt1"))
    }

    @Test fun buildsResourceUrls() {
        assertEquals("https://addon.example.com/abc", addon.base)
        assertEquals("https://addon.example.com/abc/stream/series/tt0944947:1:2.json?x=1", addon.url("stream", "series", "tt0944947:1:2"))
        assertEquals(
            "https://addon.example.com/abc/catalog/movie/top/genre=Science%20Fiction&skip=100.json?x=1",
            addon.url("catalog", "movie", "top", linkedMapOf("genre" to "Science Fiction", "skip" to "100")),
        )
    }

    @Test fun normalizesInstallLinks() {
        assertEquals("https://a.example.org/x/manifest.json", Stremio.normalizeManifestUrl("stremio://a.example.org/x/manifest.json"))
        assertEquals("https://a.example.org/x/manifest.json", Stremio.normalizeManifestUrl(" https://a.example.org/x/ "))
        assertNull(Stremio.normalizeManifestUrl("ftp://nope"))
    }

    @Test fun keysRoundTrip() {
        val k = Stremio.key("series", "tt0944947:1:2")
        assertEquals("stremio:series:tt0944947:1:2", k)
        assertEquals("series" to "tt0944947:1:2", Stremio.parseKey(k))
        assertNull(Stremio.parseKey("http://example.com/a.ts"))
    }

    @Test fun parsesMetaWithVideosAndLinks() {
        val m = StremioClient.parseMeta(
            JsonParser.parseString(
                """{"id":"tt1","type":"series","name":"Show","imdbRating":"8.1","genres":["Drama"],
                   "links":[{"name":"A Person","category":"Cast"}],
                   "videos":[{"id":"tt1:1:1","title":"Pilot","season":1,"episode":1},{"id":"tt1:0:1","name":"Special","season":0,"number":1}]}"""
            ).asJsonObject,
            "series",
        )!!
        assertEquals("8.1", m.preview.imdbRating)
        assertEquals(listOf("A Person"), m.cast)
        assertEquals(2, m.videos.size)
        assertEquals("Special", m.videos[1].title)
        assertEquals(1, m.videos[1].episode)
    }

    @Test fun `non-IMDb ids split into title and episode parts`() {
        assertEquals("tmdb:603" to "", Stremio.splitForImdb("tmdb:603"))
        assertEquals("tmdb:1399" to ":1:2", Stremio.splitForImdb("tmdb:1399:1:2"))
        assertEquals("kitsu:12" to ":5", Stremio.splitForImdb("kitsu:12:5"))
        assertNull(Stremio.splitForImdb("tt0133093"))
        assertNull(Stremio.splitForImdb("tt0944947:1:2"))
        assertNull(Stremio.splitForImdb("not an id"))
    }

    @Test fun `a show's id from an episode's, anime included`() {
        assertEquals("tt0944947", Stremio.showIdOf("tt0944947:1:3"))
        assertEquals("tmdb:1399", Stremio.showIdOf("tmdb:1399:1:3"))
        // No season: two parts off gave "kitsu", and removing one anime removed them all.
        assertEquals("kitsu:7442", Stremio.showIdOf("kitsu:7442:5"))
        assertEquals("mal:21", Stremio.showIdOf("mal:21:1000"))
        // A show's own id stays as it is.
        assertEquals("tt0944947", Stremio.showIdOf("tt0944947"))
        assertEquals("kitsu:7442", Stremio.showIdOf("kitsu:7442"))
        assertEquals("tmdb:1399", Stremio.showIdOf("tmdb:1399"))
    }

    @Test fun `meta keeps the IMDb id of a TMDB-keyed title`() {
        val o = JsonParser.parseString("""{"id":"tmdb:603","imdb_id":"tt0133093","name":"The Matrix","type":"movie"}""").asJsonObject
        assertEquals("tt0133093", StremioClient.parseMeta(o, "movie")?.imdbId)
        val plain = JsonParser.parseString("""{"id":"tt0133093","name":"The Matrix","type":"movie"}""").asJsonObject
        assertEquals("tt0133093", StremioClient.parseMeta(plain, "movie")?.imdbId)
    }

    @Test fun `a meta written back reads the same`() {
        // What StremioRepository keeps on disk: anything lost or changed on the way showed up as a
        // different page on the next open (and an "episodes refreshed" that changed nothing).
        val cast = listOf("Bryan Cranston", "Aaron Paul")
        val writers = listOf("Vince Gilligan")
        val meta = Meta(
            preview = MetaPreview(
                id = "tt0903747", type = "series", name = "Breaking Bad", poster = "https://img.example/p.jpg",
                background = null, logo = "https://img.example/l.png", description = "A chemistry teacher.",
                releaseInfo = "2008-2013", imdbRating = "9.5", genres = listOf("Drama", "Crime"),
                // What the parser fills in from the id.
                imdbId = "tt0903747",
                // The preview's people are the meta's (one source of truth in the parser).
                cast = cast, writers = writers,
            ),
            runtime = "47 min", cast = cast, director = emptyList(),
            videos = listOf(
                Video("tt0903747:1:1", "Pilot", 1, 1, "2008-01-20T00:00:00.000Z", "https://img.example/1.jpg", "It begins.", runtime = "58min"),
                // No title of its own, a special, nothing but an overview.
                Video("tt0903747:0:1", "", 0, 1, null, null, "A special."),
            ),
            trailer = "HhesaQXLuRY", imdbId = "tt0903747", tmdbId = "1396",
            country = "United States", released = "2008-01-20T00:00:00.000Z", status = "Ended",
            writers = writers, awards = "Won 16 Primetime Emmys", certification = "TV-MA",
            castMembers = listOf(CastMember("Bryan Cranston", "Walter White", "https://img.example/c.jpg"), CastMember("Aaron Paul", null, null)),
            trailers = listOf("HhesaQXLuRY", "XZ8daibM3AE", "2ePnBYiuCBU"),
        )
        assertEquals(meta, StremioClient.parseMeta(StremioClient.metaJson(meta), "series"))
        // A TMDB-keyed one with no IMDb id and no trailer.
        val tmdb = meta.copy(preview = meta.preview.copy(id = "tmdb:1396", imdbId = null), trailer = null, imdbId = null, tmdbId = null, trailers = emptyList())
        assertEquals(tmdb, StremioClient.parseMeta(StremioClient.metaJson(tmdb), "series"))
        // ...and through text, as it is stored.
        val text = StremioClient.metaJson(meta).toString()
        assertEquals(meta, StremioClient.parseMeta(JsonParser.parseString(text).asJsonObject, "series"))
    }

    // ── R2-02: people, entities, trailers, episode runtimes ──

    private fun preview(json: String) = StremioClient.parsePreview(JsonParser.parseString(json).asJsonObject, "movie")!!

    @Test fun `catalog items keep their people from the arrays`() {
        // A Cinemeta search item (2026-10-24): top-3 cast, director and writer arrays, imdb_id.
        val p = preview(
            """{"id":"tt1160419","imdb_id":"tt1160419","type":"movie","name":"Dune","releaseInfo":"2021",
               "cast":["Timothée Chalamet","Rebecca Ferguson","Zendaya"],
               "director":["Denis Villeneuve"],"writer":["Jon Spaihts","Denis Villeneuve","Eric Roth"],
               "links":[{"name":"Someone Else","category":"Cast"}]}""",
        )
        assertEquals(listOf("Timothée Chalamet", "Rebecca Ferguson", "Zendaya"), p.cast)
        assertEquals(listOf("Denis Villeneuve"), p.director)
        assertEquals(listOf("Jon Spaihts", "Denis Villeneuve", "Eric Roth"), p.writers)
        assertEquals("tt1160419", p.imdbId)
    }

    @Test fun `catalog items fall back to their links for people`() {
        val p = preview(
            """{"id":"tmdb:438631","imdb_id":"tt1160419","type":"movie","name":"Dune",
               "links":[
                 {"name":"8.0","category":"imdb","url":"https://imdb.com/title/tt1160419"},
                 {"name":"Timothée Chalamet","category":"Cast","url":"stremio:///search?search=Timoth%C3%A9e%20Chalamet"},
                 {"name":"Zendaya","category":"Cast"},
                 {"name":"Denis Villeneuve","category":"Directors"},
                 {"name":"Frank Herbert","category":"Writers"},
                 {"name":"Jon Spaihts","category":"Writer"}
               ]}""",
        )
        assertEquals(listOf("Timothée Chalamet", "Zendaya"), p.cast)
        assertEquals(listOf("Denis Villeneuve"), p.director)
        assertEquals("the singular category too", listOf("Frank Herbert", "Jon Spaihts"), p.writers)
        assertEquals("the imdb_id of a TMDB-keyed item", "tt1160419", p.imdbId)
        // A meta's people are its preview's.
        val m = StremioClient.parseMeta(JsonParser.parseString("""{"id":"tt1","type":"movie","name":"X","director":"A One, B Two"}""").asJsonObject, "movie")!!
        assertEquals("one string of names, as some addons send it", listOf("A One", "B Two"), m.director)
        assertEquals(m.director, m.preview.director)
        // Nobody named: empty, not a crash.
        assertTrue(preview("""{"id":"tt2","name":"Y"}""").cast.isEmpty())
    }

    @Test fun `entities are decoded in one pass`() {
        assertEquals("Deirdre O'Connell", Stremio.decodeEntities("Deirdre O&apos;Connell"))
        assertEquals("Fast & Furious", Stremio.decodeEntities("Fast &amp; Furious"))
        assertEquals("Ocean's Eleven", Stremio.decodeEntities("Ocean&#39;s Eleven"))
        assertEquals("Ocean's Eleven", Stremio.decodeEntities("Ocean&#x27;s Eleven"))
        assertEquals("Amélie", Stremio.decodeEntities("Am&eacute;lie"))
        assertEquals("\"Quoted\" <b>", Stremio.decodeEntities("&quot;Quoted&quot; &lt;b&gt;"))
        assertEquals("a b", Stremio.decodeEntities("a&nbsp;b"))
        // One pass: an escaped entity comes out as the entity, never decoded twice.
        assertEquals("&lt;", Stremio.decodeEntities("&amp;lt;"))
        // Not entities: left exactly as they are.
        assertEquals("Tom & Jerry; again", Stremio.decodeEntities("Tom & Jerry; again"))
        assertEquals("&unknown; &#; &#xZZ; &", Stremio.decodeEntities("&unknown; &#; &#xZZ; &"))
        assertEquals("no entities", Stremio.decodeEntities("no entities"))
    }

    @Test fun `addon text is decoded where the app shows it`() {
        val m = StremioClient.parseMeta(
            JsonParser.parseString(
                """{"id":"tt16426418","type":"movie","name":"Challengers","description":"Tennis &amp; love.",
                   "cast":["Zendaya","Josh O&apos;Connor","Mike Faist"],"writer":["Justin Kuritzkes"],
                   "awards":"Nominated for 2 Golden Globes &amp; more",
                   "app_extras":{"cast":[{"name":"Josh O&apos;Connor","character":"Patrick &quot;Pat&quot;","photo":null}]},
                   "videos":[{"id":"tt16426418","title":"Rock &amp; Roll","overview":"It&#39;s on."}]}"""
            ).asJsonObject,
            "movie",
        )!!
        assertEquals("Tennis & love.", m.preview.description)
        assertEquals(listOf("Zendaya", "Josh O'Connor", "Mike Faist"), m.cast)
        assertEquals("Nominated for 2 Golden Globes & more", m.awards)
        assertEquals(CastMember("Josh O'Connor", "Patrick \"Pat\"", null), m.castMembers.single())
        assertEquals("Rock & Roll", m.videos.single().title)
        assertEquals("It's on.", m.videos.single().overview)
        assertEquals("Fast & Furious", preview("""{"id":"tt0232500","name":"Fast &amp; Furious"}""").name)
    }

    @Test fun `every trailer is kept, in order, and written back`() {
        // Inception on Cinemeta: three trailerStreams, every title the film's own name.
        val m = StremioClient.parseMeta(
            JsonParser.parseString(
                """{"id":"tt1375666","type":"movie","name":"Inception",
                   "trailerStreams":[{"title":"Inception","ytId":"YoHD9XEInc0"},{"title":"Inception","ytId":"8hP9D6kZseM"},
                                     {"title":"Inception","ytId":"YoHD9XEInc0"},{"title":"Inception","ytId":"Qwe6qXFTdgc"}],
                   "trailers":[{"source":"ignored0000","type":"Trailer"}]}"""
            ).asJsonObject,
            "movie",
        )!!
        assertEquals("in order, without repeats", listOf("YoHD9XEInc0", "8hP9D6kZseM", "Qwe6qXFTdgc"), m.trailers)
        assertEquals("the first stays the one trailer", "YoHD9XEInc0", m.trailer)
        val back = StremioClient.parseMeta(JsonParser.parseString(StremioClient.metaJson(m).toString()).asJsonObject, "movie")!!
        assertEquals(m.trailers, back.trailers)
        assertEquals(m, back)
        // The older shape: trailers[].source.
        val old = StremioClient.parseMeta(
            JsonParser.parseString("""{"id":"tt1","type":"movie","name":"X","trailers":[{"source":"aaaaaaaaaaa"},{"source":"bbbbbbbbbbb"}]}""").asJsonObject,
            "movie",
        )!!
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), old.trailers)
        assertEquals("aaaaaaaaaaa", old.trailer)
        // Built by hand with one trailer (src/tv reads Meta.trailer): that one is the list.
        val byHand = Meta(m.preview, null, emptyList(), emptyList(), emptyList(), trailer = "ccccccccccc")
        assertEquals(listOf("ccccccccccc"), byHand.trailers)
        assertEquals(listOf("ccccccccccc"), StremioClient.parseMeta(StremioClient.metaJson(byHand), "movie")!!.trailers)
    }

    @Test fun `an episode's own runtime round trips`() {
        val m = StremioClient.parseMeta(
            JsonParser.parseString(
                """{"id":"tmdb:1396","type":"series","name":"Breaking Bad","runtime":"49 min","videos":[
                     {"id":"tmdb:1396:1:1","name":"Pilot","season":1,"episode":1,"runtime":"59min"},
                     {"id":"tmdb:1396:1:2","name":"Cat's in the Bag...","season":1,"episode":2,"runtime":49},
                     {"id":"tmdb:1396:1:3","name":"...And the Bag's in the River","season":1,"episode":3}]}"""
            ).asJsonObject,
            "series",
        )!!
        assertEquals(listOf("59min", "49", null), m.videos.map { it.runtime })
        assertEquals("49 min", m.runtime)
        val back = StremioClient.parseMeta(JsonParser.parseString(StremioClient.metaJson(m).toString()).asJsonObject, "series")!!
        assertEquals(m.videos, back.videos)
    }

    @Test fun `a copy saved before this round still reads`() {
        // What metaJson wrote before R2-02: one trailer, no episode runtimes, people only on the meta.
        val saved = """{"id":"tt0903747","type":"series","name":"Breaking Bad","poster":null,"background":null,
            "logo":null,"description":"A chemistry teacher.","releaseInfo":"2008–2013","imdbRating":"9.5",
            "genres":["Drama"],"runtime":"49 min","cast":["Bryan Cranston"],"director":[],
            "videos":[{"id":"tt0903747:1:1","title":"Pilot","season":1,"episode":1,"released":null,"thumbnail":null,"overview":null}],
            "trailerStreams":[{"ytId":"HhesaQXLuRY"}],"imdb_id":"tt0903747","country":null,"released":null,
            "status":"Ended","writer":["Vince Gilligan"],"awards":null,"certification":null}"""
        val m = StremioClient.parseMeta(JsonParser.parseString(saved).asJsonObject, "series")!!
        assertEquals("HhesaQXLuRY", m.trailer)
        assertEquals(listOf("HhesaQXLuRY"), m.trailers)
        assertNull(m.videos.single().runtime)
        assertEquals(listOf("Bryan Cranston"), m.cast)
        assertEquals(listOf("Bryan Cranston"), m.preview.cast)
        assertEquals(listOf("Vince Gilligan"), m.preview.writers)
    }

    @Test fun `air dates read both styles`() {
        assertEquals(1555203600000L, com.fahadali.lumora.data.AirDates.parse("2019-04-14T01:00:00.000Z"))
        assertEquals(1555200000000L, com.fahadali.lumora.data.AirDates.parse("2019-04-14"))
        assertNull(com.fahadali.lumora.data.AirDates.parse("soon"))
        assertNull(com.fahadali.lumora.data.AirDates.parse(null))
        org.junit.Assert.assertTrue(com.fahadali.lumora.data.AirDates.upcoming(2_000L, now = 1_000L))
        org.junit.Assert.assertFalse(com.fahadali.lumora.data.AirDates.upcoming(null, now = 1_000L))
    }
}
