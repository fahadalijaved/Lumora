package com.fahadali.lumora.data.plugins

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Plugins run for real here: the JVM build of the same QuickJS (quickjs-kt's desktop engine, see
 * the test substitution in app/build.gradle.kts), Lumora's own prelude.js from the assets, and
 * scrapers written for these tests in the shape Nuvio-format scrapers take. No scraper from any
 * repository runs in a test: they are other people's code.
 */
class PluginRuntimeTest {

    private val prelude = File("src/main/assets/plugins/prelude.js").readText()

    /** A web that answers from a map, and remembers what was asked. */
    private class FakeWeb(val pages: Map<String, String>) : PluginHost.Fetcher {
        val asked = mutableListOf<PluginHost.FetchRequest>()
        override suspend fun fetch(request: PluginHost.FetchRequest): PluginHost.FetchResponse {
            asked += request
            val body = pages[request.url] ?: return PluginHost.FetchResponse(
                404, "Not Found", request.url, emptyMap(), ByteArray(0), Charsets.UTF_8, redirected = false,
            )
            return PluginHost.FetchResponse(
                200, "OK", request.url, mapOf("content-type" to "application/json"), body.toByteArray(), Charsets.UTF_8, redirected = false,
            )
        }
    }

    private fun run(code: String, web: PluginHost.Fetcher = FakeWeb(emptyMap()), call: PluginRuntime.Call = MOVIE, timeoutMs: Long = 10_000) =
        runBlocking { PluginRuntime.run("test", code, prelude, call, web, timeoutMs) }

    private fun lent(code: String) =
        PluginRuntime.libsFor(code).map { it to File("src/main/assets/plugins/lib/$it").readText() }

    /**
     * The shape scrapers built with esbuild take (FlixIndia's, 2026-12-21): cheerio under its React
     * Native name, required at the top of the file through the __toESM interop, and crypto-js.
     */
    @Test fun aScraperReadsHtmlWithCheerioAndDecryptsWithCryptoJs() {
        val page = """<ul><li>Size <i>9</i></li><li>File Size <i>1.2 GB</i></li></ul><a id="download" href="https://gen.example/x">go</a>"""
        val web = FakeWeb(mapOf("https://site.example/m/27205" to page))
        val code = """
            var __toESM = (mod) => (mod && mod.__esModule ? mod : { default: mod });
            var import_cheerio = __toESM(require("cheerio-without-node-native"));
            var CryptoJS = require("crypto-js");
            async function getStreams(tmdbId) {
              const ${'$'} = import_cheerio.default.load(await (await fetch('https://site.example/m/' + tmdbId)).text());
              const size = ${'$'}("li").filter((_, el) => ${'$'}(el).text().includes("File Size")).find("i").text().trim();
              const sealed = CryptoJS.AES.encrypt(${'$'}("a#download").attr("href"), "key").toString();
              const url = CryptoJS.AES.decrypt(sealed, "key").toString(CryptoJS.enc.Utf8);
              return [{ name: 'Lent', title: CryptoJS.MD5("a").toString() + ' ' + ${'$'}("li").length, url: url, size: size }];
            }
            module.exports = { getStreams };
        """.trimIndent()
        assertEquals(listOf("cheerio.js", "crypto-js.js"), PluginRuntime.libsFor(code))
        val out = runBlocking { PluginRuntime.run("test", code, prelude, MOVIE, web, 20_000, lent(code)) }
        assertNull(out.error)
        val s = out.streams.single()
        assertEquals("https://gen.example/x", s.url)
        assertEquals("1.2 GB", s.size)
        assertEquals("0cc175b9c0f1b6a831c399e269772661 2", s.title)
    }

    @Test fun aLibraryNobodyLentIsNotAvailable() {
        val out = run(
            """
            var cheerio = require("cheerio");
            async function getStreams() { return []; }
            module.exports = { getStreams };
            """.trimIndent().replace("cheerio", "jsdom"),
        )
        assertTrue(out.error.orEmpty().contains("'jsdom' is not available"))
    }

