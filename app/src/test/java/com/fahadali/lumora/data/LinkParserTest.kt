package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkParserTest {
    @Test fun namesOnTheLineBeforeLinks() {
        val e = LinkParser.parse(
            """
            Some Event Tonight

            Channel One
            https://cdn.example.com/live/one/manifest.mpd|drmScheme=clearkey&drmLicense=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100

            Channel Two
            https://cdn.example.com/hls/two/master.m3u8?token=abc
            """.trimIndent()
        )
        assertEquals(2, e.size)
        assertEquals("Channel One", e[0].name)
        assertEquals("https://cdn.example.com/live/one/manifest.mpd", e[0].url)
        assertEquals("clearkey", e[0].drmType)
        assertEquals("00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100", e[0].drmKey)
        assertTrue(e[0].headers.isEmpty())
        assertEquals("Channel Two", e[1].name)
        assertEquals("https://cdn.example.com/hls/two/master.m3u8?token=abc", e[1].url)
        assertNull(e[1].drmType)
    }

    @Test fun singleBareLinkWithHeaders() {
        val e = LinkParser.parse("https://x.example.org/live/abc.m3u8|User-Agent=Foo&Referer=https://r.example.org/")
        assertEquals(1, e.size)
        assertEquals("Foo", e[0].userAgent)
        assertEquals("https://r.example.org/", e[0].referrer)
        assertEquals("abc", e[0].name)
    }

    @Test fun namesFromUrlSkipGenericManifests() {
        assertEquals("1001", LinkParser.parse("http://h.example.com:8080/live/u/p/1001.ts")[0].name)
        assertEquals("channel9", LinkParser.parse("https://cdn.example.com/channel9/index.m3u8?t=1")[0].name)
    }

    @Test fun nothingPlayable() {
        assertTrue(LinkParser.parse("hello\nworld").isEmpty())
    }
}
