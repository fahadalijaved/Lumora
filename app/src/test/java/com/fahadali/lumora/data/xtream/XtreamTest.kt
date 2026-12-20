package com.fahadali.lumora.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XtreamTest {

    @Test
    fun hostNormalization() {
        assertEquals("http://example.com:8080/", Xtream.normalizeHost("example.com:8080").toString())
        assertEquals("http://example.com:8080/", Xtream.normalizeHost(" http://example.com:8080/ ").toString())
        assertEquals("https://example.com/", Xtream.normalizeHost("https://example.com/player_api.php?x=1").toString())
        assertNull(Xtream.normalizeHost(""))
    }

    @Test
    fun buildsM3uPlusUrlWithEncodedCredentials() {
        val host = Xtream.normalizeHost("example.com:8080")!!
        assertEquals(
            "http://example.com:8080/get.php?username=user&password=p%40ss%26word&type=m3u_plus&output=ts",
            Xtream.m3uUrl(host, "user", "p@ss&word"),
        )
    }
}