    @Test fun aScraperFindsStreamsThroughTheHost() {
        val web = FakeWeb(
            mapOf(
                "https://api.example/movie/27205?key=k" to """{"title":"Inception","year":2010}""",
                "https://host.example/embed/Inception-2010" to """{"file":"https://cdn.example/v/abc.m3u8"}""",
            ),
        )
        val out = run(
            """
            async function getStreams(tmdbId, mediaType, season, episode) {
              const info = await (await fetch('https://api.example/movie/' + tmdbId + '?key=k')).json();
              const u = new URL('/embed/' + encodeURIComponent(info.title) + '-' + info.year, 'https://host.example/x/');
              const page = await fetch(u.href, { headers: { Referer: 'https://host.example/' } });
              const data = JSON.parse(await page.text());
              const tag = Buffer.from(String(tmdbId)).toString('base64');
              const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(tag));
              return [{
                name: 'Example', title: info.title + ' (' + info.year + ') ' + mediaType,
                url: data.file, quality: '1080p', size: 1610612736,
                headers: { Referer: 'https://host.example/', 'X-Tag': tag + ':' + new Uint8Array(hash).length },
              }];
            }
            module.exports = { getStreams };
            """.trimIndent(),
            web,
        )
        assertNull(out.error)
        assertEquals(1, out.streams.size)
        val s = out.streams[0]
        assertEquals("https://cdn.example/v/abc.m3u8", s.url)
        assertEquals("Inception (2010) movie", s.title)
        assertEquals("1080p", s.quality)
        assertEquals("1.5 GB", s.size)
        assertEquals("MjcyMDU=:32", s.headers["X-Tag"])
        assertEquals("https://host.example/embed/Inception-2010", web.asked[1].url)
        assertEquals("https://host.example/", web.asked[1].headers["referer"])
    }

    @Test fun seriesGetTheirSeasonAndEpisode() {
        val out = run(
            """
            module.exports.getStreams = async (id, type, s, e) => [{ title: id + ' ' + type + ' ' + s + 'x' + e, url: 'https://x.example/v.mp4' }];
            """.trimIndent(),
            call = PluginRuntime.Call("1396", "tv", 2, 5),
        )
        assertEquals("1396 tv 2x5", out.streams.single().title)
    }

    @Test fun aThrowingScraperAnswersNothingWithItsReason() {
        val out = run("module.exports.getStreams = async () => { throw new Error('site changed'); };")
        assertTrue(out.streams.isEmpty())
        assertEquals("site changed", out.error)
    }

    @Test fun aScraperWithoutGetStreamsSaysSo() {
        val out = run("var nothing = 1;")
        assertTrue(out.streams.isEmpty())
        assertEquals("the scraper has no getStreams", out.error)
    }

    @Test fun aHangingScraperRunsOutOfTime() {
        val out = run("module.exports.getStreams = () => new Promise(() => {});", timeoutMs = 1_500)
        assertTrue(out.streams.isEmpty())
        // Said in the app's language by the Plugins page, not as an English error here.
        assertTrue(out.timedOut)
        assertTrue(out.failed)
    }

    @Test fun aTimerLeftRunningNeverHoldsTheAnswer() {
        val started = System.currentTimeMillis()
        val out = run(
            """
            module.exports.getStreams = async () => {
              setInterval(() => {}, 50);
              await new Promise(r => setTimeout(r, 20));
              return [{ title: 'ok', url: 'https://x.example/v.mp4' }];
            };
            """.trimIndent(),
        )
        assertEquals("ok", out.streams.single().title)
        assertTrue("answered in ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 8_000)
    }

    @Test fun aConsoleIsKept() {
        val out = run("module.exports.getStreams = async () => { console.log('looking', { n: 1 }); return []; };")
        assertTrue(out.log.toString(), out.log.any { it == "log: looking {\"n\":1}" })
    }

    @Test fun streamsThatCannotPlayAreDropped() {
        val out = run(
            """
            module.exports.getStreams = async () => [
              { title: 'no url' },
              { title: 'file', url: 'file:///sdcard/x.mp4' },
              { title: 'magnet', url: 'magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567' },
              { title: 'hash', infoHash: 'ABCDEF0123456789ABCDEF0123456789ABCDEF01', fileIdx: 2 },
            ];
            """.trimIndent(),
        )
        assertEquals(listOf("magnet", "hash"), out.streams.map { it.title })
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", out.streams[1].infoHash)
        assertEquals(2, out.streams[1].fileIdx)
    }

    private companion object {
        val MOVIE = PluginRuntime.Call("27205", "movie", null, null)
    }
}
