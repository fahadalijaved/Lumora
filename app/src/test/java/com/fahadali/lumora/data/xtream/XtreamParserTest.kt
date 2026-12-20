package com.fahadali.lumora.data.xtream

import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.Kind
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.util.Base64

class XtreamParserTest {

    @Test
    fun accountWithStringNumbers() {
        val a = XtreamParser.parseAccount(
            JsonParser.parseString(
                """{"user_info":{"auth":1,"status":"Active","exp_date":"1765152000","max_connections":"2",
                   "active_cons":0,"allowed_output_formats":["m3u8","ts"]},"server_info":{}}"""
            )
        )
        assertTrue(a.authenticated)
        assertEquals(1765152000_000L, a.expiresAt)
        assertEquals(2, a.maxConnections)
        assertEquals(listOf("m3u8", "ts"), a.allowedOutputs)
    }

    @Test
    fun failedAccountAndNullExpiry() {
        val a = XtreamParser.parseAccount(JsonParser.parseString("""{"user_info":{"auth":0,"exp_date":null}}"""))
        assertFalse(a.authenticated)
        assertNull(a.expiresAt)
    }

    @Test
    fun serverErrorBody() {
        assertEquals("user not found", XtreamParser.errorMessage("""{"login":false,"message":"user not found"}"""))
        assertNull(XtreamParser.errorMessage("<html>nope</html>"))
    }

    @Test
    fun streamCursorHandlesMixedTypesAndSkipsBadRows() {
        val json = """[
            {"num":1,"name":"News HD","stream_type":"live","stream_id":101,"stream_icon":"http://l/1.png",
             "epg_channel_id":"news.hd","category_id":"5","tv_archive":1,"tv_archive_duration":"3"},
            {"name":"broken, no id"},
            {"num":2,"name":"Sports","stream_id":"102","stream_icon":"","category_id":5,"tv_archive":0}
        ]"""
        val cursor = XtreamParser.StreamCursor(StringReader(json), Kind.LIVE)
        val a = cursor.next()!!
        val b = cursor.next()!!
        assertNull(cursor.next())
        assertEquals(101L, a.id)
        assertEquals("news.hd", a.epgChannelId)
        assertEquals(3, a.tvArchiveDays)
        assertEquals(102L, b.id)
        assertEquals("5", b.categoryId)
        assertNull(b.icon) // empty string -> null
        assertNull(b.tvArchiveDays)
    }

    @Test
    fun streamCursorOnErrorObjectReturnsNothing() {
        assertNull(XtreamParser.StreamCursor(StringReader("""{"user_info":{"auth":0}}"""), Kind.MOVIE).next())
    }

    @Test
    fun seriesUseSeriesIdAndCover() {
        val s = XtreamParser.StreamCursor(
            StringReader("""[{"name":"Show","series_id":77,"cover":"http://c.jpg","rating":"8.1","category_id":"9"}]"""),
            Kind.SERIES,
        ).next()!!
        assertEquals(77L, s.id)
        assertEquals("http://c.jpg", s.icon)
        assertEquals("8.1", s.rating)
    }

    @Test
    fun seriesInfoObjectAndArrayEpisodeShapes() {
        val objShape = XtreamParser.parseSeriesInfo(
            JsonParser.parseString(
                """{"info":{"name":"Show","backdrop_path":["http://b1.jpg"]},
                    "episodes":{"2":[{"id":"21","episode_num":"2","title":"Two","container_extension":"mkv","season":2},
                                     {"id":"20","episode_num":1,"title":"One","container_extension":"mkv","season":2}],
                                "1":[{"id":"10","episode_num":1,"title":"Pilot","container_extension":"mp4","season":1,
                                      "info":{"duration_secs":"2700","movie_image":"http://e.jpg"}}]}}"""
            )
        )
        assertEquals(listOf(1, 2), objShape.episodes.keys.toList())
        assertEquals(listOf("One", "Two"), objShape.episodes[2]!!.map { it.title })
        assertEquals(2700L, objShape.episodes[1]!![0].durationSecs)
        assertEquals("http://b1.jpg", objShape.backdrop)

        val arrShape = XtreamParser.parseSeriesInfo(
            JsonParser.parseString("""{"info":[],"episodes":[[{"id":5,"episode_num":1,"title":"A","season":1}]]}""")
        )
        assertEquals("mp4", arrShape.episodes[1]!![0].containerExt)
    }

