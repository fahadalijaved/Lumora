package com.fahadali.lumora.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader

class M3uParserTest {

    private fun parse(text: String): Pair<M3uHeader?, List<M3uEntry>> {
        var header: M3uHeader? = null
        val out = mutableListOf<M3uEntry>()
        M3uParser().parse(StringReader(text), onHeader = { header = it }) { out += it }
        return header to out
    }

    @Test
    fun parsesBasicExtinfWithAttributes() {
        val (header, entries) = parse(
            """
            #EXTM3U url-tvg="http://epg.example/a.xml.gz,http://epg.example/b.xml" x-tvg-url="http://epg.example/a.xml.gz"
            #EXTINF:-1 tvg-id="bbc1.uk" tvg-name="BBC One" tvg-logo="http://logo/bbc1.png" group-title="UK | News",BBC One HD
            http://stream.example/bbc1.m3u8
            """.trimIndent()
        )
        assertEquals(listOf("http://epg.example/a.xml.gz", "http://epg.example/b.xml"), header!!.epgUrls)
        val e = entries.single()
        assertEquals("BBC One HD", e.name)
        assertEquals("bbc1.uk", e.tvgId)
        assertEquals("http://logo/bbc1.png", e.logo)
        assertEquals("UK | News", e.group)
        assertEquals(-1L, e.duration)
        assertEquals("http://stream.example/bbc1.m3u8", e.url)
    }

    @Test
    fun commaInsideQuotedAttributeIsNotTitleSeparator() {
        val (_, entries) = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-name="News, Weather" group-title="A, B",Title, with comma
            http://x/1.ts
            """.trimIndent()
        )
        val e = entries.single()
        assertEquals("News, Weather", e.tvgName)
        assertEquals("A, B", e.group)
        assertEquals("Title, with comma", e.name)
    }

    @Test
    fun handlesBomSingleQuotesBareValuesAndExtgrp() {
        val (_, entries) = parse(
            "﻿#EXTM3U\n" +
                "#EXTINF:0 tvg-id=abc tvg-logo='http://l/x.png',Chan\n" +
                "#EXTGRP:Sports\n" +
                "http://x/2.ts\n"
        )
        val e = entries.single()
        assertEquals("abc", e.tvgId)
        assertEquals("http://l/x.png", e.logo)
        assertEquals("Sports", e.group)
        assertEquals(0L, e.duration)
    }

    @Test
    fun vlcOptsAndPipeHeaders() {
        val (_, entries) = parse(
            """
            #EXTM3U
            #EXTINF:-1,One
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 (X11)
            #EXTVLCOPT:http-referrer=https://ref.example/
            http://x/one.m3u8
            #EXTINF:-1,Two
            http://x/two.m3u8|User-Agent=Foo%2F1.0&Referer=https://r2/&origin=https://o2
            """.trimIndent()
        )
        assertEquals("Mozilla/5.0 (X11)", entries[0].userAgent)
        assertEquals("https://ref.example/", entries[0].referrer)
        assertEquals("http://x/two.m3u8", entries[1].url)
        assertEquals("Foo/1.0", entries[1].userAgent)
        assertEquals("https://r2/", entries[1].referrer)
        assertEquals(mapOf("Origin" to "https://o2"), entries[1].headers)
        // Options must not leak into the following entry.
        assertNull(entries[1].drmType)
    }

    @Test
    fun kodiPropDrm() {
        val (_, entries) = parse(
            """
            #EXTM3U
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210
            #KODIPROP:inputstream.adaptive.manifest_type=mpd
            #EXTINF:-1 group-title="DRM",Protected
            https://x/manifest.mpd
            """.trimIndent()
        )
        val e = entries.single()
        // KODIPROP before EXTINF is reset by EXTINF in strict parsers; many playlists put it
        // before, so we must keep it.
        assertEquals("clearkey", e.drmType)
        assertEquals("mpd", e.manifestType)
        assertEquals(
            "0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210",
            e.drmKey,
        )
    }

    @Test
    fun urlWithoutExtinfUsesFileNameAndCatchupAttrs() {
        val (_, entries) = parse(
            """
            #EXTM3U
            http://x/live/user/pass/1234.ts
            #EXTINF:-1 catchup="default" catchup-source="http://x/?utc={utc}" catchup-days="7" tvg-name="Fallback",
            http://x/c.m3u8
            """.trimIndent()
        )
        assertEquals("1234.ts", entries[0].name)
        assertEquals("Fallback", entries[1].name)
        assertEquals("default", entries[1].catchup)
        assertEquals(7, entries[1].catchupDays)
    }
}
