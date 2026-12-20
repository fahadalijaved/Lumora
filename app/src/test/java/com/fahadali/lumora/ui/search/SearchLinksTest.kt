package com.fahadali.lumora.ui.search

import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.data.stremio.Stremio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R3-05 (P36): what a link pasted into Search is (SearchLinks), and that it is never a query. */
class SearchLinksTest {

    private fun play(q: String): List<M3uEntry> {
        val l = SearchLinks.of(q)
        assertTrue("$q should play, was $l", l is SearchLinks.Link.Play)
        return (l as SearchLinks.Link.Play).entries
    }

    private fun title(q: String): String {
        val l = SearchLinks.of(q)
        assertTrue("$q should open a title, was $l", l is SearchLinks.Link.Title)
        return (l as SearchLinks.Link.Title).imdbId
    }

    private fun addon(q: String): String {
        val l = SearchLinks.of(q)
        assertTrue("$q should install an addon, was $l", l is SearchLinks.Link.Addon)
        return (l as SearchLinks.Link.Addon).url
    }

    // ── Play this link ──

    @Test fun aVideoFilePlays() {
        val e = play("https://cdn.example.com/films/big_buck_bunny.mp4")
        assertEquals(1, e.size)
        assertEquals("https://cdn.example.com/films/big_buck_bunny.mp4", e[0].url)
    }

    @Test fun anHlsLinkKeepsItsQuery() {
        val e = play("https://cdn.example.com/hls/two/master.m3u8?token=abc&exp=1700000000")
        assertEquals("https://cdn.example.com/hls/two/master.m3u8?token=abc&exp=1700000000", e[0].url)
    }

    @Test fun rtspAndKodiHeadersPlay() {
        assertEquals("rtsp://192.168.1.20:554/stream1", play("rtsp://192.168.1.20:554/stream1")[0].url)
        val e = play("  https://x.example.org/live/abc.m3u8|User-Agent=Foo  ")
        assertEquals("Foo", e[0].userAgent)
    }

    // ── Open title ──

    @Test fun imdbLinksInEveryShape() {
        assertEquals("tt0111161", title("https://www.imdb.com/title/tt0111161/?ref_=fn_al_tt_1"))
        assertEquals("tt0111161", title("imdb.com/title/tt0111161"))
        assertEquals("tt0111161", title("http://imdb.com/title/tt0111161/"))
        assertEquals("tt0944947", title("https://m.imdb.com/de/title/tt0944947/episodes/?season=1"))
        assertEquals("tt10872600", title("https://www.imdb.com/title/tt10872600/reviews#top"))
    }

    @Test fun aBareImdbId() {
        assertEquals("tt0111161", title("tt0111161"))
        assertEquals("tt0111161", title(" TT0111161 "))
        assertEquals("tt10872600", title("tt10872600"))
    }

    @Test fun stremiosOwnTitleLinksOpenTheTitle() {
        assertEquals("tt0111161", title("stremio:///detail/movie/tt0111161"))
        assertEquals("tt0944947", title("https://web.stremio.com/#/detail/series/tt0944947/tt0944947%3A1%3A1"))
    }

    @Test fun notQuiteAnImdbIdIsText() {
        assertNull(SearchLinks.of("tt123"))
        assertNull(SearchLinks.of("tt0111161 shawshank"))
        assertNull(SearchLinks.of("imdb.com/name/nm0000151"))
    }

    // ── Install addon ──

    @Test fun manifestLinksAreAddons() {
        val torrentio = "https://torrentio.strem.fun/providers=yts,eztv|qualityfilter=480p/manifest.json"
        // The link as pasted: the dialog normalises it (and it carries the addon's settings).
        assertEquals(torrentio, addon(torrentio))
        assertEquals("https://example.com/abc/manifest.json?key=1", addon("https://example.com/abc/manifest.json?key=1"))
        assertEquals("torrentio.strem.fun/manifest.json", addon("torrentio.strem.fun/manifest.json"))
        assertEquals("http://10.0.2.2:8088/stremio/manifest.json", addon("http://10.0.2.2:8088/stremio/manifest.json"))
    }

    @Test fun stremioLinksAreAddons() {
        assertEquals("stremio://torrentio.strem.fun/manifest.json", addon("stremio://torrentio.strem.fun/manifest.json"))
        // Stremio's own install links don't always name manifest.json (normalizeManifestUrl adds it).
        assertEquals("stremio://addon.example.com/abc", addon("stremio://addon.example.com/abc"))
    }

    @Test fun anAddonBeatsPlaying() {
        // An http link: LinkParser would take it too. The manifest is checked first.
        assertTrue(SearchLinks.of("https://v3-cinemeta.strem.io/manifest.json") is SearchLinks.Link.Addon)
        // A DASH manifest is a video, not an addon.
        assertTrue(SearchLinks.of("https://cdn.example.com/live/one/manifest.mpd") is SearchLinks.Link.Play)
    }

    @Test fun aManifestWithoutAHostIsText() {
        assertNull(SearchLinks.of("manifest.json"))
        assertNull(SearchLinks.of("my/manifest.json"))
    }

    // ── Searched as text ──