    @Test
    fun vodInfoToleratesEmptyInfoArray() {
        val v = XtreamParser.parseVodInfo(
            JsonParser.parseString("""{"info":[],"movie_data":{"stream_id":5,"container_extension":"mkv","name":"Film"}}""")
        )
        assertEquals("Film", v.name)
        assertEquals("mkv", v.containerExt)
        assertNull(v.plot)
    }

    @Test
    fun trailerIdsFromEveryShapeProvidersSend() {
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId(" dQw4w9WgXcQ "))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("https://www.youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=42"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.youtubeId("http://m.youtube.com/shorts/dQw4w9WgXcQ"))
        assertNull(XtreamParser.youtubeId(""))
        assertNull(XtreamParser.youtubeId("   "))
        assertNull(XtreamParser.youtubeId("0"))
        assertNull(XtreamParser.youtubeId(null))
        assertNull("too short to be an id", XtreamParser.youtubeId("dQw4w9WgXc"))
        assertNull("a word, not an id", XtreamParser.youtubeId("unavailable"))
        assertNull("not YouTube", XtreamParser.youtubeId("https://vimeo.com/watch?v=dQw4w9WgXcQ"))
        assertNull("an id one character too long", XtreamParser.youtubeId("https://youtu.be/dQw4w9WgXcQQ"))
    }

    @Test
    fun vodAndSeriesInfoCarryTheProvidersTrailer() {
        val vod = XtreamParser.parseVodInfo(
            JsonParser.parseString(
                """{"info":{"name":"Film","youtube_trailer":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"},
                    "movie_data":{"stream_id":5,"container_extension":"mkv"}}"""
            )
        )
        assertEquals("dQw4w9WgXcQ", vod.trailer)
        // Panels that leave it blank, or say "0".
        assertNull(XtreamParser.parseVodInfo(JsonParser.parseString("""{"info":{"youtube_trailer":""}}""")).trailer)
        assertNull(XtreamParser.parseVodInfo(JsonParser.parseString("""{"info":{"youtube_trailer":"0"}}""")).trailer)
        assertNull(XtreamParser.parseVodInfo(JsonParser.parseString("""{"info":[]}""")).trailer)
        // Some panels call it "trailer".
        assertEquals("dQw4w9WgXcQ", XtreamParser.parseVodInfo(JsonParser.parseString("""{"info":{"youtube_trailer":"0","trailer":"dQw4w9WgXcQ"}}""")).trailer)

        val series = XtreamParser.parseSeriesInfo(
            JsonParser.parseString("""{"info":{"name":"Show","youtube_trailer":"youtu.be/dQw4w9WgXcQ"},"episodes":{}}""")
        )
        assertEquals("dQw4w9WgXcQ", series.trailer)
        assertNull(XtreamParser.parseSeriesInfo(JsonParser.parseString("""{"info":{"name":"Show"},"episodes":{}}""")).trailer)
    }

    @Test
    fun shortEpgDecodesBase64() {
        val b64 = { s: String -> Base64.getEncoder().encodeToString(s.toByteArray()) }
        val epg = XtreamParser.parseShortEpg(
            JsonParser.parseString(
                """{"epg_listings":[{"title":"${b64("Morning News")}","description":"${b64("Headlines")}",
                    "start_timestamp":"1000","stop_timestamp":"2000"}]}"""
            )
        )
        assertEquals("Morning News", epg.single().title)
        assertEquals(1_000_000L, epg.single().startMs)
    }

    @Test
    fun getPhpLinkIsRecognised() {
        val (base, user, pass) = Xtream.credentialsFromGetPhp(
            "http://example.com:8080/get.php?username=u1&password=p1&type=m3u_plus&output=ts"
        )!!
        assertEquals("http://example.com:8080/", base.toString())
        assertEquals("u1", user)
        assertEquals("p1", pass)
        assertNull(Xtream.credentialsFromGetPhp("http://example.com/list.m3u"))
    }

    @Test
    fun m3uKindFromXtreamStyleUrls() {
        assertEquals(Kind.MOVIE, PlaylistRepository.kindFromUrl("http://h:80/movie/u/p/1.mkv"))
        assertEquals(Kind.SERIES, PlaylistRepository.kindFromUrl("http://h:80/series/u/p/2.mp4"))
        assertEquals(Kind.LIVE, PlaylistRepository.kindFromUrl("http://h:80/u/p/3"))
    }
}
