package com.fahadali.lumora.data.plugins

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHealthTest {
    @Test fun aPluginThatKeepsFailingGoesLastAndGetsLessTime() {
        val h = PluginHealth(null)
        val all = listOf("a", "b", "c")
        repeat(2) { h.note("a", failed = true) }
        assertEquals(all, h.ordered(all) { it })
        assertEquals(PluginRuntime.TIMEOUT_MS, h.timeoutMs("a"))
        h.note("a", failed = true)
        assertEquals(listOf("b", "c", "a"), h.ordered(all) { it })
        assertEquals(15_000L, h.timeoutMs("a"))
        repeat(5) { h.note("a", failed = true) }
        assertEquals(8_000L, h.timeoutMs("a"))
    }

    @Test fun oneGoodAnswerBringsItBack() {
        val h = PluginHealth(null)
        repeat(9) { h.note("a", failed = true) }
        h.note("a", failed = false)
        assertEquals(0, h.failsOf("a"))
        assertEquals(listOf("a", "b"), h.ordered(listOf("a", "b")) { it })
        assertEquals(PluginRuntime.TIMEOUT_MS, h.timeoutMs("a"))
    }

    @Test fun aFoundLinkIsOpenedAsTheBrowserThatFoundIt() {
        fun one(json: String) = with(Plugins) { PluginStream.parseAll("[$json]").single().toItem("Fox")!! }
        val bare = one("""{"url":"https://a.example/v.mp4"}""")
        assertEquals(mapOf("User-Agent" to PluginHost.BROWSER_UA), bare.headers)
        val own = one("""{"url":"https://a.example/v.mp4","headers":{"user-agent":"Mine","Range":"bytes=0-1","Host":"b","Origin":"https://a.example"}}""")
        assertEquals(mapOf("user-agent" to "Mine", "Origin" to "https://a.example"), own.headers)
        val nested = one("""{"url":"https://a.example/get?f=x.m3u8&t=1","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://r.example/"}}}}""")
        assertEquals("https://r.example/", nested.headers["Referer"])
        assertEquals("hls", nested.manifestType)
        assertEquals("dash", one("""{"url":"https://a.example/play/7","type":"dash"}""").manifestType)
        assertEquals(null, bare.manifestType)
    }

    /** Ten that wait a second each: four at a time would take three. */
    @Test fun manyWaitSideBySide() = runBlocking {
        val prelude = java.io.File("src/main/assets/plugins/prelude.js").readText()
        val code = "module.exports = { getStreams: async function () { await new Promise(function (r) { setTimeout(r, 1000); }); return [{ url: 'https://a.example/v.mp4' }]; } };"
        val web = PluginHost.Fetcher { throw java.io.IOException("no web here") }
        val call = PluginRuntime.Call("603", "movie", null, null)
        PluginRuntime.run("warm", code, prelude, call, web, 20_000)
        val from = System.nanoTime()
        val got = (1..10).map { async { PluginRuntime.run("p$it", code, prelude, call, web, 20_000) } }.awaitAll()
        val ms = (System.nanoTime() - from) / 1_000_000
        assertTrue(got.all { it.streams.size == 1 })
        assertTrue("took $ms ms", ms < 2_600)
    }
}