    @Test fun magnetsAndWordsAreSearches() {
        assertNull(SearchLinks.of("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Example"))
        assertNull(SearchLinks.of("Dune"))
        assertNull(SearchLinks.of("the office"))
        assertNull(SearchLinks.of("24"))
        assertNull(SearchLinks.of("https://"))
        assertNull(SearchLinks.of("stremio:///board"))
    }

    @Test fun aLinkIsNeverAQuery() {
        // SearchR2.isQuery is the one switch: no addon, guide, list, count or recent search.
        assertFalse(SearchR2.isQuery("https://cdn.example.com/films/big_buck_bunny.mp4"))
        assertFalse(SearchR2.isQuery("https://www.imdb.com/title/tt0111161/?ref_=x"))
        assertFalse(SearchR2.isQuery("tt0111161"))
        assertFalse(SearchR2.isQuery("https://torrentio.strem.fun/manifest.json"))
        assertFalse(SearchR2.isQuery("stremio://torrentio.strem.fun/manifest.json"))
        assertFalse(SearchR2.guideQuery("https://cdn.example.com/live/news.m3u8"))
        assertTrue(SearchR2.isQuery("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a"))
        assertTrue(SearchR2.isQuery("Dune"))
        assertTrue(SearchR2.isQuery("tt12"))
    }

    @Test fun theSameTextGetsTheSameAnswer() {
        val q = "https://cdn.example.com/a.mp4"
        assertEquals(SearchLinks.of(q), SearchLinks.of(q))
        assertNull(SearchLinks.of("Dune"))
        assertEquals(SearchLinks.of(q), SearchLinks.of(q))
    }

    // ── The card's lines ──

    @Test fun hostsForTheCard() {
        assertEquals("example.com", SearchLinks.host("https://user:pw@www.example.com:8080/x"))
        assertEquals("torrentio.strem.fun", SearchLinks.host("stremio://torrentio.strem.fun/manifest.json"))
        assertEquals("torrentio.strem.fun", SearchLinks.host("torrentio.strem.fun/manifest.json"))
        assertEquals("10.0.2.2", SearchLinks.host("http://10.0.2.2:8088/stremio/manifest.json"))
        assertEquals("[::1]", SearchLinks.host("rtsp://[::1]:554/s"))
        assertEquals("x.example.org", SearchLinks.host("https://x.example.org/a.m3u8|User-Agent=Foo"))
        assertEquals("cdn.example.com", SearchLinks.host("https://CDN.example.com?x=1"))
        assertNull(SearchLinks.host("stremio:///detail/movie/tt0111161"))
    }

    @Test fun whatPlaysIsSaid() {
        assertEquals("big_buck_bunny · cdn.example.com", SearchLinks.playDetail(play("https://cdn.example.com/films/big_buck_bunny.mp4")))
        // Named after its host (nothing better in the path): the host once.
        assertEquals("cdn.example.com", SearchLinks.playDetail(listOf(M3uEntry("cdn.example.com", "https://cdn.example.com/"))))
        val three = listOf(
            M3uEntry("a", "https://a.example.com/1.m3u8"),
            M3uEntry("b", "https://b.example.com/2.m3u8"),
            M3uEntry("c", "https://c.example.com/3.m3u8"),
        )
        assertEquals("a.example.com, b.example.com, …", SearchLinks.playDetail(three))
        assertEquals("a.example.com, b.example.com", SearchLinks.playDetail(three.take(2)))
        assertNull(SearchLinks.playDetail(emptyList()))
    }

    // ── Open title: film or series ──

    @Test fun theTypeIsWhicheverKnowsTheId() {
        assertEquals(Stremio.TYPE_MOVIE, SearchLinks.titleType("The Shawshank Redemption", null, 0))
        assertEquals(Stremio.TYPE_SERIES, SearchLinks.titleType(null, "Game of Thrones", 73))
        assertEquals(Stremio.TYPE_SERIES, SearchLinks.titleType("  ", "Severance", 0))
        assertNull(SearchLinks.titleType(null, null, 0))
        assertNull(SearchLinks.titleType("", " ", 5))
    }

    @Test fun bothAnswerTheEpisodesDecide() {
        assertEquals(Stremio.TYPE_SERIES, SearchLinks.titleType("Fargo", "Fargo", 51))
        assertEquals(Stremio.TYPE_MOVIE, SearchLinks.titleType("Fargo", "Fargo", 0))
    }
}

/** R2-16 (R3-05): "On now & next" is drawn again on every minute of the clock (SearchR2.untilNextMinute). */
class SearchOnNowClockTest {

    @Test fun justPastTheNextMinute() {
        val minute = 60_000L
        val base = 1_761_552_000_000L // a whole minute
        assertEquals(minute + 1_000L, SearchR2.untilNextMinute(base))
        assertEquals(30_000L + 1_000L, SearchR2.untilNextMinute(base + 30_000L))
        assertEquals(1L + 1_000L, SearchR2.untilNextMinute(base + minute - 1))
    }

    @Test fun aProgrammeEndingOnTheMinuteHasMovedOnByThen() {
        val end = 1_761_555_600_000L // 21:00:00 on some day, a whole minute
        val now = end - 20 * 60_000L - 25_000L // 20 min 25 s left
        assertEquals(20, SearchR2.minutesLeft(end, now))
        // At the next tick the line says one minute less, never the same number twice.
        val next = now + SearchR2.untilNextMinute(now)
        assertEquals(19, SearchR2.minutesLeft(end, next))
    }
}
